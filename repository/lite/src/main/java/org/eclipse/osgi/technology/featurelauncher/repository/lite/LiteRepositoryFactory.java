/**
 * Copyright (c) 2024 Kentyou and others.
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

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Objects;

import org.eclipse.osgi.technology.featurelauncher.repository.spi.Repository;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.support.RepositoryProperties;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 160.2.1 The Artifact Repository Factory
 *
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Sep 15, 2024
 */
public class LiteRepositoryFactory implements RepositoryFactory {
	private static final Logger LOG = LoggerFactory.getLogger(LiteRepositoryFactory.class);
	
	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.repository.ArtifactRepositoryFactory#createRepository(java.nio.file.Path)
	 */
	@Override
	public Repository createRepository(Path path) {
		return createRepository(path, Map.of());
	}

	private Repository createRepository(Path path, Map<String, Object> configurationProperties) {
		Objects.requireNonNull(path, "Path cannot be null!");
		validateDirectory(path);
		RepositoryProperties.validate(configurationProperties);
		return new LiteRepositoryImpl(path, configurationProperties);
	}

	private static void validateDirectory(Path path) {
		if(!Files.isDirectory(path)) {
			throw new IllegalArgumentException("The repository directory " + path + " does not exist");
		}
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.repository.ArtifactRepositoryFactory#createRepository(java.net.URI, java.util.Map)
	 */
	@Override
	public Repository createRepository(URI uri, Map<String, Object> configurationProperties) {
		Objects.requireNonNull(uri, "URI cannot be null!");
		Objects.requireNonNull(configurationProperties, "Configuration properties cannot be null!");

		if(isLocalArtifactRepository(uri)) {
			LOG.debug("Creating local repository for URI {}", uri);
			return createRepository(Path.of(uri), configurationProperties);
		}

		// Only the file, http and https schemes are supported (160.2).
		String scheme = uri.getScheme();
		if (!"http".equals(scheme) && !"https".equals(scheme)) {
			throw new IllegalArgumentException(
					String.format("Unsupported repository URI scheme '%s'; expected file, http or https", scheme));
		}

		LOG.debug("Creating remote repository for URI {}", uri);
		Object local = configurationProperties.get(RepositoryConstants.LOCAL_ARTIFACT_REPOSITORY_PATH);
		return new LiteRemoteRepositoryImpl(uri, local == null ? null : Path.of(String.valueOf(local)),
				configurationProperties);
	}

	public static boolean isLocalArtifactRepository(URI uri) {
		return "file".equals(uri.getScheme());
	}
}
