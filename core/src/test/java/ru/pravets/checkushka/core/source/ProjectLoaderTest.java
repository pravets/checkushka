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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.github._1c_syntax.bsl.types.ConfigurationSource;
import java.io.IOException;
import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectLoaderTest {

  @TempDir
  private Path tempDir;

  @Test
  void mixedTreeExplicitEdtSelectsMdo() throws IOException, URISyntaxException {
    var root = mixedTree();

    var project = new ProjectLoader().load(root, SourceFormat.EDT);

    assertThat(project.configurationFile().getFileName().toString()).isEqualTo("Configuration.mdo");
    assertThat(project.format()).isEqualTo(SourceFormat.EDT);
    assertThat(project.order().format()).isEqualTo(SourceFormat.EDT);
    assertThat(project.configuration().getConfigurationSource()).isEqualTo(ConfigurationSource.EDT);
    assertThat(project.layout().fileOf("Catalog.Ёлка"))
      .hasValueSatisfying(file -> assertThat(file.toString()).endsWith(".mdo"));
  }

  @Test
  void mixedTreeExplicitDesignerSelectsXml() throws IOException, URISyntaxException {
    var root = mixedTree();

    var project = new ProjectLoader().load(root, SourceFormat.DESIGNER);

    assertThat(project.configurationFile().getFileName().toString()).isEqualTo("Configuration.xml");
    assertThat(project.format()).isEqualTo(SourceFormat.DESIGNER);
    assertThat(project.order().format()).isEqualTo(SourceFormat.DESIGNER);
    assertThat(project.configuration().getConfigurationSource()).isEqualTo(ConfigurationSource.DESIGNER);
    assertThat(project.layout().fileOf("Catalog.Ёлка"))
      .hasValueSatisfying(file -> assertThat(file.toString()).endsWith(".xml"));
  }

  @Test
  void mixedTreeAutoPicksNearestCandidateAndDetectsFormat() throws IOException, URISyntaxException {
    var root = mixedTree();

    var project = new ProjectLoader().load(root, SourceFormat.AUTO);

    assertThat(project.configurationFile().getFileName().toString()).isEqualTo("Configuration.xml");
    assertThat(project.format()).isEqualTo(SourceFormat.DESIGNER);
  }

  @Test
  void explicitFormatWithoutMatchingFileThrows() throws URISyntaxException {
    var root = dump("designer-yo");

    assertThatThrownBy(() -> new ProjectLoader().load(root, SourceFormat.EDT))
      .isInstanceOf(ProjectException.class)
      .hasMessageContaining("Configuration.mdo");
  }

  @Test
  void candidatesAtSameDepthThrowAmbiguity() throws IOException {
    writeConfiguration(tempDir.resolve("a"));
    writeConfiguration(tempDir.resolve("b"));

    assertThatThrownBy(() -> new ProjectLoader().load(tempDir, SourceFormat.AUTO))
      .isInstanceOf(ProjectException.class)
      .hasMessageContaining("несколько файлов конфигурации");
  }

  @Test
  void explicitFormatCandidatesAtSameDepthThrowAmbiguity() throws IOException {
    writeMdo(tempDir.resolve("a"));
    writeMdo(tempDir.resolve("b"));

    assertThatThrownBy(() -> new ProjectLoader().load(tempDir, SourceFormat.EDT))
      .isInstanceOf(ProjectException.class)
      .hasMessageContaining("несколько файлов конфигурации");
  }

  @Test
  void designerExtensionOutsideBaseDirectoryIsIncluded() throws IOException, URISyntaxException {
    var root = tempDir.resolve("with-extension");
    copyDir(dump("designer-yo"), root.resolve("base"));
    var extension = root.resolve(Path.of("extensions", "Доп"));
    Files.createDirectories(extension.resolve("Catalogs"));
    Files.writeString(extension.resolve("Configuration.xml"), """
      <?xml version="1.0" encoding="UTF-8"?>
      <MetaDataObject xmlns="http://v8.1c.ru/8.3/MDClasses" version="2.20">
        <Configuration uuid="00000000-0000-0000-0000-000000000301">
          <Properties>
            <Name>Доп</Name>
            <ConfigurationExtensionPurpose>Customization</ConfigurationExtensionPurpose>
            <ObjectBelonging>Adopted</ObjectBelonging>
            <NamePrefix>Доп_</NamePrefix>
          </Properties>
          <ChildObjects>
            <Catalog>Внешний</Catalog>
          </ChildObjects>
        </Configuration>
      </MetaDataObject>
      """);
    Files.writeString(extension.resolve(Path.of("Catalogs", "Внешний.xml")), """
      <?xml version="1.0" encoding="UTF-8"?>
      <MetaDataObject xmlns="http://v8.1c.ru/8.3/MDClasses" version="2.20">
        <Catalog uuid="00000000-0000-0000-0000-000000000302">
          <Properties>
            <Name>Внешний</Name>
          </Properties>
        </Catalog>
      </MetaDataObject>
      """);

    var project = new ProjectLoader().load(root);

    assertThat(project.format()).isEqualTo(SourceFormat.DESIGNER);
    assertThat(project.solution().getExtensions()).isNotEmpty();
    assertThat(project.configuration().getCatalogs())
      .anySatisfy(catalog -> assertThat(catalog.getName()).isEqualTo("Внешний"));
  }

  @Test
  void loadsDesignerDump() throws URISyntaxException {
    var project = new ProjectLoader().load(dump("designer-yo"));

    assertThat(project.format()).isEqualTo(SourceFormat.DESIGNER);
    assertThat(project.configurationFile().getFileName().toString()).isEqualTo("Configuration.xml");
    assertThat(project.order().entries()).isNotEmpty();
  }

  @Test
  void loadsEdtDump() throws URISyntaxException {
    var project = new ProjectLoader().load(dump("edt-yo"));

    assertThat(project.format()).isEqualTo(SourceFormat.EDT);
    assertThat(project.configurationFile().getFileName().toString()).isEqualTo("Configuration.mdo");
    assertThat(project.order().entries()).isNotEmpty();
  }

  /**
   * Смешанное дерево: выгрузка конфигуратора в корне и файл EDT-конфигурации
   * глубже, в {@code src/Configuration}.
   */
  private Path mixedTree() throws IOException, URISyntaxException {
    var root = tempDir.resolve("mixed");
    copyDir(dump("designer-yo"), root);
    copyDir(dump("edt-yo").resolve("src"), root.resolve("src"));
    return root;
  }

  private static void writeConfiguration(Path dir) throws IOException {
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("Configuration.xml"), "<MetaDataObject/>");
  }

  private static void writeMdo(Path dir) throws IOException {
    Files.createDirectories(dir);
    Files.writeString(dir.resolve("Configuration.mdo"), "<mdclass:Configuration/>");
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
      ProjectLoaderTest.class.getResource("/dumps/" + name)).toURI());
  }
}
