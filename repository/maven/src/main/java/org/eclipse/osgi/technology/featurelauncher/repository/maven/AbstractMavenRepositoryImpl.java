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

import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_NAME;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_RELEASES_ENABLED;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_SNAPSHOTS_ENABLED;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.apache.maven.internal.impl.resolver.MavenSessionBuilderSupplier;
import org.eclipse.aether.DefaultRepositorySystemSession;
import org.eclipse.aether.RepositorySystem;
import org.eclipse.aether.RepositorySystemSession;
import org.eclipse.aether.RepositorySystemSession.CloseableSession;
import org.eclipse.aether.artifact.Artifact;
import org.eclipse.aether.artifact.DefaultArtifact;
import org.eclipse.aether.repository.LocalRepository;
import org.eclipse.aether.repository.LocalRepositoryManager;
import org.eclipse.aether.resolution.ArtifactRequest;
import org.eclipse.aether.resolution.ArtifactResolutionException;
import org.eclipse.aether.transfer.ArtifactNotFoundException;
import org.eclipse.aether.resolution.ArtifactResult;
import org.eclipse.aether.spi.connector.transport.TransporterFactory;
import org.eclipse.aether.supplier.RepositorySystemSupplier;
import org.eclipse.aether.transport.file.FileTransporterFactory;
import org.eclipse.aether.transport.jdk.JdkTransporterFactory;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.FileSystemRepository;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.support.RepositoryProperties;
import org.osgi.service.feature.ID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 160.2.1.3 Remote Repositories
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Sep 15, 2024
 */
abstract class AbstractMavenRepositoryImpl implements FileSystemRepository {
	private static final Logger LOG = LoggerFactory.getLogger(AbstractMavenRepositoryImpl.class);

	// Maven resolves a timestamped snapshot such as 1.0.0-20261210.101010-1 as a snapshot
	private static final Pattern TIMESTAMPED_SNAPSHOT = Pattern.compile("-\\d{8}\\.\\d{6}-\\d+$");

	private final Map<String, Object> configurationProperties;
	private final String name;
	private final Path localRepositoryPath;
	private final boolean snapshotsEnabled;
	private final boolean releasesEnabled;

	public AbstractMavenRepositoryImpl(
			Path localRepositoryPath,
			Supplier<String> defaultNameSupplier,
			Map<String, Object> configurationProperties) {
			
		this.configurationProperties = new HashMap<>(configurationProperties);
		
		this.name = Optional.ofNullable(this.configurationProperties.get(ARTIFACT_REPOSITORY_NAME))
				.map(String::valueOf)
				.orElseGet(defaultNameSupplier);

		this.localRepositoryPath = localRepositoryPath;

		this.snapshotsEnabled = RepositoryProperties.isEnabled(this.configurationProperties,
				ARTIFACT_REPOSITORY_SNAPSHOTS_ENABLED);
		this.releasesEnabled = RepositoryProperties.isEnabled(this.configurationProperties,
				ARTIFACT_REPOSITORY_RELEASES_ENABLED);
	}

	public String getName() {
		return name;
	}
	
	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.repository.ArtifactRepository#getArtifact(org.osgi.service.feature.ID)
	 */
	@Override
	public InputStream getArtifactData(ID id) {
		Objects.requireNonNull(id, "ID cannot be null!");

		Path path = getArtifactPath(id);
		if (path != null) {
			File file = path.toFile();

			if (file.exists()) {
				try {
					return new FileInputStream(file);
				} catch (FileNotFoundException e) {
					LOG.error(String.format("Error getting artifact ID '%s'", id.toString()), e);
				}
			} else {
				LOG.warn(String.format("Artifact ID '%s' does not exist in this repository!", id.toString()));
			}
		}

		return null;
	}

	/* 
	 * (non-Javadoc)
	 * @see org.eclipse.osgi.technology.featurelauncher.impl.repository.EnhancedArtifactRepository#getArtifactPath(org.osgi.service.feature.ID)
	 */
	@Override
	public Path getArtifactPath(ID id) {
		Objects.requireNonNull(id, "ID cannot be null!");

		// 160.2.1.3: a repository that is not enabled for this kind of version does
		// not have the artifact
		if (isSnapshot(id) ? !snapshotsEnabled : !releasesEnabled) {
			return null;
		}

		try (RepositorySystem repositorySystem = newRepositorySystem();
				CloseableSession repositorySystemSession = newSession(repositorySystem)) {

			Artifact artifact = new DefaultArtifact(id.toString());

			ArtifactRequest artifactRequest = new ArtifactRequest();
			artifactRequest.setArtifact(artifact);
			decorateArtifactRequest(artifactRequest);

			ArtifactResult artifactResult = repositorySystem.resolveArtifact(repositorySystemSession, artifactRequest);

			if (artifactResult.isResolved() && !artifactResult.isMissing()) {
				return artifactResult.getArtifact().getPath();
			}

		} catch (ArtifactResolutionException e) {
			// 160.2.1.3: an artifact that is not there is null, but any other failure,
			// such as a server that cannot be reached, is an exception
			boolean failed = e.getResults().stream().flatMap(r -> r.getExceptions().stream())
					.anyMatch(x -> !(x instanceof ArtifactNotFoundException));
			if (failed) {
				throw new IllegalStateException(String.format("Unable to get artifact ID '%s' from repository '%s'",
						id.toString(), name), e);
			}
			LOG.warn("Unable to get artifact ID '{}': {}", id, e.getMessage());
		}

		return null;
	}

	/**
	 * A snapshot version ends with -SNAPSHOT, or is a timestamped snapshot such as
	 * 1.0.0-20261210.101010-1
	 */
	static boolean isSnapshot(ID id) {
		String version = id.getVersion();
		return version != null && (version.endsWith("-SNAPSHOT") || TIMESTAMPED_SNAPSHOT.matcher(version).find());
	}

	protected void decorateArtifactRequest(ArtifactRequest request) {
		
	}

	/* 
	 * (non-Javadoc)
	 * @see org.eclipse.osgi.technology.featurelauncher.impl.repository.FileSystemArtifactRepository#getLocalRepositoryPath()
	 */
	@Override
	public Path getLocalRepositoryPath() {
		return localRepositoryPath;
	}

	private RepositorySystem newRepositorySystem() {
		return new RepositorySystemSupplier() {

			@Override
			protected Map<String, TransporterFactory> createTransporterFactories() {
				HashMap<String, TransporterFactory> result = new HashMap<>();
		        result.put(FileTransporterFactory.NAME, new FileTransporterFactory());
		        result.put(
		                JdkTransporterFactory.NAME,
		                new JdkTransporterFactory(getChecksumExtractor(), getPathProcessor()));
		        return result;
			}
		}.get();
	}

	private CloseableSession newSession(RepositorySystem system) {
		RepositorySystemSession uninitializedSession = new DefaultRepositorySystemSession(h -> false);

		LocalRepository localRepository = new LocalRepository(localRepositoryPath);
		LocalRepositoryManager localRepositoryManager = system.newLocalRepositoryManager(uninitializedSession,
				localRepository);

		MavenSessionBuilderSupplier sessionBuilderSupplier = new MavenSessionBuilderSupplier(system);

		RepositorySystemSession.SessionBuilder sessionBuilder = sessionBuilderSupplier.get();
		sessionBuilder.setLocalRepositoryManager(localRepositoryManager);

		configureSession(sessionBuilder);

		return sessionBuilder.build();
	}

	/**
	 * Hook for subclasses to contribute additional session configuration (for
	 * example HTTP headers for authentication). The default implementation does
	 * nothing.
	 *
	 * @param sessionBuilder the session builder to configure
	 */
	protected void configureSession(RepositorySystemSession.SessionBuilder sessionBuilder) {
		// no-op by default
	}
}
