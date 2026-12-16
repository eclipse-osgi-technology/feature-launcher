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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import org.osgi.framework.ServiceRegistration;
import org.osgi.framework.hooks.resolver.ResolverHook;
import org.osgi.framework.hooks.resolver.ResolverHookFactory;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.framework.startlevel.FrameworkStartLevel;
import org.osgi.framework.wiring.BundleCapability;
import org.osgi.framework.wiring.BundleRequirement;
import org.osgi.framework.wiring.BundleRevision;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;
import org.osgi.service.featurelauncher.runtime.InstalledFeature;
import org.osgi.service.featurelauncher.runtime.MergeOperationType;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge.BundleMapping;

/**
 * Tests the operation that a bundle merge strategy is told, and that the
 * bundles that an operation is going to remove stay installed until it has
 * succeeded, and cannot provide capabilities to the bundles that it installs
 * (160.5).
 */
public class BundleMergeRollbackTest {

	private static String feature(String id, String version) {
		return "{\"id\":\"" + id + "\",\"complete\":true,\"bundles\":[{\"id\":\"tck:bundle:" + version
				+ "\"},{\"id\":\"tck:other:" + version + "\"}]}";
	}

	private final List<String> events = new ArrayList<>();
	private final Map<String, Bundle> bundles = new HashMap<>();
	private final List<ResolverHookFactory> hooks = new ArrayList<>();
	private final ServiceRegistration<ResolverHookFactory> registration = mock(ServiceRegistration.class);
	private FeatureRuntimeImpl runtime;
	private ArtifactRepository repository;

	@BeforeEach
	void setUp() throws Exception {
		BundleContext context = mock(BundleContext.class);
		when(context.getBundles()).thenReturn(new Bundle[0]);
		Bundle systemBundle = mock(Bundle.class);
		when(systemBundle.adapt(FrameworkStartLevel.class)).thenReturn(mock(FrameworkStartLevel.class));
		when(context.getBundle(0)).thenReturn(systemBundle);
		when(context.registerService(eq(ResolverHookFactory.class), any(ResolverHookFactory.class), any()))
				.thenAnswer(i -> {
					hooks.add(i.getArgument(1));
					return registration;
				});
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
	}

	private Bundle bundle(String idPrefix) {
		return bundles.entrySet().stream().filter(e -> e.getKey().startsWith(idPrefix)).map(Map.Entry::getValue)
				.findFirst().orElseThrow(() -> new AssertionError("No bundle " + idPrefix));
	}

	private InstalledFeature installFirst() {
		return runtime.install(new StringReader(feature("tck:first:1.0.0", "2.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).install();
	}

	/**
	 * Keeps nothing that is installed: the new bundle replaces the old one, and
	 * is owned by the Feature and by the others that take part in the merge
	 */
	private static Stream<BundleMapping> replace(org.osgi.service.feature.FeatureBundle toMerge,
			org.osgi.service.feature.Feature feature, List<RuntimeBundleMerge.FeatureBundleDefinition> existing) {
		List<org.osgi.service.feature.ID> owners = new ArrayList<>();
		existing.forEach(d -> owners.add(d.getFeature().getID()));
		owners.add(feature.getID());
		return Stream.of(new BundleMapping(toMerge.getID(), owners));
	}

	@Test
	public void anUpdateTellsTheStrategyItIsAnUpdate() {
		installFirst();
		List<MergeOperationType> operations = new ArrayList<>();
		RuntimeBundleMerge strategy = (operation, f, t, e, d) -> {
			operations.add(operation);
			return replace(t, f, d);
		};

		runtime.update(runtime.getInstalledFeatures().get(0).getFeature().getID(),
				new StringReader(feature("tck:first:2.0.0", "1.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).withBundleMerge(strategy).update();

		assertEquals(List.of(MergeOperationType.UPDATE, MergeOperationType.UPDATE), operations);
	}

	@Test
	public void aFailedOperationLeavesABundleThatTheStrategyRemovedInstalled() throws Exception {
		InstalledFeature first = installFirst();
		Bundle original = bundle("tck:bundle:2.0.0");
		RuntimeException failure = new RuntimeException("The strategy failed for the second bundle");
		RuntimeBundleMerge strategy = (operation, f, t, e, d) -> {
			if (t.getID().getArtifactId().equals("other")) {
				throw failure;
			}
			return replace(t, f, d);
		};

		FeatureRuntimeException thrown = assertThrows(FeatureRuntimeException.class,
				() -> runtime.install(new StringReader(feature("tck:second:1.0.0", "1.0.0")))
						.useDefaultRepositories(false).addRepository("test", repository).withBundleMerge(strategy)
						.install());

		assertSame(failure, thrown.getCause());
		verify(original, never()).uninstall();
		assertEquals(1, events.stream().filter(l -> l.startsWith("install tck:bundle:2.0.0")).count());
		assertEquals(1, runtime.getInstalledFeatures().size());
		assertSame(original, first.getInstalledBundles().get(0).getBundle());
		verify(registration).unregister();
	}

	@Test
	public void aSuccessfulOperationUninstallsABundleThatTheStrategyRemovedAfterTheInstalls() {
		installFirst();
		Bundle original = bundle("tck:bundle:2.0.0");

		runtime.install(new StringReader(feature("tck:second:1.0.0", "1.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).withBundleMerge((o, f, t, e, d) -> replace(t, f, d)).install();

		int uninstall = indexOf("uninstall tck:bundle:2.0.0");
		assertTrue(uninstall > indexOf("install tck:bundle:1.0.0"), events.toString());
		assertTrue(uninstall > indexOf("install tck:other:1.0.0"), events.toString());
		verify(registration).unregister();
	}

	@Test
	public void aBundleThatAMergeRemovedProvidesNothingToTheBundlesTheOperationInstalled() {
		installFirst();
		Bundle original = bundle("tck:bundle:2.0.0");
		Bundle other = bundle("tck:other:2.0.0");

		runtime.install(new StringReader(feature("tck:second:1.0.0", "1.0.0"))).useDefaultRepositories(false)
				.addRepository("test", repository).withBundleMerge((o, f, t, e, d) -> replace(t, f, d)).install();

		assertEquals(1, hooks.size());
		assertEquals(List.of(), providers(bundle("tck:bundle:1.0.0"), original, other));
	}

	@Test
	public void theBundlesThatAMergeRemovesAreHiddenBeforeTheFirstBundleIsInstalled() throws Exception {
		installFirst();
		Bundle original = bundle("tck:bundle:2.0.0");
		List<Boolean> hiddenAtTheFirstInstall = new ArrayList<>();
		when(repository.getArtifact(any())).thenAnswer(i -> {
			if (hiddenAtTheFirstInstall.isEmpty()) {
				// The consumer is listed before the bundle that replaces the old one
				hiddenAtTheFirstInstall.add(!hooks.isEmpty() && ((PendingRemovalResolverHook) hooks.get(0))
						.contains(original));
			}
			return new ByteArrayInputStream(new byte[] { 1 });
		});

		runtime.install(new StringReader("{\"id\":\"tck:second:1.0.0\",\"complete\":true,\"bundles\":["
				+ "{\"id\":\"tck:other:1.0.0\"},{\"id\":\"tck:bundle:1.0.0\"}]}"))
				.useDefaultRepositories(false).addRepository("test", repository)
				.withBundleMerge((o, f, t, e, d) -> replace(t, f, d)).install();

		assertEquals(List.of(true), hiddenAtTheFirstInstall);
	}

	@Test
	public void theBundlesOfAReplacedFeatureProvideNothingToTheNewBundlesUnlessTheNewFeatureKeepsThem() throws Exception {
		installFirst();
		Bundle kept = bundle("tck:bundle:2.0.0");
		Bundle dropped = bundle("tck:other:2.0.0");

		runtime.update(runtime.getInstalledFeatures().get(0).getFeature().getID(),
				new StringReader("{\"id\":\"tck:first:2.0.0\",\"complete\":true,\"bundles\":["
						+ "{\"id\":\"tck:bundle:2.0.0\"},{\"id\":\"tck:third:1.0.0\"}]}"))
				.useDefaultRepositories(false).addRepository("test", repository).update();

		assertEquals(List.of(kept), providers(bundle("tck:third:1.0.0"), kept, dropped));
		assertFalse(events.contains("uninstall tck:bundle:2.0.0"), events.toString());
		verify(dropped).uninstall();
		verify(registration).unregister();
	}

	@Test
	public void theHookOnlyHidesTheBundlesFromTheBundlesTheOperationInstalls() {
		PendingRemovalResolverHook hook = new PendingRemovalResolverHook();
		Bundle removed = mock(Bundle.class);
		Bundle other = mock(Bundle.class);
		Bundle installed = mock(Bundle.class);
		Bundle existing = mock(Bundle.class);
		hook.add(removed);
		hook.existing(existing);

		assertEquals(List.of(other), filtered(hook, installed, removed, other));
		// An existing bundle, for example one with a dynamic import, still sees them
		assertEquals(List.of(removed, other), filtered(hook, existing, removed, other));
	}

	private static List<Bundle> filtered(PendingRemovalResolverHook hook, Bundle requirer, Bundle... owners) {
		BundleRevision requirerRevision = mock(BundleRevision.class);
		when(requirerRevision.getBundle()).thenReturn(requirer);
		BundleRequirement requirement = mock(BundleRequirement.class);
		when(requirement.getRevision()).thenReturn(requirerRevision);
		List<BundleCapability> candidates = new ArrayList<>();
		for (Bundle owner : owners) {
			BundleRevision revision = mock(BundleRevision.class);
			when(revision.getBundle()).thenReturn(owner);
			BundleCapability capability = mock(BundleCapability.class);
			when(capability.getRevision()).thenReturn(revision);
			candidates.add(capability);
		}
		hook.filterMatches(requirement, candidates);
		List<Bundle> remaining = new ArrayList<>();
		candidates.forEach(c -> remaining.add(c.getRevision().getBundle()));
		return remaining;
	}

	/** The bundles, of those given, that the hook leaves as providers for a requirer */
	private List<Bundle> providers(Bundle requirer, Bundle... owners) {
		ResolverHook hook = hooks.get(0).begin(List.of());
		return filtered((PendingRemovalResolverHook) hooks.get(0), requirer, owners);
	}

	private int indexOf(String event) {
		for (int i = 0; i < events.size(); i++) {
			if (events.get(i).startsWith(event)) {
				return i;
			}
		}
		throw new AssertionError("No event " + event + " in " + events);
	}
}
