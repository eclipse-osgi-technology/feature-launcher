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

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Dictionary;
import java.util.EnumSet;
import java.util.Hashtable;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.Test;
import org.osgi.service.cm.Configuration;
import org.osgi.service.cm.Configuration.ConfigurationAttribute;
import org.osgi.service.cm.ConfigurationAdmin;

/**
 * Tests that a read only configuration is never changed or deleted (160.5.6)
 */
public class ReadOnlyConfigurationTest {

	private final ConfigurationAdmin admin = mock(ConfigurationAdmin.class);
	private final Configuration configuration = mock(Configuration.class);
	private final FeatureRuntimeConfigurationManager manager = new FeatureRuntimeConfigurationManager();

	ReadOnlyConfigurationTest() throws Exception {
		manager.configurationAdmin = admin;
		when(admin.getConfiguration(any(), any())).thenReturn(configuration);
		when(configuration.getAttributes()).thenReturn(EnumSet.of(ConfigurationAttribute.READ_ONLY));
		Dictionary<String, Object> properties = new Hashtable<>();
		properties.put("service.pid", "pid");
		properties.put("key", "value");
		when(configuration.getProperties()).thenReturn(properties);
	}

	@Test
	public void aChangeIsNotAppliedToAReadOnlyConfiguration() throws Exception {
		assertFalse(manager.applyConfiguration("pid", Optional.empty(), Map.of("key", "other")));

		verify(configuration, never()).updateIfDifferent(any());
	}

	@Test
	public void anUnchangedReadOnlyConfigurationIsNotAChange() throws Exception {
		assertFalse(manager.applyConfiguration("pid", Optional.empty(), Map.of("key", "value")));

		verify(configuration, never()).updateIfDifferent(any());
	}

	@Test
	public void aReadOnlyConfigurationIsNotDeleted() throws Exception {
		when(configuration.getPid()).thenReturn("pid");
		when(admin.listConfigurations(any())).thenReturn(new Configuration[] { configuration });

		manager.removeConfigurations(java.util.Set.of("pid"));

		verify(configuration, never()).delete();
	}
}
