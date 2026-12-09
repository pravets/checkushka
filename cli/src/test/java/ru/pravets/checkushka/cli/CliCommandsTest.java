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

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.pravets.checkushka.core.check.Severity;
import ru.pravets.checkushka.core.config.ConfigLoader;
import ru.pravets.checkushka.core.config.ConfigTemplate;
import ru.pravets.checkushka.core.engine.CheckRegistry;
import ru.pravets.checkushka.core.engine.ChecksMode;

class CliCommandsTest {

  @TempDir
  private Path tempDir;

  @Test
  void listChecksPrintsAllChecks() {
    var output = run("list-checks");

    assertThat(output)
      .contains("MetadataOrder", "RoleWithoutRights", "RoleForbiddenRight",
        "ReportVariantNamedMain", "RequiredRoles", "SubsystemMembership",
        "DocumentCommentAttribute", "YoLetterInMetadata");
  }

  @Test
  void listChecksPrintsJson() throws Exception {
    var output = run("list-checks", "--json");

    var node = new ObjectMapper().readTree(output);
    assertThat(node).hasSize(CheckRegistry.builtIn().all().size());
    assertThat(node.get(0).path("key").asText()).isNotBlank();
    assertThat(node.get(0).path("targets").isArray()).isTrue();
  }

  @Test
  void describeCheckShowsParameters() {
    var output = run("describe-check", "MetadataOrder");

    assertThat(output)
      .contains("MetadataOrder")
      .contains("groupByPrefix")
      .contains("prefixes");
  }

  @Test
  void describeCheckShowsRoleForbiddenRightParameters() {
    var output = run("describe-check", "RoleForbiddenRight");

    assertThat(output)
      .contains("RoleForbiddenRight")
      .contains("rights")
      .contains("excludeRoles")
      .contains("ПолныеПрава");
  }

  @Test
  void describeCheckShowsSubsystemMembershipParameters() {
    var output = run("describe-check", "SubsystemMembership");

    assertThat(output)
      .contains("SubsystemMembership")
      .contains("excludeTypes")
      .contains("Subsystem");
  }

  @Test
  void describeCheckReturnsErrorForUnknownKey() {
    var exitCode = Main.createCommandLine().execute("describe-check", "НетТакой");

    assertThat(exitCode).isEqualTo(2);
  }

  @Test
  void configInitCreatesLoadableFile() throws Exception {
    var file = tempDir.resolve("checkushka.json");

    var exitCode = Main.createCommandLine().execute("config", "init", "-o", file.toString());

    assertThat(exitCode).isZero();
    assertThat(Files.exists(file)).isTrue();

    var config = new ConfigLoader().load(tempDir, file);
    assertThat(config.checks().mode()).isEqualTo(ChecksMode.ON);
    assertThat(config.checks().parametersFor("MetadataOrder").string("mode", "none"))
      .isEqualTo("none");
    assertThat(config.checks().severityFor("MetadataOrder", Severity.MAJOR))
      .isEqualTo(Severity.MAJOR);
  }

  @Test
  void configInitRefusesToOverwriteWithoutForce() throws Exception {
    var file = tempDir.resolve("checkushka.json");
    Files.writeString(file, "{}");

    assertThat(Main.createCommandLine().execute("config", "init", "-o", file.toString()))
      .isEqualTo(2);
    assertThat(Main.createCommandLine().execute("config", "init", "-o", file.toString(), "--force"))
      .isZero();
  }

  @Test
  void configInitConcurrentCreatesExactlyOneFile() throws Exception {
    var file = tempDir.resolve("checkushka.json");
    int threadCount = 8;
    var executor = Executors.newFixedThreadPool(threadCount);
    var latch = new CountDownLatch(1);
    var successes = new AtomicInteger();
    var failures = new AtomicInteger();

    try {
      var futures = new ArrayList<Future<Void>>();
      for (int i = 0; i < threadCount; i++) {
        futures.add(executor.submit(() -> {
          latch.await();
          var code = Main.createCommandLine().execute("config", "init", "-o", file.toString());
          if (code == 0) {
            successes.incrementAndGet();
          } else if (code == 2) {
            failures.incrementAndGet();
          } else {
            throw new AssertionError("Неожиданный код выхода: " + code);
          }
          return null;
        }));
      }
      latch.countDown();
      for (var f : futures) {
        f.get(10, TimeUnit.SECONDS);
      }
    } finally {
      executor.shutdownNow();
    }

    assertThat(successes.get()).isEqualTo(1);
    assertThat(failures.get()).isEqualTo(threadCount - 1);

    assertThat(Files.readString(file, StandardCharsets.UTF_8))
      .isEqualTo(ConfigTemplate.render());
  }

  @Test
  void checkCommandIsRegistered() {
    var commandLine = Main.createCommandLine();

    assertThat(commandLine.getSubcommands()).containsKey("check");
    assertThat(commandLine.getSubcommands()).containsKey("mcp");
  }

  @Test
  void mcpRejectsUnknownProtocol() {
    var exitCode = Main.createCommandLine().execute("mcp", "--protocol", "foo");

    assertThat(exitCode).isEqualTo(2);
  }

  @Test
  void mcpRejectsNonLoopbackListenWithoutOptIn() {
    var exitCode = Main.createCommandLine()
      .execute("mcp", "--protocol", "streamable", "--server.host", "0.0.0.0");

    assertThat(exitCode).isEqualTo(2);
  }

  private static String run(String... args) {
    var buffer = new ByteArrayOutputStream();
    var original = System.out;
    System.setOut(new PrintStream(buffer, true, StandardCharsets.UTF_8));
    try {
      var exitCode = Main.createCommandLine().execute(List.of(args).toArray(String[]::new));
      assertThat(exitCode).isZero();
      return buffer.toString(StandardCharsets.UTF_8);
    } finally {
      System.setOut(original);
    }
  }
}
