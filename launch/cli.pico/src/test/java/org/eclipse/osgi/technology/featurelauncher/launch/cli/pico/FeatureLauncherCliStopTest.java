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
package org.eclipse.osgi.technology.featurelauncher.launch.cli.pico;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.service.featurelauncher.LaunchException;
import picocli.CommandLine;

/**
 * Tests the exit status when the launched framework has stopped, as defined in
 * "160.4.2.4 The Feature Launcher Command Line"
 */
public class FeatureLauncherCliStopTest {

	private static final String FEATURE = "{\"id\":\"tck:feature:1.0.0\"}";

	final PrintStream originalOut = System.out;
	final PrintStream originalErr = System.err;
	final ByteArrayOutputStream out = new ByteArrayOutputStream();
	final ByteArrayOutputStream err = new ByteArrayOutputStream();

	@BeforeEach
	public void setUp() {
		out.reset();
		err.reset();
		System.setOut(new PrintStream(out));
		System.setErr(new PrintStream(err));
		TestSecondStageLauncher.launchers.clear();
		TestSecondStageLauncher.stopFailure = null;
	}

	@AfterEach
	public void tearDown() {
		System.setOut(originalOut);
		System.setErr(originalErr);
		TestSecondStageLauncher.stopFailure = null;
	}

	@Test
	public void frameworkThatStopsNormallyExitsWithZero() {
		assertEquals(0, new CommandLine(new FeatureLauncherCli()).execute(FEATURE));

		assertEquals(1, TestSecondStageLauncher.launchers.size());
	}

	@Test
	public void frameworkThatStopsWithAnErrorExitsWithOne() {
		TestSecondStageLauncher.stopFailure = new LaunchException("The framework stopped with an ERROR event");

		assertEquals(1, new CommandLine(new FeatureLauncherCli()).execute(FEATURE));

		assertFalse(err.toString().isEmpty());
		assertTrue(err.toString().contains("ERROR event"));
	}

	@Test
	public void defaultStorageIsDeletedOnceTheFrameworkHasStopped() throws Exception {
		long before = defaultStorageDirs();

		assertEquals(0, new CommandLine(new FeatureLauncherCli()).execute(FEATURE));

		assertFalse(defaultStorageDirs() > before, "the default storage directory was left behind");
	}

	@Test
	public void defaultStorageIsDeletedByADryRun() throws Exception {
		long before = defaultStorageDirs();

		assertEquals(0, new CommandLine(new FeatureLauncherCli()).execute("--impl-dry-run", FEATURE));

		assertFalse(defaultStorageDirs() > before, "the default storage directory was left behind");
	}

	private static long defaultStorageDirs() throws Exception {
		try (var s = java.nio.file.Files.list(java.nio.file.Path.of(System.getProperty("java.io.tmpdir")))) {
			return s.filter(p -> p.getFileName().toString().startsWith("osgi_")).count();
		}
	}
}
