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
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Version;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.framework.startlevel.FrameworkStartLevel;
import org.osgi.framework.wiring.BundleRevision;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.feature.ID;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.runtime.InstalledBundle;
import org.osgi.service.featurelauncher.runtime.RuntimeMerges;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge.BundleMapping;

/**
 * Tests that a Feature adopts the existing bundles that a merge maps to it, and
 * not the other bundles that the merge returns unchanged.
 */
public class AdoptedBundlesTest {

	private static final ID FIRST = id("tck:first:1.0.0");
	private static final ID SECOND = id("tck:second:1.0.0");
	private static final ID OLD = id("tck:bundle:2.0.0");
	private static final ID NEW = id("tck:bundle:2.1.0");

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
		setUpAgain();
	}

	private void setUpAgain() throws Exception {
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
			when(bundle.getVersion()).thenReturn(Version.parseVersion(location.substring(location.lastIndexOf(':') + 1)));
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

	private static final ID THIRD = id("tck:third:1.0.0");

	private void installSecondAsANewBundle() {
		// A higher minor version is installed next to the first
		runtime.install(new StringReader(feature("tck:second:1.0.0", "2.1.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).withBundleMerge(RuntimeMerges.preferExistingBundles()).install();
	}

	@Test
	public void aFeatureOnlyAdoptsTheBundlesThatTheMergeMapsToIt() {
		installSecondAsANewBundle();
		assertTrue(events.contains("install tck:bundle:2.1.0"), events.toString());

		// Both are overlapping, and the merge keeps both as they are but
		// gives the new Feature the highest only
		runtime.install(new StringReader(feature("tck:third:1.0.0", "2.0.5"))).useDefaultRepositories(false)
				.addRepository("test", repository).withBundleMerge((o, f, t, e, d) -> e.stream()
						.map(i -> new BundleMapping(i.getBundleId(), i.getBundleId().equals(NEW) ? Stream.concat(
								i.getOwningFeatures().stream(), Stream.of(f.getID())).collect(Collectors.toList())
								: i.getOwningFeatures()))
						.filter(m -> !m.owningFeatures.isEmpty()))
				.install();

		assertFalse(events.contains("install tck:bundle:2.0.5"), events.toString());
		List<ID> adopted = runtime.getInstalledFeatures().stream().filter(f -> f.getFeature().getID().equals(THIRD))
				.flatMap(f -> f.getInstalledBundles().stream()).map(InstalledBundle::getBundleId)
				.collect(Collectors.toList());
		assertEquals(List.of(NEW), adopted);
		runtime.getInstalledFeatures().stream().flatMap(f -> f.getInstalledBundles().stream())
				.filter(ib -> ib.getBundleId().equals(OLD))
				.forEach(ib -> assertFalse(ib.getOwningFeatures().contains(THIRD), ib.getOwningFeatures().toString()));
	}
}
