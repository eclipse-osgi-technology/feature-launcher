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
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/**
 * Tests how long the launcher waits for the configurations to be created, as
 * defined in "160.4.3.5 Starting the framework"
 */
public class ConfigurationTimeoutTest {

	@Test
	void nothingToCreateDoesNotWait() throws Exception {
		assertTrue(SecondStageLauncherImpl.maybeWaitForConfigurationsToBeCreated(null, 0));
		assertTrue(SecondStageLauncherImpl.maybeWaitForConfigurationsToBeCreated(null, 5000));
	}

	@Test
	void minusOneDoesNotWait() throws Exception {
		AtomicInteger polls = new AtomicInteger();

		assertTrue(SecondStageLauncherImpl.maybeWaitForConfigurationsToBeCreated(() -> {
			polls.incrementAndGet();
			return false;
		}, -1));

		assertEquals(0, polls.get());
	}

	@Test
	void zeroFailsIfTheConfigurationsAreNotCreatedYet() throws Exception {
		AtomicInteger polls = new AtomicInteger();

		assertFalse(SecondStageLauncherImpl.maybeWaitForConfigurationsToBeCreated(() -> {
			polls.incrementAndGet();
			return false;
		}, 0));

		assertEquals(1, polls.get());
	}

	@Test
	void zeroSucceedsIfTheConfigurationsAreCreated() throws Exception {
		assertTrue(SecondStageLauncherImpl.maybeWaitForConfigurationsToBeCreated(() -> true, 0));
	}

	@Test
	void configurationsCreatedBeforeTheTimeoutSucceed() throws Exception {
		AtomicInteger polls = new AtomicInteger();

		assertTrue(SecondStageLauncherImpl.maybeWaitForConfigurationsToBeCreated(
				() -> polls.incrementAndGet() > 3, 5000));

		assertEquals(4, polls.get());
	}

	@Test
	void configurationsNotCreatedBeforeTheTimeoutFail() throws Exception {
		long start = System.nanoTime();

		assertFalse(SecondStageLauncherImpl.maybeWaitForConfigurationsToBeCreated(() -> false, 100));

		assertTrue(System.nanoTime() - start >= 90_000_000L, "It waited for the timeout");
	}
}
