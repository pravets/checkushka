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
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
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
 * каталога-группы ({@code Catalogs} → {@code Catalog} и т.д.).
 *
 * <p>Один и тот же объект может встречаться в двух форматах (смешанное дерево: выгрузка
 * конфигуратора в корне и EDT-проект в {@code src/}). Такие файлы имеют одинаковую
 * «сигнатуру» — путь от корня без каталога {@code src}, без расширения и без хвоста
 * {@code Form.form} — и считаются одним объектом: побеждает представление выбранного
 * формата выгрузки.
 *
 * <p>Файлы с разными сигнатурами под одним ключом — настоящая коллизия. Она не
 * разрешается молчаливым выбором: пишется предупреждение, а поиск по ключу возвращает
 * пустой результат. Результат не зависит от порядка обхода дерева.
 */
public final class ProjectLayout {

  private static final Logger LOGGER = LoggerFactory.getLogger(ProjectLayout.class);

  private static final int MAX_DEPTH = 12;
  private static final List<String> METADATA_EXTENSIONS = List.of(".xml", ".mdo");
  private static final char KEY_SEPARATOR = '\u0001';
  private static final String EDT_SOURCE_DIR = "src";
  private static final String EDT_FORM_FILE = "Form.form";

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
    Map.entry("xdtopackages", "XDTOPackage"),
    Map.entry("languages", "Language"),
    Map.entry("styleitems", "StyleItem"),
    Map.entry("styles", "Style"),
    Map.entry("sessionparameters", "SessionParameter"));

  private final Map<String, Path> objectFiles;
  private final Set<String> knownObjectKeys;
  private final Map<String, Path> objectsByName;
  private final Set<String> knownObjectNames;
  private final Map<String, Path> untypedObjects;
  private final Map<String, Path> formsByOwner;
  private final Set<String> knownFormOwnerKeys;
  private final Map<String, Path> untypedFormsByOwner;
  private final Map<String, Path> formsByName;

  private ProjectLayout(Map<String, Path> objectFiles, Set<String> knownObjectKeys,
                        Map<String, Path> objectsByName, Set<String> knownObjectNames,
                        Map<String, Path> untypedObjects,
                        Map<String, Path> formsByOwner, Set<String> knownFormOwnerKeys,
                        Map<String, Path> untypedFormsByOwner,
                        Map<String, Path> formsByName) {
    this.objectFiles = Map.copyOf(objectFiles);
    this.knownObjectKeys = Set.copyOf(knownObjectKeys);
    this.objectsByName = Map.copyOf(objectsByName);
    this.knownObjectNames = Set.copyOf(knownObjectNames);
    this.untypedObjects = Map.copyOf(untypedObjects);
    this.formsByOwner = Map.copyOf(formsByOwner);
    this.knownFormOwnerKeys = Set.copyOf(knownFormOwnerKeys);
    this.untypedFormsByOwner = Map.copyOf(untypedFormsByOwner);
    this.formsByName = Map.copyOf(formsByName);
  }

  /**
   * Строит индекс файлов проекта без предпочтения формата.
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
   * <p>В смешанном дереве один объект встречается в обоих форматах; представление
   * выбранного формата имеет приоритет, и такое совпадение коллизией не считается.
   *
   * @param root   корень проекта
   * @param format формат выгрузки; {@code null} или {@code AUTO} — без предпочтений
   * @return индекс
   */
  public static ProjectLayout scan(Path root, SourceFormat format) {
    var preferredExtensions = preferredExtensions(format);
    var projectRoot = root.toAbsolutePath().normalize();

    var objectBuckets = new HashMap<String, List<Path>>();
    var nameBuckets = new HashMap<String, List<Path>>();
    var untypedBuckets = new HashMap<String, List<Path>>();
    var formOwnerBuckets = new HashMap<String, List<Path>>();
    var untypedFormOwnerBuckets = new HashMap<String, List<Path>>();
    var formNameBuckets = new HashMap<String, List<Path>>();

    try (var stream = Files.walk(projectRoot, MAX_DEPTH)) {
      stream.filter(Files::isRegularFile)
        .forEach(path -> index(projectRoot, path, objectBuckets, nameBuckets, untypedBuckets,
          formOwnerBuckets, untypedFormOwnerBuckets, formNameBuckets));
    } catch (IOException e) {
      throw new ProjectException("Не удалось прочитать структуру проекта: " + root, e);
    }

    return new ProjectLayout(
      resolve(projectRoot, objectBuckets, preferredExtensions, "Объект метаданных"),
      Set.copyOf(objectBuckets.keySet()),
      resolve(projectRoot, nameBuckets, preferredExtensions, "Объект метаданных с простым именем"),
      Set.copyOf(nameBuckets.keySet()),
      resolve(projectRoot, untypedBuckets, preferredExtensions,
        "Объект метаданных нераспознанной группы"),
      resolve(projectRoot, formOwnerBuckets, preferredExtensions, "Форма"),
      Set.copyOf(formOwnerBuckets.keySet()),
      resolve(projectRoot, untypedFormOwnerBuckets, preferredExtensions,
        "Форма нераспознанной группы"),
      resolve(projectRoot, formNameBuckets, preferredExtensions, "Форма с простым именем"));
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
      var resolved = objectFiles.get(mdoRef);
      if (resolved != null) {
        return Optional.of(resolved);
      }
      if (knownObjectKeys.contains(mdoRef)) {
        // Ключ зарегистрирован, но неоднозначен: откат на другой индекс вернул бы
        // файл объекта не того типа
        return Optional.empty();
      }
      // Полный ключ не зарегистрирован вовсе: группа каталога могла быть не распознана.
      // Откат допустим только при уникальном простом имени: иначе вернули бы файл
      // объекта другого типа
      var simpleName = objectName(mdoRef);
      if (!simpleName.equals(mdoRef) && isUniqueName(simpleName)) {
        return Optional.ofNullable(untypedObjects.get(simpleName));
      }
      return Optional.empty();
    }
    if (knownObjectNames.contains(mdoRef) && !objectsByName.containsKey(mdoRef)) {
      return Optional.empty();
    }
    return Optional.ofNullable(objectsByName.get(mdoRef));
  }

  /**
   * Проверяет, что простое имя не встречается у объектов разных типов.
   */
  private boolean isUniqueName(String simpleName) {
    return knownObjectNames.contains(simpleName) && objectsByName.containsKey(simpleName);
  }

  /**
   * Проверяет, что простое имя владельца формы не встречается у объектов разных типов.
   */
  private boolean isUniqueOwnerName(String simpleOwner) {
    return isUniqueName(simpleOwner);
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
      var key = ownerKey + KEY_SEPARATOR + formName;
      var resolved = formsByOwner.get(key);
      if (resolved != null) {
        return Optional.of(resolved);
      }
      if (knownFormOwnerKeys.contains(key)) {
        return Optional.empty();
      }
      // Владелец мог быть зарегистрирован без типа: отступаем только на этот индекс и
      // только при уникальном простом имени владельца
      var simpleOwner = objectName(ownerKey);
      if (!simpleOwner.equals(ownerKey) && isUniqueOwnerName(simpleOwner)) {
        var untyped = untypedFormsByOwner.get(simpleOwner + KEY_SEPARATOR + formName);
        if (untyped != null) {
          return Optional.of(untyped);
        }
      }
      return formFileNextToOwner(ownerKey, formName);
    }

    // Без владельца отдаём файл только при уникальном имени формы: иначе легко вернуть
    // чужую форму и напечатать одно замечание вместо нескольких разных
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

  private static void index(Path root, Path path,
                            Map<String, List<Path>> objects,
                            Map<String, List<Path>> objectsByName,
                            Map<String, List<Path>> untypedObjects,
                            Map<String, List<Path>> formsByOwner,
                            Map<String, List<Path>> untypedFormsByOwner,
                            Map<String, List<Path>> formsByName) {
    var fileName = path.getFileName().toString();
    var dot = fileName.lastIndexOf('.');
    if (dot <= 0) {
      return;
    }
    var base = fileName.substring(0, dot);
    var extension = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
    var parent = path.getParent();
    var parentName = nameOf(parent);

    // EDT: <Объект>/Forms/<Форма>/Form.form
    if ("form".equalsIgnoreCase(base) && "form".equals(extension)) {
      registerForm(parent == null ? null : parent.getParent(), parentName, path,
        formsByOwner, untypedFormsByOwner, formsByName);
      return;
    }
    // Designer: <Объект>/Forms/<Форма>.xml
    if ("forms".equalsIgnoreCase(parentName) && "xml".equals(extension)) {
      registerForm(parent, base, path, formsByOwner, untypedFormsByOwner, formsByName);
      return;
    }
    if (base.equalsIgnoreCase(parentName)) {
      var group = parent == null ? null : parent.getParent();
      // Плоская выгрузка <Группа>/<Имя>.xml: каталог группы — сам parent, тип берём из него
      var type = group != null && group.equals(root) ? groupType(parentName) : groupType(nameOf(group));
      registerObject(objects, objectsByName, untypedObjects, type, base, path);
      return;
    }
    // Часть объектов Designer выгружается одним файлом в каталоге группы
    // (например, Roles/Администратор.xml): файл лежит на втором уровне от корня.
    var group = parent == null ? null : parent.getParent();
    if ("xml".equals(extension) && group != null && group.equals(root)) {
      registerObject(objects, objectsByName, untypedObjects,
        groupType(parentName), base, path);
    }
  }

  private static void registerObject(Map<String, List<Path>> objects,
                                     Map<String, List<Path>> objectsByName,
                                     Map<String, List<Path>> untypedObjects,
                                     String type, String name, Path path) {
    add(objects, type == null ? name : type + "." + name, path);
    add(objectsByName, name, path);
    if (type == null) {
      add(untypedObjects, name, path);
    }
  }

  private static void registerForm(Path formsDir, String formName, Path path,
                                   Map<String, List<Path>> formsByOwner,
                                   Map<String, List<Path>> untypedFormsByOwner,
                                   Map<String, List<Path>> formsByName) {
    var ownerDir = formsDir == null ? null : formsDir.getParent();
    var ownerName = nameOf(ownerDir);
    var ownerType = groupType(nameOf(ownerDir == null ? null : ownerDir.getParent()));
    add(formsByOwner, (ownerType == null ? ownerName : ownerType + "." + ownerName)
      + KEY_SEPARATOR + formName, path);
    if (ownerType == null) {
      add(untypedFormsByOwner, ownerName + KEY_SEPARATOR + formName, path);
    }
    add(formsByName, formName, path);
  }

  private static void add(Map<String, List<Path>> buckets, String key, Path path) {
    buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(path);
  }

  /**
   * Разрешает накопленные кандидаты в однозначное соответствие ключ → файл.
   *
   * <p>Кандидаты группируются по сигнатуре: одинаковые сигнатуры — представления одного
   * объекта в разных форматах, разные сигнатуры — разные объекты. Группа из одной
   * сигнатуры разрешается выбором представления предпочтительного формата; несколько
   * сигнатур — неоднозначность: ключ не попадает в результат, пишется предупреждение.
   *
   * <p>Два файла одного формата внутри одной сигнатуры — тоже неоднозначность: один
   * объект не может быть выгружен дважды в одном формате, и молча выбирать нельзя.
   * Объединение допускается только между разными форматами.
   *
   * <p>Разрешение выполняется после полного сбора, поэтому не зависит от порядка обхода.
   */
  private static Map<String, Path> resolve(Path root, Map<String, List<Path>> buckets,
                                           List<String> preferredExtensions, String what) {
    var result = new HashMap<String, Path>();
    buckets.forEach((key, paths) -> {
      var bySignature = new LinkedHashMap<String, List<Path>>();
      for (var path : paths) {
        bySignature.computeIfAbsent(signature(root, path), sig -> new ArrayList<>()).add(path);
      }
      if (bySignature.size() > 1) {
        LOGGER.warn("{} с ключом '{}' найден в нескольких независимых расположениях: {}. "
            + "Поиск по этому ключу будет возвращать пустой результат.",
          what, key, bySignature.values().stream().map(ProjectLayout::choose).toList());
        return;
      }
      var sameSignature = bySignature.values().iterator().next();
      if (hasSameFormatDuplicates(sameSignature)) {
        LOGGER.warn("{} с ключом '{}' выгружен несколько раз в одном формате: {}. "
            + "Поиск по этому ключу будет возвращать пустой результат.",
          what, key, sameSignature);
        return;
      }
      result.put(key, choose(sameSignature, preferredExtensions));
    });
    return result;
  }

  /**
   * Проверяет, что среди кандидатов одного объекта нет двух файлов одного формата.
   */
  private static boolean hasSameFormatDuplicates(List<Path> paths) {
    var formats = new HashSet<String>();
    for (var path : paths) {
      if (!formats.add(formatOf(path))) {
        return true;
      }
    }
    return false;
  }

  private static String formatOf(Path path) {
    var fileName = path.getFileName().toString().toLowerCase(Locale.ROOT);
    if (fileName.endsWith(".mdo") || fileName.endsWith(".form")) {
      return "edt";
    }
    return "designer";
  }

  /**
   * Выбирает одно представление из файлов с одинаковой сигнатурой: сначала файл
   * предпочтительного расширения, иначе — стабильно первый по строковому порядку.
   */
  private static Path choose(List<Path> options) {
    return choose(options, List.of());
  }

  private static Path choose(List<Path> options, List<String> preferredExtensions) {
    for (var extension : preferredExtensions) {
      var preferred = options.stream()
        .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT)
          .endsWith(extension))
        .sorted()
        .findFirst();
      if (preferred.isPresent()) {
        return preferred.get();
      }
    }
    return options.stream().sorted().findFirst().orElseThrow();
  }

  /**
   * Сигнатура расположения: путь от корня без ведущего каталога {@code src}, без
   * расширения и без хвоста {@code Form.form}. Одинаковая сигнатура означает один и
   * тот же объект или форму, записанные в разных форматах.
   *
   * <p>Повтор имени дескриптора ({@code Catalogs/Товары/Товары.xml}) сворачивается
   * только для вложенного пути: плоский {@code Catalogs/Catalogs.xml} сохраняет оба
   * компонента и совпадает с EDT-представлением {@code Catalogs/Catalogs/Catalogs.mdo}.
   */
  private static String signature(Path root, Path path) {
    var relative = root.relativize(path.toAbsolutePath().normalize());
    var parts = new ArrayList<String>();
    for (var part : relative) {
      parts.add(part.toString());
    }
    if (!parts.isEmpty() && EDT_SOURCE_DIR.equalsIgnoreCase(parts.get(0)) && parts.size() > 1) {
      parts.remove(0);
    }
    if (!parts.isEmpty()
      && EDT_FORM_FILE.equalsIgnoreCase(parts.get(parts.size() - 1))) {
      parts.remove(parts.size() - 1);
    } else if (!parts.isEmpty()) {
      var last = parts.get(parts.size() - 1);
      var dot = last.lastIndexOf('.');
      if (dot > 0) {
        parts.set(parts.size() - 1, last.substring(0, dot));
      }
    }
    // Сворачиваем повтор только у вложенного дескриптора: <Группа>/<Имя>/<Имя>
    if (parts.size() >= 3
      && parts.get(parts.size() - 1).equals(parts.get(parts.size() - 2))) {
      parts.remove(parts.size() - 1);
    }
    return String.join("/", parts);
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
