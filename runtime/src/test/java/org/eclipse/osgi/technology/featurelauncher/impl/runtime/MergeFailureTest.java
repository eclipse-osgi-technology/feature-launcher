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

import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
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
import org.osgi.framework.wiring.BundleRevision;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;

/**
 * Tests that the exception of a merge strategy is the cause of the exception
 * that is thrown, even if it is a FeatureRuntimeException (160.1)
 */
public class MergeFailureTest {

	private static final String FIRST = "{\"id\":\"tck:first:1.0.0\",\"complete\":true,"
			+ "\"bundles\":[{\"id\":\"tck:bundle:2.0.0\"}]}";

	private static String second(String bundle) {
		return "{\"id\":\"tck:second:1.0.0\",\"complete\":true,\"bundles\":[{\"id\":\"" + bundle + "\"}]}";
	}

	private Bundle bundle(BundleContext context, String version) throws Exception {
		BundleStartLevel startLevel = mock(BundleStartLevel.class);
		when(startLevel.getStartLevel()).thenReturn(1);
		Bundle bundle = mock(Bundle.class);
		when(bundle.getSymbolicName()).thenReturn("tck.bundle");
		when(bundle.getVersion()).thenReturn(Version.parseVersion(version));
		when(bundle.getState()).thenReturn(Bundle.INSTALLED);
		when(bundle.adapt(BundleStartLevel.class)).thenReturn(startLevel);
		when(bundle.adapt(BundleRevision.class)).thenReturn(mock(BundleRevision.class));
		when(context.installBundle(eq("tck:bundle:" + version + ":jar"), any(InputStream.class))).thenReturn(bundle);
		when(context.installBundle(eq("tck:bundle:" + version), any(InputStream.class))).thenReturn(bundle);
		return bundle;
	}

	@Test
	public void aFeatureRuntimeExceptionOfABundleMergeIsTheCause() throws Exception {
		assertTheCause("tck:bundle:1.0.0");
	}

	/** The overlap of bundles is by group id and artifact id, not by classifier */
	@Test
	public void aBundleWithAClassifierOverlapsToo() throws Exception {
		assertTheCause("tck:bundle:jar:tests:1.0.0");
	}

	private void assertTheCause(String secondBundle) throws Exception {
		FrameworkStartLevel frameworkStartLevel = mock(FrameworkStartLevel.class);
		Bundle systemBundle = mock(Bundle.class);
		when(systemBundle.adapt(FrameworkStartLevel.class)).thenReturn(frameworkStartLevel);
		BundleContext context = mock(BundleContext.class);
		when(context.getBundle(0)).thenReturn(systemBundle);
		when(context.getBundles()).thenReturn(new Bundle[0]);
		bundle(context, "2.0.0");
		bundle(context, "1.0.0");

		ArtifactRepository repository = mock(ArtifactRepository.class);
		when(repository.getArtifact(any())).thenAnswer(i -> new ByteArrayInputStream(new byte[] { 1 }));
		FeatureRuntimeConfigurationManager configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of());
		FeatureRuntimeImpl runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null,
				configurations);
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());

		runtime.install(new StringReader(FIRST)).useDefaultRepositories(false).addRepository("test", repository)
				.install();

		FeatureRuntimeException failure = new FeatureRuntimeException("The strategy failed");
		FeatureRuntimeException thrown = assertThrows(FeatureRuntimeException.class,
				() -> runtime.install(new StringReader(second(secondBundle))).useDefaultRepositories(false)
						.addRepository("test", repository).withBundleMerge((o, f, t, e, d) -> {
							throw failure;
						}).install());

		assertNotSame(failure, thrown);
		assertSame(failure, thrown.getCause());
	}
}
