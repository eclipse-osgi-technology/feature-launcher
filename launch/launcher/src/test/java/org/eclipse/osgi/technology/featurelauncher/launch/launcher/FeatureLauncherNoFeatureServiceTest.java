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
package org.eclipse.osgi.technology.featurelauncher.launch.launcher;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.NoSuchElementException;
import java.util.function.Supplier;

import org.junit.jupiter.api.Test;

/**
 * Tests the launcher when no Feature Service can be found: it can be created,
 * and the launch fails with a message that says what is missing.
 */
public class FeatureLauncherNoFeatureServiceTest {

	@Test
	void aMissingFeatureServiceIsReportedWhenALaunchIsStarted() throws Exception {
		FeatureLauncherImpl launcher = new FeatureLauncherImpl();
		Supplier<ClassLoader> original = FeatureLauncherImpl.serviceClassLoader;
		// A class loader that has no services
		try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
			FeatureLauncherImpl.serviceClassLoader = () -> empty;

			NoSuchElementException e = assertThrows(NoSuchElementException.class,
					() -> launcher.launch(new StringReader("{\"id\":\"test:empty:1.0.0\"}")));
			assertTrue(e.getMessage().contains("FeatureService"), e.getMessage());
		} finally {
			FeatureLauncherImpl.serviceClassLoader = original;
		}
	}

	@Test
	void theContextClassLoaderDoesNotHideTheFeatureService() throws Exception {
		FeatureLauncherImpl launcher = new FeatureLauncherImpl();
		Thread thread = Thread.currentThread();
		ClassLoader original = thread.getContextClassLoader();
		try (URLClassLoader empty = new URLClassLoader(new URL[0], null)) {
			thread.setContextClassLoader(empty);

			assertNotNull(launcher.launch(new StringReader("{\"id\":\"test:empty:1.0.0\"}")));
		} finally {
			thread.setContextClassLoader(original);
		}
	}
}
