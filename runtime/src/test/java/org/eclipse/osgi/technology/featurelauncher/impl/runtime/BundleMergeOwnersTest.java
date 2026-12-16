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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static java.util.stream.Collectors.toList;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.osgi.service.feature.ID;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.runtime.InstalledBundle;
import org.osgi.service.featurelauncher.runtime.InstalledFeature;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge.BundleMapping;

/**
 * Tests that the Features that a bundle merge strategy names as the owners of
 * a bundle own it, including the Features that are not being installed (160.5.6).
 */
public class BundleMergeOwnersTest {

	private static final ID FIRST = id("tck:first:1.0.0");
	private static final ID SECOND = id("tck:second:1.0.0");
	private static final ID OLD = id("tck:bundle:2.0.0");
	private static final ID NEW = id("tck:bundle:1.0.0");

	private static ID id(String gav) {
		return ServiceLoader.load(FeatureService.class).findFirst().get().getIDfromMavenCoordinates(gav);
	}

	private static String feature(String id, String version) {
		return "{\"id\":\"" + id + "\",\"complete\":true,\"bundles\":[{\"id\":\"tck:bundle:" + version + "\"}]}";
	}

	private final List<String> events = new ArrayList<>();
	private final Map<String, Bundle> bundles = new HashMap<>();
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
			doAnswer(u -> events.add("uninstall " + location)).when(bundle).uninstall();
			events.add("install " + location);
			bundles.put(location, bundle);
			return bundle;
		});
		repository = mock(ArtifactRepository.class);
		when(repository.getArtifact(any())).thenAnswer(i -> new ByteArrayInputStream(new byte[] { 1 }));
		FeatureRuntimeConfigurationManager configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of());
		runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null, configurations);
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());
		runtime.install(new StringReader(feature("tck:first:1.0.0", "2.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).install();
		events.clear();
	}

	private void installSecondWith(RuntimeBundleMerge strategy) {
		runtime.install(new StringReader(feature("tck:second:1.0.0", "1.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).withBundleMerge(strategy).install();
	}

	private InstalledFeature installed(ID featureId) {
		return runtime.getInstalledFeatures().stream().filter(f -> f.getFeature().getID().equals(featureId))
				.findFirst().orElseThrow(() -> new AssertionError("Not installed: " + featureId));
	}

	@Test
	public void aBundleThatReplacesAnotherIsOwnedByEveryFeatureThatTheMergeNames() {
		installSecondWith((o, f, t, e, d) -> Stream.of(new BundleMapping(t.getID(), List.of(FIRST, SECOND))));

		assertTrue(events.contains("uninstall tck:bundle:2.0.0"), events.toString());
		for (ID featureId : List.of(FIRST, SECOND)) {
			List<InstalledBundle> listed = installed(featureId).getInstalledBundles();
			assertEquals(List.of(NEW), listed.stream().map(InstalledBundle::getBundleId).collect(toList()),
					featureId.toString());
			assertEquals(Set.of(FIRST, SECOND), new HashSet<>(listed.get(0).getOwningFeatures()),
					featureId.toString());
			assertSame(bundles.get("tck:bundle:1.0.0"), listed.get(0).getBundle());
		}
	}

	@Test
	public void aFeatureThatTheMergeDoesNotNameIsNotGivenTheNewBundle() {
		installSecondWith((o, f, t, e, d) -> Stream.of(new BundleMapping(t.getID(), List.of(SECOND)),
				new BundleMapping(OLD, List.of(FIRST))));

		assertEquals(List.of(OLD),
				installed(FIRST).getInstalledBundles().stream().map(InstalledBundle::getBundleId).collect(toList()));
		assertEquals(List.of(NEW),
				installed(SECOND).getInstalledBundles().stream().map(InstalledBundle::getBundleId).collect(toList()));
	}
}
