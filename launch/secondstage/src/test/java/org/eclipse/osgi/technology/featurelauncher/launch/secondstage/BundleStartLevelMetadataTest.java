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

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.service.featurelauncher.FeatureLauncherConstants;
import org.osgi.service.featurelauncher.LaunchException;

/**
 * Tests the bundle start level metadata of a Feature Bundle, as defined in
 * "160.3.3 Setting the bundle start levels"
 */
public class BundleStartLevelMetadataTest {

	private static Map<String, Object> metadata(Object value) {
		return Map.of(FeatureLauncherConstants.BUNDLE_START_LEVEL_METADATA, value);
	}

	@Test
	public void aStartLevelThatIsNotValidFailsTheLaunch() {
		for (Object bad : new Object[] { 0, -1, "0", "not-a-number", "" }) {
			Bundle bundle = mock(Bundle.class);
			BundleStartLevel startLevel = mock(BundleStartLevel.class);
			when(bundle.adapt(BundleStartLevel.class)).thenReturn(startLevel);

			assertThrows(LaunchException.class,
					() -> new SecondStageLauncherImpl().maybeSetBundleStartLevel(bundle, metadata(bad)),
					String.valueOf(bad));
			verify(startLevel, never()).setStartLevel(anyInt());
		}
	}

	@Test
	public void aStartLevelThatIsValidIsSet() {
		Bundle bundle = mock(Bundle.class);
		BundleStartLevel startLevel = mock(BundleStartLevel.class);
		when(bundle.adapt(BundleStartLevel.class)).thenReturn(startLevel);

		new SecondStageLauncherImpl().maybeSetBundleStartLevel(bundle, metadata("7"));

		verify(startLevel).setStartLevel(7);
	}

	@Test
	public void aStartLevelThatIsNotValidFailsTheLaunchOfADuplicate() {
		for (Object bad : new Object[] { 0, -1, "0", "not-a-number", "" }) {
			Bundle bundle = mock(Bundle.class);
			BundleStartLevel startLevel = mock(BundleStartLevel.class);
			when(bundle.adapt(BundleStartLevel.class)).thenReturn(startLevel);

			assertThrows(LaunchException.class, () -> new SecondStageLauncherImpl()
					.lowerBundleStartLevel(mock(BundleContext.class), bundle, metadata(bad)), String.valueOf(bad));
			verify(startLevel, never()).setStartLevel(anyInt());
		}
	}

	@Test
	public void aDuplicateKeepsTheLowerStartLevel() {
		Bundle bundle = mock(Bundle.class);
		BundleStartLevel startLevel = mock(BundleStartLevel.class);
		when(bundle.adapt(BundleStartLevel.class)).thenReturn(startLevel);
		when(startLevel.getStartLevel()).thenReturn(5);

		new SecondStageLauncherImpl().lowerBundleStartLevel(mock(BundleContext.class), bundle, metadata("3"));
		verify(startLevel).setStartLevel(3);

		new SecondStageLauncherImpl().lowerBundleStartLevel(mock(BundleContext.class), bundle, metadata("9"));
		verify(startLevel, never()).setStartLevel(9);
	}
}
