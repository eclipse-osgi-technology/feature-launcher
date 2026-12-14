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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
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
import org.osgi.framework.wiring.BundleRevision;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;

/**
 * Tests which of the installed bundles of a Feature the Feature Runtime starts:
 * a bundle that was resolved while the others were installed is started too,
 * and a fragment or a bundle that is already active is not
 */
public class StartBundlesTest {

	private static final String FEATURE = "{\"id\":\"tck:feature:1.0.0\",\"complete\":true,\"bundles\":["
			+ "{\"id\":\"tck:installed:1.0.0\"},{\"id\":\"tck:resolved:1.0.0\"},"
			+ "{\"id\":\"tck:fragment:1.0.0\"},{\"id\":\"tck:active:1.0.0\"}]}";

	private Bundle bundle(BundleContext context, String name, int state, int revisionTypes) throws Exception {
		BundleStartLevel startLevel = mock(BundleStartLevel.class);
		when(startLevel.getStartLevel()).thenReturn(1);
		BundleRevision revision = mock(BundleRevision.class);
		when(revision.getTypes()).thenReturn(revisionTypes);
		Bundle bundle = mock(Bundle.class);
		when(bundle.getSymbolicName()).thenReturn("tck." + name);
		when(bundle.getVersion()).thenReturn(Version.parseVersion("1.0.0"));
		when(bundle.getState()).thenReturn(state);
		when(bundle.adapt(BundleStartLevel.class)).thenReturn(startLevel);
		when(bundle.adapt(BundleRevision.class)).thenReturn(revision);
		when(context.installBundle(eq("tck:" + name + ":1.0.0"), any(InputStream.class))).thenReturn(bundle);
		return bundle;
	}

	@Test
	public void aBundleThatIsResolvedIsStarted() throws Exception {
		FrameworkStartLevel frameworkStartLevel = mock(FrameworkStartLevel.class);
		Bundle systemBundle = mock(Bundle.class);
		when(systemBundle.adapt(FrameworkStartLevel.class)).thenReturn(frameworkStartLevel);
		BundleContext context = mock(BundleContext.class);
		when(context.getBundle(0)).thenReturn(systemBundle);
		when(context.getBundles()).thenReturn(new Bundle[0]);

		Bundle installed = bundle(context, "installed", Bundle.INSTALLED, 0);
		Bundle resolved = bundle(context, "resolved", Bundle.RESOLVED, 0);
		Bundle fragment = bundle(context, "fragment", Bundle.RESOLVED, BundleRevision.TYPE_FRAGMENT);
		Bundle active = bundle(context, "active", Bundle.ACTIVE, 0);

		ArtifactRepository repository = mock(ArtifactRepository.class);
		when(repository.getArtifact(any())).thenReturn(new ByteArrayInputStream(new byte[] { 1 }));
		FeatureRuntimeConfigurationManager configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of());
		FeatureRuntimeImpl runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null,
				configurations);
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());

		runtime.install(new StringReader(FEATURE)).useDefaultRepositories(false).addRepository("test", repository)
				.install();

		verify(installed).start();
		verify(resolved).start();
		verify(fragment, never()).start();
		verify(active, never()).start();
	}
}
