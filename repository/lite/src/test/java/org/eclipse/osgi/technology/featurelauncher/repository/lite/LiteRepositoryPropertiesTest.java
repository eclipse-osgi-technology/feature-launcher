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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import org.eclipse.osgi.technology.featurelauncher.repository.spi.Repository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.feature.ID;

import com.sun.net.httpserver.HttpServer;

/**
 * Tests the configuration properties of a repository (160.2.1.3).
 */
public class LiteRepositoryPropertiesTest {

	private static final FeatureService FEATURES = ServiceLoader.load(FeatureService.class).findFirst()
			.orElseThrow();

	@TempDir
	Path directory;

	private static Map<String, Object> properties(Object... keysAndValues) {
		Map<String, Object> map = new HashMap<>();
		for (int i = 0; i < keysAndValues.length; i += 2) {
			map.put((String) keysAndValues[i], keysAndValues[i + 1]);
		}
		return map;
	}

	private static boolean has(Repository repository, String coordinates) throws Exception {
		ID id = FEATURES.getIDfromMavenCoordinates(coordinates);
		try (InputStream in = repository.getArtifactData(id)) {
			return in != null;
		}
	}

	private void write(String path) throws Exception {
		Path file = directory.resolve(path);
		Files.createDirectories(file.getParent());
		Files.write(file, new byte[] { 1 });
	}

	@Test
	void snapshotsAndReleasesCanBeDisabled() throws Exception {
		write("tck/one/1.0.0/one-1.0.0.jar");
		write("tck/two/1.0.0-SNAPSHOT/two-1.0.0-SNAPSHOT.jar");
		LiteRepositoryFactory factory = new LiteRepositoryFactory();

		Repository both = factory.createRepository(directory.toUri(), properties());
		assertTrue(has(both, "tck:one:1.0.0"));
		assertTrue(has(both, "tck:two:1.0.0-SNAPSHOT"));

		for (Object disabled : new Object[] { Boolean.FALSE, "false", "FALSE" }) {
			Repository noSnapshots = factory.createRepository(directory.toUri(), properties("snapshot", disabled));
			assertTrue(has(noSnapshots, "tck:one:1.0.0"));
			assertFalse(has(noSnapshots, "tck:two:1.0.0-SNAPSHOT"));

			Repository noReleases = factory.createRepository(directory.toUri(), properties("release", disabled));
			assertFalse(has(noReleases, "tck:one:1.0.0"));
			assertTrue(has(noReleases, "tck:two:1.0.0-SNAPSHOT"));
		}
	}

	@Test
	void aTimestampedSnapshotIsASnapshot() {
		for (String snapshot : List.of("1.0.0-SNAPSHOT", "1.0.0-20261210.101010-1", "1.0.0-rc1-20261210.101010-12")) {
			assertTrue(LiteRemoteRepositoryImpl.isSnapshot(FEATURES.getIDfromMavenCoordinates("tck:s:" + snapshot)),
					snapshot);
		}
		for (String release : List.of("1.0.0", "1.0.0-rc1", "1.0.0-20261210", "1.0.0-20261210.1010")) {
			assertFalse(LiteRemoteRepositoryImpl.isSnapshot(FEATURES.getIDfromMavenCoordinates("tck:r:" + release)),
					release);
		}
	}

	@Test
	void valuesOfTheWrongTypeAreRejected() {
		LiteRepositoryFactory factory = new LiteRepositoryFactory();
		URI uri = directory.toUri();
		for (String key : List.of("snapshot", "release")) {
			Map<String, Object> maybe = properties(key, "maybe");
			Map<String, Object> number = properties(key, 1);
			assertThrows(IllegalArgumentException.class, () -> factory.createRepository(uri, maybe));
			assertThrows(IllegalArgumentException.class, () -> factory.createRepository(uri, number));
		}
		for (String key : List.of("name", "user", "password", "token", "truststore", "truststoreFormat",
				"truststorePassword")) {
			Map<String, Object> number = properties(key, 1);
			assertThrows(IllegalArgumentException.class, () -> factory.createRepository(uri, number));
		}
	}

	@Test
	void dataUriTrustStoreMustBeBase64() {
		LiteRepositoryFactory factory = new LiteRepositoryFactory();
		URI https = URI.create("https://localhost:1/");
		Map<String, Object> properties = properties("truststore", "data:application/octet-stream,abc");
		assertThrows(IllegalArgumentException.class, () -> factory.createRepository(https, properties));
	}

	@Test
	void bearerTokenIsUsedInPreferenceToTheUser() throws Exception {
		write("tck/one/1.0.0/one-1.0.0.jar");
		List<String> authorizations = new ArrayList<>();
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			try (exchange) {
				String authorization = exchange.getRequestHeaders().getFirst("Authorization");
				authorizations.add(String.valueOf(authorization));
				if (authorization == null) {
					exchange.getResponseHeaders().add("WWW-Authenticate", "Basic realm=\"t\"");
					exchange.sendResponseHeaders(401, -1);
				} else {
					byte[] bytes = Files.readAllBytes(directory.resolve("tck/one/1.0.0/one-1.0.0.jar"));
					exchange.sendResponseHeaders(200, bytes.length);
					exchange.getResponseBody().write(bytes);
				}
			}
		});
		server.start();
		try {
			Repository repository = new LiteRepositoryFactory().createRepository(
					URI.create("http://localhost:" + server.getAddress().getPort() + "/"),
					properties("user", "user", "password", "secret", "token", "t"));

			assertTrue(has(repository, "tck:one:1.0.0"));
			assertTrue(authorizations.contains("Bearer t"), authorizations.toString());
			assertTrue(authorizations.stream().noneMatch(a -> a.startsWith("Basic")), authorizations.toString());
		} finally {
			server.stop(0);
		}
	}

	@Test
	void unreachableServerThrowsAndNotFoundIsNull() throws Exception {
		HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.createContext("/", exchange -> {
			try (exchange) {
				exchange.sendResponseHeaders(404, -1);
			}
		});
		server.start();
		URI uri = URI.create("http://localhost:" + server.getAddress().getPort() + "/");
		Repository repository = new LiteRepositoryFactory().createRepository(uri, properties());
		ID id = FEATURES.getIDfromMavenCoordinates("tck:one:1.0.0");

		assertNull(repository.getArtifactData(id));

		server.stop(0);
		assertThrows(RuntimeException.class, () -> repository.getArtifactData(id));
	}
}
