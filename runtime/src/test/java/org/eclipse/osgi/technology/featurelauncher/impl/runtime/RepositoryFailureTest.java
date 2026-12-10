/**
 * Copyright (c) 2024 Kentyou and others.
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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.util.Map;
import java.util.ServiceLoader;

import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.Version;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.framework.startlevel.FrameworkStartLevel;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.runtime.InstalledFeature;

/**
 * Tests that a repository that throws is treated as one without the artifact
 * (160.2), as it is by the launcher
 */
public class RepositoryFailureTest {

	private static final String FEATURE = "{\"id\":\"tck:feature:1.0.0\",\"complete\":true,"
			+ "\"bundles\":[{\"id\":\"tck:bundle:1.0.0\"}]}";

	@Test
	public void aRepositoryThatThrowsDoesNotStopTheNextOne() throws Exception {
		BundleStartLevel startLevel = mock(BundleStartLevel.class);
		when(startLevel.getStartLevel()).thenReturn(1);
		Bundle bundle = mock(Bundle.class);
		when(bundle.getSymbolicName()).thenReturn("tck.bundle");
		when(bundle.getVersion()).thenReturn(Version.parseVersion("1.0.0"));
		when(bundle.adapt(BundleStartLevel.class)).thenReturn(startLevel);

		FrameworkStartLevel frameworkStartLevel = mock(FrameworkStartLevel.class);
		Bundle systemBundle = mock(Bundle.class);
		when(systemBundle.adapt(FrameworkStartLevel.class)).thenReturn(frameworkStartLevel);

		BundleContext context = mock(BundleContext.class);
		when(context.getBundle(0)).thenReturn(systemBundle);
		when(context.getBundles()).thenReturn(new Bundle[0]);
		when(context.installBundle(eq("tck:bundle:1.0.0"), any(InputStream.class))).thenReturn(bundle);

		ArtifactRepository failing = mock(ArtifactRepository.class);
		when(failing.getArtifact(any())).thenThrow(new IllegalStateException("The server cannot be reached"));
		ArtifactRepository working = mock(ArtifactRepository.class);
		when(working.getArtifact(any())).thenReturn(new ByteArrayInputStream(new byte[] { 1 }));

		FeatureRuntimeConfigurationManager configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of());

		FeatureRuntimeImpl runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null,
				configurations);
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());

		InstalledFeature installed = runtime.install(new StringReader(FEATURE)).useDefaultRepositories(false)
				.addRepository("failing", failing).addRepository("working", working).install();

		assertEquals(1, installed.getInstalledBundles().size());
		verify(working).getArtifact(any());
	}
}
