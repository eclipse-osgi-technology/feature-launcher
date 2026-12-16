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
import static org.junit.jupiter.api.Assertions.assertThrows;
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
import java.util.Collections;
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
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge.BundleMapping;

/**
 * Tests that the result of a bundle merge strategy is checked against the
 * rules of {@link RuntimeBundleMerge} (160.5.6), and that an invalid result
 * fails the operation before it has changed anything.
 */
public class BundleMergeResultTest {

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

	private void assertFailsAndChangesNothing(RuntimeBundleMerge strategy) {
		FeatureRuntimeException thrown = assertThrows(FeatureRuntimeException.class, () -> installSecondWith(strategy));

		assertTrue(thrown.getMessage().contains("invalid result"), thrown.getMessage());
		assertEquals(1, runtime.getInstalledFeatures().size());
		assertEquals(FIRST, runtime.getInstalledFeatures().get(0).getFeature().getID());
		assertTrue(events.isEmpty(), events.toString());
		try {
			verify(bundles.get("tck:bundle:2.0.0"), never()).uninstall();
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	@Test
	public void aMappingToABundleThatIsNeitherInstalledNorMergedFailsTheOperation() {
		assertFailsAndChangesNothing((o, f, t, e, d) -> Stream
				.of(new BundleMapping(id("tck:unknown:1.0.0"), List.of(FIRST, SECOND))));
	}

	@Test
	public void mappingsThatLeaveOutTheFeatureBeingInstalledFailTheOperation() {
		assertFailsAndChangesNothing((o, f, t, e, d) -> Stream.of(new BundleMapping(OLD, List.of(FIRST))));
	}

	@Test
	public void mappingsThatLeaveOutAnExistingFeatureFailTheOperation() {
		assertFailsAndChangesNothing((o, f, t, e, d) -> Stream.of(new BundleMapping(NEW, List.of(SECOND))));
	}

	@Test
	public void aMappingWithNoOwnersFailsTheOperation() {
		assertFailsAndChangesNothing(
				(o, f, t, e, d) -> Stream.of(new BundleMapping(OLD, Collections.emptyList())));
	}

	@Test
	public void aMappingWithNullFieldsFailsTheOperation() {
		assertFailsAndChangesNothing((o, f, t, e, d) -> Stream.of(new BundleMapping(null, List.of(FIRST, SECOND))));
	}

	@Test
	public void aNullMappingFailsTheOperation() {
		assertFailsAndChangesNothing((o, f, t, e, d) -> Stream.of((BundleMapping) null));
	}

	@Test
	public void aMappingThatNamesEveryFeatureAndAKnownBundleIsAccepted() {
		installSecondWith((o, f, t, e, d) -> Stream.of(new BundleMapping(OLD, List.of(FIRST, SECOND))));

		assertEquals(2, runtime.getInstalledFeatures().size());
		assertFalse(events.contains("install tck:bundle:1.0.0"), events.toString());
	}
}
