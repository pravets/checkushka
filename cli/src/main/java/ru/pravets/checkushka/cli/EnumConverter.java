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

import picocli.CommandLine;
import ru.pravets.checkushka.core.check.Severity;
import ru.pravets.checkushka.core.config.ConfigException;
import ru.pravets.checkushka.core.config.EnumParsers;
import ru.pravets.checkushka.core.source.SourceFormat;

/**
 * Строгий регистронезависимый конвертер enum для опций командной строки.
 *
 * <p>Пустое или пробельное значение (опция без значения) даёт {@code null}: fallback в команде
 * применяет настройку по умолчанию. Неизвестное непустое значение завершает разбор
 * через {@link CommandLine.ParameterException}; текст ошибки совпадает с {@code EnumParsers},
 * а имя опции добавляет сам picocli ({@code Invalid value for option '--severity': …}).
 *
 * @param <T> тип перечисления
 */
class EnumConverter<T extends Enum<T>> implements CommandLine.ITypeConverter<T> {

  private final T[] values;

  /**
   * Создаёт конвертер для констант перечисления.
   *
   * @param values все константы перечисления
   */
  EnumConverter(T[] values) {
    this.values = values;
  }

  @Override
  public T convert(String value) {
    try {
      return EnumParsers.parseOrThrow(values, value, null, null);
    } catch (ConfigException e) {
      // Текст совпадает с parse, но для CLI исключение должно быть ParameterException:
      // picocli добавит имя опции и завершит разбор с exit 2.
      throw new CommandLine.TypeConversionException(e.getMessage());
    }
  }
}

/**
 * Конвертер {@link Severity} для опций {@code --severity} и {@code --fail-on}.
 */
final class SeverityConverter extends EnumConverter<Severity> {

  SeverityConverter() {
    super(Severity.values());
  }
}

/**
 * Конвертер {@link SourceFormat} для опции {@code --format}.
 */
final class SourceFormatConverter extends EnumConverter<SourceFormat> {

  SourceFormatConverter() {
    super(SourceFormat.values());
  }
}
