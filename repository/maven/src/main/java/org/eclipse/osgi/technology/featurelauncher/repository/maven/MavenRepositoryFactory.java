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
package org.eclipse.osgi.technology.featurelauncher.repository.maven;

import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.LOCAL_ARTIFACT_REPOSITORY_PATH;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.Objects;

import org.eclipse.osgi.technology.featurelauncher.repository.spi.Repository;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.support.RepositoryProperties;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 160.2.1 The Artifact Repository Factory
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Sep 15, 2024
 */
public class MavenRepositoryFactory implements RepositoryFactory {
	private static final Logger LOG = LoggerFactory.getLogger(MavenRepositoryFactory.class);
	
	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.repository.ArtifactRepositoryFactory#createRepository(java.nio.file.Path)
	 */
	@Override
	public Repository createRepository(Path path) {
		return createLocalRepository(path, Map.of());
	}
	
	private Repository createLocalRepository(Path path, Map<String, Object> configurationProperties) {
		Objects.requireNonNull(path, "Path cannot be null!");
		validateDirectory(path);
		return new LocalArtifactRepositoryImpl(path, configurationProperties);
		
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

		// Only the file, http and https schemes are supported (160.2).
		String scheme = uri.getScheme();
		if (!"file".equals(scheme) && !"http".equals(scheme) && !"https".equals(scheme)) {
			throw new IllegalArgumentException(
					String.format("Unsupported repository URI scheme '%s'; expected file, http or https", scheme));
		}

		RepositoryProperties.validate(configurationProperties);

		if(isLocalArtifactRepository(uri)) {
			LOG.debug("Creating local repository for URI {}", uri);
			return createLocalRepository(Paths.get(uri), configurationProperties);
		}
		
		Path localPath = null;
		if (configurationProperties.containsKey(LOCAL_ARTIFACT_REPOSITORY_PATH)) {
			localPath = Paths.get(String.valueOf(configurationProperties.get(LOCAL_ARTIFACT_REPOSITORY_PATH)));
			validateDirectory(localPath);
		}

		return new RemoteRepositoryImpl(uri, localPath, configurationProperties);
	}
	
	public static boolean isLocalArtifactRepository(URI uri) {
		return "file".equals(uri.getScheme());
	}
}
