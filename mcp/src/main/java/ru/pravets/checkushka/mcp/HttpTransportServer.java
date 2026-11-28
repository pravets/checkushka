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
import io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider;
import org.eclipse.jetty.ee11.servlet.ServletContextHandler;
import org.eclipse.jetty.ee11.servlet.ServletHolder;
import org.eclipse.jetty.server.Server;
import org.eclipse.jetty.server.ServerConnector;

/**
 * MCP поверх Streamable HTTP на встроенном Jetty.
 *
 * <p>Клиент подключается к {@code http://<host>:<port>/mcp}. Сервер stateless по отношению
 * к файловой системе: проекты регистрируются инструментами и живут в памяти процесса.
 *
 * <p>Сервер не имеет аутентификации, поэтому по умолчанию слушает только loopback
 * ({@link #DEFAULT_HOST}). Нелокальный listen допустим только за аутентифицирующим
 * reverse proxy либо в доверенной сети и требует явного opt-in у вызывающего кода.
 */
public final class HttpTransportServer {

  /** Путь MCP-эндпоинта по умолчанию. */
  public static final String DEFAULT_PATH = "/mcp";

  /** Интерфейс прослушивания по умолчанию: только loopback. */
  public static final String DEFAULT_HOST = "127.0.0.1";

  private HttpTransportServer() {
  }

  /**
   * Проверяет, что хост является loopback-адресом ({@code 127.*}, {@code ::1}, {@code localhost}).
   *
   * <p>Проверка fail-closed: адреса «всех интерфейсов» ({@code 0.0.0.0}, {@code ::}),
   * неразрешимые имена и {@code null} считаются нелокальными.
   *
   * @param host интерфейс прослушивания
   * @return {@code true}, если хост — loopback
   */
  public static boolean isLoopback(String host) {
    return isLoopback(resolve(host));
  }

  /**
   * Проверяет, что адрес является loopback.
   *
   * @param address адрес или {@code null}
   * @return {@code true}, если адрес — loopback
   */
  public static boolean isLoopback(java.net.InetAddress address) {
    return address != null && address.isLoopbackAddress();
  }

  /**
   * Разрешает имя интерфейса в адрес.
   *
   * <p>Вызывающий код обязан резолвить хост один раз и использовать один и тот же адрес
   * и для проверки loopback, и для привязки: иначе между проверкой и привязкой DNS
   * может измениться (TOCTOU).
   *
   * @param host интерфейс прослушивания
   * @return адрес или {@code null}, если имя не разрешилось
   */
  public static java.net.InetAddress resolve(String host) {
    if (host == null || host.isBlank()) {
      return null;
    }
    try {
      return java.net.InetAddress.getByName(host);
    } catch (java.net.UnknownHostException e) {
      return null;
    }
  }

  /**
   * Поднимает HTTP-сервер с MCP-эндпоинтом.
   *
   * @param host интерфейс прослушивания
   * @param port порт; {@code 0} — выбрать свободный
   * @param path путь эндпоинта
   * @return запущенный сервер; порт можно узнать через {@link #port(Server)}
   * @throws Exception если сервер не запустился
   */
  public static Server start(String host, int port, String path) throws Exception {
    var transport = HttpServletStreamableServerTransportProvider.builder()
      .jsonMapper(McpJsonDefaults.getMapper())
      .mcpEndpoint(path)
      .build();

    CheckushkaMcp.create(transport);

    var server = new Server();
    var connector = new ServerConnector(server);
    connector.setHost(host);
    connector.setPort(port);
    server.addConnector(connector);

    var context = new ServletContextHandler();
    context.setContextPath("/");
    context.addServlet(new ServletHolder(transport), path);
    server.setHandler(context);
    server.start();
    return server;
  }

  /**
   * Фактический порт запущенного сервера.
   *
   * @param server сервер
   * @return порт
   */
  public static int port(Server server) {
    return ((ServerConnector) server.getConnectors()[0]).getLocalPort();
  }
}
