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

import io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolRequest;
import java.nio.file.Path;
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

  @TempDir
  private Path projectDir;

  private final WorkspaceRegistry registry = new WorkspaceRegistry(
    path -> new Project(path, null, SourceFormat.AUTO, null, null, null));
  private final ToolFactory factory = new ToolFactory(registry);

  @Test
  void unknownMinSeverityIsToolError() {
    var workspace = registry.register(projectDir, "test");

    var result = analyzeConfiguration().callHandler().apply(null, new CallToolRequest(
      "analyze_configuration",
      Map.of("workspaceFolder", workspace.uri(), "minSeverity", "MEGA")));

    assertThat(result.isError()).isEqualTo(Boolean.TRUE);
    assertThat(String.valueOf(result.content())).contains("minSeverity").contains("MEGA");
  }

  @Test
  void blankMinSeverityUsesDefault() {
    var before = Checkushka.analysisRuns();

    var result = analyzeConfiguration().callHandler().apply(null, new CallToolRequest(
      "analyze_configuration",
      Map.of("workspaceFolder", projectDir.toUri().toString())));

    assertThat(result.isError()).as("ошибка: %s", result.content()).isEqualTo(Boolean.TRUE);
    assertThat(Checkushka.analysisRuns())
      .as("неизвестный workspace останавливается до анализа")
      .isEqualTo(before);
  }

  private SyncToolSpecification analyzeConfiguration() {
    return factory.tools().stream()
      .filter(specification -> specification.tool().name().equals("analyze_configuration"))
      .findFirst()
      .orElseThrow();
  }
}
