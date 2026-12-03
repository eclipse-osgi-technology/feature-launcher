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
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import picocli.CommandLine;

/**
 * Tests the values of the options and the exit status, as defined in "160.4.2.4
 * The Feature Launcher Command Line"
 */
public class FeatureLauncherCliArgumentsTest {

	private static final int INVALID_ARGUMENTS = 2;

	private static final String FEATURE = "{\"id\":\"tck:feature:1.0.0\",\"variables\":"
			+ "{\"flag\":false,\"number\":1,\"text\":\"x\"}}";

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
	}

	@AfterEach
	public void restoreStreams() {
		System.setOut(originalOut);
		System.setErr(originalErr);
	}

	private int run(String... options) {
		List<String> args = new ArrayList<>(List.of(options));
		args.add(FEATURE);
		return new CommandLine(new FeatureLauncherCli()).execute(args.toArray(String[]::new));
	}

	private void assertInvalidArguments(int exitCode) {
		assertEquals(INVALID_ARGUMENTS, exitCode);
		assertFalse(err.toString().isEmpty());
		assertTrue(TestSecondStageLauncher.launchers.isEmpty());
	}

	@Test
	public void variablesTakeTheTypeOfTheirDefault() {
		assertEquals(0, run("-v", "flag=true", "-v", "number=2.50", "-v", "text=007", "-v", "other=true"));

		assertEquals(Map.of("flag", Boolean.TRUE, "number", new BigDecimal("2.50"), "text", "007", "other", "true"),
				TestSecondStageLauncher.launchers.get(0).getVariableOverrides());
	}

	@Test
	public void variableThatCannotBeConvertedIsInvalid() {
		assertInvalidArguments(run("-v", "flag=yes"));
	}

	@Test
	public void numberVariableThatCannotBeConvertedIsInvalid() {
		assertInvalidArguments(run("-v", "number=1."));
	}

	@Test
	public void configurationTimeoutIsALong() {
		assertEquals(0, run("-c", "configuration.timeout=-1", "-c", "other=5"));

		assertEquals(Map.of("configuration.timeout", -1L, "other", "5"),
				TestSecondStageLauncher.launchers.get(0).getConfigurationProperties());
	}

	@Test
	public void configurationTimeoutThatIsNotALongIsInvalid() {
		assertInvalidArguments(run("-c", "configuration.timeout=abc"));
	}

	@Test
	public void emptyKeyIsInvalid() {
		assertInvalidArguments(run("-l", "=value"));
	}

	@Test
	public void valueWithoutAnEqualsSignIsInvalid() {
		assertInvalidArguments(run("-v", "flag"));
	}

	@Test
	public void launchPropertyKeepsTheRestAfterTheFirstEqualsSign() {
		assertEquals(0, run("-l", "key=a=b,c", "-l", "key2= "));

		Map<String, String> properties = TestSecondStageLauncher.launchers.get(0).getFrameworkProperties();
		assertEquals("a=b,c", properties.get("key"));
		assertEquals(" ", properties.get("key2"));
	}

	@Test
	public void repositoryPropertyValueMayContainCommas() {
		String remote = "https://repo.example.org/maven2/";
		assertEquals(0, run("-a", remote + ",name=one,two", "-a", remote + ",snapshot=false"), err.toString());

		List<?> repositories = TestSecondStageLauncher.launchers.get(0).getRepositories();
		assertEquals(1, repositories.size());
		assertTrue(out.toString().contains("name=one,two"));
	}

	@Test
	public void repositoryPropertyThatCannotBeConvertedIsInvalid() {
		assertInvalidArguments(run("-a", "https://repo.example.org/maven2/,snapshot=yes"));
	}

	@Test
	public void repositoryPropertyWithoutAKeyIsInvalid() {
		assertInvalidArguments(run("-a", "https://repo.example.org/maven2/,=value"));
	}

	@Test
	public void unusableDecoratorIsInvalid() {
		assertInvalidArguments(run("-d", "org.example.NoSuchClass"));
	}

	@Test
	public void decoratorWithoutAPublicConstructorIsInvalid() {
		assertInvalidArguments(run("-d", NoPublicConstructor.class.getName()));
	}

	@Test
	public void extensionHandlerWithoutAPublicConstructorIsInvalid() {
		assertInvalidArguments(run("-e", "ext=" + NoPublicConstructor.class.getName()));
	}

	@Test
	public void extensionHandlerWithoutANameIsInvalid() {
		assertInvalidArguments(run("-e", AddVariableExtensionHandler.class.getName()));
	}

	@Test
	public void malformedFeatureJsonFailsTheLaunchAndIsNotInvalidArguments() {
		int exitCode = new CommandLine(new FeatureLauncherCli()).execute("{\"id\":");

		assertEquals(1, exitCode);
		assertFalse(err.toString().isEmpty());
		assertTrue(TestSecondStageLauncher.launchers.isEmpty());
	}

	public static class NoPublicConstructor extends AddVariableExtensionHandler {
		public NoPublicConstructor(String unused) {
		}
	}

	@Test
	public void featureFileMayHaveAnyName(@TempDir Path dir) throws Exception {
		Path file = Files.writeString(dir.resolve("feature.txt"), FEATURE);

		assertEquals(0, new CommandLine(new FeatureLauncherCli()).execute("-f", file.toString()));
		assertEquals(1, TestSecondStageLauncher.launchers.size());
	}

	@Test
	public void missingFeatureFileIsInvalid(@TempDir Path dir) {
		assertInvalidArguments(new CommandLine(new FeatureLauncherCli()).execute("-f", dir.resolve("missing.json").toString()));
	}
}
