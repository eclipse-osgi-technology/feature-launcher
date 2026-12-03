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
package org.eclipse.osgi.technology.featurelauncher.common.util.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.net.URI;
import java.util.List;
import java.util.Map;

import org.eclipse.osgi.technology.featurelauncher.common.util.impl.CommandLineArguments.InvalidArgumentsException;
import org.junit.jupiter.api.Test;
import org.osgi.service.feature.Feature;
import org.osgi.service.featurelauncher.decorator.AbandonOperationException;
import org.osgi.service.featurelauncher.decorator.DecoratorBuilderFactory;
import org.osgi.service.featurelauncher.decorator.FeatureDecorator;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;

public class CommandLineArgumentsTest {

	public static class Usable implements FeatureDecorator {
		@Override
		public Feature decorate(Feature feature, List<ArtifactRepository> artifactRepositories,
				FeatureDecoratorBuilder decoratedFeatureBuilder, DecoratorBuilderFactory factory)
				throws AbandonOperationException {
			return feature;
		}
	}

	static class NotPublic extends Usable {
		public NotPublic() {
		}
	}

	public static class NoPublicConstructor extends Usable {
		public NoPublicConstructor(String unused) {
		}
	}

	public static class NotADecorator {
	}

	private static void invalid(Runnable action) {
		assertThrows(InvalidArgumentsException.class, action::run);
	}

	@Test
	void keyValueSplitsAtTheFirstEqualsSign() {
		Map.Entry<String, String> entry = CommandLineArguments.keyValue("-l", " k =a=b,c\\d\"e ");
		assertEquals(" k ", entry.getKey());
		assertEquals("a=b,c\\d\"e ", entry.getValue());
		assertEquals("", CommandLineArguments.keyValue("-l", "k=").getValue());
	}

	@Test
	void keyValueNeedsAnEqualsSignAndAKey() {
		invalid(() -> CommandLineArguments.keyValue("-l", "novalue"));
		invalid(() -> CommandLineArguments.keyValue("-l", "=value"));
		invalid(() -> CommandLineArguments.keyValue("-l", ""));
	}

	@Test
	void launchPropertiesTakeTheLastValueAndAreStrings() {
		Map<String, String> properties = CommandLineArguments
				.launchProperties(List.of("a=1", "b=true", "a=2"));
		assertEquals(Map.of("a", "2", "b", "true"), properties);
		invalid(() -> CommandLineArguments.launchProperties(List.of("=1")));
	}

	@Test
	void variablesTakeTheTypeOfTheDefault() {
		Map<String, Object> declared = Map.of("flag", Boolean.FALSE, "number", BigDecimal.ONE, "text",
				"x");

		Map<String, Object> overrides = CommandLineArguments.variableOverrides(List.of("flag=true",
				"number=-1.5e3", "text=007", "other=true", "flag=false"), declared);

		assertEquals(Boolean.FALSE, overrides.get("flag"));
		assertEquals(new BigDecimal("-1.5e3"), overrides.get("number"));
		assertEquals("007", overrides.get("text"));
		assertEquals("true", overrides.get("other"));
	}

	@Test
	void variablesAreRejectedIfTheyCannotBeConverted() {
		Map<String, Object> declared = Map.of("flag", Boolean.FALSE, "number", BigDecimal.ONE);
		for (String bad : List.of("flag=yes", "flag=TRUE", "flag=", "flag= true", "number=abc",
				"number=", "number=01", "number=+1", "number=.5", "number=1.", "number=0x10",
				"number=NaN", "number= 1")) {
			invalid(() -> CommandLineArguments.variableOverrides(List.of(bad), declared));
		}
	}

	@Test
	void configurationTimeoutIsALong() {
		Map<String, Object> configuration = CommandLineArguments
				.configuration(List.of("configuration.timeout=-1", "other=5"));
		assertEquals(-1L, configuration.get("configuration.timeout"));
		assertEquals("5", configuration.get("other"));

		for (String bad : List.of("configuration.timeout=", "configuration.timeout=1.5",
				"configuration.timeout=abc", "configuration.timeout=+1",
				"configuration.timeout=99999999999999999999", "configuration.timeout= 1")) {
			invalid(() -> CommandLineArguments.configuration(List.of(bad)));
		}
	}

	@Test
	void repositoriesHaveOneOptionalPropertyEach() {
		Map<URI, Map<String, Object>> repositories = CommandLineArguments.artifactRepositories(
				List.of("file:/one/", "file:/two/,snapshot=false", "file:/two/,name=a,b",
						"file:/c%2Cd/,release=true"));

		assertEquals(3, repositories.size());
		assertEquals(Map.of(), repositories.get(URI.create("file:/one/")));
		assertEquals(Map.of("snapshot", Boolean.FALSE, "name", "a,b"),
				repositories.get(URI.create("file:/two/")));
		assertEquals(Map.of("release", Boolean.TRUE), repositories.get(URI.create("file:/c%2Cd/")));
	}

	@Test
	void aReplacedValueIsNotConverted() {
		Map<String, Object> declared = Map.of("flag", Boolean.FALSE);

		assertEquals(Map.of("flag", Boolean.TRUE),
				CommandLineArguments.variableOverrides(List.of("flag=yes", "flag=true"), declared));
		assertEquals(Map.of("configuration.timeout", 1000L), CommandLineArguments.configuration(
				List.of("configuration.timeout=abc", "configuration.timeout=1000")));
		assertEquals(Map.of(URI.create("file:/one/"), Map.of("snapshot", Boolean.TRUE)),
				CommandLineArguments.artifactRepositories(
						List.of("file:/one/,snapshot=yes", "file:/one/,snapshot=true")));

		invalid(() -> CommandLineArguments.configuration(
				List.of("configuration.timeout=1000", "configuration.timeout=abc")));
	}

	@Test
	void repositoriesAreRejectedIfTheyAreNotValid() {
		for (String bad : List.of("", ",name=x", "file:/one/,", "file:/one/,novalue",
				"file:/one/,=x", "file:/one/,snapshot=yes", "file:/one/,release=", "not a uri")) {
			invalid(() -> CommandLineArguments.artifactRepositories(List.of(bad)));
		}
	}

	@Test
	void classesMustBeUsable() {
		ClassLoader loader = getClass().getClassLoader();
		String usable = Usable.class.getName();

		assertEquals(List.of(Usable.class),
				CommandLineArguments.decorators(List.of(usable), FeatureDecorator.class, loader));
		assertEquals(Map.of("ext", Usable.class), CommandLineArguments
				.extensionHandlers(List.of("ext=" + usable), FeatureDecorator.class, loader));

		for (String bad : List.of("", "no.such.Class", NotPublic.class.getName(),
				NoPublicConstructor.class.getName(), NotADecorator.class.getName())) {
			invalid(() -> CommandLineArguments.decorators(List.of(bad), FeatureDecorator.class,
					loader));
			invalid(() -> CommandLineArguments.extensionHandlers(List.of("ext=" + bad),
					FeatureDecorator.class, loader));
		}
		invalid(() -> CommandLineArguments.extensionHandlers(List.of(usable),
				FeatureDecorator.class, loader));
		invalid(() -> CommandLineArguments.extensionHandlers(List.of("=" + usable),
				FeatureDecorator.class, loader));
	}

	@Test
	void onlyTheLastHandlerOfAnExtensionIsChecked() {
		ClassLoader loader = getClass().getClassLoader();
		String usable = Usable.class.getName();

		assertEquals(Map.of("ext", Usable.class),
				CommandLineArguments.extensionHandlers(
						List.of("ext=no.such.Class", "ext=" + usable), FeatureDecorator.class,
						loader));
		assertEquals(Map.of("ext", Usable.class, "other", Usable.class),
				CommandLineArguments.extensionHandlers(
						List.of("ext=" + usable, "other=" + usable), FeatureDecorator.class,
						loader));

		invalid(() -> CommandLineArguments.extensionHandlers(
				List.of("ext=" + usable, "ext=no.such.Class"), FeatureDecorator.class, loader));
		invalid(() -> CommandLineArguments.extensionHandlers(
				List.of("ext=" + usable, "other=no.such.Class"), FeatureDecorator.class, loader));
	}
}
