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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.io.FileInputStream;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;

import org.eclipse.osgi.technology.featurelauncher.repository.spi.Repository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.feature.ID;

import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;

/**
 * Tests the trust store of a remote repository (160.2.1.3), against an HTTPS
 * server whose certificate is generated with the keytool of the JDK.
 */
public class LiteRemoteRepositoryTrustStoreTest {

	private static final String	PASSWORD	= "changeit";
	private static final String	FORMAT		= "PKCS12";
	private static final byte[]	CONTENT		= "bundle".getBytes();

	@TempDir
	Path				directory;
	private Path		trustStore;
	private HttpsServer	server;
	private URI			uri;

	@BeforeEach
	void start() throws Exception {
		Path keyStore = directory.resolve("server.p12");
		Path certificate = directory.resolve("server.pem");
		trustStore = directory.resolve("trust.p12");
		keytool("-genkeypair", "-alias", "t", "-keyalg", "RSA", "-keysize", "2048", "-validity", "2", "-dname",
				"CN=localhost", "-ext", "san=dns:localhost,ip:127.0.0.1,ip:::1", "-keystore", keyStore.toString(),
				"-storetype", FORMAT, "-storepass", PASSWORD, "-keypass", PASSWORD);
		keytool("-exportcert", "-rfc", "-alias", "t", "-keystore", keyStore.toString(), "-storetype", FORMAT,
				"-storepass", PASSWORD, "-file", certificate.toString());
		keytool("-importcert", "-noprompt", "-alias", "t", "-file", certificate.toString(), "-keystore",
				trustStore.toString(), "-storetype", FORMAT, "-storepass", PASSWORD);

		KeyStore keys = KeyStore.getInstance(FORMAT);
		try (InputStream in = new FileInputStream(keyStore.toFile())) {
			keys.load(in, PASSWORD.toCharArray());
		}
		KeyManagerFactory factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
		factory.init(keys, PASSWORD.toCharArray());
		SSLContext context = SSLContext.getInstance("TLS");
		context.init(factory.getKeyManagers(), null, null);

		server = HttpsServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
		server.setHttpsConfigurator(new HttpsConfigurator(context));
		server.createContext("/", exchange -> {
			try (exchange) {
				if (exchange.getRequestURI().getPath().equals("/tck/one/1.0.0/one-1.0.0.jar")) {
					exchange.sendResponseHeaders(200, CONTENT.length);
					exchange.getResponseBody().write(CONTENT);
				} else {
					exchange.sendResponseHeaders(404, -1);
				}
			}
		});
		server.start();
		uri = URI.create("https://localhost:" + server.getAddress().getPort() + "/");
	}

	@AfterEach
	void stop() {
		server.stop(0);
	}

	private static void keytool(String... arguments) throws Exception {
		List<String> command = new ArrayList<>();
		command.add(Path.of(System.getProperty("java.home"), "bin", "keytool").toString());
		command.addAll(List.of(arguments));
		Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
		String output = new String(process.getInputStream().readAllBytes());
		if (!process.waitFor(60, TimeUnit.SECONDS) || process.exitValue() != 0) {
			throw new AssertionError("keytool failed: " + command + System.lineSeparator() + output);
		}
	}

	private void assertGivesTheArtifact(String trustStoreValue) throws Exception {
		Map<String, Object> properties = new HashMap<>();
		properties.put("truststore", trustStoreValue);
		properties.put("truststoreFormat", FORMAT);
		properties.put("truststorePassword", PASSWORD);
		Repository repository = new LiteRepositoryFactory().createRepository(uri, properties);

		FeatureService features = ServiceLoader.load(FeatureService.class).findFirst().orElseThrow();
		ID id = features.getIDfromMavenCoordinates("tck:one:1.0.0");
		try (InputStream in = repository.getArtifactData(id)) {
			assertNotNull(in);
			assertArrayEquals(CONTENT, in.readAllBytes());
		}
		assertNull(repository.getArtifactData(features.getIDfromMavenCoordinates("tck:absent:1.0.0")));
	}

	@Test
	void trustStoreIsIgnoredForHttp() {
		Map<String, Object> properties = new HashMap<>();
		properties.put("truststore", directory.resolve("missing.p12").toString());
		assertNotNull(new LiteRepositoryFactory().createRepository(URI.create("http://localhost:1/"), properties));
	}

	@Test
	void unreadableTrustStoreIsRejectedForHttps() {
		Map<String, Object> properties = new HashMap<>();
		properties.put("truststore", directory.resolve("missing.p12").toString());
		LiteRepositoryFactory factory = new LiteRepositoryFactory();
		URI https = URI.create("https://localhost:1/");
		assertThrows(IllegalArgumentException.class, () -> factory.createRepository(https, properties));
	}

	@Test
	void trustStoreFile() throws Exception {
		assertGivesTheArtifact(trustStore.toString());
	}

	@Test
	void trustStoreDataUri() throws Exception {
		assertGivesTheArtifact(
				"data:application/octet-stream;base64," + Base64.getEncoder().encodeToString(Files.readAllBytes(trustStore)));
	}

	@Test
	void trustStoreWithoutItsPasswordIsRejected() {
		// The certificates of a PKCS12 trust store are encrypted with its password
		Map<String, Object> properties = new HashMap<>();
		properties.put("truststore", trustStore.toString());
		properties.put("truststoreFormat", FORMAT);
		LiteRepositoryFactory factory = new LiteRepositoryFactory();
		assertThrows(IllegalArgumentException.class, () -> factory.createRepository(uri, properties));
	}
}
