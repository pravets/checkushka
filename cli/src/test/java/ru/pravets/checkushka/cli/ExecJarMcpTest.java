/*
 * This file is a part of Checkushka.
 *
 * Copyright (c) 2026 Checkushka authors and contributors
 *
 * SPDX-License-Identifier: LGPL-3.0-or-later
 *
 * Checkushka is free software; you can redistribute it and/or
 * modify it under the terms of the GNU Lesser General Public
 * License as published by the Free Software Foundation; either
 * version 3.0 of the License, or (at your option) any later version.
 *
 * Checkushka is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the GNU
 * Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public
 * License along with Checkushka. If not, see <https://www.gnu.org/licenses/>.
 */
package ru.pravets.checkushka.cli;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.zip.ZipException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Проверка готовой поставки одним файлом: fat-jar запускается как отдельный процесс,
 * MCP-сервер из него проходит handshake и возвращает кириллицу в UTF-8.
 * Путь к jar текущей сборки передаёт Gradle через системное свойство checkushka.execJar,
 * поэтому запускать тест нужно через Gradle (:checkushka-cli:test).
 */
class ExecJarMcpTest {

  private static final String EXEC_JAR_PROPERTY = "checkushka.execJar";
  private static final String VERSION_PROPERTY = "checkushka.version";

  private static final String INITIALIZE = """
    {"jsonrpc":"2.0","id":1,"method":"initialize","params":{\
    "protocolVersion":"2025-06-18","capabilities":{},\
    "clientInfo":{"name":"checkushka-execjar-test","version":"1.0"}}}""";

  private static final String INITIALIZED = """
    {"jsonrpc":"2.0","method":"notifications/initialized"}""";

  private static final String TOOLS_LIST = """
    {"jsonrpc":"2.0","id":2,"method":"tools/list"}""";

  private static final String DESCRIBE_CHECK = """
    {"jsonrpc":"2.0","id":3,"method":"tools/call",\
    "params":{"name":"describe_check","arguments":{"key":"MetadataOrder"}}}""";

  @Test
  void mcpServerStartsFromExecJar() throws Exception {
    var jar = execJar();
    assertCurrentBuild(jar);
    var java = Path.of(System.getProperty("java.home"), "bin",
      System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java").toString();

    var process = new ProcessBuilder(java, "-jar", jar.toString(), "mcp")
      .redirectError(ProcessBuilder.Redirect.DISCARD)
      .start();

    var executor = Executors.newSingleThreadExecutor();
    try (var writer = new BufferedWriter(
      new OutputStreamWriter(process.getOutputStream(), StandardCharsets.UTF_8));
         var reader = new BufferedReader(
           new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {

      write(writer, INITIALIZE);
      assertThat(readLine(executor, reader)).contains("\"result\"").contains("checkushka");

      write(writer, INITIALIZED);
      write(writer, TOOLS_LIST);
      assertThat(readLine(executor, reader))
        .contains("register_workspace_folder")
        .contains("analyze_configuration");

      write(writer, DESCRIBE_CHECK);
      assertThat(readLine(executor, reader))
        .contains("Порядок объектов метаданных")
        .contains("groupByPrefix");
    } finally {
      executor.shutdownNow();
      process.destroyForcibly();
      process.waitFor(5, TimeUnit.SECONDS);
    }
  }

  @Test
  void execJarSelectionIgnoresDecoyJar() throws Exception {
    var jar = execJar();
    // Имя заканчивается на -exec.jar (подходил бы старому фильтру) и сортируется
    // раньше настоящего артефакта — старый findFirst() мог выбрать именно его.
    var decoy = jar.resolveSibling("aaa-decoy-exec.jar");
    // CREATE_NEW: если файл с таким именем уже существует, тест упадёт, а не перезапишет чужой файл
    Files.write(decoy, "это не jar".getBytes(StandardCharsets.UTF_8),
      StandardOpenOption.CREATE_NEW);
    try {
      assertThat(decoy.getFileName().toString()).isLessThan(jar.getFileName().toString());
      assertThatThrownBy(() -> new JarFile(decoy.toFile())).isInstanceOf(ZipException.class);
      assertThat(execJar()).isEqualTo(jar);
      assertCurrentBuild(execJar());
    } finally {
      Files.deleteIfExists(decoy);
    }
  }

  @Test
  void execJarFailsClearlyWhenPropertyMissing() {
    var original = System.getProperty(EXEC_JAR_PROPERTY);
    System.clearProperty(EXEC_JAR_PROPERTY);
    try {
      assertThatThrownBy(ExecJarMcpTest::execJar)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(EXEC_JAR_PROPERTY);
    } finally {
      if (original != null) {
        System.setProperty(EXEC_JAR_PROPERTY, original);
      }
    }
  }

  @Test
  void execJarFailsClearlyWhenFileMissing(@TempDir Path tempDir) {
    var original = System.getProperty(EXEC_JAR_PROPERTY);
    var missing = tempDir.resolve("missing-exec.jar");
    System.setProperty(EXEC_JAR_PROPERTY, missing.toString());
    try {
      assertThatThrownBy(ExecJarMcpTest::execJar)
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(missing.toString());
    } finally {
      if (original != null) {
        System.setProperty(EXEC_JAR_PROPERTY, original);
      }
    }
  }

  private static void write(BufferedWriter writer, String message) throws Exception {
    writer.write(message);
    writer.newLine();
    writer.flush();
  }

  private static String readLine(java.util.concurrent.ExecutorService executor, BufferedReader reader)
    throws Exception {
    var line = executor.submit(reader::readLine).get(30, TimeUnit.SECONDS);
    assertThat(line).as("ответ MCP-сервера из fat-jar").isNotNull();
    return line;
  }

  private static void assertCurrentBuild(Path jar) throws Exception {
    try (var jarFile = new JarFile(jar.toFile())) {
      var attributes = jarFile.getManifest().getMainAttributes();
      assertThat(attributes.getValue("Main-Class")).isEqualTo("ru.pravets.checkushka.cli.Main");
      assertThat(attributes.getValue("Implementation-Version"))
        .as("версия fat-jar должна совпадать с версией текущей сборки")
        .isEqualTo(System.getProperty(VERSION_PROPERTY));
    }
  }

  private static Path execJar() {
    var configured = System.getProperty(EXEC_JAR_PROPERTY);
    if (configured == null || configured.isBlank()) {
      throw new IllegalStateException("Не задано системное свойство " + EXEC_JAR_PROPERTY
        + "; запускайте тест через Gradle (:checkushka-cli:test) — он передаёт путь к текущему shadowJar");
    }
    var jar = Path.of(configured);
    if (!Files.isRegularFile(jar)) {
      throw new IllegalStateException("Exec-jar текущей сборки не найден: " + jar
        + "; соберите его задачей :checkushka-cli:shadowJar");
    }
    return jar;
  }
}
