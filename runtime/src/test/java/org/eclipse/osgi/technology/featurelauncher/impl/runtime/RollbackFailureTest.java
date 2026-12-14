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

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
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
import org.osgi.framework.BundleException;
import org.osgi.framework.Version;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.framework.startlevel.FrameworkStartLevel;
import org.osgi.framework.wiring.BundleRevision;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;

/**
 * Tests that when an install fails the first failure is the cause of the
 * exception, and a failure while undoing the install is suppressed on it
 */
public class RollbackFailureTest {

	private static final String FEATURE = "{\"id\":\"tck:feature:1.0.0\",\"complete\":true,\"bundles\":["
			+ "{\"id\":\"tck:first:1.0.0\"},{\"id\":\"tck:second:1.0.0\"}]}";

	private Bundle bundle(BundleContext context, String name) throws Exception {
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

	@Test
	public void aFailureWhileUndoingIsSuppressedOnTheFirstFailure() throws Exception {
		FrameworkStartLevel frameworkStartLevel = mock(FrameworkStartLevel.class);
		Bundle systemBundle = mock(Bundle.class);
		when(systemBundle.adapt(FrameworkStartLevel.class)).thenReturn(frameworkStartLevel);
		BundleContext context = mock(BundleContext.class);
		when(context.getBundle(0)).thenReturn(systemBundle);
		when(context.getBundles()).thenReturn(new Bundle[0]);

		Bundle first = bundle(context, "first");
		Bundle second = bundle(context, "second");
		BundleException startFailure = new BundleException("The bundle cannot start");
		BundleException uninstallFailure = new BundleException("The bundle cannot be uninstalled");
		doThrow(startFailure).when(second).start();
		doThrow(uninstallFailure).when(first).uninstall();

		ArtifactRepository repository = mock(ArtifactRepository.class);
		when(repository.getArtifact(any())).thenAnswer(i -> new ByteArrayInputStream(new byte[] { 1 }));
		FeatureRuntimeConfigurationManager configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of());
		FeatureRuntimeImpl runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null,
				configurations);
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());

		FeatureRuntimeException thrown = assertThrows(FeatureRuntimeException.class,
				() -> runtime.install(new StringReader(FEATURE)).useDefaultRepositories(false)
						.addRepository("test", repository).install());

		assertSame(startFailure, thrown.getCause());
		assertArrayEquals(new Throwable[] { uninstallFailure }, thrown.getSuppressed());
	}
}
