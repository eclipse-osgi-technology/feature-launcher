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
import org.osgi.service.feature.ID;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;
import org.osgi.service.featurelauncher.runtime.InstalledBundle;
import org.osgi.service.featurelauncher.runtime.InstalledFeature;
import org.osgi.service.featurelauncher.runtime.MergeOperationType;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge.BundleMapping;

/**
 * Tests that the bundles of a Feature that is updated to one with the same id
 * take part in the bundle merge and stay installed until the new bundles are
 * installed (160.5).
 */
public class SameIdUpdateTest {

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
		runtime.install(new StringReader("{\"id\":\"tck:first:1.0.0\",\"complete\":true,\"bundles\":["
				+ "{\"id\":\"tck:bundle:2.0.0\"},{\"id\":\"tck:other:2.0.0\"}]}")).useDefaultRepositories(false)
				.addRepository("test", repository).install();
		events.clear();
	}

	private void update(RuntimeBundleMerge strategy) {
		runtime.update(FIRST, new StringReader(feature("tck:first:1.0.0", "1.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).withBundleMerge(strategy).update();
	}

	private int indexOf(String event) {
		for (int i = 0; i < events.size(); i++) {
			if (events.get(i).startsWith(event)) {
				return i;
			}
		}
		throw new AssertionError("No event " + event + " in " + events);
	}

	@Test
	public void theMergeIsGivenTheReplacedBundleWithNoOwners() {
		List<MergeOperationType> operations = new ArrayList<>();
		List<ID> installed = new ArrayList<>();
		List<ID> owners = new ArrayList<>();
		List<Object> existing = new ArrayList<>();

		update((o, f, t, e, d) -> {
			operations.add(o);
			e.forEach(i -> {
				installed.add(i.getBundleId());
				owners.addAll(i.getOwningFeatures());
			});
			existing.addAll(d);
			return Stream.of(new BundleMapping(t.getID(), List.of(FIRST)));
		});

		assertEquals(List.of(MergeOperationType.UPDATE), operations);
		assertEquals(List.of(OLD), installed);
		assertTrue(owners.isEmpty(), owners.toString());
		assertTrue(existing.isEmpty(), existing.toString());
	}

	@Test
	public void theNewBundleIsInstalledBeforeTheReplacedBundlesAreUninstalled() {
		update((o, f, t, e, d) -> Stream.of(new BundleMapping(t.getID(), List.of(FIRST))));

		assertTrue(indexOf("uninstall tck:bundle:2.0.0") > indexOf("install tck:bundle:1.0.0"), events.toString());
		assertTrue(events.contains("uninstall tck:other:2.0.0"), events.toString());
		assertEquals(List.of(NEW), runtime.getInstalledFeatures().get(0).getInstalledBundles().stream()
				.map(InstalledBundle::getBundleId).collect(toList()));
	}

	@Test
	public void theMergeCanKeepTheReplacedBundle() throws Exception {
		Bundle original = bundles.get("tck:bundle:2.0.0");

		update((o, f, t, e, d) -> Stream.of(new BundleMapping(OLD, List.of(FIRST))));

		assertFalse(events.contains("install tck:bundle:1.0.0"), events.toString());
		verify(original, never()).uninstall();
		assertEquals(1, runtime.getInstalledFeatures().size());
		InstalledBundle kept = runtime.getInstalledFeatures().get(0).getInstalledBundles().get(0);
		assertSame(original, kept.getBundle());
		assertEquals(List.of(FIRST), kept.getOwningFeatures());
	}

	@Test
	public void aBundleThatTheNewFeatureAlsoHasIsNotUninstalled() throws Exception {
		Bundle other = bundles.get("tck:other:2.0.0");

		runtime.update(FIRST, new StringReader("{\"id\":\"tck:first:1.0.0\",\"complete\":true,\"bundles\":["
				+ "{\"id\":\"tck:bundle:1.0.0\"},{\"id\":\"tck:other:2.0.0\"}]}")).useDefaultRepositories(false)
				.addRepository("test", repository)
				.withBundleMerge((o, f, t, e, d) -> Stream.of(new BundleMapping(t.getID(), List.of(FIRST)))).update();

		verify(other, never()).uninstall();
		assertTrue(events.contains("uninstall tck:bundle:2.0.0"), events.toString());
	}

	@Test
	public void aMergeThatFailsLeavesTheReplacedFeatureInstalled() throws Exception {
		RuntimeException failure = new RuntimeException("The merge failed");
		Bundle original = bundles.get("tck:bundle:2.0.0");
		Bundle other = bundles.get("tck:other:2.0.0");
		InstalledFeature before = runtime.getInstalledFeatures().get(0);

		FeatureRuntimeException thrown = assertThrows(FeatureRuntimeException.class, () -> update((o, f, t, e, d) -> {
			throw failure;
		}));

		assertSame(failure, thrown.getCause());
		verify(original, never()).uninstall();
		verify(other, never()).uninstall();
		assertEquals(List.of(before), runtime.getInstalledFeatures());
		assertEquals(List.of(OLD, id("tck:other:2.0.0")), runtime.getInstalledFeatures().get(0).getInstalledBundles()
				.stream().map(InstalledBundle::getBundleId).collect(toList()));
	}

	@Test
	public void aFeatureThatWasRestoredCanBeUpdatedAgain() throws Exception {
		assertThrows(FeatureRuntimeException.class, () -> update((o, f, t, e, d) -> {
			throw new RuntimeException("The merge failed");
		}));

		update((o, f, t, e, d) -> Stream.of(new BundleMapping(t.getID(), List.of(FIRST))));

		assertEquals(1, runtime.getInstalledFeatures().size());
		assertEquals(List.of(NEW), runtime.getInstalledFeatures().get(0).getInstalledBundles().stream()
				.map(InstalledBundle::getBundleId).collect(toList()));
		assertTrue(events.contains("uninstall tck:bundle:2.0.0"), events.toString());
	}
}
