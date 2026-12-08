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
package org.eclipse.osgi.technology.featurelauncher.launch.secondstage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.util.Collections;
import java.util.Map;
import java.util.ServiceLoader;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.ServiceReference;
import org.osgi.service.cm.Configuration;
import org.osgi.service.cm.ConfigurationAdmin;
import org.osgi.service.feature.FeatureConfiguration;
import org.osgi.service.feature.FeatureService;

/**
 * Tests how the launcher creates the configurations of a Feature when Configuration Admin
 * is registered, as defined in "160.4.3.4 Installing bundles and configurations"
 */
public class FeatureLauncherConfigurationManagerTest {

	private static final String PID = "tck.pid";

	BundleContext bundleContext;
	ServiceReference<Object> reference;
	ConfigurationAdmin configurationAdmin;
	Map<String, FeatureConfiguration> configurations;

	@SuppressWarnings("unchecked")
	@BeforeEach
	void setUp() throws Exception {
		FeatureService featureService = ServiceLoader.load(FeatureService.class).findFirst().get();
		configurations = Collections.singletonMap(PID,
				featureService.getBuilderFactory().newConfigurationBuilder(PID).addValue("key", "value").build());

		Bundle bundle = mock(Bundle.class);
		when(bundle.loadClass(anyString())).thenAnswer(i -> Class.forName(i.getArgument(0)));
		reference = mock(ServiceReference.class);
		when(reference.getBundle()).thenReturn(bundle);
		configurationAdmin = mock(ConfigurationAdmin.class);
		bundleContext = mock(BundleContext.class);
		when(bundleContext.getService(reference)).thenReturn(configurationAdmin);
	}

	@Test
	void configurationsAreCreated() throws Exception {
		Configuration configuration = mock(Configuration.class);
		when(configurationAdmin.getConfiguration(any(), any())).thenReturn(configuration);
		FeatureLauncherConfigurationManager manager = new FeatureLauncherConfigurationManager(bundleContext,
				configurations, Collections.emptyMap());

		manager.addingService(reference);

		assertTrue(manager.configurationsCreated());
		assertNull(manager.failure());
		verify(configuration).update(any());
	}

	@Test
	void failureToCreateAConfigurationIsRecorded() throws Exception {
		IOException failure = new IOException("The configuration cannot be created");
		when(configurationAdmin.getConfiguration(any(), any())).thenThrow(failure);
		FeatureLauncherConfigurationManager manager = new FeatureLauncherConfigurationManager(bundleContext,
				configurations, Collections.emptyMap());

		manager.addingService(reference);

		assertFalse(manager.configurationsCreated());
		assertSame(failure, manager.failure());
	}

	@Test
	void failureToUpdateAConfigurationIsRecorded() throws Exception {
		Configuration configuration = mock(Configuration.class);
		IOException failure = new IOException("The configuration cannot be updated");
		doThrow(failure).when(configuration).update(any());
		when(configurationAdmin.getConfiguration(any(), any())).thenReturn(configuration);
		FeatureLauncherConfigurationManager manager = new FeatureLauncherConfigurationManager(bundleContext,
				configurations, Collections.emptyMap());

		manager.addingService(reference);

		assertFalse(manager.configurationsCreated());
		assertEquals(failure, manager.failure());
	}
}
