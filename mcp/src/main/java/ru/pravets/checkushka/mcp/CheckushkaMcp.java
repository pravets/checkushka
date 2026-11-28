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

import io.modelcontextprotocol.json.McpJsonDefaults;
import io.modelcontextprotocol.server.McpServer;
import io.modelcontextprotocol.server.McpSyncServer;
import io.modelcontextprotocol.server.transport.StdioServerTransportProvider;
import io.modelcontextprotocol.spec.McpServerTransportProvider;
import io.modelcontextprotocol.spec.McpStreamableServerTransportProvider;
import ru.pravets.checkushka.core.Checkushka;

/**
 * MCP-сервер checkushka.
 *
 * <p>Транспорты: {@code stdio} (по умолчанию) и {@code streamable} — HTTP-эндпоинт
 * на встроенном Jetty.
 */
public final class CheckushkaMcp {

  /** Имя сервера в протоколе MCP. */
  public static final String SERVER_NAME = "checkushka";

  /** Порт HTTP-транспорта по умолчанию. */
  public static final int DEFAULT_PORT = 8080;

  private static final String INSTRUCTIONS = "Проверка метаданных и форм 1С. Зарегистрируйте рабочую папку "
    + "инструментом register_workspace_folder, затем вызовите analyze_configuration.";

  private CheckushkaMcp() {
  }

  /**
   * Точка входа.
   *
   * @param args аргументы: {@code --protocol stdio|streamable}, {@code --server.port},
   *             {@code --server.host}, {@code --allow-remote-access}
   * @throws Exception если транспорт не удалось запустить
   */
  public static void main(String[] args) throws Exception {
    var code = run(
      option(args, "--protocol", "stdio"),
      Integer.parseInt(option(args, "--server.port", String.valueOf(DEFAULT_PORT))),
      option(args, "--mcp-path", HttpTransportServer.DEFAULT_PATH),
      option(args, "--server.host", HttpTransportServer.DEFAULT_HOST),
      flag(args, "--allow-remote-access"));
    System.exit(code);
  }

  /**
   * Запускает сервер и блокирует вызывающий поток до остановки процесса.
   *
   * @param protocol {@code stdio} или {@code streamable}
   * @param port     порт HTTP-транспорта
   * @param path     путь MCP-эндпоинта
   * @return код возврата, если запуск не удался; при успешном запуске метод не возвращает управление
   * @throws Exception если транспорт не удалось запустить
   */
  public static int run(String protocol, int port, String path) throws Exception {
    return run(protocol, port, path, HttpTransportServer.DEFAULT_HOST, false);
  }

  /**
   * Запускает сервер и блокирует вызывающий поток до остановки процесса.
   *
   * @param protocol     {@code stdio} или {@code streamable}
   * @param port         порт HTTP-транспорта
   * @param path         путь MCP-эндпоинта
   * @param host         интерфейс прослушивания HTTP-транспорта; по умолчанию loopback
   * @param allowRemote  разрешить нелокальный listen (только за аутентифицирующим
   *                     reverse proxy или в доверенной сети)
   * @return код возврата, если запуск не удался; при успешном запуске метод не возвращает управление
   * @throws Exception если транспорт не удалось запустить
   */
  public static int run(String protocol, int port, String path, String host,
      boolean allowRemote) throws Exception {
    var tools = new ToolFactory(new WorkspaceRegistry()).tools();

    switch (protocol) {
      case "stdio" -> {
        // MCP по stdio обязан говорить UTF-8, поэтому поток протокола задаётся явно,
        // а не берётся из System.out с кодировкой по умолчанию (на Windows это ANSI)
        var protocolOut = new java.io.PrintStream(
          new java.io.FileOutputStream(java.io.FileDescriptor.out), true,
          java.nio.charset.StandardCharsets.UTF_8);
        var transport = new StdioServerTransportProvider(McpJsonDefaults.getMapper(), System.in, protocolOut);
        var server = McpServer.sync(transport)
          .serverInfo(SERVER_NAME, Checkushka.version())
          .instructions(INSTRUCTIONS)
          .tools(tools)
          .build();
        Runtime.getRuntime().addShutdownHook(new Thread(server::closeGracefully));
        System.err.println(SERVER_NAME + " " + Checkushka.version() + " слушает stdio");
        Thread.currentThread().join();
      }
      case "streamable" -> {
        var hostError = validateListenHost(host, allowRemote);
        if (hostError != null) {
          System.err.println(hostError);
          return 2;
        }
        if (!HttpTransportServer.isLoopback(host)) {
          System.err.println("ВНИМАНИЕ: сервер слушает нелокальный интерфейс " + host
            + " без аутентификации. Публикуйте его только за аутентифицирующим"
            + " reverse proxy или в доверенной сети.");
        }
        var jetty = HttpTransportServer.start(host, port, path);
        System.err.println(SERVER_NAME + " " + Checkushka.version()
          + " слушает http://" + host + ":" + HttpTransportServer.port(jetty) + path);
        jetty.join();
      }
      default -> {
        System.err.println("Неизвестный транспорт: " + protocol + "; поддерживаются stdio и streamable");
        return 2;
      }
    }
    return 0;
  }

  /**
   * Создаёт сервер с инструментами поверх произвольного транспорта.
   *
   * @param transport транспорт протокола
   * @return запущенный сервер
   */
  public static McpSyncServer create(McpServerTransportProvider transport) {
    return McpServer.sync(transport)
      .serverInfo(SERVER_NAME, Checkushka.version())
      .instructions(INSTRUCTIONS)
      .tools(new ToolFactory(new WorkspaceRegistry()).tools())
      .build();
  }

  /**
   * Создаёт сервер поверх Streamable HTTP транспорта.
   *
   * @param transport транспорт протокола
   * @return запущенный сервер
   */
  public static McpSyncServer create(McpStreamableServerTransportProvider transport) {
    return McpServer.sync(transport)
      .serverInfo(SERVER_NAME, Checkushka.version())
      .instructions(INSTRUCTIONS)
      .tools(new ToolFactory(new WorkspaceRegistry()).tools())
      .build();
  }

  /**
   * Проверяет интерфейс прослушивания.
   *
   * @param host        интерфейс прослушивания
   * @param allowRemote разрешить нелокальный listen
   * @return сообщение об ошибке или {@code null}, если listen разрешён
   */
  static String validateListenHost(String host, boolean allowRemote) {
    if (HttpTransportServer.isLoopback(host) || allowRemote) {
      return null;
    }
    return "Нелокальный listen (" + host + ") запрещён: у сервера нет аутентификации."
      + " Используйте --allow-remote-access только за аутентифицирующим reverse proxy"
      + " или в доверенной сети.";
  }

  private static String option(String[] args, String name, String defaultValue) {
    for (var index = 0; index < args.length - 1; index++) {
      if (name.equals(args[index])) {
        return args[index + 1];
      }
    }
    return defaultValue;
  }

  private static boolean flag(String[] args, String name) {
    for (var arg : args) {
      if (name.equals(arg)) {
        return true;
      }
    }
    return false;
  }
}
