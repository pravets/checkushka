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
package ru.pravets.checkushka.core.config;

import java.util.Locale;

/**
 * Строгий разбор enum-значений из конфигурации.
 *
 * <p>Единый механизм для всех перечислений настроек: пустое или неуказанное значение
 * даёт {@code defaultValue}, неизвестное непустое — {@link ConfigException} с именем поля,
 * ошибочным значением и списком допустимых. Сравнение без учёта регистра и дефисов
 * с обеих сторон (так {@code group-by-prefix} принимается для {@code GROUP_BY_PREFIX}).
 */
public final class EnumParsers {

  private EnumParsers() {
  }

  /**
   * Разбирает значение по именам enum без учёта регистра и дефисов.
   *
   * @param values       все константы перечисления
   * @param value        значение из конфигурации
   * @param defaultValue значение по умолчанию для пустого или неуказанного
   * @param field        имя опции или поля конфигурации для сообщения об ошибке
   * @param <T>          тип перечисления
   * @return константа enum
   * @throws ConfigException если значение непустое и не совпадает ни с одной константой
   */
  public static <T extends Enum<T>> T parseOrThrow(T[] values, String value, T defaultValue,
                                                   String field) {
    if (value == null || value.isBlank()) {
      return defaultValue;
    }
    var normalized = normalize(value);
    for (var candidate : values) {
      if (normalize(candidate.name()).equals(normalized)) {
        return candidate;
      }
    }
    var prefix = field == null || field.isBlank() ? "" : field + ": ";
    throw new ConfigException("Неизвестное значение " + prefix + "\"" + value.trim()
      + "\"; допустимые: " + names(values));
  }

  private static String normalize(String value) {
    return value.replace("-", "").trim().toLowerCase(Locale.ROOT);
  }

  private static <T extends Enum<T>> String names(T[] values) {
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
