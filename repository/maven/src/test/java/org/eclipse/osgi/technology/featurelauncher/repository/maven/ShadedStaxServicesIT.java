/*********************************************************************
* Copyright (c) 2026 Contributors to the Eclipse Foundation.
*
* This program and the accompanying materials are made
* available under the terms of the Eclipse Public License 2.0
* which is available at https://www.eclipse.org/legal/epl-2.0/
*
* SPDX-License-Identifier: EPL-2.0
**********************************************************************/
package org.eclipse.osgi.technology.featurelauncher.repository.maven;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.BufferedReader;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;

import javax.xml.stream.XMLInputFactory;

import org.junit.jupiter.api.Test;

/**
 * Checks the shaded JAR, which is built after the unit tests have run: every
 * provider named by a StAX services entry must be in the JAR. Minimising the
 * JAR removes classes that are only reached through a ServiceLoader.
 */
class ShadedStaxServicesIT {

	private static final List<String> SERVICES = List.of("javax.xml.stream.XMLInputFactory",
			"javax.xml.stream.XMLOutputFactory", "javax.xml.stream.XMLEventFactory");

	@Test
	void stax_providers_are_in_the_shaded_jar() throws Exception {
		String jar = System.getProperty("shaded.jar");
		assumeTrue(jar != null, "shaded.jar is only set after the package phase");

		List<String> missing = new ArrayList<>();
		try (JarFile jf = new JarFile(jar)) {
			for (String service : SERVICES) {
				ZipEntry entry = jf.getEntry("META-INF/services/" + service);
				assertNotNull(entry, "services entry for " + service);
				try (BufferedReader r = new BufferedReader(
						new InputStreamReader(jf.getInputStream(entry), StandardCharsets.UTF_8))) {
					r.lines().map(l -> l.replaceFirst("#.*", "").trim()).filter(l -> !l.isEmpty())
							.filter(c -> jf.getEntry(c.replace('.', '/') + ".class") == null)
							.forEach(c -> missing.add(service + " -> " + c));
				}
			}
		}
		assertTrue(missing.isEmpty(), "Providers missing from the shaded JAR: " + missing);
	}

	/**
	 * Parses Maven metadata with the reader in the shaded JAR, in a class loader
	 * that sees nothing else, so that a StAX factory dropped by minimising the
	 * JAR fails here, as it does for the users of the JAR
	 */
	@Test
	void shaded_jar_parses_maven_metadata_with_woodstox() throws Exception {
		String jar = System.getProperty("shaded.jar");
		assumeTrue(jar != null, "shaded.jar is only set after the package phase");

		String metadata = "<metadata><groupId>tck.group</groupId><artifactId>tck-artifact</artifactId>"
				+ "<versioning><latest>1.0.0</latest><versions><version>1.0.0</version></versions>"
				+ "</versioning></metadata>";

		Thread thread = Thread.currentThread();
		ClassLoader original = thread.getContextClassLoader();
		try (URLClassLoader loader = new URLClassLoader(new URL[] { Path.of(jar).toUri().toURL() },
				ClassLoader.getPlatformClassLoader())) {
			// The StAX factory is found with the context class loader
			thread.setContextClassLoader(loader);
			// Woodstox is relocated in the shaded JAR
			assertTrue(XMLInputFactory.newFactory().getClass().getName()
					.startsWith("org.eclipse.osgi.technology.shaded.wstx."), "The StAX factory is Woodstox");

			Class<?> reader = loader.loadClass("org.eclipse.osgi.technology.shaded.maven.metadata.v4.MetadataStaxReader");
			Method read = reader.getMethod("read", InputStream.class);
			Object result = read.invoke(reader.getConstructor().newInstance(),
					new ByteArrayInputStream(metadata.getBytes(StandardCharsets.UTF_8)));

			assertEquals("tck-artifact", result.getClass().getMethod("getArtifactId").invoke(result));
		} finally {
			thread.setContextClassLoader(original);
		}
	}
}
