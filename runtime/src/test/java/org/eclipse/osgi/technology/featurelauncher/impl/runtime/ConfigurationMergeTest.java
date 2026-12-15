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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.service.cm.Configuration;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.feature.ID;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeConstants;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;
import org.osgi.service.featurelauncher.runtime.InstalledConfiguration;
import org.osgi.service.featurelauncher.runtime.InstalledFeature;
import org.osgi.service.featurelauncher.runtime.MergeOperationType;
import org.osgi.service.featurelauncher.runtime.RuntimeConfigurationMerge;
import org.osgi.service.featurelauncher.runtime.RuntimeConfigurationMerge.FeatureConfigurationDefinition;

/**
 * Tests that the Feature Runtime asks the configuration merge strategy for the
 * properties of a configuration that is shared (160.5.6), and replaces a
 * configuration that no Feature defined (160.5)
 */
public class ConfigurationMergeTest {

	private static final String PID = "tck.pid";

	private FeatureRuntimeConfigurationManager configurations;
	private FeatureRuntimeImpl runtime;

	/** What a merge strategy was called with */
	private static final class Call {
		MergeOperationType operation;
		String feature;
		Map<String,Object> toMerge;
		InstalledConfiguration existing;
		List<String> definitions = new ArrayList<>();
	}

	private final List<Call> calls = new ArrayList<>();

	private RuntimeConfigurationMerge recording(Map<String,Object> result) {
		return (operation, feature, toMerge, existing, definitions) -> {
			Call call = new Call();
			call.operation = operation;
			call.feature = feature.getID().toString();
			call.toMerge = toMerge.getValues();
			call.existing = existing;
			for (FeatureConfigurationDefinition definition : definitions) {
				call.definitions.add(definition.getFeature().getID().toString());
			}
			calls.add(call);
			return result;
		};
	}

	private static String feature(String id, String value) {
		return "{\"id\":\"" + id + "\",\"complete\":true,\"configurations\":{\"" + PID + "\":{\"key\":\"" + value
				+ "\"}}}";
	}

	@BeforeEach
	void setUp() throws Exception {
		BundleContext context = mock(BundleContext.class);
		when(context.getBundles()).thenReturn(new Bundle[0]);
		configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of());
		when(configurations.applyConfiguration(any(), any(), anyMap())).thenReturn(true);
		runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null, configurations);
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());
	}

	private InstalledFeature install(String json, RuntimeConfigurationMerge merge) {
		return runtime.install(new StringReader(json)).useDefaultRepositories(false).withConfigurationMerge(merge)
				.install();
	}

	private static InstalledConfiguration configuration(InstalledFeature installed) {
		return installed.getInstalledConfigurations().stream().filter(c -> PID.equals(c.getPid())).findFirst()
				.orElse(null);
	}

	@Test
	public void aConfigurationThatNoFeatureDefinesIsNotMerged() {
		install(feature("tck:a:1.0.0", "a"), recording(Map.of()));

		assertTrue(calls.isEmpty());
	}

	@Test
	public void theStrategyIsAskedWhenAnotherFeatureDefinesTheConfiguration() {
		install(feature("tck:a:1.0.0", "a"), null);

		InstalledFeature b = install(feature("tck:b:1.0.0", "b"), recording(Map.of("key", "merged")));

		assertEquals(1, calls.size());
		Call call = calls.get(0);
		assertEquals(MergeOperationType.INSTALL, call.operation);
		assertEquals("tck:b:1.0.0", call.feature);
		assertEquals(Map.of("key", "b"), call.toMerge);
		assertEquals(List.of("tck:a:1.0.0"), call.definitions);
		assertEquals(List.of("tck:a:1.0.0"), call.existing.getOwningFeatures().stream().map(ID::toString).toList());
		verify(configurations).applyConfiguration(PID, Optional.empty(), Map.of("key", "merged"));
		// Every feature that has the configuration reports the merged properties
		assertEquals(Map.of("key", "merged"), configuration(b).getProperties());
		for (InstalledFeature installed : runtime.getInstalledFeatures()) {
			assertEquals(Map.of("key", "merged"), configuration(installed).getProperties());
		}
	}

	@Test
	public void theDefaultStrategyReplacesTheProperties() {
		install(feature("tck:a:1.0.0", "a"), null);

		install(feature("tck:b:1.0.0", "b"), null);

		verify(configurations).applyConfiguration(PID, Optional.empty(), Map.of("key", "b"));
	}

	@Test
	public void aNullResultDeletesTheConfigurationAndItIsNotListed() {
		install(feature("tck:a:1.0.0", "a"), null);

		InstalledFeature b = install(feature("tck:b:1.0.0", "b"), recording(null));

		verify(configurations).removeConfigurations(Set.of(PID));
		assertNull(configuration(b));
		for (InstalledFeature installed : runtime.getInstalledFeatures()) {
			assertNull(configuration(installed));
		}
	}

	@Test
	public void aFailureOfTheStrategyIsTheCause() {
		install(feature("tck:a:1.0.0", "a"), null);
		RuntimeException failure = new RuntimeException("merge failed");

		FeatureRuntimeException thrown = assertThrows(FeatureRuntimeException.class, () -> install(
				feature("tck:b:1.0.0", "b"), (op, f, t, e, d) -> {
					throw failure;
				}));

		assertSame(failure, thrown.getCause());
	}

	@Test
	public void aFeatureRuntimeExceptionOfTheStrategyIsTheCauseAndNotThrown() {
		install(feature("tck:a:1.0.0", "a"), null);
		FeatureRuntimeException failure = new FeatureRuntimeException("merge failed");

		FeatureRuntimeException thrown = assertThrows(FeatureRuntimeException.class, () -> install(
				feature("tck:b:1.0.0", "b"), (op, f, t, e, d) -> {
					throw failure;
				}));

		assertNotSame(failure, thrown);
		assertSame(failure, thrown.getCause());
	}

	@Test
	public void removingAFeatureMergesWhatTheOthersStillDefine() {
		install(feature("tck:a:1.0.0", "a"), null);
		InstalledFeature c = install(feature("tck:c:1.0.0", "c"), null);
		calls.clear();
		RuntimeConfigurationMerge merge = recording(Map.of("key", "restored"));
		FeatureRuntimeImpl.RemoveOperationBuilder remover = runtime.new RemoveOperationBuilderImpl(c.getFeature());
		remover.withConfigurationMerge(merge);
		remover.remove();

		assertEquals(1, calls.size());
		assertEquals(MergeOperationType.REMOVE, calls.get(0).operation);
		assertEquals("tck:c:1.0.0", calls.get(0).feature);
		assertEquals(List.of("tck:a:1.0.0"), calls.get(0).definitions);
		assertTrue(calls.get(0).existing.getOwningFeatures().stream().noneMatch(i -> i.toString().equals("tck:c:1.0.0")));
		verify(configurations).applyConfiguration(PID, Optional.empty(), Map.of("key", "restored"));
	}

	@Test
	public void theLastFeatureThatDefinesAConfigurationDeletesIt() {
		InstalledFeature a = install(feature("tck:a:1.0.0", "a"), null);

		runtime.remove(a.getFeature().getID());

		verify(configurations).removeConfigurations(Set.of(PID));
	}

	@Test
	public void updatingTheOnlyFeatureThatDefinesAConfigurationMergesIt() {
		InstalledFeature a = install(feature("tck:a:1.0.0", "a"), null);
		calls.clear();

		runtime.update(a.getFeature().getID(), new StringReader(feature("tck:a2:1.0.0", "a2")))
				.useDefaultRepositories(false).withConfigurationMerge(recording(Map.of("key", "updated"))).update();

		assertEquals(1, calls.size());
		Call call = calls.get(0);
		assertEquals(MergeOperationType.UPDATE, call.operation);
		assertEquals("tck:a2:1.0.0", call.feature);
		assertTrue(call.definitions.isEmpty());
		assertTrue(call.existing.getOwningFeatures().isEmpty());
		verify(configurations).applyConfiguration(PID, Optional.empty(), Map.of("key", "updated"));
		// The replaced feature is removed without removing the configuration
		verify(configurations, never()).removeConfigurations(Set.of(PID));
	}

	@Test
	public void updatingAFeatureWithTheSameIdMergesTheConfiguration() {
		install(feature("tck:a:1.0.0", "a"), null);
		calls.clear();

		runtime.update(runtime.getInstalledFeatures().get(0).getFeature().getID(),
				new StringReader(feature("tck:a:1.0.0", "again"))).useDefaultRepositories(false)
				.withConfigurationMerge(recording(Map.of("key", "updated"))).update();

		assertEquals(1, calls.size());
		assertEquals(MergeOperationType.UPDATE, calls.get(0).operation);
		assertTrue(calls.get(0).existing.getOwningFeatures().isEmpty());
		verify(configurations).applyConfiguration(PID, Optional.empty(), Map.of("key", "updated"));
	}

	@Test
	public void aConfigurationThatExistedButWasNotDefinedByAFeatureIsReplaced() throws Exception {
		when(configurations.getAllConfigurations()).thenReturn(Map.of(PID, mock(Configuration.class)));

		InstalledFeature a = install(feature("tck:a:1.0.0", "a"), recording(Map.of()));

		// The strategy is not asked: nothing is shared
		assertTrue(calls.isEmpty());
		verify(configurations).createConfiguration(any(), anyMap());
		List<String> owners = configuration(a).getOwningFeatures().stream().map(ID::toString).toList();
		assertEquals(List.of("tck:a:1.0.0", FeatureRuntimeConstants.EXTERNAL_FEATURE_ID), owners);

		// It is not deleted with the feature
		runtime.remove(a.getFeature().getID());
		verify(configurations, never()).removeConfigurations(Set.of(PID));
	}

	@Test
	public void aMergeThatIsNotAppliedLeavesTheInstalledConfigurations() {
		install(feature("tck:a:1.0.0", "a"), null);
		when(configurations.applyConfiguration(any(), any(), anyMap())).thenReturn(false);

		InstalledFeature b = install(feature("tck:b:1.0.0", "b"), recording(Map.of("key", "merged")));

		assertEquals(Map.of("key", "a"), configuration(b).getProperties());
		for (InstalledFeature installed : runtime.getInstalledFeatures()) {
			assertEquals(Map.of("key", "a"), configuration(installed).getProperties());
		}
	}

	@Test
	public void aFailedInstallPutsBackWhatTheMergeChanged() throws Exception {
		String first = "{\"id\":\"tck:a:1.0.0\",\"complete\":true,\"configurations\":{"
				+ "\"tck.p1\":{\"key\":\"a1\"},\"tck.p2\":{\"key\":\"a2\"}}}";
		String second = "{\"id\":\"tck:b:1.0.0\",\"complete\":true,\"configurations\":{"
				+ "\"tck.p1\":{\"key\":\"b1\"},\"tck.p2\":{\"key\":\"b2\"}}}";
		install(first, null);
		Configuration p1 = mock(Configuration.class);
		when(p1.getPid()).thenReturn("tck.p1");
		when(p1.getProperties()).thenReturn(new java.util.Hashtable<>(Map.of("key", "a1")));
		when(configurations.getAllConfigurations()).thenReturn(Map.of("tck.p1", p1));

		FeatureRuntimeException failure = new FeatureRuntimeException("p2 failed");
		assertThrows(FeatureRuntimeException.class, () -> install(second, (op, f, t, e, d) -> {
			if ("tck.p2".equals(t.getPid())) {
				throw failure;
			}
			return Map.of("key", "merged");
		}));

		verify(configurations).restoreConfiguration("tck.p1", Optional.empty(), Map.of("key", "a1"));
		for (InstalledFeature installed : runtime.getInstalledFeatures()) {
			assertEquals(Map.of("key", "a1"), installed.getInstalledConfigurations().stream()
					.filter(c -> "tck.p1".equals(c.getPid())).findFirst().get().getProperties());
		}
	}

	@Test
	public void aFailedInstallPutsBackEveryFeatureThatSharesAConfiguration() throws Exception {
		String a = "{\"id\":\"tck:a:1.0.0\",\"complete\":true,\"configurations\":{\"tck.p1\":{\"key\":\"a\"},\"tck.p2\":{\"key\":\"a2\"}}}";
		String b = "{\"id\":\"tck:b:1.0.0\",\"complete\":true,\"configurations\":{\"tck.p1\":{\"key\":\"b\"},\"tck.p2\":{\"key\":\"b2\"}}}";
		String c = "{\"id\":\"tck:c:1.0.0\",\"complete\":true,\"configurations\":{"
				+ "\"tck.p1\":{\"key\":\"c\"},\"tck.p2\":{\"key\":\"c2\"}}}";
		install(a, null);
		install(b, (op, f, t, e, d) -> Map.of("key", "shared"));
		Configuration p1 = mock(Configuration.class);
		when(p1.getPid()).thenReturn("tck.p1");
		when(p1.getProperties()).thenReturn(new java.util.Hashtable<>(Map.of("key", "shared")));
		when(configurations.getAllConfigurations()).thenReturn(Map.of("tck.p1", p1));

		assertThrows(FeatureRuntimeException.class, () -> install(c, (op, f, t, e, d) -> {
			if ("tck.p2".equals(t.getPid())) {
				throw new FeatureRuntimeException("p2 failed");
			}
			return Map.of("key", "changed");
		}));

		assertEquals(2, runtime.getInstalledFeatures().size());
		for (InstalledFeature installed : runtime.getInstalledFeatures()) {
			assertEquals(Map.of("key", "shared"), installed.getInstalledConfigurations().stream()
					.filter(ic -> "tck.p1".equals(ic.getPid())).findFirst().get().getProperties(),
					installed.getFeature().getID() + " must get back the shared properties");
		}
	}

	@Test
	public void theStrategySeesAnotherFeatureWithTheVariablesItWasInstalledWith() {
		String a = "{\"id\":\"tck:a:1.0.0\",\"complete\":true,\"variables\":{\"v\":\"default\"},"
				+ "\"configurations\":{\"" + PID + "\":{\"key\":\"${v}\"}}}";
		runtime.install(new StringReader(a)).useDefaultRepositories(false).withVariables(Map.of("v", "override"))
				.install();

		List<Object> seen = new ArrayList<>();
		install(feature("tck:b:1.0.0", "b"), (operation, feature, toMerge, existing, definitions) -> {
			for (FeatureConfigurationDefinition definition : definitions) {
				seen.add(definition.getFeatureConfiguration().getValues().get("key"));
			}
			return Map.of("key", "merged");
		});

		assertEquals(List.of("override"), seen);
	}
}
