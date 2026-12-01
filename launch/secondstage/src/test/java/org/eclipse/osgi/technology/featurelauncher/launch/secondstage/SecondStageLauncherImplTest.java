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
package org.eclipse.osgi.technology.featurelauncher.launch.secondstage;

import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;

import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.DecorationContext;
import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.LaunchFrameworkFeatureExtensionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleException;
import org.osgi.framework.launch.Framework;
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

	private void launch(ArtifactRepository repository) throws IOException {
		Feature feature = ServiceLoader.load(FeatureService.class).findFirst().orElseThrow()
				.readFeature(new StringReader(FEATURE_JSON));

		new SecondStageLauncherImpl().launchFramework(feature,
				new DecorationContext<>(new LaunchFrameworkFeatureExtensionHandler()), List.of(repository),
				Optional.of(factory), Map.of(), Map.of(), Map.of());
	}
}
