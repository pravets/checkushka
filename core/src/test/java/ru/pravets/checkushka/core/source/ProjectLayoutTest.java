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

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProjectLayoutTest {

  @TempDir
  private Path root;

  @Test
  void findsDesignerObjectFile() throws IOException {
    var file = touch(root.resolve("Catalogs/Товары/Товары.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("Catalog.Товары")).contains(file);
  }

  @Test
  void findsEdtObjectFile() throws IOException {
    var file = touch(root.resolve("src/CommonModules/Общий/Общий.mdo"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("CommonModule.Общий")).contains(file);
  }

  @Test
  void findsDesignerFormFile() throws IOException {
    var file = touch(root.resolve("Catalogs/Товары/Forms/ФормаЭлемента.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.formFile(null, "ФормаЭлемента")).contains(file);
  }

  @Test
  void findsEdtFormFile() throws IOException {
    var file = touch(root.resolve("src/Catalogs/Товары/Forms/ItemForm/Form.form"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.formFile(null, "ItemForm")).contains(file);
  }

  @Test
  void findsDesignerSingleFileObject() throws IOException {
    var file = touch(root.resolve("Roles/Администратор.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("Role.Администратор")).contains(file);
  }

  @Test
  void findsFormByOwnerWhenNamesRepeat() throws IOException {
    var first = touch(root.resolve("Documents/НачислениеЗарплаты/Forms/ФормаДокумента.xml"));
    var second = touch(root.resolve("Documents/Операция/Forms/ФормаДокумента.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.formFile("Document.НачислениеЗарплаты", "ФормаДокумента")).contains(first);
    assertThat(layout.formFile("Document.Операция", "ФормаДокумента")).contains(second);
  }

  @Test
  void doesNotGuessFormByAmbiguousName() throws IOException {
    touch(root.resolve("Documents/НачислениеЗарплаты/Forms/ФормаДокумента.xml"));
    touch(root.resolve("Documents/Операция/Forms/ФормаДокумента.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.formFile(null, "ФормаДокумента")).isEmpty();
  }

  @Test
  void findsEdtFormByOwner() throws IOException {
    var first = touch(root.resolve("src/Catalogs/Товары/Forms/ItemForm/Form.form"));
    var second = touch(root.resolve("src/Catalogs/Услуги/Forms/ItemForm/Form.form"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.formFile("Catalog.Товары", "ItemForm")).contains(first);
    assertThat(layout.formFile("Catalog.Услуги", "ItemForm")).contains(second);
  }

  @Test
  void distinguishesSameNamedObjectsOfDifferentTypes() throws IOException {
    var catalog = touch(root.resolve("Catalogs/Товары/Товары.xml"));
    var document = touch(root.resolve("Documents/Товары/Товары.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("Catalog.Товары")).contains(catalog);
    assertThat(layout.fileOf("Document.Товары")).contains(document);
  }

  @Test
  void distinguishesSameNamedEdtObjectsOfDifferentTypes() throws IOException {
    var catalog = touch(root.resolve("src/Catalogs/Товары/Товары.mdo"));
    var document = touch(root.resolve("src/Documents/Товары/Товары.mdo"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("Catalog.Товары")).contains(catalog);
    assertThat(layout.fileOf("Document.Товары")).contains(document);
  }

  @Test
  void distinguishesSameNamedFormsOfDifferentOwners() throws IOException {
    var catalogForm = touch(root.resolve("Catalogs/Товары/Forms/ФормаЭлемента.xml"));
    var documentForm = touch(root.resolve("Documents/Товары/Forms/ФормаЭлемента.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.formFile("Catalog.Товары", "ФормаЭлемента")).contains(catalogForm);
    assertThat(layout.formFile("Document.Товары", "ФормаЭлемента")).contains(documentForm);
  }

  @Test
  void distinguishesSameNamedEdtFormsOfDifferentOwners() throws IOException {
    var catalogForm = touch(root.resolve("src/Catalogs/Товары/Forms/ItemForm/Form.form"));
    var documentForm = touch(root.resolve("src/Documents/Товары/Forms/ItemForm/Form.form"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.formFile("Catalog.Товары", "ItemForm")).contains(catalogForm);
    assertThat(layout.formFile("Document.Товары", "ItemForm")).contains(documentForm);
  }

  @Test
  void doesNotGuessObjectByAmbiguousSimpleName() throws IOException {
    touch(root.resolve("Catalogs/Товары/Товары.xml"));
    touch(root.resolve("Documents/Товары/Товары.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("Товары")).isEmpty();
  }

  @Test
  void doesNotResolveMissingTypeThroughAnotherType() throws IOException {
    var document = touch(root.resolve("Documents/Товары/Товары.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("Document.Товары")).contains(document);
    assertThat(layout.fileOf("Catalog.Товары")).isEmpty();
  }

  @Test
  void doesNotResolveMissingTypeThroughAnotherTypeForm() throws IOException {
    touch(root.resolve("Documents/Товары/Товары.xml"));
    var documentForm = touch(root.resolve("Documents/Товары/Forms/ФормаЭлемента.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.formFile("Document.Товары", "ФормаЭлемента")).contains(documentForm);
    assertThat(layout.formFile("Catalog.Товары", "ФормаЭлемента")).isEmpty();
  }

  @Test
  void distinguishesHttpServiceFromWebService() throws IOException {
    var http = touch(root.resolve("HTTPServices/API/API.mdo"));
    var web = touch(root.resolve("WebServices/API/API.mdo"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("HTTPService.API")).contains(http);
    assertThat(layout.fileOf("WebService.API")).contains(web);
    assertThat(layout.fileOf("API")).isEmpty();
  }

  @Test
  void ambiguousFullKeyDoesNotFallBackToUntyped() throws IOException {
    touch(root.resolve("a/Catalogs/Товары/Товары.xml"));
    touch(root.resolve("b/Catalogs/Товары/Товары.xml"));
    touch(root.resolve("Legacy/Товары/Товары.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("Catalog.Товары")).isEmpty();
    assertThat(layout.fileOf("Товары")).isEmpty();
  }

  @Test
  void namePreferenceDoesNotHideDifferentTypes() throws IOException {
    var catalog = touch(root.resolve("Catalogs/Товары/Товары.xml"));
    touch(root.resolve("src/Documents/Товары/Товары.mdo"));

    var layout = ProjectLayout.scan(root, SourceFormat.DESIGNER);

    assertThat(layout.fileOf("Catalog.Товары")).contains(catalog);
    // Разные типы под одним простым именем остаются неоднозначностью
    assertThat(layout.fileOf("Товары")).isEmpty();
  }

  @Test
  void ambiguousKeyStaysEmptyForEveryFormat() throws IOException {
    touch(root.resolve("a/Catalogs/Товары/Товары.xml"));
    touch(root.resolve("b/Catalogs/Товары/Товары.xml"));
    touch(root.resolve("c/Catalogs/Товары/Товары.mdo"));

    for (var format : new SourceFormat[] {SourceFormat.DESIGNER, SourceFormat.EDT,
        SourceFormat.AUTO}) {
      assertThat(ProjectLayout.scan(root, format).fileOf("Catalog.Товары"))
        .as("формат %s", format)
        .isEmpty();
    }
  }

  @Test
  void resolvesMixedTreeFormWithLowercaseEdtFileName() throws IOException {
    var designerForm = touch(root.resolve("Catalogs/Товары/Forms/ФормаЭлемента.xml"));
    var edtForm = touch(root.resolve("src/Catalogs/Товары/Forms/ФормаЭлемента/form.form"));

    var designer = ProjectLayout.scan(root, SourceFormat.DESIGNER);
    var edt = ProjectLayout.scan(root, SourceFormat.EDT);

    assertThat(designer.formFile("Catalog.Товары", "ФормаЭлемента")).contains(designerForm);
    assertThat(edt.formFile("Catalog.Товары", "ФормаЭлемента")).contains(edtForm);
  }

  @Test
  void resolvesFlatObjectNamedLikeItsGroup() throws IOException {
    var designer = touch(root.resolve("Catalogs/Catalogs.xml"));
    var edt = touch(root.resolve("src/Catalogs/Catalogs/Catalogs.mdo"));

    var byDesigner = ProjectLayout.scan(root, SourceFormat.DESIGNER);
    var byEdt = ProjectLayout.scan(root, SourceFormat.EDT);

    assertThat(byDesigner.fileOf("Catalog.Catalogs")).contains(designer);
    assertThat(byEdt.fileOf("Catalog.Catalogs")).contains(edt);
  }

  @Test
  void recognizesXdtoPackageGroup() throws IOException {
    var file = touch(root.resolve("XDTOPackages/Пакет/Пакет.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("XDTOPackage.Пакет")).contains(file);
  }

  @Test
  void doesNotFallBackWhenSimpleNameIsAmbiguous() throws IOException {
    touch(root.resolve("Documents/Товары/Товары.xml"));
    touch(root.resolve("Legacy/Товары/Товары.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("Catalog.Товары")).isEmpty();
    assertThat(layout.fileOf("Товары")).isEmpty();
  }

  @Test
  void doesNotPickFormByAmbiguousOwnerName() throws IOException {
    touch(root.resolve("Documents/Товары/Товары.xml"));
    touch(root.resolve("Documents/Товары/Forms/ФормаЭлемента.xml"));
    touch(root.resolve("Legacy/Товары/Товары.xml"));
    touch(root.resolve("Legacy/Товары/Forms/ФормаЭлемента.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.formFile("Catalog.Товары", "ФормаЭлемента")).isEmpty();
  }

  @Test
  void doesNotMergeTwoFilesOfSameFormat() throws IOException {
    touch(root.resolve("Catalogs/Catalogs.xml"));
    touch(root.resolve("Catalogs/Catalogs/Catalogs.xml"));

    var layout = ProjectLayout.scan(root, SourceFormat.DESIGNER);

    assertThat(layout.fileOf("Catalog.Catalogs")).isEmpty();
  }

  @Test
  void returnsEmptyForUnknownObject() {
    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("Catalog.Нет")).isEmpty();
    assertThat(layout.formFile(null, "Нет")).isEmpty();
  }

  @Test
  void findsUntypedObjectByFullRefWhenSimpleNameIsUnique() throws IOException {
    var file = touch(root.resolve("Legacy/Товары/Товары.xml"));

    var layout = ProjectLayout.scan(root);

    // Группа Legacy не распознана, но простое имя уникально — откат допустим
    assertThat(layout.fileOf("Catalog.Товары")).contains(file);
  }

  @Test
  void findsUntypedFormByFullRefWhenOwnerNameIsUnique() throws IOException {
    touch(root.resolve("Legacy/Товары/Товары.xml"));
    var form = touch(root.resolve("Legacy/Товары/Forms/ФормаЭлемента.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.formFile("Catalog.Товары", "ФормаЭлемента")).contains(form);
  }

  @Test
  void doesNotPickFormForAmbiguousSimpleOwnerName() throws IOException {
    touch(root.resolve("Catalogs/Товары/Forms/ФормаЭлемента.xml"));
    touch(root.resolve("Legacy/Товары/Forms/ФормаЭлемента.xml"));

    var layout = ProjectLayout.scan(root);

    // Простое имя владельца связано с двумя каталогами объектов: форму не угадываем
    assertThat(layout.formFile("Товары", "ФормаЭлемента")).isEmpty();
  }

  @Test
  void doesNotResolveNestedMdoRef() throws IOException {
    touch(root.resolve("Catalogs/Товары/Товары.xml"));
    touch(root.resolve("Catalogs/Товары/Forms/ФормаЭлемента.xml"));

    var layout = ProjectLayout.scan(root);

    // Вложенная ссылка в индекс не попадает — поиск объекта возвращает пусто
    assertThat(layout.fileOf("Catalog.Товары.Form.ФормаЭлемента")).isEmpty();
  }

  @Test
  void distinguishesFlatSameNamedObjectsOfDifferentTypes() throws IOException {
    var catalog = touch(root.resolve("Catalogs/Товары.xml"));
    var document = touch(root.resolve("Documents/Товары.xml"));

    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf("Catalog.Товары")).contains(catalog);
    assertThat(layout.fileOf("Document.Товары")).contains(document);
    assertThat(layout.fileOf("Товары")).isEmpty();
  }

  @Test
  void recognizesXdtoPackageGroupWhenNameCollides() throws IOException {
    var packageFile = touch(root.resolve("XDTOPackages/Пакет/Пакет.xml"));
    touch(root.resolve("Legacy/Пакет/Пакет.xml"));

    var layout = ProjectLayout.scan(root);

    // Без распознавания группы XDTOPackages файл нашёлся бы только как нетипизированный,
    // а неоднозначное простое имя дало бы пустой результат
    assertThat(layout.fileOf("XDTOPackage.Пакет")).contains(packageFile);
  }

  @Test
  void prefersSelectedFormatForFormWithSharedSignature() throws IOException {
    var designerForm = touch(root.resolve("Catalogs/Товары/Forms/ФормаЭлемента.xml"));
    var edtForm = touch(root.resolve("src/Catalogs/Товары/Forms/ФормаЭлемента/Form.form"));

    var designer = ProjectLayout.scan(root, SourceFormat.DESIGNER);
    var edt = ProjectLayout.scan(root, SourceFormat.EDT);

    assertThat(designer.formFile("Catalog.Товары", "ФормаЭлемента")).contains(designerForm);
    assertThat(edt.formFile("Catalog.Товары", "ФормаЭлемента")).contains(edtForm);
  }

  @Test
  void returnsEmptyForBlankObjectRef() {
    var layout = ProjectLayout.scan(root);

    assertThat(layout.fileOf(null)).isEmpty();
    assertThat(layout.fileOf("")).isEmpty();
    assertThat(layout.fileOf("   ")).isEmpty();
  }

  private static Path touch(Path path) throws IOException {
    Files.createDirectories(path.getParent());
    Files.writeString(path, "<xml/>");
    return path;
  }
}
