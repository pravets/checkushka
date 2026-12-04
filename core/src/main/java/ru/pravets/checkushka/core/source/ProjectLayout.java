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
import java.util.Objects;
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
 *
 * <p>Неоднозначность простых имён — не коллизия, а обычное состояние проекта: повтор
 * имени формы или объекта встречается почти всегда. Такие случаи логируются уровнем
 * {@code debug}, чтобы не засорять вывод на каждом проекте.
 */
public final class ProjectLayout {

  private static final Logger LOGGER = LoggerFactory.getLogger(ProjectLayout.class);

  private static final int MAX_DEPTH = 12;
  private static final List<String> METADATA_EXTENSIONS = List.of(".xml", ".mdo");
  private static final char MDO_SEPARATOR = '.';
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

  private final Index objects;
  private final Index objectsByName;
  private final Index untypedObjects;
  private final Index formsByOwner;
  private final Index untypedFormsByOwner;
  private final Index formsByName;
  private final Map<String, Set<Path>> ownerDirsByName;

  private ProjectLayout(Index objects, Index objectsByName, Index untypedObjects,
                        Index formsByOwner, Index untypedFormsByOwner, Index formsByName,
                        Map<String, Set<Path>> ownerDirsByName) {
    this.objects = objects;
    this.objectsByName = objectsByName;
    this.untypedObjects = untypedObjects;
    this.formsByOwner = formsByOwner;
    this.untypedFormsByOwner = untypedFormsByOwner;
    this.formsByName = formsByName;
    this.ownerDirsByName = ownerDirsByName;
  }

  /**
   * Строит индекс файлов проекта без предпочтения формата.
   *
   * @param root корень проекта
   * @return индекс
   */
  public static ProjectLayout scan(Path root) {
    return scan(root, SourceFormat.AUTO);
  }

  /**
   * Строит индекс файлов проекта с учётом формата выгрузки.
   *
   * <p>В смешанном дереве один объект встречается в обоих форматах; представление
   * выбранного формата имеет приоритет, и такое совпадение коллизией не считается.
   *
   * @param root   корень проекта
   * @param format формат выгрузки; {@link SourceFormat#AUTO} — без предпочтений
   * @return индекс
   */
  public static ProjectLayout scan(Path root, SourceFormat format) {
    Objects.requireNonNull(root, "root");
    Objects.requireNonNull(format, "format");

    var projectRoot = root.toAbsolutePath().normalize();
    var preferredExtensions = format.preferredExtensions();
    var builder = new IndexBuilder();

    try (var stream = Files.walk(projectRoot, MAX_DEPTH)) {
      stream.filter(Files::isRegularFile)
        .forEach(path -> builder.index(projectRoot, path));
    } catch (IOException e) {
      throw new ProjectException("Не удалось прочитать структуру проекта: " + root, e);
    }

    return new ProjectLayout(
      resolve(projectRoot, builder.objects, preferredExtensions, "Объект метаданных", false),
      resolve(projectRoot, builder.objectsByName, preferredExtensions,
        "Объект метаданных с простым именем", true),
      resolve(projectRoot, builder.untypedObjects, preferredExtensions,
        "Объект метаданных нераспознанной группы", false),
      resolve(projectRoot, builder.formsByOwner, preferredExtensions, "Форма", false),
      resolve(projectRoot, builder.untypedFormsByOwner, preferredExtensions,
        "Форма нераспознанной группы", false),
      resolve(projectRoot, builder.formsByName, preferredExtensions,
        "Форма с простым именем", true),
      builder.ownerDirsByName);
  }

  /**
   * Возвращает файл объекта метаданных.
   *
   * <p>Полная ссылка {@code Catalog.Товары} сравнивается с индексом как есть: тип должен
   * совпадать по написанию. Простое имя {@code Товары} возвращает файл только при
   * уникальном совпадении в проекте.
   *
   * @param mdoRef ссылка вида {@code Catalog.Товары}; допускается простое имя
   *               {@code Товары}, если оно уникально в проекте
   * @return файл или пустой результат, если объект не найден либо ключ неоднозначен
   */
  public Optional<Path> fileOf(String mdoRef) {
    if (mdoRef == null || mdoRef.isBlank()) {
      return Optional.empty();
    }
    var key = mdoRef.trim();
    if (key.indexOf(MDO_SEPARATOR) < 0) {
      if (isAmbiguous(objectsByName, key)) {
        return Optional.empty();
      }
      return Optional.ofNullable(objectsByName.files().get(key));
    }
    var resolved = objects.files().get(key);
    if (resolved != null) {
      return Optional.of(resolved);
    }
    if (isAmbiguous(objects, key)) {
      // Ключ зарегистрирован, но неоднозначен: откат на другой индекс вернул бы
      // файл объекта не того типа
      return Optional.empty();
    }
    // Полный ключ не зарегистрирован вовсе: группа каталога могла быть не распознана.
    // Откат допустим только при уникальном простом имени: иначе вернули бы файл
    // объекта другого типа
    var simpleName = objectName(key);
    if (!simpleName.equals(key) && isUniqueName(simpleName)) {
      return Optional.ofNullable(untypedObjects.files().get(simpleName));
    }
    return Optional.empty();
  }

  /**
   * Возвращает файл формы.
   *
   * <p>Простое имя владельца без типа возвращает форму только при однозначном владельце:
   * если с этим именем связано несколько каталогов объектов, результат пустой. Форма без
   * владельца {@code null} ищется по простому имени формы и также требует уникальности.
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
      var resolved = formsByOwner.files().get(key);
      if (resolved != null) {
        return Optional.of(resolved);
      }
      if (isAmbiguous(formsByOwner, key)) {
        return Optional.empty();
      }
      var simpleOwner = objectName(ownerKey);
      if (!simpleOwner.equals(ownerKey)) {
        // Владелец мог быть зарегистрирован без типа: отступаем только на этот индекс и
        // только при уникальном простом имени владельца
        if (isUniqueName(simpleOwner)) {
          var untyped = untypedFormsByOwner.files()
            .get(simpleOwner + KEY_SEPARATOR + formName);
          if (untyped != null) {
            return Optional.of(untyped);
          }
        }
      } else if (isUniqueOwnerDir(simpleOwner)) {
        // Имя владельца без типа однозначно и, возможно, относится к нераспознанной группе
        var untyped = untypedFormsByOwner.files().get(ownerKey + KEY_SEPARATOR + formName);
        if (untyped != null) {
          return Optional.of(untyped);
        }
      }
      return formFileNextToOwner(ownerKey, formName);
    }

    // Без владельца отдаём файл только при уникальном имени формы: иначе легко вернуть
    // чужую форму и напечатать одно замечание вместо нескольких разных
    if (isAmbiguous(formsByName, formName)) {
      return Optional.empty();
    }
    return Optional.ofNullable(formsByName.files().get(formName));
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
    var edtCandidate = formsDir.resolve(formName).resolve(EDT_FORM_FILE);
    return Files.isRegularFile(edtCandidate) ? Optional.of(edtCandidate) : Optional.empty();
  }

  /**
   * Ключ зарегистрирован, но разрешить его не удалось из-за неоднозначности.
   *
   * <p>Отличается от «ключа нет вовсе»: только в первом случае поиск обязан вернуть пустой
   * результат вместо отката на другой индекс.
   */
  private static boolean isAmbiguous(Index index, String key) {
    return index.known().contains(key) && !index.files().containsKey(key);
  }

  /**
   * Простое имя объекта однозначно: ровно один объект проекта носит это имя.
   */
  private boolean isUniqueName(String simpleName) {
    return objectsByName.files().containsKey(simpleName);
  }

  /**
   * Простое имя владельца формы однозначно: с ним связан ровно один каталог объекта.
   */
  private boolean isUniqueOwnerDir(String simpleOwner) {
    var dirs = ownerDirsByName.get(simpleOwner);
    return dirs != null && dirs.size() == 1;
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
   *
   * <p>Индексы простых имён разрешаются тем же правилом, но их неоднозначность —
   * штатное состояние проекта, поэтому сообщение пишется уровнем {@code debug}.
   *
   * @param quiet насколько ожидаема неоднозначность: {@code true} — это норма проекта
   *              (индекс простых имён), {@code false} — настоящая коллизия
   */
  private static Index resolve(Path root, Map<String, List<Path>> buckets,
                               List<String> preferredExtensions, String kindLabel,
                               boolean quiet) {
    var files = new HashMap<String, Path>();
    buckets.forEach((key, paths) -> {
      var bySignature = new LinkedHashMap<String, List<Path>>();
      for (var path : paths) {
        bySignature.computeIfAbsent(signature(root, path), sig -> new ArrayList<>()).add(path);
      }
      if (bySignature.size() > 1) {
        report(quiet,
          "{} с ключом '{}' найден в нескольких независимых расположениях: {}. "
            + "Поиск по этому ключу будет возвращать пустой результат.",
          kindLabel, key, bySignature.values().stream().map(ProjectLayout::choose).toList());
        return;
      }
      var sameSignature = bySignature.values().iterator().next();
      if (hasSameFormatDuplicates(sameSignature)) {
        report(quiet,
          "{} с ключом '{}' выгружен несколько раз в одном формате: {}. "
            + "Поиск по этому ключу будет возвращать пустой результат.",
          kindLabel, key, sameSignature);
        return;
      }
      files.put(key, choose(sameSignature, preferredExtensions));
    });
    return new Index(files, buckets.keySet());
  }

  /**
   * Пишет диагностику неоднозначности: предупреждение для настоящих коллизий и
   * {@code debug} для штатного повтора простых имён.
   */
  private static void report(boolean quiet, String message, String kindLabel, Object key,
                             Object candidates) {
    if (quiet) {
      if (LOGGER.isDebugEnabled()) {
        LOGGER.debug(message, kindLabel, key, candidates);
      }
      return;
    }
    LOGGER.warn(message, kindLabel, key, candidates);
  }

  /**
   * Проверяет, что среди кандидатов одного объекта нет двух файлов одного формата.
   */
  private static boolean hasSameFormatDuplicates(List<Path> paths) {
    var formats = new HashSet<SourceFormat>();
    for (var path : paths) {
      if (!formats.add(SourceFormat.of(path))) {
        return true;
      }
    }
    return false;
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
      var dot = last.lastIndexOf(MDO_SEPARATOR);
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
    var dot = mdoRef.indexOf(MDO_SEPARATOR);
    return dot >= 0 && dot < mdoRef.length() - 1 ? mdoRef.substring(dot + 1) : mdoRef;
  }

  /**
   * Плоский индекс «ключ → файл» вместе с множеством всех встреченных ключей.
   *
   * <p>{@code known} нужен, чтобы отличать ключ, отсутствующий в проекте вовсе, от ключа,
   * который был зарегистрирован, но не разрешён из-за неоднозначности.
   */
  private record Index(Map<String, Path> files, Set<String> known) {

    private Index {
      files = Map.copyOf(files);
      known = Set.copyOf(known);
    }
  }

  /**
   * Накопитель кандидатов: собирает все файлы по ключам до разрешения коллизий.
   *
   * <p>Разрешение выполняется после полного обхода, поэтому результат не зависит от
   * порядка файлов в дереве.
   */
  private static final class IndexBuilder {

    private final Map<String, List<Path>> objects = new HashMap<>();
    private final Map<String, List<Path>> objectsByName = new HashMap<>();
    private final Map<String, List<Path>> untypedObjects = new HashMap<>();
    private final Map<String, List<Path>> formsByOwner = new HashMap<>();
    private final Map<String, List<Path>> untypedFormsByOwner = new HashMap<>();
    private final Map<String, List<Path>> formsByName = new HashMap<>();
    private final Map<String, Set<Path>> ownerDirsByName = new HashMap<>();

    private void index(Path root, Path path) {
      var fileName = path.getFileName().toString();
      var dot = fileName.lastIndexOf(MDO_SEPARATOR);
      if (dot <= 0) {
        return;
      }
      var base = fileName.substring(0, dot);
      var extension = fileName.substring(dot + 1).toLowerCase(Locale.ROOT);
      var parent = path.getParent();
      var parentName = nameOf(parent);

      // EDT: <Объект>/Forms/<Форма>/Form.form
      if (base.equalsIgnoreCase("form") && extension.equals("form")) {
        registerForm(parent == null ? null : parent.getParent(), parentName, path);
        return;
      }
      // Designer: <Объект>/Forms/<Форма>.xml
      if ("forms".equalsIgnoreCase(parentName) && extension.equals("xml")) {
        registerForm(parent, base, path);
        return;
      }
      if (base.equalsIgnoreCase(parentName)) {
        var group = parent == null ? null : parent.getParent();
        // Плоская выгрузка <Группа>/<Имя>.xml: каталог группы — сам parent, тип берём из него
        var type = group != null && group.equals(root)
          ? groupType(parentName)
          : groupType(nameOf(group));
        registerObject(type, base, path);
        return;
      }
      // Часть объектов Designer выгружается одним файлом в каталоге группы
      // (например, Roles/Администратор.xml): файл лежит на втором уровне от корня.
      var group = parent == null ? null : parent.getParent();
      if (extension.equals("xml") && group != null && group.equals(root)) {
        registerObject(groupType(parentName), base, path);
      }
    }

    private void registerObject(String type, String name, Path path) {
      add(objects, type == null ? name : type + MDO_SEPARATOR + name, path);
      add(objectsByName, name, path);
      if (type == null) {
        add(untypedObjects, name, path);
      }
    }

    private void registerForm(Path formsDir, String formName, Path path) {
      var ownerDir = formsDir == null ? null : formsDir.getParent();
      var ownerName = nameOf(ownerDir);
      var ownerType = groupType(nameOf(ownerDir == null ? null : ownerDir.getParent()));
      // Форма объекта нераспознанной группы индексируется только без типа: иначе по
      // простому имени владельца можно было бы получить чужую форму
      var ownerKey = ownerType == null ? ownerName : ownerType + MDO_SEPARATOR + ownerName;
      if (ownerType != null) {
        add(formsByOwner, ownerKey + KEY_SEPARATOR + formName, path);
      } else {
        add(untypedFormsByOwner, ownerKey + KEY_SEPARATOR + formName, path);
      }
      if (ownerDir != null) {
        ownerDirsByName.computeIfAbsent(ownerName, name -> new HashSet<>()).add(ownerDir);
      }
      add(formsByName, formName, path);
    }

    private static void add(Map<String, List<Path>> buckets, String key, Path path) {
      buckets.computeIfAbsent(key, k -> new ArrayList<>()).add(path);
    }
  }
}
