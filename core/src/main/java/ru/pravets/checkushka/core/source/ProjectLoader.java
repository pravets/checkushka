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

import com.github._1c_syntax.bsl.mdclasses.MDClasses;
import com.github._1c_syntax.bsl.types.ConfigurationSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

/**
 * Загрузка проекта: поиск файла конфигурации, разбор модели через mdclasses,
 * построение индекса файлов и чтение порядка объектов.
 */
public final class ProjectLoader {

  private static final int MAX_SEARCH_DEPTH = 4;

  /**
   * Загружает проект, определяя формат автоматически.
   *
   * @param root каталог проекта или каталог, содержащий проект
   * @return разобранный проект
   * @throws ProjectException если конфигурация не найдена или не разобрана
   */
  public Project load(Path root) {
    return load(root, SourceFormat.AUTO);
  }

  /**
   * Загружает проект.
   *
   * @param root            каталог проекта или каталог, содержащий проект
   * @param requestedFormat формат выгрузки; {@link SourceFormat#AUTO} — определить по файлам.
   *                        Явный формат фильтрует кандидатов: выбирается только файл
   *                        соответствующего формата
   * @return разобранный проект
   * @throws ProjectException если конфигурация не найдена, не разобрана
   *                          или найдено несколько кандидатов одинаковой глубины
   */
  public Project load(Path root, SourceFormat requestedFormat) {
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(requestedFormat, "requestedFormat");

    var path = root.toAbsolutePath().normalize();
    if (!Files.isDirectory(path)) {
      throw new ProjectException("Каталог не найден: " + path);
    }

    var candidates = listConfigurationFiles(path);
    var configurationFile = selectConfigurationFile(path, candidates, requestedFormat);

    var format = detectFormat(configurationFile);
    var sourceRoot = sourceRoot(path, candidates, configurationFile, format);
    var solution = MDClasses.createSolution(sourceRoot);
    if (solution.getMergedConfiguration().isEmpty()) {
      throw new ProjectException("Не удалось разобрать конфигурацию: " + configurationFile);
    }
    var modelSource = solution.getBaseConfiguration().getConfigurationSource();
    if (modelSource != ConfigurationSource.EMPTY
      && (modelSource == ConfigurationSource.EDT) != (format == SourceFormat.EDT)) {
      throw new ProjectException(
        "Модель разобрана не из выбранного файла конфигурации: файл " + configurationFile
          + " (" + format + "), а модель построена из источника " + modelSource);
    }

    return new Project(path, configurationFile, format, solution,
      ProjectLayout.scan(sourceRoot, format), SourceOrderReader.read(configurationFile, format));
  }

  /**
   * Возвращает все файлы конфигураций ({@code Configuration.xml} и {@code Configuration.mdo})
   * в корне и подкаталогах глубиной до {@link #MAX_SEARCH_DEPTH}.
   */
  private static List<Path> listConfigurationFiles(Path root) {
    try (var stream = Files.walk(root, MAX_SEARCH_DEPTH)) {
      return stream
        .filter(Files::isRegularFile)
        .filter(path -> matchesRequestedFormat(path.getFileName().toString(), SourceFormat.AUTO))
        .toList();
    } catch (IOException e) {
      throw new ProjectException("Не удалось прочитать каталог проекта: " + root, e);
    }
  }

  /**
   * Выбирает файл конфигурации, согласованный с запрошенным форматом.
   *
   * <p>Явный формат фильтрует кандидатов по имени файла: {@code DESIGNER} —
   * только {@code Configuration.xml}, {@code EDT} — только {@code Configuration.mdo}.
   * Из оставшихся выбирается ближайший к корню; несколько кандидатов одинаковой
   * глубины — ошибка неоднозначности, чтобы выбор не зависел от порядка обхода.
   */
  private static Path selectConfigurationFile(Path root, List<Path> candidates,
                                              SourceFormat requestedFormat) {
    var matching = candidates.stream()
      .filter(path -> matchesRequestedFormat(path.getFileName().toString(), requestedFormat))
      .toList();

    if (matching.isEmpty()) {
      var expected = switch (requestedFormat) {
        case DESIGNER -> "Configuration.xml";
        case EDT -> "Configuration.mdo";
        case AUTO -> "Configuration.xml или Configuration.mdo";
      };
      throw new ProjectException(
        "Не найдена конфигурация 1С (" + expected + ") в " + root
          + " и подкаталогах глубиной до " + MAX_SEARCH_DEPTH);
    }

    var minDepth = matching.stream()
      .mapToInt(path -> root.relativize(path).getNameCount())
      .min()
      .orElseThrow();
    var nearest = matching.stream()
      .filter(path -> root.relativize(path).getNameCount() == minDepth)
      .sorted()
      .toList();
    if (nearest.size() > 1) {
      throw new ProjectException(
        "Найдено несколько файлов конфигурации на одинаковой глубине, укажите каталог точнее: "
          + nearest);
    }
    return nearest.get(0);
  }

  /**
   * Каталог, из которого mdclasses строит модель и строится индекс файлов.
   *
   * <p>Если все найденные конфигурации одного формата с выбранной, модель строится
   * из всего переданного корня: так сохраняются расширения, лежащие вне каталога
   * базовой конфигурации.
   *
   * <p>{@code MDClasses.createSolution} обходит переданный каталог и читает все файлы
   * {@code Configuration.(xml|mdo)}, поэтому в смешанном дереве (конфигурации обоих
   * форматов) каталог сужается до выбранного источника, чтобы модель не построилась
   * из соседней выгрузки другого формата:
   *
   * <ul>
   *   <li>Designer — каталог с выбранным {@code Configuration.xml};</li>
   *   <li>EDT — каталог {@code src} выбранного {@code src/Configuration/Configuration.mdo}
   *   (корень EDT-проекта над {@code src} может содержать и другие выгрузки).</li>
   * </ul>
   */
  private static Path sourceRoot(Path root, List<Path> candidates, Path configurationFile,
                                 SourceFormat format) {
    var mixed = candidates.stream().anyMatch(path -> detectFormat(path) != format);
    return mixed ? modelRoot(configurationFile, format) : root;
  }

  private static Path modelRoot(Path configurationFile, SourceFormat format) {
    var parent = configurationFile.getParent();
    if (format == SourceFormat.EDT
      && parent != null
      && "Configuration".equals(parent.getFileName().toString())
      && parent.getParent() != null
      && "src".equals(parent.getParent().getFileName().toString())) {
      return parent.getParent();
    }
    return parent != null ? parent : configurationFile;
  }

  private static boolean matchesRequestedFormat(String fileName, SourceFormat requestedFormat) {
    var normalized = fileName.toLowerCase(Locale.ROOT);
    return switch (requestedFormat) {
      case DESIGNER -> "configuration.xml".equals(normalized);
      case EDT -> "configuration.mdo".equals(normalized);
      case AUTO -> "configuration.xml".equals(normalized) || "configuration.mdo".equals(normalized);
    };
  }

  private static SourceFormat detectFormat(Path configurationFile) {
    var name = configurationFile.getFileName().toString().toLowerCase(Locale.ROOT);
    return name.endsWith(".mdo") ? SourceFormat.EDT : SourceFormat.DESIGNER;
  }
}
