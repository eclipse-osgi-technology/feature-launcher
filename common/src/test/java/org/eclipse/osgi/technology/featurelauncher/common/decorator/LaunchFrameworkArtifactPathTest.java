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
 */
package org.eclipse.osgi.technology.featurelauncher.common.decorator;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicInteger;

import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.LaunchFrameworkFeatureExtensionHandler;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.FileSystemRepository;
import org.junit.jupiter.api.Test;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.feature.ID;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;

/**
 * Tests how the repositories are used to find the file of an artifact (160.2).
 */
public class LaunchFrameworkArtifactPathTest {

	private static final byte[] CONTENT = "artifact".getBytes();

	private final ID id = ServiceLoader.load(FeatureService.class).findFirst().orElseThrow()
			.getIDfromMavenCoordinates("tck:one:1.0.0");

	@Test
	void repositoryThatThrowsIsSkipped() throws Exception {
		ArtifactRepository throwing = i -> {
			throw new IllegalStateException("The TCK repository cannot be read");
		};
		ArtifactRepository supplying = i -> new ByteArrayInputStream(CONTENT);

		Path path = LaunchFrameworkFeatureExtensionHandler.getArtifactPath(id, List.of(throwing, supplying));

		assertNotNull(path);
		assertArrayEquals(CONTENT, Files.readAllBytes(path));
	}

	@Test
	void repositoryThatThrowsAloneGivesNull() {
		ArtifactRepository throwing = i -> {
			throw new IllegalStateException("The TCK repository cannot be read");
		};

		assertNull(LaunchFrameworkFeatureExtensionHandler.getArtifactPath(id, List.of(throwing)));
	}

	@Test
	void wrapperIsReusedSoTheArtifactIsReadOnce() {
		AtomicInteger reads = new AtomicInteger();
		ArtifactRepository supplying = i -> {
			reads.incrementAndGet();
			return new ByteArrayInputStream(CONTENT);
		};
		Map<ArtifactRepository, FileSystemRepository> wrappers = new IdentityHashMap<>();

		Path first = LaunchFrameworkFeatureExtensionHandler.getArtifactPath(id, List.of(supplying), wrappers);
		Path second = LaunchFrameworkFeatureExtensionHandler.getArtifactPath(id, List.of(supplying), wrappers);

		assertEquals(first, second);
		assertEquals(1, reads.get());
	}
}
