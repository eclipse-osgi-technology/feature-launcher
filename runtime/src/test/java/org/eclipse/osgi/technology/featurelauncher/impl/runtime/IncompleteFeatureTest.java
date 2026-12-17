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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.StringReader;
import java.util.Map;
import java.util.ServiceLoader;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleException;
import org.osgi.framework.Version;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.framework.startlevel.FrameworkStartLevel;
import org.osgi.framework.wiring.BundleRevision;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;

/**
 * Tests that a bundle that does not resolve is only logged if the Feature is
 * not complete, and fails the operation if it is (160.5).
 */
public class IncompleteFeatureTest {

	private BundleContext context;
	private FeatureRuntimeImpl runtime;
	private ArtifactRepository repository;

	private Bundle bundle(String name) throws Exception {
		BundleStartLevel startLevel = mock(BundleStartLevel.class);
		when(startLevel.getStartLevel()).thenReturn(1);
		BundleRevision revision = mock(BundleRevision.class);
		Bundle bundle = mock(Bundle.class);
		when(bundle.getSymbolicName()).thenReturn("tck." + name);
		when(bundle.getVersion()).thenReturn(Version.parseVersion("1.0.0"));
		when(bundle.getState()).thenReturn(Bundle.INSTALLED);
		when(bundle.adapt(BundleStartLevel.class)).thenReturn(startLevel);
		when(bundle.adapt(BundleRevision.class)).thenReturn(revision);
		when(context.installBundle(eq("tck:" + name + ":1.0.0"), any(InputStream.class))).thenReturn(bundle);
		return bundle;
	}

	@BeforeEach
	void setUp() throws Exception {
		FrameworkStartLevel frameworkStartLevel = mock(FrameworkStartLevel.class);
		Bundle systemBundle = mock(Bundle.class);
		when(systemBundle.adapt(FrameworkStartLevel.class)).thenReturn(frameworkStartLevel);
		context = mock(BundleContext.class);
		when(context.getBundle(0)).thenReturn(systemBundle);
		when(context.getBundles()).thenReturn(new Bundle[0]);
		repository = mock(ArtifactRepository.class);
		when(repository.getArtifact(any())).thenAnswer(i -> new ByteArrayInputStream(new byte[] { 1 }));
		FeatureRuntimeConfigurationManager configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of());
		runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null, configurations);
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());
	}

	private static String feature(boolean complete) {
		return "{\"id\":\"tck:feature:1.0.0\",\"complete\":" + complete + ",\"bundles\":["
				+ "{\"id\":\"tck:unresolved:1.0.0\"},{\"id\":\"tck:other:1.0.0\"}]}";
	}

	private void install(boolean complete) {
		runtime.install(new StringReader(feature(complete))).useDefaultRepositories(false)
				.addRepository("test", repository).install();
	}

	@Test
	public void aBundleThatDoesNotResolveIsNotAFailureOfAnIncompleteFeature() throws Exception {
		Bundle unresolved = bundle("unresolved");
		Bundle other = bundle("other");
		doThrow(new BundleException("no match", BundleException.RESOLVE_ERROR)).when(unresolved).start();

		install(false);

		verify(unresolved).start();
		verify(other).start();
	}

	@Test
	public void aBundleThatDoesNotResolveIsAFailureOfACompleteFeature() throws Exception {
		Bundle unresolved = bundle("unresolved");
		bundle("other");
		doThrow(new BundleException("no match", BundleException.RESOLVE_ERROR)).when(unresolved).start();

		assertThrows(FeatureRuntimeException.class, () -> install(true));
	}

	@Test
	public void aBundleThatFailsToStartIsAFailureOfAnIncompleteFeature() throws Exception {
		Bundle failing = bundle("unresolved");
		bundle("other");
		doThrow(new BundleException("activator", BundleException.ACTIVATOR_ERROR)).when(failing).start();

		assertThrows(FeatureRuntimeException.class, () -> install(false));
	}
}
