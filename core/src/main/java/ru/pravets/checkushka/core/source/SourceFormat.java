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

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import ru.pravets.checkushka.core.config.ConfigException;

/**
 * Формат выгрузки конфигурации.
 */
public enum SourceFormat {

  /** Определить по структуре каталога. */
  AUTO,

  /** Выгрузка конфигуратором: {@code Configuration.xml} и каталоги групп объектов. */
  DESIGNER,

  /** Проект 1С:EDT: {@code Configuration.mdo} внутри {@code src/Configuration}. */
  EDT;

  /**
   * Расширения файлов, предпочитаемые при совпадении представлений одного объекта.
   *
   * <p>Пустой список означает отсутствие предпочтений: представление выбирается
   * стабильно по строковому порядку пути.
   *
   * @return расширения с точкой в начале
   */
  public List<String> preferredExtensions() {
    return switch (this) {
      case DESIGNER -> List.of(".xml");
      case EDT -> List.of(".mdo", ".form");
      case AUTO -> List.of();
    };
  }

  /**
   * Определяет формат по расширению файла метаданных.
   *
   * @param file файл
   * @return {@link #EDT} для {@code .mdo} и {@code .form}, иначе {@link #DESIGNER}
   */
  public static SourceFormat of(Path file) {
    var name = file.getFileName().toString().toLowerCase(Locale.ROOT);
    return name.endsWith(".mdo") || name.endsWith(".form") ? EDT : DESIGNER;
  }

  /**
   * Разбирает формат по имени без учёта регистра.
   *
   * <p>Пустое или неуказанное значение даёт {@code defaultValue}; неизвестное непустое
   * значение — ошибку {@link ConfigException} с именем поля и ошибочным значением.
   *
   * @param value        значение
   * @param defaultValue формат по умолчанию
   * @param field        имя опции или поля конфигурации для сообщения об ошибке
   * @return формат
   * @throws ConfigException если значение непустое и не совпадает ни с одним форматом
   */
  public static SourceFormat parse(String value, SourceFormat defaultValue, String field) {
    if (value == null || value.isBlank()) {
      return defaultValue;
    }
    for (var format : values()) {
      if (format.name().equalsIgnoreCase(value.trim())) {
        return format;
      }
    }
    throw new ConfigException("Неизвестное значение " + field + ": \"" + value.trim()
      + "\"; допустимые: " + names());
  }

  private static String names() {
    var values = values();
    var result = new StringBuilder();
    for (var index = 0; index < values.length; index++) {
      if (index > 0) {
        result.append(", ");
      }
      result.append(values[index].name());
    }
    return result.toString();
  }
}
