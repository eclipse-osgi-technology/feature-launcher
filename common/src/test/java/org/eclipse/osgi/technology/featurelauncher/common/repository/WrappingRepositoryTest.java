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
package org.eclipse.osgi.technology.featurelauncher.common.repository;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ServiceLoader;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Function;

import org.eclipse.osgi.technology.featurelauncher.common.repository.impl.WrappingRepository;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.Repository;
import org.junit.jupiter.api.Test;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.feature.ID;

/**
 * Tests the wrapper of a repository that is not backed by the file system,
 * which caches the artifacts that it reads.
 */
public class WrappingRepositoryTest {

	private static final byte[] CONTENT = "artifact".getBytes();

	private final FeatureService features = ServiceLoader.load(FeatureService.class).findFirst().orElseThrow();

	private static Repository repository(Function<ID, InputStream> artifacts) {
		return new Repository() {
			@Override
			public InputStream getArtifactData(ID id) {
				return artifacts.apply(id);
			}

			@Override
			public String getName() {
				return "wrapped";
			}
		};
	}

	@Test
	void artifactOfTheWrappedRepositoryIsGiven() throws Exception {
		AtomicInteger reads = new AtomicInteger();
		Repository wrapped = repository(id -> {
			reads.incrementAndGet();
			return new ByteArrayInputStream(CONTENT);
		});
		WrappingRepository repository = new WrappingRepository(wrapped, "test");
		ID id = features.getIDfromMavenCoordinates("tck:one:1.0.0");

		try (InputStream in = repository.getArtifactData(id)) {
			assertNotNull(in);
			assertArrayEquals(CONTENT, in.readAllBytes());
		}
		// The second request is answered from the cache
		try (InputStream in = repository.getArtifactData(id)) {
			assertArrayEquals(CONTENT, in.readAllBytes());
		}
		assertNotNull(repository.getArtifactPath(id));
		assertEquals(1, reads.get());
	}

	@Test
	void absentArtifactGivesNull() {
		WrappingRepository repository = new WrappingRepository(repository(id -> null), "test");
		ID id = features.getIDfromMavenCoordinates("tck:absent:1.0.0");

		assertNull(repository.getArtifactData(id));
		assertNull(repository.getArtifactPath(id));
	}

	@Test
	void failedCopyIsNotMistakenForTheArtifact() throws Exception {
		AtomicInteger reads = new AtomicInteger();
		Repository wrapped = repository(id -> {
			if (reads.incrementAndGet() == 1) {
				// Half of the artifact is read, and then the read fails
				return new InputStream() {
					private int count;

					@Override
					public int read() throws IOException {
						if (count++ < 3) {
							return 'a';
						}
						throw new IOException("The TCK read fails");
					}
				};
			}
			return new ByteArrayInputStream(CONTENT);
		});
		WrappingRepository repository = new WrappingRepository(wrapped, "test");
		ID id = features.getIDfromMavenCoordinates("tck:one:1.0.0");

		assertNull(repository.getArtifactPath(id));

		// The partial copy is not there, so the next request reads it again
		try (InputStream in = repository.getArtifactData(id)) {
			assertNotNull(in);
			assertArrayEquals(CONTENT, in.readAllBytes());
		}
		assertEquals(2, reads.get());
	}
}
