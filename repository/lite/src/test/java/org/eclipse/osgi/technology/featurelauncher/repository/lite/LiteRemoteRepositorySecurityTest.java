/**
 * Copyright (c) 2026 Kentyou and others.
 * All rights reserved. 
 * 
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 * 
 * Contributors:
 *     Kentyou - initial implementation
 */
package org.eclipse.osgi.technology.featurelauncher.repository.lite;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.concurrent.CopyOnWriteArrayList;

import org.eclipse.osgi.technology.featurelauncher.repository.spi.Repository;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.feature.ID;

import com.sun.net.httpserver.HttpServer;

/**
 * Tests that a remote repository only reads and writes inside its cache, and
 * only gives its credentials to its own server.
 */
public class LiteRemoteRepositorySecurityTest {

	private static final FeatureService FEATURES = ServiceLoader.load(FeatureService.class).findFirst()
			.orElseThrow();

	private static final byte[] JAR = "jar".getBytes();

	@TempDir
	Path directory;

	private HttpServer server(java.util.function.Consumer<com.sun.net.httpserver.HttpExchange> handler)
			throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			try (exchange) {
				handler.accept(exchange);
			}
		});
		server.start();
		return server;
	}

	private static void ok(com.sun.net.httpserver.HttpExchange exchange) {
		try {
			exchange.sendResponseHeaders(200, JAR.length);
			exchange.getResponseBody().write(JAR);
		} catch (java.io.IOException e) {
			throw new java.io.UncheckedIOException(e);
		}
	}

	private static Repository create(URI uri, Path cache, Map<String, Object> properties) {
		Map<String, Object> all = new HashMap<>(properties);
		all.put(RepositoryConstants.LOCAL_ARTIFACT_REPOSITORY_PATH, cache.toString());
		return new LiteRepositoryFactory().createRepository(uri, all);
	}

	@ParameterizedTest
	@ValueSource(strings = { ".tmp.outside:escaped:1.0", "tck:..:1.0", "tck:one:..", "a..b:one:1.0",
			"tck:one/../../two:1.0", "tck:one\\two:1.0", "tck:one:1.0/../..", "tck:one:jar:..:1.0", "..:one:1.0" })
	void anIdThatLeavesTheRepositoryIsRefused(String coordinates) throws Exception {
		List<String> requests = new CopyOnWriteArrayList<>();
		HttpServer server = server(exchange -> {
			requests.add(exchange.getRequestURI().toString());
			ok(exchange);
		});
		try {
			Path cache = Files.createDirectory(directory.resolve("cache"));
			Repository repository = create(URI.create("http://localhost:" + server.getAddress().getPort() + "/repo/"), cache, Map.of());
			ID id = FEATURES.getIDfromMavenCoordinates(coordinates);

			assertThrows(IllegalArgumentException.class, () -> repository.getArtifactData(id));
			assertTrue(requests.isEmpty(), requests.toString());
			try (var files = Files.walk(directory)) {
				assertEquals(List.of(directory, cache), files.toList());
			}
		} finally {
			server.stop(0);
		}
	}

	@Test
	void anOrdinaryIdIsStillCached() throws Exception {
		HttpServer server = server(LiteRemoteRepositorySecurityTest::ok);
		try {
			Path cache = Files.createDirectory(directory.resolve("cache"));
			Repository repository = create(URI.create("http://localhost:" + server.getAddress().getPort() + "/"), cache, Map.of());

			try (InputStream in = repository.getArtifactData(
					FEATURES.getIDfromMavenCoordinates("org.example.group:my-art_1:jar:sources:1.0.0+build.1"))) {
				assertNotNull(in);
			}
			assertTrue(Files.isRegularFile(cache.resolve("org/example/group/my-art_1/1.0.0+build.1/my-art_1-1.0.0+build.1-sources.jar")));
		} finally {
			server.stop(0);
		}
	}

	@Test
	void credentialsAreRefusedWithoutEncryption() {
		LiteRepositoryFactory factory = new LiteRepositoryFactory();
		URI http = URI.create("http://repo.example.com/");

		assertThrows(IllegalArgumentException.class, () -> factory.createRepository(http, Map.of("token", "t")));
		assertThrows(IllegalArgumentException.class,
				() -> factory.createRepository(http, Map.of("user", "u", "password", "p")));
		assertNotNull(factory.createRepository(http, Map.of()));
		assertNotNull(factory.createRepository(URI.create("https://repo.example.com/"), Map.of("token", "t")));
	}

	@Test
	void theBearerTokenIsNotSentToAnotherHostByARedirect() throws Exception {
		List<String> seen = new CopyOnWriteArrayList<>();
		HttpServer other = server(exchange -> {
			seen.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
			ok(exchange);
		});
		HttpServer repo = server(exchange -> {
			try {
				// The same address with another name is another host
				exchange.getResponseHeaders().add("Location",
						"http://localhost:" + other.getAddress().getPort() + exchange.getRequestURI().getPath());
				exchange.sendResponseHeaders(302, -1);
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
		try {
			Repository repository = create(URI.create("http://127.0.0.1:" + repo.getAddress().getPort() + "/"), Files.createDirectory(directory.resolve("cache")), Map.of("token", "secret"));

			try (InputStream in = repository.getArtifactData(FEATURES.getIDfromMavenCoordinates("tck:one:1.0.0"))) {
				assertNotNull(in);
			}
			assertEquals(List.of("null"), seen);
		} finally {
			repo.stop(0);
			other.stop(0);
		}
	}

	@Test
	void thePasswordIsNotGivenToAnotherHostByARedirect() throws Exception {
		List<String> seen = new CopyOnWriteArrayList<>();
		HttpServer other = server(exchange -> {
			try {
				seen.add(String.valueOf(exchange.getRequestHeaders().getFirst("Authorization")));
				exchange.getResponseHeaders().add("WWW-Authenticate", "Basic realm=\"t\"");
				exchange.sendResponseHeaders(401, -1);
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
		HttpServer repo = server(exchange -> {
			try {
				exchange.getResponseHeaders().add("Location",
						"http://localhost:" + other.getAddress().getPort() + exchange.getRequestURI().getPath());
				exchange.sendResponseHeaders(302, -1);
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
		try {
			Repository repository = create(URI.create("http://127.0.0.1:" + repo.getAddress().getPort() + "/"), Files.createDirectory(directory.resolve("cache")), Map.of("user", "u", "password", "secret"));
			ID id = FEATURES.getIDfromMavenCoordinates("tck:one:1.0.0");

			assertThrows(IllegalStateException.class, () -> repository.getArtifactData(id));
			assertEquals(List.of("null"), seen);
		} finally {
			repo.stop(0);
			other.stop(0);
		}
	}

	@Test
	void aRedirectWithinTheRepositoryKeepsTheBearerToken() throws Exception {
		List<String> seen = new CopyOnWriteArrayList<>();
		HttpServer repo = server(exchange -> {
			try {
				String authorization = String.valueOf(exchange.getRequestHeaders().getFirst("Authorization"));
				seen.add(authorization);
				if (exchange.getRequestURI().getPath().startsWith("/moved/")) {
					ok(exchange);
				} else {
					exchange.getResponseHeaders().add("Location", "/moved" + exchange.getRequestURI().getPath());
					exchange.sendResponseHeaders(302, -1);
				}
			} catch (java.io.IOException e) {
				throw new java.io.UncheckedIOException(e);
			}
		});
		try {
			Repository repository = create(URI.create("http://localhost:" + repo.getAddress().getPort() + "/"), Files.createDirectory(directory.resolve("cache")), Map.of("token", "secret"));

			try (InputStream in = repository.getArtifactData(FEATURES.getIDfromMavenCoordinates("tck:one:1.0.0"))) {
				assertNotNull(in);
			}
			assertEquals(List.of("Bearer secret", "Bearer secret"), seen);
		} finally {
			repo.stop(0);
		}
	}
}
