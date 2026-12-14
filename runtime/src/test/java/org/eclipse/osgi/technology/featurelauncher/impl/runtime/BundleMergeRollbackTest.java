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
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.framework.startlevel.FrameworkStartLevel;
import org.osgi.framework.wiring.BundleRevision;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;
import org.osgi.service.featurelauncher.runtime.InstalledBundle;
import org.osgi.service.featurelauncher.runtime.InstalledFeature;
import org.osgi.service.featurelauncher.runtime.MergeOperationType;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge.BundleMapping;

/**
 * Tests the operation that a bundle merge strategy is told, and that a failed
 * operation installs again a bundle that the strategy removed (160.5)
 */
public class BundleMergeRollbackTest {

	private static String feature(String id, String version) {
		return "{\"id\":\"" + id + "\",\"complete\":true,\"bundles\":[{\"id\":\"tck:bundle:" + version
				+ "\"},{\"id\":\"tck:other:" + version + "\"}]}";
	}

	private final List<String> installs = new ArrayList<>();
	private final List<Bundle> installed = new ArrayList<>();
	private FeatureRuntimeImpl runtime;
	private ArtifactRepository repository;

	@BeforeEach
	void setUp() throws Exception {
		BundleContext context = mock(BundleContext.class);
		when(context.getBundles()).thenReturn(new Bundle[0]);
		Bundle systemBundle = mock(Bundle.class);
		when(systemBundle.adapt(FrameworkStartLevel.class)).thenReturn(mock(FrameworkStartLevel.class));
		when(context.getBundle(0)).thenReturn(systemBundle);
		when(context.installBundle(any(), any())).thenAnswer(i -> {
			BundleStartLevel startLevel = mock(BundleStartLevel.class);
			when(startLevel.getStartLevel()).thenReturn(1);
			Bundle bundle = mock(Bundle.class);
			String location = i.getArgument(0);
			when(bundle.getSymbolicName()).thenReturn(location.replace(':', '.'));
			when(bundle.getState()).thenReturn(Bundle.ACTIVE);
			when(bundle.adapt(BundleStartLevel.class)).thenReturn(startLevel);
			when(bundle.adapt(BundleRevision.class)).thenReturn(mock(BundleRevision.class));
			installs.add(location);
			installed.add(bundle);
			return bundle;
		});
		repository = mock(ArtifactRepository.class);
		when(repository.getArtifact(any())).thenAnswer(i -> new ByteArrayInputStream(new byte[] { 1 }));
		FeatureRuntimeConfigurationManager configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of());
		runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null, configurations);
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());
	}


	@Test
	public void anUpdateTellsTheStrategyItIsAnUpdate() {
		runtime.install(new StringReader(feature("tck:first:1.0.0", "2.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).install();
		List<MergeOperationType> operations = new ArrayList<>();
		RuntimeBundleMerge strategy = (operation, f, t, e, d) -> {
			operations.add(operation);
			return Stream.of(new BundleMapping(t.getID(), List.of(f.getID())));
		};

		runtime.update(runtime.getInstalledFeatures().get(0).getFeature().getID(),
				new StringReader(feature("tck:first:2.0.0", "1.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).withBundleMerge(strategy).update();

		assertEquals(List.of(MergeOperationType.UPDATE, MergeOperationType.UPDATE), operations);
	}

	@Test
	public void aFailedOperationInstallsAgainABundleThatTheStrategyRemoved() throws Exception {
		InstalledFeature first = runtime.install(new StringReader(feature("tck:first:1.0.0", "2.0.0")))
				.useDefaultRepositories(false).addRepository("test", repository).install();
		Bundle original = bundleOf(first, "tck:bundle:2.0.0");
		RuntimeException failure = new RuntimeException("The strategy failed for the second bundle");
		RuntimeBundleMerge strategy = (operation, f, t, e, d) -> {
			if (t.getID().getArtifactId().equals("other")) {
				throw failure;
			}
			return Stream.of(new BundleMapping(t.getID(), List.of(f.getID())));
		};

		FeatureRuntimeException thrown = assertThrows(FeatureRuntimeException.class,
				() -> runtime.install(new StringReader(feature("tck:second:1.0.0", "1.0.0")))
						.useDefaultRepositories(false).addRepository("test", repository).withBundleMerge(strategy)
						.install());

		assertSame(failure, thrown.getCause());
		verify(original).uninstall();
		// installed, installed again, and the bundle of the failed operation
		assertEquals(2, installs.stream().filter(l -> l.startsWith("tck:bundle:2.0.0")).count());
		Bundle again = bundleOf(runtime.getInstalledFeatures().get(0), "tck:bundle:2.0.0");
		assertNotSame(original, again);
		assertEquals(1, runtime.getInstalledFeatures().size());
		verify(again).start();
	}

	private static Bundle bundleOf(InstalledFeature feature, String id) {
		for (InstalledBundle bundle : feature.getInstalledBundles()) {
			if (bundle.getBundleId().toString().startsWith(id)) {
				return bundle.getBundle();
			}
		}
		throw new AssertionError("No bundle " + id);
	}
}
