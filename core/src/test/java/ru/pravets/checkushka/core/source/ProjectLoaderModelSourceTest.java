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
package ru.pravets.checkushka.core.source;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Проверяет, что модель не может собраться из соседней конфигурации того же формата.
 *
 * <p>Отдельный класс: сценарий требует двух самостоятельных выгрузок одного формата
 * внутри одного корня и общего хелпера копирования дампов, который шире набора
 * {@link ProjectLoaderTest}.
 */
class ProjectLoaderModelSourceTest {

  @TempDir
  private Path tempDir;

  @Test
  void rejectsWhenModelBelongsToAnotherConfigurationOfSameFormat() throws IOException,
    URISyntaxException {
    var root = tempDir.resolve("two");
    // Ближайший к корню — z/Configuration.xml (uuid ...201), но алфавитно раньше
    // обходится a/nested/Configuration.xml (uuid ...101): база модели берётся из него
    copyDir(dump("designer-document"), root.resolve("a").resolve("nested"));
    copyDir(dump("designer-yo"), root.resolve("z"));

    assertThatThrownBy(() -> new ProjectLoader().load(root, SourceFormat.DESIGNER))
      .isInstanceOf(ProjectException.class)
      .hasMessageContaining("Модель построена не из выбранного файла конфигурации")
      .hasMessageContaining("00000000-0000-0000-0000-000000000101");
  }

  private static void copyDir(Path source, Path target) throws IOException {
    try (var stream = Files.walk(source)) {
      for (var path : stream.toList()) {
        var destination = target.resolve(source.relativize(path));
        if (Files.isDirectory(path)) {
          Files.createDirectories(destination);
        } else {
          Files.createDirectories(destination.getParent());
          Files.copy(path, destination);
        }
      }
    }
  }

  private static Path dump(String name) throws URISyntaxException {
    return Path.of(Objects.requireNonNull(
      ProjectLoaderModelSourceTest.class.getResource("/dumps/" + name)).toURI());
  }
}
