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
package org.eclipse.osgi.technology.featurelauncher.impl.runtime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.StringReader;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.FeatureDecorationConstants;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Version;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.framework.startlevel.FrameworkStartLevel;
import org.osgi.service.cm.Configuration;
import org.osgi.service.feature.Feature;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;
import org.osgi.service.featurelauncher.runtime.InstalledConfiguration;
import org.osgi.service.featurelauncher.runtime.InstalledFeature;

/**
 * Tests that a Feature Runtime represents the Feature that the launcher of
 * the same implementation launched
 */
public class InitialLaunchTest {

	private static final String FEATURE = "{\"id\":\"tck:feature:1.0.0\",\"complete\":true,"
			+ "\"bundles\":[{\"id\":\"tck:bundle:1.0.0\"},{\"id\":\"tck:absent:1.0.0\"}],"
			+ "\"configurations\":{\"tck.pid\":{\"tck.key\":\"value\"}}}";

	private FeatureRuntimeImpl runtime(String launched) throws Exception {
		BundleStartLevel startLevel = mock(BundleStartLevel.class);
		when(startLevel.getStartLevel()).thenReturn(7);
		Bundle bundle = mock(Bundle.class);
		when(bundle.getSymbolicName()).thenReturn("tck.bundle");
		when(bundle.getVersion()).thenReturn(Version.parseVersion("1.0.0"));
		when(bundle.adapt(BundleStartLevel.class)).thenReturn(startLevel);

		BundleContext context = mock(BundleContext.class);
		when(context.getProperty(FeatureDecorationConstants.LAUNCHED_FEATURE_PROPERTY)).thenReturn(launched);
		when(context.getBundles()).thenReturn(new Bundle[] { bundle });
		Bundle systemBundle = mock(Bundle.class);
		FrameworkStartLevel frameworkStartLevel = mock(FrameworkStartLevel.class);
		when(frameworkStartLevel.getStartLevel()).thenReturn(1);
		when(systemBundle.adapt(FrameworkStartLevel.class)).thenReturn(frameworkStartLevel);
		when(context.getBundle(0)).thenReturn(systemBundle);
		// The launcher installs each bundle with its ID as the location
		when(context.getBundle("tck:bundle:1.0.0")).thenReturn(bundle);

		// The configuration of the launched Feature exists in Configuration Admin
		FeatureRuntimeConfigurationManager configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of("tck.pid", mock(Configuration.class)));

		FeatureRuntimeImpl runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null,
				configurations);
		// Declarative Services supplies the Feature Service after construction
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());
		return runtime;
	}

	@Test
	public void noFeatureIsRepresentedWhenNothingWasLaunched() throws Exception {
		assertTrue(runtime(null).getInstalledFeatures().isEmpty());
	}

	@Test
	public void theLaunchedFeatureIsInTheSnapshot() throws Exception {
		FeatureRuntimeImpl runtime = runtime(FEATURE);

		List<InstalledFeature> installed = runtime.getInstalledFeatures();
		assertEquals(1, installed.size());
		InstalledFeature launched = installed.get(0);
		assertTrue(launched.isInitialLaunch());
		assertFalse(launched.isDecorated());
		assertEquals("tck:feature:1.0.0", launched.getFeature().getID().toString());
		// Only the bundle that is in the framework is represented
		assertEquals(1, launched.getInstalledBundles().size());
		assertEquals("tck:bundle:1.0.0", launched.getInstalledBundles().get(0).getBundleId().toString());
		assertEquals(7, launched.getInstalledBundles().get(0).getStartLevel());
		// The configurations of the Feature are represented too
		assertEquals(1, launched.getInstalledConfigurations().size());
		InstalledConfiguration configuration = launched.getInstalledConfigurations().get(0);
		assertEquals("tck.pid", configuration.getPid());
		assertEquals(Map.of("tck.key", "value"), configuration.getProperties());
		assertEquals(List.of(launched.getFeature().getID()), configuration.getOwningFeatures());
	}

	@Test
	public void aFeatureCanShareABundleAndAConfigurationWithTheLaunchedFeature() throws Exception {
		FeatureRuntimeImpl runtime = runtime(FEATURE);

		runtime.install(new StringReader("{\"id\":\"tck:other:1.0.0\",\"complete\":true,"
				+ "\"bundles\":[{\"id\":\"tck:bundle:1.0.0\"}],"
				+ "\"configurations\":{\"tck.pid\":{\"tck.key\":\"other\"}}}")).useDefaultRepositories(false)
				.install();

		InstalledFeature launched = runtime.getInstalledFeatures().get(0);
		List<String> owners = List.of("tck:feature:1.0.0", "tck:other:1.0.0");
		assertEquals(owners, launched.getInstalledBundles().get(0).getOwningFeatures().stream()
				.map(Object::toString).toList());
		assertEquals(owners, launched.getInstalledConfigurations().get(0).getOwningFeatures().stream()
				.map(Object::toString).toList());
	}

	@Test
	public void theLaunchedFeatureCannotBeRemovedOrUpdated() throws Exception {
		FeatureRuntimeImpl runtime = runtime(FEATURE);
		Feature launched = runtime.getInstalledFeatures().get(0).getFeature();

		assertThrows(FeatureRuntimeException.class, () -> runtime.remove(launched.getID()));
		assertThrows(FeatureRuntimeException.class, () -> runtime.update(launched.getID(), launched));
		assertThrows(FeatureRuntimeException.class,
				() -> runtime.install(new StringReader(FEATURE)).useDefaultRepositories(false).install());
		assertSame(launched, runtime.getInstalledFeatures().get(0).getFeature());
	}
}
