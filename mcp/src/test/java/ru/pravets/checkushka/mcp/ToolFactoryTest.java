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
package ru.pravets.checkushka.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import ru.pravets.checkushka.core.Checkushka;
import ru.pravets.checkushka.core.source.Project;
import ru.pravets.checkushka.core.source.SourceFormat;

/**
 * Прямые проверки обработчиков инструментов MCP.
 */
class ToolFactoryTest {

  private static final String CONFIGURATION_XML = """
    <?xml version="1.0" encoding="UTF-8"?>
    <MetaDataObject xmlns="http://v8.1c.ru/8.3/MDClasses" xmlns:v8="http://v8.1c.ru/8.1/data/core" version="2.20">
      <Configuration uuid="00000000-0000-0000-0000-000000000042">
        <Properties>
          <Name>Тест</Name>
        </Properties>
        <ChildObjects/>
      </Configuration>
    </MetaDataObject>
    """;

  @TempDir
  private Path projectDir;

  private final WorkspaceRegistry registry = new WorkspaceRegistry(
    path -> new Project(path, null, SourceFormat.AUTO, null, null, null));
  private final ToolFactory factory = new ToolFactory(registry);
  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void unknownMinSeverityIsToolError() throws IOException {
    var workspace = registry.register(projectWithConfiguration(), "test");

    var result = analyze(workspace.uri(), Map.of("minSeverity", "MEGA"));

    assertThat(result.isError()).isEqualTo(Boolean.TRUE);
    assertThat(String.valueOf(result.content())).contains("minSeverity").contains("MEGA");
  }

  @Test
  void unknownWorkspaceStopsBeforeAnalysis() {
    var before = Checkushka.analysisRuns();

    var result = analyze(projectDir.toUri().toString(), Map.of());

    assertThat(result.isError()).as("ошибка: %s", result.content()).isEqualTo(Boolean.TRUE);
    assertThat(Checkushka.analysisRuns())
      .as("неизвестный workspace останавливается до анализа")
      .isEqualTo(before);
  }

  @Test
  void blankMinSeverityUsesDefault() throws IOException {
    var workspace = registry.register(projectWithConfiguration(), "test");
    var before = Checkushka.analysisRuns();

    // Явный INFO — эталон: встроенных INFO-проверок нет, поэтому полнота набора
    // замечаний доказывается совпадением с явно заданным нижним порогом.
    var explicitInfo = analyze(workspace.uri(), Map.of("minSeverity", "INFO"));
    assertThat(explicitInfo.isError()).as("ошибка: %s", explicitInfo.content()).isNotEqualTo(Boolean.TRUE);
    var expected = issuesReturned(explicitInfo);
    assertThat(expected).as("анализ нашёл замечания").isPositive();

    var blankCases = List.of(
      Map.<String, Object>of(),
      Map.<String, Object>of("minSeverity", ""),
      Map.<String, Object>of("minSeverity", "  "));
    for (var extra : blankCases) {
      var result = analyze(workspace.uri(), extra);
      assertThat(result.isError())
        .as("ошибка при minSeverity=%s: %s", extra, result.content())
        .isNotEqualTo(Boolean.TRUE);
      assertThat(issuesReturned(result))
        .as("пустой minSeverity=%s сохраняет все замечания, как явный INFO", extra)
        .isEqualTo(expected);
    }
    assertThat(Checkushka.analysisRuns()).as("анализ выполнялся").isGreaterThan(before);
  }

  private CallToolResult analyze(String workspaceUri, Map<String, Object> extra) {
    var arguments = new java.util.LinkedHashMap<String, Object>(extra);
    arguments.put("workspaceFolder", workspaceUri);
    return analyzeConfiguration().callHandler().apply(null,
      new CallToolRequest("analyze_configuration", arguments));
  }

  private int issuesReturned(CallToolResult result) {
    try {
      var text = ((TextContent) result.content().get(0)).text();
      return mapper.readTree(text).path("issues").size();
    } catch (IOException e) {
      throw new AssertionError("Ответ инструмента не разбирается как JSON", e);
    }
  }

  private Path projectWithConfiguration() throws IOException {
    Files.writeString(projectDir.resolve("Configuration.xml"), CONFIGURATION_XML);
    return projectDir;
  }

  private SyncToolSpecification analyzeConfiguration() {
    return factory.tools().stream()
      .filter(specification -> specification.tool().name().equals("analyze_configuration"))
      .findFirst()
      .orElseThrow();
  }
}
