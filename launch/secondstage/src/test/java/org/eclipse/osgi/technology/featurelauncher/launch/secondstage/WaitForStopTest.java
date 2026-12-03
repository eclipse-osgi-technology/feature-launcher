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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.osgi.framework.Bundle;
import org.osgi.framework.FrameworkEvent;
import org.osgi.framework.launch.Framework;
import org.osgi.service.featurelauncher.LaunchException;

/**
 * Tests how the launch result waits for the framework, as defined in
 * "160.4.2.4 The Feature Launcher Command Line"
 */
public class WaitForStopTest {

	/** A framework that stops with each of the event types in turn */
	private static final class StoppingFramework {
		final Deque<Integer>	types;
		final Throwable			cause;
		int						waits;
		int						polls;
		/** The states reported in turn, the last is repeated */
		Deque<Integer>			states	= new ArrayDeque<>(List.of(Bundle.RESOLVED));
		final Framework			framework;

		StoppingFramework(Throwable cause, Integer... types) {
			this.types = new ArrayDeque<>(List.of(types));
			this.cause = cause;
			framework = (Framework) Proxy.newProxyInstance(Framework.class.getClassLoader(),
					new Class<?>[] { Framework.class }, (proxy, method, args) -> {
						switch (method.getName()) {
							case "waitForStop" :
								waits++;
								return new FrameworkEvent(this.types.removeFirst(), (Framework) proxy,
										this.cause);
							case "getState" :
								polls++;
								return states.size() > 1 ? states.removeFirst() : states.peekFirst();
							default :
								throw new UnsupportedOperationException(method.getName());
						}
					});
		}
	}

	@Test
	void stoppedReturns() throws Exception {
		StoppingFramework stopping = new StoppingFramework(null, FrameworkEvent.STOPPED);

		SecondStageLauncherImpl.waitForStop(stopping.framework, 0);

		assertEquals(1, stopping.waits);
	}

	@Test
	void stoppedForAnUpdateIsWaitedForAgain() throws Exception {
		StoppingFramework stopping = new StoppingFramework(null, FrameworkEvent.STOPPED_UPDATE,
				FrameworkEvent.STOPPED_UPDATE, FrameworkEvent.STOPPED);
		stopping.states = new ArrayDeque<>(List.of(Bundle.ACTIVE, Bundle.ACTIVE, Bundle.RESOLVED));

		SecondStageLauncherImpl.waitForStop(stopping.framework, 0);

		assertEquals(3, stopping.waits);
	}

	@Test
	void restartIsWaitedForBeforeWaitingAgain() throws Exception {
		StoppingFramework stopping = new StoppingFramework(null, FrameworkEvent.STOPPED_UPDATE,
				FrameworkEvent.STOPPED);
		stopping.states = new ArrayDeque<>(
				List.of(Bundle.RESOLVED, Bundle.RESOLVED, Bundle.STARTING, Bundle.RESOLVED));

		SecondStageLauncherImpl.waitForStop(stopping.framework, 0);

		assertEquals(2, stopping.waits);
		assertEquals(4, stopping.polls);
	}

	@Test
	void stoppedWhileTheRestartIsBeginningIsWaitedForAgain() throws Exception {
		// Felix reports STOPPED at once while the state is still STARTING
		StoppingFramework stopping = new StoppingFramework(null, FrameworkEvent.STOPPED_UPDATE,
				FrameworkEvent.STOPPED, FrameworkEvent.STOPPED);
		stopping.states = new ArrayDeque<>(List.of(Bundle.STARTING, Bundle.STARTING, Bundle.RESOLVED));

		SecondStageLauncherImpl.waitForStop(stopping.framework, 0);

		assertEquals(3, stopping.waits);
	}

	@Test
	void frameworkThatDoesNotRestartIsTreatedAsStopped() throws Exception {
		StoppingFramework stopping = new StoppingFramework(null, FrameworkEvent.STOPPED_UPDATE);
		stopping.states = new ArrayDeque<>(List.of(Bundle.RESOLVED));

		SecondStageLauncherImpl.waitForStop(stopping.framework, 0, 50);

		assertEquals(1, stopping.waits);
	}

	@Test
	void timeoutReturns() throws Exception {
		StoppingFramework stopping = new StoppingFramework(null, FrameworkEvent.WAIT_TIMEDOUT);

		SecondStageLauncherImpl.waitForStop(stopping.framework, 10);

		assertEquals(1, stopping.waits);
	}

	@Test
	void errorFailsTheLaunchWithTheCause() {
		Exception cause = new Exception("failed");
		StoppingFramework stopping = new StoppingFramework(cause, FrameworkEvent.ERROR);

		LaunchException e = assertThrows(LaunchException.class,
				() -> SecondStageLauncherImpl.waitForStop(stopping.framework, 0));

		assertSame(cause, e.getCause());
	}

	@Test
	void bootClasspathModifiedFailsTheLaunch() {
		StoppingFramework stopping = new StoppingFramework(null, FrameworkEvent.STOPPED_BOOTCLASSPATH_MODIFIED);

		assertThrows(LaunchException.class, () -> SecondStageLauncherImpl.waitForStop(stopping.framework, 0));
	}

	@Test
	void errorAfterAnUpdateFailsTheLaunch() {
		StoppingFramework stopping = new StoppingFramework(null, FrameworkEvent.STOPPED_UPDATE,
				FrameworkEvent.ERROR);
		stopping.states = new ArrayDeque<>(List.of(Bundle.ACTIVE));

		assertThrows(LaunchException.class, () -> SecondStageLauncherImpl.waitForStop(stopping.framework, 0));
		assertEquals(2, stopping.waits);
	}
}
