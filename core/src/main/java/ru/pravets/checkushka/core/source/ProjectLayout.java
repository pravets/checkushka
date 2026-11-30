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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Соответствие объектов метаданных и форм их файлам в проекте.
 *
 * <p>Индекс строится один раз обходом дерева. Раскладка различается по форматам:
 * <ul>
 *   <li>объект Designer и EDT — файл с именем, равным имени каталога
 *       ({@code Catalogs/Товары/Товары.xml}, {@code CommonModules/Общий/Общий.mdo});</li>
 *   <li>объект формы Designer — {@code <Объект>/Forms/<Форма>.xml};</li>
 *   <li>форма EDT — {@code <Объект>/Forms/<Форма>/Form.form}.</li>
 * </ul>
 *
 * <p>Простые имена объектов не уникальны между типами метаданных: в проекте штатно
 * сосуществуют {@code Catalog.Товары} и {@code Document.Товары}. Поэтому объекты и
 * владельцы форм индексируются по полной ссылке «тип + имя», восстановленной из имени
 * каталога-группы ({@code Catalogs} → {@code Catalog} и т.д.). Поиск по простому имени
 * (без типа) отдаёт файл только при уникальном совпадении. Коллизия одного ключа
 * с разными файлами не разрешается молчаливым выбором: фиксируется в логе, а поиск
 * возвращает пустой результат.
 */
public final class ProjectLayout {

  private static final Logger LOGGER = LoggerFactory.getLogger(ProjectLayout.class);

  private static final int MAX_DEPTH = 12;
  private static final List<String> METADATA_EXTENSIONS = List.of(".xml", ".mdo");
  private static final char KEY_SEPARATOR = '\u0001';

  /** Соответствие каталога-группы Designer/EDT типу верхнеуровневого mdoRef. */
  private static final Map<String, String> GROUP_TYPES = Map.ofEntries(
    Map.entry("catalogs", "Catalog"),
    Map.entry("documents", "Document"),
    Map.entry("documentjournals", "DocumentJournal"),
    Map.entry("enums", "Enum"),
    Map.entry("reports", "Report"),
    Map.entry("dataprocessors", "DataProcessor"),
    Map.entry("informationregisters", "InformationRegister"),
    Map.entry("accumulationregisters", "AccumulationRegister"),
    Map.entry("accountingregisters", "AccountingRegister"),
    Map.entry("calculationregisters", "CalculationRegister"),
    Map.entry("chartsofcharacteristictypes", "ChartOfCharacteristicTypes"),
    Map.entry("chartsofaccounts", "ChartOfAccounts"),
    Map.entry("chartsofcalculationtypes", "ChartOfCalculationTypes"),
    Map.entry("businessprocesses", "BusinessProcess"),
    Map.entry("tasks", "Task"),
    Map.entry("exchangeplans", "ExchangePlan"),
    Map.entry("commonmodules", "CommonModule"),
    Map.entry("commonforms", "CommonForm"),
    Map.entry("commontemplates", "CommonTemplate"),
    Map.entry("commonpictures", "CommonPicture"),
    Map.entry("commoncommands", "CommonCommand"),
    Map.entry("commoncommandgroups", "CommonCommandGroup"),
    Map.entry("commonattributes", "CommonAttribute"),
    Map.entry("roles", "Role"),
    Map.entry("subsystems", "Subsystem"),
    Map.entry("eventsubscriptions", "EventSubscription"),
    Map.entry("scheduledjobs", "ScheduledJob"),
    Map.entry("functionaloptions", "FunctionalOption"),
    Map.entry("functionaloptionsparameters", "FunctionalOptionsParameter"),
    Map.entry("definedtypes", "DefinedType"),
    Map.entry("settingsstorages", "SettingsStorage"),
    Map.entry("constants", "Constant"),
    Map.entry("sequences", "Sequence"),
    Map.entry("filtercriteria", "FilterCriteria"),
    Map.entry("httpservices", "HTTPService"),
    Map.entry("webservices", "WebService"),
    Map.entry("wsreferences", "WSReference"),
    Map.entry("integrationservices", "IntegrationService"),
    Map.entry("xdtpackages", "XDTOPackage"),
    Map.entry("languages", "Language"),
    Map.entry("styleitems", "StyleItem"),
    Map.entry("styles", "Style"),
    Map.entry("sessionparameters", "SessionParameter"));

  private final Map<String, Path> objectFiles;
  private final Map<String, AtomicInteger> objectKeyCounts;
  private final Map<String, Path> objectsByName;
  private final Map<String, AtomicInteger> objectNameCounts;
  private final Map<String, Path> untypedObjects;
  private final Map<String, AtomicInteger> untypedObjectCounts;
  private final Map<String, Path> formsByOwner;
  private final Map<String, AtomicInteger> formOwnerCounts;
  private final Map<String, Path> untypedFormsByOwner;
  private final Map<String, AtomicInteger> untypedFormOwnerCounts;
  private final Map<String, Path> formsByName;
  private final Map<String, AtomicInteger> formNameCounts;

  private ProjectLayout(Map<String, Path> objectFiles, Map<String, AtomicInteger> objectKeyCounts,
                        Map<String, Path> objectsByName, Map<String, AtomicInteger> objectNameCounts,
                        Map<String, Path> untypedObjects, Map<String, AtomicInteger> untypedObjectCounts,
                        Map<String, Path> formsByOwner, Map<String, AtomicInteger> formOwnerCounts,
                        Map<String, Path> untypedFormsByOwner,
                        Map<String, AtomicInteger> untypedFormOwnerCounts,
                        Map<String, Path> formsByName, Map<String, AtomicInteger> formNameCounts) {
    this.objectFiles = Map.copyOf(objectFiles);
    this.objectKeyCounts = Map.copyOf(objectKeyCounts);
    this.objectsByName = Map.copyOf(objectsByName);
    this.objectNameCounts = Map.copyOf(objectNameCounts);
    this.untypedObjects = Map.copyOf(untypedObjects);
    this.untypedObjectCounts = Map.copyOf(untypedObjectCounts);
    this.formsByOwner = Map.copyOf(formsByOwner);
    this.formOwnerCounts = Map.copyOf(formOwnerCounts);
    this.untypedFormsByOwner = Map.copyOf(untypedFormsByOwner);
    this.untypedFormOwnerCounts = Map.copyOf(untypedFormOwnerCounts);
    this.formsByName = Map.copyOf(formsByName);
    this.formNameCounts = Map.copyOf(formNameCounts);
  }

  /**
   * Строит индекс файлов проекта.
   *
   * @param root корень проекта
   * @return индекс
   */
  public static ProjectLayout scan(Path root) {
    return scan(root, null);
  }

  /**
   * Строит индекс файлов проекта с учётом формата выгрузки.
   *
   * <p>В смешанном дереве (например, выгрузка конфигуратора в корне и EDT-проект
   * в {@code src/}) один и тот же объект встречается в обоих форматах. Коллизией
   * это не считается: предпочтение отдаётся файлу выбранного формата
   * ({@code .xml} для Designer, {@code .mdo}/{@code .form} для EDT).
   *
   * @param root   корень проекта
   * @param format формат выгрузки; {@code null} или {@code AUTO} — без предпочтений
   * @return индекс
   */
  public static ProjectLayout scan(Path root, SourceFormat format) {
    var preferredExtensions = preferredExtensions(format);
    var objects = new HashMap<String, Path>();
    var objectKeyCounts = new HashMap<String, AtomicInteger>();
    var objectsByName = new HashMap<String, Path>();
    var objectNameCounts = new HashMap<String, AtomicInteger>();
    var untypedObjects = new HashMap<String, Path>();
    var untypedObjectCounts = new HashMap<String, AtomicInteger>();
    var byOwner = new HashMap<String, Path>();
    var formOwnerCounts = new HashMap<String, AtomicInteger>();
    var untypedFormsByOwner = new HashMap<String, Path>();
    var untypedFormOwnerCounts = new HashMap<String, AtomicInteger>();
    var byName = new HashMap<String, Path>();
    var nameCounts = new HashMap<String, AtomicInteger>();
    try (var stream = Files.walk(root, MAX_DEPTH)) {
      var projectRoot = root.toAbsolutePath().normalize();
      stream.filter(Files::isRegularFile)
        .forEach(path -> index(projectRoot, path, preferredExtensions, objects, objectKeyCounts,
          objectsByName, objectNameCounts, untypedObjects, untypedObjectCounts,
          byOwner, formOwnerCounts, untypedFormsByOwner, untypedFormOwnerCounts,
          byName, nameCounts));
    } catch (IOException e) {
      throw new ProjectException("Не удалось прочитать структуру проекта: " + root, e);
    }
    return new ProjectLayout(objects, objectKeyCounts, objectsByName, objectNameCounts,
      untypedObjects, untypedObjectCounts, byOwner, formOwnerCounts,
      untypedFormsByOwner, untypedFormOwnerCounts, byName, nameCounts);
  }

  private static List<String> preferredExtensions(SourceFormat format) {
    if (format == null) {
      return List.of();
    }
    return switch (format) {
      case DESIGNER -> List.of(".xml");
      case EDT -> List.of(".mdo", ".form");
      case AUTO -> List.of();
    };
  }

  /**
   * Возвращает файл объекта метаданных.
   *
   * @param mdoRef ссылка вида {@code Catalog.Товары}; допускается простое имя
   *               {@code Товары}, если оно уникально в проекте
   * @return файл или пустой результат, если объект не найден либо ключ неоднозначен
   */
  public Optional<Path> fileOf(String mdoRef) {
    if (mdoRef == null || mdoRef.isBlank()) {
      return Optional.empty();
    }
    if (mdoRef.indexOf('.') >= 0) {
      var indexed = uniqueValue(objectFiles, objectKeyCounts, mdoRef);
      if (indexed.isPresent()) {
        return indexed;
      }
      // Группа каталога могла быть не распознана: отступаем на поиск среди объектов,
      // зарегистрированных без типа. Общий индекс простых имён не используем: иначе
      // отсутствующий Catalog.X получил бы файл Document.X
      var simpleName = objectName(mdoRef);
      if (!simpleName.equals(mdoRef)) {
        return uniqueValue(untypedObjects, untypedObjectCounts, simpleName);
      }
      return Optional.empty();
    }
    return uniqueValue(objectsByName, objectNameCounts, mdoRef);
  }

  /**
   * Возвращает файл формы.
   *
   * @param ownerMdoRef ссылка на объект-владелец формы; {@code null} — владелец неизвестен
   * @param formName    имя формы
   * @return файл формы или пустой результат
   */
  public Optional<Path> formFile(String ownerMdoRef, String formName) {
    if (formName == null || formName.isBlank()) {
      return Optional.empty();
    }
    if (ownerMdoRef != null && !ownerMdoRef.isBlank()) {
      var ownerKey = ownerMdoRef.trim();
      var ownerCount = formOwnerCounts.get(ownerKey + KEY_SEPARATOR + formName);
      if (ownerCount != null && ownerCount.get() > 1) {
        // Неоднозначная коллизия владельца: безопасный пустой результат вместо чужой формы
        return Optional.empty();
      }
      var indexed = formsByOwner.get(ownerKey + KEY_SEPARATOR + formName);
      if (indexed != null) {
        return Optional.of(indexed);
      }
      // Владелец мог быть зарегистрирован без типа (нераспознанная группа): отступаем
      // только на этот индекс, иначе отсутствующий Catalog.X получил бы форму Document.X
      var simpleOwner = objectName(ownerKey);
      if (!simpleOwner.equals(ownerKey)) {
        var untypedIndexed = untypedFormsByOwner.get(simpleOwner + KEY_SEPARATOR + formName);
        if (untypedIndexed != null) {
          var untypedCount = untypedFormOwnerCounts.get(simpleOwner + KEY_SEPARATOR + formName);
          if (untypedCount != null && untypedCount.get() > 1) {
            return Optional.empty();
          }
          return Optional.of(untypedIndexed);
        }
      }
      return formFileNextToOwner(ownerKey, formName);
    }

    // Без владельца отдаём файл только при уникальном имени формы: иначе легко вернуть
    // чужую форму и напечатать одно замечание вместо нескольких разных
    var count = formNameCounts.get(formName);
    if (count == null || count.get() != 1) {
      return Optional.empty();
    }
    return Optional.ofNullable(formsByName.get(formName));
  }

  private Optional<Path> formFileNextToOwner(String ownerMdoRef, String formName) {
    var ownerFile = fileOf(ownerMdoRef).orElse(null);
    if (ownerFile == null || ownerFile.getParent() == null) {
      return Optional.empty();
    }
    var formsDir = ownerFile.getParent().resolve("Forms");
    for (var extension : METADATA_EXTENSIONS) {
      var candidate = formsDir.resolve(formName + extension);
      if (Files.isRegularFile(candidate)) {
        return Optional.of(candidate);
      }
    }
    var edtCandidate = formsDir.resolve(formName).resolve("Form.form");
    return Files.isRegularFile(edtCandidate) ? Optional.of(edtCandidate) : Optional.empty();
  }

  private static void index(Path root, Path path, List<String> preferredExtensions,
                            Map<String, Path> objects,
                            Map<String, AtomicInteger> objectKeyCounts,
                            Map<String, Path> objectsByName,
                            Map<String, AtomicInteger> objectNameCounts,
                            Map<String, Path> untypedObjects,
                            Map<String, AtomicInteger> untypedObjectCounts,
                            Map<String, Path> formsByOwner,
                            Map<String, AtomicInteger> formOwnerCounts,
                            Map<String, Path> untypedFormsByOwner,
                            Map<String, AtomicInteger> untypedFormOwnerCounts,
                            Map<String, Path> formsByName,
                            Map<String, AtomicInteger> formNameCounts) {
    var fileName = path.getFileName().toString();
    var dot = fileName.lastIndexOf('.');
    if (dot <= 0) {
      return;
    }
    var base = fileName.substring(0, dot);
    var extension = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    var parent = path.getParent();
    var parentName = parent == null || parent.getFileName() == null
      ? "" : parent.getFileName().toString();

    // EDT: <Объект>/Forms/<Форма>/Form.form
    if ("form".equalsIgnoreCase(base) && "form".equals(extension)) {
      registerForm(parent == null ? null : parent.getParent(), parentName, path,
        preferredExtensions, formsByOwner, formOwnerCounts, untypedFormsByOwner,
        untypedFormOwnerCounts, formsByName, formNameCounts);
      return;
    }
    // Designer: <Объект>/Forms/<Форма>.xml
    if ("forms".equalsIgnoreCase(parentName) && "xml".equals(extension)) {
      registerForm(parent, base, path, preferredExtensions,
        formsByOwner, formOwnerCounts, untypedFormsByOwner, untypedFormOwnerCounts,
        formsByName, formNameCounts);
      return;
    }
    if (base.equalsIgnoreCase(parentName)) {
      var group = parent == null ? null : parent.getParent();
      registerObject(objects, objectKeyCounts, objectsByName, objectNameCounts,
        untypedObjects, untypedObjectCounts,
        preferredExtensions, groupType(nameOf(group)), base, path);
      return;
    }
    // Часть объектов Designer выгружается одним файлом в каталоге группы
    // (например, Roles/Администратор.xml): файл лежит на втором уровне от корня.
    var group = parent == null ? null : parent.getParent();
    if ("xml".equals(extension) && group != null && group.equals(root)) {
      registerObject(objects, objectKeyCounts, objectsByName, objectNameCounts,
        untypedObjects, untypedObjectCounts,
        preferredExtensions, groupType(parentName), base, path);
    }
  }

  private static void registerObject(Map<String, Path> objects,
                                     Map<String, AtomicInteger> objectKeyCounts,
                                     Map<String, Path> objectsByName,
                                     Map<String, AtomicInteger> objectNameCounts,
                                     Map<String, Path> untypedObjects,
                                     Map<String, AtomicInteger> untypedObjectCounts,
                                     List<String> preferredExtensions,
                                     String type, String name, Path path) {
    var key = type == null ? name : type + "." + name;
    putUnique(objects, objectKeyCounts, key, path, preferredExtensions,
      "Объект метаданных");
    putUnique(objectsByName, objectNameCounts, name, path, preferredExtensions,
      "Объект метаданных с простым именем");
    if (type == null) {
      putUnique(untypedObjects, untypedObjectCounts, name, path, preferredExtensions,
        "Объект метаданных нераспознанной группы");
    }
  }

  private static void registerForm(Path formsDir, String formName, Path path,
                                   List<String> preferredExtensions,
                                   Map<String, Path> formsByOwner,
                                   Map<String, AtomicInteger> formOwnerCounts,
                                   Map<String, Path> untypedFormsByOwner,
                                   Map<String, AtomicInteger> untypedFormOwnerCounts,
                                   Map<String, Path> formsByName,
                                   Map<String, AtomicInteger> formNameCounts) {
    var ownerDir = formsDir == null ? null : formsDir.getParent();
    var ownerName = nameOf(ownerDir);
    var ownerType = groupType(nameOf(ownerDir == null ? null : ownerDir.getParent()));
    var ownerKey = ownerType == null ? ownerName : ownerType + "." + ownerName;
    putUnique(formsByOwner, formOwnerCounts, ownerKey + KEY_SEPARATOR + formName, path,
      preferredExtensions, "Форма");
    if (ownerType == null) {
      putUnique(untypedFormsByOwner, untypedFormOwnerCounts, ownerName + KEY_SEPARATOR + formName,
        path, preferredExtensions, "Форма нераспознанной группы");
    }
    formsByName.putIfAbsent(formName, path);
    formNameCounts.computeIfAbsent(formName, name -> new AtomicInteger()).incrementAndGet();
  }

  /**
   * Регистрирует файл по ключу. Повторная регистрация ключа с другим файлом не
   * перезаписывает первый, а увеличивает счётчик: поиск по такому ключу вернёт
   * пустой результат вместо случайного файла.
   *
   * <p>Исключение — смешанное дерево форматов: если ровно один из двух файлов
   * соответствует предпочтительным расширениям выбранного формата выгрузки,
   * побеждает он, а коллизия не фиксируется.
   */
  private static void putUnique(Map<String, Path> files, Map<String, AtomicInteger> counts,
                                String key, Path path, List<String> preferredExtensions,
                                String what) {
    var existing = files.putIfAbsent(key, path);
    if (existing == null || existing.equals(path)) {
      return;
    }
    if (!preferredExtensions.isEmpty()) {
      var existingPreferred = isPreferred(existing, preferredExtensions);
      var newPreferred = isPreferred(path, preferredExtensions);
      if (newPreferred && !existingPreferred) {
        files.put(key, path);
        return;
      }
      if (existingPreferred && !newPreferred) {
        return;
      }
    }
    counts.computeIfAbsent(key, k -> new AtomicInteger(1)).incrementAndGet();
    LOGGER.warn("{} с ключом '{}' найден в нескольких файлах: {}, {}. "
        + "Поиск по этому ключу будет возвращать пустой результат.",
      what, key, existing, path);
  }

  private static boolean isPreferred(Path path, List<String> preferredExtensions) {
    var fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
    return preferredExtensions.stream().anyMatch(fileName::endsWith);
  }

  private static Optional<Path> uniqueValue(Map<String, Path> files,
                                            Map<String, AtomicInteger> counts, String key) {
    var count = counts.get(key);
    if (count != null && count.get() > 1) {
      return Optional.empty();
    }
    return Optional.ofNullable(files.get(key));
  }

  private static String nameOf(Path dir) {
    return dir == null || dir.getFileName() == null ? "" : dir.getFileName().toString();
  }

  private static String groupType(String groupName) {
    return groupName == null ? null : GROUP_TYPES.get(groupName.toLowerCase(Locale.ROOT));
  }

  private static String objectName(String mdoRef) {
    var dot = mdoRef.indexOf('.');
    return dot >= 0 && dot < mdoRef.length() - 1 ? mdoRef.substring(dot + 1) : mdoRef;
  }
}
