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
package org.eclipse.osgi.technology.featurelauncher.launch.secondstage;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;

import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.DecorationContext;
import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.LaunchFrameworkFeatureExtensionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleException;
import org.osgi.framework.launch.Framework;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.framework.startlevel.FrameworkStartLevel;
import org.osgi.framework.launch.FrameworkFactory;
import org.osgi.service.feature.Feature;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.LaunchException;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;

/**
 * Tests the handling of a failed launch using mock frameworks, so that no real
 * OSGi framework is needed
 */
public class SecondStageLauncherImplTest {

	private static final String	FEATURE_JSON	= "{\"id\":\"test:feature:1.0.0\","
			+ "\"bundles\":[{\"id\":\"test:missing:1.0.0\"}]}";

	private Framework			framework;
	private BundleContext		context;
	private FrameworkFactory	factory;

	@BeforeEach
	void setUp() {
		framework = mock(Framework.class);
		context = mock(BundleContext.class);
		factory = mock(FrameworkFactory.class);

		when(framework.getBundleContext()).thenReturn(context);
		when(context.getBundles()).thenReturn(new Bundle[0]);
		when(factory.newFramework(any())).thenReturn(framework);
	}

	@Test
	void bundleThatCannotBeLocatedFailsTheLaunchAndStopsTheFramework() throws Exception {
		// No repository can supply the bundle
		ArtifactRepository empty = id -> null;

		LaunchException failure = assertThrows(LaunchException.class, () -> launch(empty));

		assertTrue(failure.getMessage().contains("test:missing:1.0.0"), failure.getMessage());
		verify(context, never()).installBundle(anyString(), any(InputStream.class));
		verify(framework, never()).start();
		verify(framework).stop();
	}

	@Test
	void bundleThatCannotBeInstalledFailsTheLaunchAndStopsTheFramework() throws Exception {
		// The bundle is found, so this checks the cleanup for another failure
		ArtifactRepository supplies = id -> new ByteArrayInputStream(new byte[] {
				1
		});
		BundleException cause = new BundleException("Install failed for the test");
		when(context.installBundle(anyString(), any(InputStream.class))).thenThrow(cause);

		LaunchException failure = assertThrows(LaunchException.class, () -> launch(supplies));

		assertInstanceOf(BundleException.class, failure.getCause());
		verify(framework, never()).start();
		verify(framework).stop();
	}

	@Test
	void failedLaunchDeletesStorageThatMayBeCleaned(@TempDir Path parent) throws Exception {
		Path storage = Files.createDirectory(parent.resolve("storage"));
		Files.createFile(storage.resolve("left-over"));

		assertThrows(LaunchException.class, () -> launch(id -> null,
				Map.of("org.osgi.framework.storage", storage.toString(),
						"org.osgi.framework.storage.clean", "onFirstInit")));

		assertFalse(Files.exists(storage));
	}

	@Test
	void failedLaunchKeepsStorageThatMustNotBeCleaned(@TempDir Path parent) throws Exception {
		Path storage = Files.createDirectory(parent.resolve("storage"));

		assertThrows(LaunchException.class,
				() -> launch(id -> null, Map.of("org.osgi.framework.storage", storage.toString())));

		assertTrue(Files.exists(storage));
	}

	@Test
	void frameworkThatCannotBeInitializedIsStopped() throws Exception {
		org.mockito.Mockito.doThrow(new BundleException("Init failed for the test")).when(framework).init();

		assertThrows(LaunchException.class, () -> launch(id -> null));

		verify(framework).stop();
	}

	@Test
	void duplicateWithoutMetadataIsLoweredToTheDefaultStartLevel() throws Exception {
		BundleStartLevel level = duplicateAtStartLevel(5, 3);

		launchDuplicate("{\"id\":\"test:dup:1.0.0\"}");

		verify(level).setStartLevel(3);
	}

	@Test
	void duplicateIsNotRaisedByItsStartLevel() throws Exception {
		BundleStartLevel level = duplicateAtStartLevel(5, 3);

		launchDuplicate("{\"id\":\"test:dup:1.0.0\",\"bundleStartLevel\":7}");

		verify(level, never()).setStartLevel(org.mockito.ArgumentMatchers.anyInt());
	}

	@Test
	void duplicateIsLoweredToItsStartLevelMetadata() throws Exception {
		BundleStartLevel level = duplicateAtStartLevel(5, 3);

		launchDuplicate("{\"id\":\"test:dup:1.0.0\",\"bundleStartLevel\":2}");

		verify(level, times(1)).setStartLevel(2);
	}

	/** A bundle that was installed before the launch, and is found by the framework to be a duplicate */
	private BundleStartLevel duplicateAtStartLevel(int current, int initial) throws Exception {
		Bundle existing = mock(Bundle.class);
		Bundle system = mock(Bundle.class);
		BundleStartLevel level = mock(BundleStartLevel.class);
		FrameworkStartLevel frameworkLevel = mock(FrameworkStartLevel.class);

		when(level.getStartLevel()).thenReturn(current);
		when(frameworkLevel.getInitialBundleStartLevel()).thenReturn(initial);
		when(existing.adapt(BundleStartLevel.class)).thenReturn(level);
		when(system.adapt(FrameworkStartLevel.class)).thenReturn(frameworkLevel);
		when(context.getBundle(0)).thenReturn(system);
		when(context.getBundles()).thenReturn(new Bundle[] {
				existing
		});
		when(context.installBundle(anyString(), any(InputStream.class))).thenReturn(existing);
		return level;
	}

	private void launchDuplicate(String bundle) throws IOException {
		Feature feature = ServiceLoader.load(FeatureService.class).findFirst().orElseThrow()
				.readFeature(new StringReader("{\"id\":\"test:feature:1.0.0\",\"bundles\":[" + bundle + "]}"));

		ArtifactRepository supplies = id -> new ByteArrayInputStream(new byte[] {
				1
		});
		try {
			new SecondStageLauncherImpl().launchFramework(feature,
					new DecorationContext<>(new LaunchFrameworkFeatureExtensionHandler()), List.of(supplies),
					Optional.of(factory), Map.of(), Map.of(), Map.of());
		} catch (RuntimeException e) {
			// The mock framework cannot be resolved, and the start levels are set before that
		}
	}

	private void launch(ArtifactRepository repository) throws IOException {
		launch(repository, Map.of());
	}

	private void launch(ArtifactRepository repository, Map<String, String> frameworkProperties)
			throws IOException {
		Feature feature = ServiceLoader.load(FeatureService.class).findFirst().orElseThrow()
				.readFeature(new StringReader(FEATURE_JSON));

		new SecondStageLauncherImpl().launchFramework(feature,
				new DecorationContext<>(new LaunchFrameworkFeatureExtensionHandler()), List.of(repository),
				Optional.of(factory), Map.of(), Map.of(), frameworkProperties);
	}
}
