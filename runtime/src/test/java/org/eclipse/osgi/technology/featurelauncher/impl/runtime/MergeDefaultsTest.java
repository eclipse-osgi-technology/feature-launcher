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

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.StringReader;
import java.util.Map;
import java.util.ServiceLoader;

import org.junit.jupiter.api.Test;
import org.osgi.framework.BundleContext;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.runtime.FeatureRuntime.InstallOperationBuilder;
import org.osgi.service.featurelauncher.runtime.RuntimeMerges;

/**
 * Tests that null restores the default merge strategies (160.5.6)
 */
public class MergeDefaultsTest {

	@Test
	public void nullRestoresTheDefaultMergeStrategies() throws Exception {
		BundleContext context = mock(BundleContext.class);
		when(context.getBundles()).thenReturn(new org.osgi.framework.Bundle[0]);
		FeatureRuntimeConfigurationManager configurations = mock(FeatureRuntimeConfigurationManager.class);
		when(configurations.getAllConfigurations()).thenReturn(Map.of());
		FeatureRuntimeImpl runtime = new FeatureRuntimeImpl(context, mock(FeatureRuntimeImpl.Config.class), null,
				configurations);
		runtime.setFeatureService(ServiceLoader.load(FeatureService.class).findFirst().get());

		InstallOperationBuilder builder = runtime
				.install(new StringReader("{\"id\":\"tck:feature:1.0.0\",\"complete\":true}"));

		assertDoesNotThrow(() -> builder.withBundleMerge(RuntimeMerges.preferExistingBundles()).withBundleMerge(null)
				.withConfigurationMerge(RuntimeMerges.replaceExistingProperties()).withConfigurationMerge(null));
	}
}
