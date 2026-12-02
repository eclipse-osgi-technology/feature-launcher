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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ServiceLoader;

import org.junit.jupiter.api.Test;
import org.osgi.framework.Constants;
import org.osgi.framework.launch.Framework;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.LaunchException;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;

/**
 * Tests the framework storage directory that is used when none is supplied.
 * The feature has no bundles needing a repository, so no real artifact
 * repository is required.
 */
public class FeatureLauncherDefaultStorageTest {

	private static final String	EMPTY_FEATURE	= "{\"id\":\"test:empty:1.0.0\"}";
	private static final String	MISSING_BUNDLE	= "{\"id\":\"test:feature:1.0.0\","
			+ "\"bundles\":[{\"id\":\"test:missing:1.0.0\"}]}";

	private final ArtifactRepository empty = id -> null;

	@Test
	void defaultStorageIsPassedToTheFramework() throws Exception {
		Framework framework = new FeatureLauncherImpl().launch(new StringReader(EMPTY_FEATURE))
				.withRepository(empty).launchFramework();
		String storage = framework.getBundleContext().getProperty(Constants.FRAMEWORK_STORAGE);
		try {
			assertNotNull(storage);
			assertTrue(Path.of(storage).getFileName().toString().startsWith("osgi_"), storage);
			assertEquals(Constants.FRAMEWORK_STORAGE_CLEAN_ONFIRSTINIT,
					framework.getBundleContext().getProperty(Constants.FRAMEWORK_STORAGE_CLEAN));
		} finally {
			framework.stop();
			framework.waitForStop(5000);
			if (storage != null) {
				deleteRecursively(Path.of(storage));
			}
		}
	}

	@Test
	void failedLaunchLeavesNoDefaultStorageBehind() throws Exception {
		FeatureService fs = ServiceLoader.load(FeatureService.class).findFirst().orElseThrow();
		// Only the temporary directory created for this launch can differ
		Path tmp = Path.of(System.getProperty("java.io.tmpdir"));
		long before = countDefaultStorageDirs(tmp);

		assertThrows(LaunchException.class, () -> new FeatureLauncherImpl()
				.launch(fs.readFeature(new StringReader(MISSING_BUNDLE))).withRepository(empty).launchFramework());

		assertFalse(countDefaultStorageDirs(tmp) > before, "a default storage directory was left behind");
	}

	private static long countDefaultStorageDirs(Path tmp) throws Exception {
		try (var s = Files.list(tmp)) {
			return s.filter(p -> p.getFileName().toString().startsWith("osgi_")).count();
		}
	}

	private static void deleteRecursively(Path dir) throws Exception {
		try (var s = Files.walk(dir)) {
			s.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
		}
	}
}
