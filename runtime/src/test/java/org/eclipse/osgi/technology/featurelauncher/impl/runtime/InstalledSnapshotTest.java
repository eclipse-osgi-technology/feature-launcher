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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.StringReader;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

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

/**
 * Tests that what the Feature Runtime returns is a snapshot, which does not
 * follow later changes, and whose aliases cannot be changed (160.5).
 */
public class InstalledSnapshotTest {

	private static ID id(String gav) {
		return ServiceLoader.load(FeatureService.class).findFirst().get().getIDfromMavenCoordinates(gav);
	}

	private static String feature(String id) {
		return "{\"id\":\"" + id + "\",\"complete\":true,\"bundles\":[{\"id\":\"tck:bundle:1.0.0\"}]}";
	}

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
			return bundle;
		});
		repository = mock(ArtifactRepository.class);
		when(repository.getArtifact(any())).thenAnswer(i -> new ByteArrayInputStream(new byte[] { 1 }));
		FeatureRuntimeConfigurationManager configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of());
		runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null, configurations);
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());
	}

	private InstalledFeature install(String id) {
		return runtime.install(new StringReader(feature(id))).useDefaultRepositories(false)
				.addRepository("test", repository).install();
	}

	@Test
	public void theAliasesCannotBeChanged() {
		InstalledBundle bundle = install("tck:first:1.0.0").getInstalledBundles().get(0);
		Collection<ID> aliases = bundle.getAliases();

		assertThrows(UnsupportedOperationException.class, () -> aliases.add(id("tck:other:1.0.0")));
		assertThrows(UnsupportedOperationException.class, () -> aliases.remove(bundle.getBundleId()));
		assertThrows(UnsupportedOperationException.class, aliases::clear);
	}

	@Test
	public void theOwnersOfTheResultAreNotChangedByALaterInstall() {
		InstalledBundle returned = install("tck:first:1.0.0").getInstalledBundles().get(0);

		install("tck:second:1.0.0");

		assertEquals(List.of(id("tck:first:1.0.0")), returned.getOwningFeatures());
		InstalledBundle current = runtime.getInstalledFeatures().get(0).getInstalledBundles().get(0);
		assertEquals(List.of(id("tck:first:1.0.0"), id("tck:second:1.0.0")), current.getOwningFeatures());
	}

	@Test
	public void theOwnersOfASnapshotAreNotChangedByALaterInstall() {
		install("tck:first:1.0.0");
		InstalledBundle snapshot = runtime.getInstalledFeatures().get(0).getInstalledBundles().get(0);

		install("tck:second:1.0.0");

		assertEquals(List.of(id("tck:first:1.0.0")), snapshot.getOwningFeatures());
	}

	@Test
	public void theListOfAFeatureCannotBeChanged() {
		InstalledFeature installed = install("tck:first:1.0.0");

		assertThrows(UnsupportedOperationException.class, () -> installed.getInstalledBundles().clear());
		assertThrows(UnsupportedOperationException.class, () -> runtime.getInstalledFeatures().clear());
		assertEquals(1, runtime.getInstalledFeatures().size());
	}
}
