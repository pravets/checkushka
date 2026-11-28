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

import io.modelcontextprotocol.client.McpClient;
import io.modelcontextprotocol.client.transport.HttpClientStreamableHttpTransport;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Проверка безопасного интерфейса прослушивания Streamable HTTP: по умолчанию loopback,
 * нелокальный listen — только с явным opt-in.
 */
class BindAddressTest {

  @ParameterizedTest
  @ValueSource(strings = {"127.0.0.1", "127.0.1.1", "localhost", "::1"})
  void loopbackHostsAreLoopback(String host) {
    assertThat(HttpTransportServer.isLoopback(host)).isTrue();
  }

  @ParameterizedTest
  @ValueSource(strings = {"0.0.0.0", "::", "192.168.0.1", "10.0.0.5",
    "nonexistent.invalid.example"})
  void nonLoopbackHostsAreNotLoopback(String host) {
    assertThat(HttpTransportServer.isLoopback(host)).isFalse();
  }

  @Test
  void nullHostIsNotLoopback() {
    assertThat(HttpTransportServer.isLoopback((String) null)).isFalse();
    assertThat(HttpTransportServer.resolve(null)).isNull();
  }

  @Test
  void loopbackListenIsAlwaysAllowed() {
    assertThat(CheckushkaMcp.validateListenHost("127.0.0.1", false)).isNull();
    assertThat(CheckushkaMcp.validateListenHost("::1", false)).isNull();
  }

  @Test
  void nonLoopbackListenRequiresOptIn() {
    assertThat(CheckushkaMcp.validateListenHost("0.0.0.0", false)).isNotNull();
    assertThat(CheckushkaMcp.validateListenHost("192.168.0.1", false)).isNotNull();
    assertThat(CheckushkaMcp.validateListenHost("0.0.0.0", true)).isNull();
  }

  @Test
  void runRejectsNonLoopbackListenWithoutOptIn() throws Exception {
    var exitCode = CheckushkaMcp.run("streamable", 0,
      HttpTransportServer.DEFAULT_PATH, "0.0.0.0", false);

    assertThat(exitCode).isEqualTo(2);
  }

  @Test
  void runRejectsUnresolvableHost() throws Exception {
    var exitCode = CheckushkaMcp.run("streamable", 0,
      HttpTransportServer.DEFAULT_PATH, "nonexistent.invalid.example", true);

    assertThat(exitCode).isEqualTo(2);
  }

  @Test
  void urlHostBracketsIpv6Literal() throws Exception {
    assertThat(CheckushkaMcp.urlHost(java.net.InetAddress.getByName("::1")))
      .startsWith("[").endsWith("]");
    assertThat(CheckushkaMcp.urlHost(java.net.InetAddress.getByName("127.0.0.1")))
      .isEqualTo("127.0.0.1");
  }

  @Test
  void servesOnAllInterfacesWithOptIn() throws Exception {
    var server = HttpTransportServer.start("0.0.0.0", 0, HttpTransportServer.DEFAULT_PATH);
    try {
      var url = "http://127.0.0.1:" + HttpTransportServer.port(server);
      var transport = HttpClientStreamableHttpTransport.builder(url)
        .endpoint(HttpTransportServer.DEFAULT_PATH)
        .build();

      try (var client = McpClient.sync(transport).build()) {
        client.initialize();
        assertThat(client.listTools().tools()).isNotEmpty();
      }
    } finally {
      server.stop();
    }
  }
}
