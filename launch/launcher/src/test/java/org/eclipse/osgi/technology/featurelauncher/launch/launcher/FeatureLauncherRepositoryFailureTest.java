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
package org.eclipse.osgi.technology.featurelauncher.launch.launcher;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.osgi.framework.Bundle;
import org.osgi.framework.launch.Framework;
import org.osgi.service.featurelauncher.LaunchException;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;

/**
 * Tests that a repository that throws is treated as one that does not have the
 * artifact (160.2), so that the next repository is used.
 */
public class FeatureLauncherRepositoryFailureTest {

	private static final String FEATURE = "{\"id\":\"test:feature:1.0.0\",\"complete\":true,"
			+ "\"bundles\":[{\"id\":\"test:one:1.0.0\"}]}";

	@TempDir
	Path directory;

	private final ArtifactRepository throwing = id -> {
		throw new IllegalStateException("The repository cannot be read");
	};

	private ArtifactRepository repositoryWithTheBundle() throws IOException {
		Path jar = directory.resolve("one.jar");
		Manifest manifest = new Manifest();
		Attributes attributes = manifest.getMainAttributes();
		attributes.put(Attributes.Name.MANIFEST_VERSION, "1.0");
		attributes.putValue("Bundle-ManifestVersion", "2");
		attributes.putValue("Bundle-SymbolicName", "test.one");
		attributes.putValue("Bundle-Version", "1.0.0");
		try (OutputStream out = Files.newOutputStream(jar); JarOutputStream ignored = new JarOutputStream(out, manifest)) {
			// the manifest is all that the bundle has
		}
		return id -> {
			try {
				InputStream in = Files.newInputStream(jar);
				return in;
			} catch (IOException e) {
				throw new IllegalStateException(e);
			}
		};
	}

	@Test
	void throwingRepositoryIsSkipped() throws Exception {
		Framework framework = new FeatureLauncherImpl().launch(new StringReader(FEATURE)).withRepository(throwing)
				.withRepository(repositoryWithTheBundle()).launchFramework();
		try {
			boolean installed = false;
			for (Bundle bundle : framework.getBundleContext().getBundles()) {
				installed |= "test.one".equals(bundle.getSymbolicName());
			}
			assertTrue(installed);
		} finally {
			framework.stop();
			framework.waitForStop(5000);
		}
	}

	@Test
	void throwingRepositoryAloneFailsTheLaunchWithALaunchException() {
		LaunchException e = assertThrows(LaunchException.class,
				() -> new FeatureLauncherImpl().launch(new StringReader(FEATURE)).withRepository(throwing)
						.launchFramework());
		// The failure of the repository can be told from an artifact that is not there
		assertEquals(1, e.getSuppressed().length);
		assertEquals("The repository cannot be read", e.getSuppressed()[0].getMessage());
	}

	@Test
	void absentArtifactHasNoSuppressedFailures() {
		LaunchException e = assertThrows(LaunchException.class,
				() -> new FeatureLauncherImpl().launch(new StringReader(FEATURE)).withRepository(id -> null)
						.launchFramework());
		assertEquals(0, e.getSuppressed().length);
	}
}
