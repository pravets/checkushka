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

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class CheckCommandTest {

  @TempDir
  private Path projectDir;

  @Test
  void returnsErrorForMissingProject() {
    var exitCode = Main.createCommandLine()
      .execute("check", "no-such-project-dir-checkushka");

    assertThat(exitCode).isEqualTo(CheckCommand.EXIT_ERROR);
  }

  @Test
  void returnsErrorForUnknownCheck() {
    var exitCode = Main.createCommandLine()
      .execute("check", projectDir.toString(), "--checks", "FormWithoutTitle");

    assertThat(exitCode).isEqualTo(CheckCommand.EXIT_ERROR);
  }

  @Test
  void returnsErrorForMissingExplicitConfig() {
    var before = CheckCommand.analysisRuns();
    var exitCode = Main.createCommandLine()
      .execute("check", projectDir.toString(), "--config", "definitely-missing.json");

    assertThat(exitCode).isEqualTo(CheckCommand.EXIT_ERROR);
    assertThat(CheckCommand.analysisRuns()).as("анализ не запускается").isEqualTo(before);
  }

  @ParameterizedTest
  @CsvSource({
    "--severity, NOT_A_LEVEL",
    "--format, yaml",
    "--fail-on, MAJORLY"
  })
  void returnsErrorForUnknownEnumOption(String option, String value) {
    var before = CheckCommand.analysisRuns();
    var exitCode = Main.createCommandLine()
      .execute("check", projectDir.toString(), option, value);

    assertThat(exitCode).isEqualTo(CheckCommand.EXIT_ERROR);
    assertThat(CheckCommand.analysisRuns()).as("анализ не запускается").isEqualTo(before);
  }

  @ParameterizedTest
  @CsvSource({
    "--severity, NOT_A_LEVEL",
    "--format, yaml",
    "--fail-on, MAJORLY"
  })
  void enumOptionErrorNamesOptionAndValue(String option, String value) {
    var err = tapStdErr(() -> Main.createCommandLine()
      .execute("check", projectDir.toString(), option, value));

    assertThat(err)
      .contains(option)
      .contains(value)
      .doesNotContain("Замечания");
  }

  @Test
  void missingExplicitConfigErrorNamesFile() {
    var err = tapStdErr(() -> Main.createCommandLine()
      .execute("check", projectDir.toString(), "--config", "definitely-missing.json"));

    assertThat(err).contains("definitely-missing.json");
  }

  @Test
  void acceptsEnumOptionInLowerCase() {
    var err = tapStdErr(() -> Main.createCommandLine()
      .execute("check", projectDir.toString(), "--severity", "major"));

    assertThat(err)
      .doesNotContain("Invalid value for option '--severity'")
      .doesNotContain("Неизвестное значение");
  }

  @ParameterizedTest
  @CsvSource(value = {
    "--severity, ",
    "--format, ",
    "--fail-on, ",
    "--severity, '  '",
    "--format, '  '",
    "--fail-on, '  '"
  })
  void blankEnumOptionFallsBackToDefault(String option, String value) {
    var err = tapStdErr(() -> Main.createCommandLine()
      .execute("check", projectDir.toString(), option, value));

    assertThat(err)
      .doesNotContain("Invalid value for option")
      .doesNotContain("Неизвестное значение");
  }

  @Test
  void helpIsAvailable() {
    var exitCode = Main.createCommandLine().execute("--help");

    assertThat(exitCode).isZero();
  }

  @Test
  void checkCommandIsRegistered() {
    var commandLine = Main.createCommandLine();

    assertThat(commandLine.getSubcommands()).containsKey("check");
  }

  /**
   * Выполняет действие, перехватывая stderr, и возвращает его текст в UTF-8.
   *
   * @param action действие: запуск команды
   * @return содержимое stderr
   */
  private static String tapStdErr(Runnable action) {
    var buffer = new ByteArrayOutputStream();
    var original = System.err;
    System.setErr(new PrintStream(buffer, true, StandardCharsets.UTF_8));
    try {
      action.run();
      return buffer.toString(StandardCharsets.UTF_8);
    } finally {
      System.setErr(original);
    }
  }
}
