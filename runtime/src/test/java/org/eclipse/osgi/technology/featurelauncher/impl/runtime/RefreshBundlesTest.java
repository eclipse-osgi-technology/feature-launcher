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
import static java.util.stream.Collectors.toList;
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
import org.osgi.framework.Version;
import org.osgi.framework.FrameworkEvent;
import org.osgi.framework.FrameworkListener;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.framework.startlevel.FrameworkStartLevel;
import org.osgi.framework.wiring.BundleRevision;
import org.osgi.framework.wiring.FrameworkWiring;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.feature.ID;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;
import org.osgi.service.featurelauncher.runtime.InstalledBundle;
import org.osgi.service.featurelauncher.runtime.MergeOperationType;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge.BundleMapping;

/**
 * Tests that the Feature Runtime refreshes the framework wiring, passing the
 * bundles that it has uninstalled, once an operation has uninstalled them (160.5).
 */
public class RefreshBundlesTest {

	private static final ID FIRST = id("tck:first:1.0.0");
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
	private final List<List<Bundle>> refreshed = new ArrayList<>();
	private volatile boolean failRefresh;
	private FeatureRuntimeImpl runtime;
	private ArtifactRepository repository;

	@BeforeEach
	void setUp() throws Exception {
		BundleContext context = mock(BundleContext.class);
		when(context.getBundles()).thenReturn(new Bundle[0]);
		Bundle systemBundle = mock(Bundle.class);
		when(systemBundle.adapt(FrameworkStartLevel.class)).thenReturn(mock(FrameworkStartLevel.class));
		FrameworkWiring wiring = mock(FrameworkWiring.class);
		doAnswer(i -> {
			if (failRefresh) {
				throw new IllegalStateException("The framework has stopped");
			}
			events.add("refresh");
			refreshed.add(new ArrayList<Bundle>(i.<java.util.Collection<Bundle>> getArgument(0)));
			FrameworkListener listener = i.getArgument(1);
			listener.frameworkEvent(new FrameworkEvent(FrameworkEvent.PACKAGES_REFRESHED, systemBundle, null));
			return null;
		}).when(wiring).refreshBundles(any(), any(FrameworkListener[].class));
		when(systemBundle.adapt(FrameworkWiring.class)).thenReturn(wiring);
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
		runtime.install(new StringReader("{\"id\":\"tck:first:1.0.0\",\"complete\":true,\"bundles\":["
				+ "{\"id\":\"tck:bundle:2.0.0\"},{\"id\":\"tck:other:2.0.0\"}]}")).useDefaultRepositories(false)
				.addRepository("test", repository).install();
		events.clear();
		refreshed.clear();
	}

	@Test
	public void removingAFeatureRefreshesTheBundlesItUninstalledAfterUninstallingThemAll() {
		runtime.remove(FIRST);

		assertEquals(1, refreshed.size(), events.toString());
		assertEquals(List.of(bundles.get("tck:other:2.0.0"), bundles.get("tck:bundle:2.0.0")), refreshed.get(0));
		assertEquals("refresh", events.get(events.size() - 1), events.toString());
		assertEquals(2, events.stream().filter(e -> e.startsWith("uninstall")).count(), events.toString());
	}

	@Test
	public void anInstallThatUninstallsNothingDoesNotRefresh() {
		runtime.install(new StringReader(feature("tck:second:1.0.0", "3.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).install();

		assertTrue(refreshed.isEmpty(), events.toString());
	}

	@Test
	public void anUpdateRefreshesTheBundlesOfTheReplacedFeatureAndTheOnesThatAMergeRemoved() {
		runtime.update(FIRST, new StringReader(feature("tck:first:1.0.0", "1.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository)
				.withBundleMerge((o, f, t, e, d) -> Stream.of(new BundleMapping(t.getID(), List.of(FIRST)))).update();

		assertEquals(1, refreshed.size(), events.toString());
		assertEquals(Set.of(bundles.get("tck:bundle:2.0.0"), bundles.get("tck:other:2.0.0")),
				new HashSet<>(refreshed.get(0)));
		assertTrue(events.indexOf("refresh") > events.indexOf("uninstall tck:bundle:2.0.0"), events.toString());
	}

	@Test
	public void aFailedOperationThatUninstalledNothingDoesNotRefresh() {
		assertThrows(FeatureRuntimeException.class,
				() -> runtime.install(new StringReader(feature("tck:second:1.0.0", "3.0.0"))).useDefaultRepositories(false)
						.addRepository("test", repository).withBundleMerge((o, f, t, e, d) -> {
							throw new RuntimeException("fail");
						}).install());

		assertTrue(refreshed.isEmpty(), events.toString());
	}

	@Test
	public void aFailedRefreshDoesNotFailTheOperation() {
		failRefresh = true;

		runtime.remove(FIRST);

		assertEquals(0, runtime.getInstalledFeatures().size());
		assertTrue(refreshed.isEmpty(), events.toString());
	}
}
