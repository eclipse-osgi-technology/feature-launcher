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
package org.eclipse.osgi.technology.featurelauncher.common.decorator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Collections;
import java.util.ServiceLoader;

import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.BundleStartLevelsFeatureExtensionHandlerImpl;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.service.feature.Feature;
import org.osgi.service.feature.FeatureExtension;
import org.osgi.service.feature.FeatureExtension.Kind;
import org.osgi.service.feature.FeatureExtension.Type;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.decorator.AbandonOperationException;

/**
 * Tests that the version of the bundle-start-levels extension is checked
 */
public class StartLevelsVersionTest {

	FeatureService featureService;
	Feature feature;

	@BeforeEach
	public void setUp() {
		featureService = ServiceLoader.load(FeatureService.class).findFirst().get();
		feature = featureService.getBuilderFactory().newFeatureBuilder(
				featureService.getIDfromMavenCoordinates("org.eclipse.osgi.technology:start-levels:1.0")).build();
	}

	private BundleStartLevelsFeatureExtensionHandlerImpl handle(String json) throws AbandonOperationException {
		FeatureExtension extension = featureService.getBuilderFactory()
				.newExtensionBuilder("bundle-start-levels", Type.JSON, Kind.MANDATORY).setJSON(json).build();
		BundleStartLevelsFeatureExtensionHandlerImpl handler = new BundleStartLevelsFeatureExtensionHandlerImpl();
		handler.handle(feature, extension, Collections.emptyList(), null, null);
		return handler;
	}

	@Test
	public void testSupportedVersion() throws AbandonOperationException {
		assertEquals(3, handle("{\"version\":\"1.0.0\",\"defaultStartLevel\":3}").getDefaultBundleStartLevel()
				.getAsInt());
	}

	@Test
	public void testMissingVersionIsRejected() {
		assertThrows(AbandonOperationException.class, () -> handle("{\"defaultStartLevel\":3}"));
	}

	@Test
	public void testUnsupportedVersionIsRejected() {
		assertThrows(AbandonOperationException.class,
				() -> handle("{\"version\":\"99.0.0\",\"defaultStartLevel\":3}"));
		assertThrows(AbandonOperationException.class, () -> handle("{\"version\":1,\"defaultStartLevel\":3}"));
	}
}
