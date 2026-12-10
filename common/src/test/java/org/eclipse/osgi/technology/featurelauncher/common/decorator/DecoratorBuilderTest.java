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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;

import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.DecorationContext;
import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.MutableRepositoryList;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.osgi.service.feature.Feature;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.decorator.FeatureDecorator;
import org.osgi.service.featurelauncher.decorator.FeatureExtensionHandler;

/**
 * Tests that the builders replace the content that they are given, and that
 * each decorator and handler is given the result of the previous one
 */
public class DecoratorBuilderTest {

	private static final String FEATURE = "{\"id\":\"tck:feature:1.0.0\",\"complete\":true,"
			+ "\"variables\":{\"one\":\"1\",\"two\":\"2\"},"
			+ "\"bundles\":[{\"id\":\"tck:bundle:1.0.0\"}],"
			+ "\"extensions\":{\"first\":{\"kind\":\"optional\",\"type\":\"json\",\"json\":{}},"
			+ "\"second\":{\"kind\":\"optional\",\"type\":\"json\",\"json\":{}}}}";

	FeatureService			featureService;
	Feature					feature;
	DecorationContext<?>	context;

	@BeforeEach
	public void setUp() throws Exception {
		featureService = ServiceLoader.load(FeatureService.class).findFirst().get();
		feature = featureService.readFeature(new StringReader(FEATURE));
		context = new DecorationContext<>((f, e, r, b, d) -> f);
	}

	private Feature decorate(FeatureDecorator decorator) throws Exception {
		return context.executeFeatureDecorators(featureService, feature, new MutableRepositoryList(),
				List.of(decorator));
	}

	@Test
	public void setVariableKeepsTheOtherVariables() throws Exception {
		Feature decorated = decorate((f, r, b, d) -> b.setVariable("one", "changed").build());

		assertEquals(Map.of("one", "changed", "two", "2"), decorated.getVariables());
	}

	@Test
	public void setVariablesReplacesTheVariables() throws Exception {
		Feature decorated = decorate((f, r, b, d) -> b.setVariables(Map.of("three", true)).build());

		assertEquals(Map.of("three", true), decorated.getVariables());
	}

	@Test
	public void aVariableWithoutADefaultIsKept() throws Exception {
		Feature withoutDefault = featureService.readFeature(new StringReader(
				"{\"id\":\"tck:feature:1.0.0\",\"variables\":{\"req\":null,\"s\":\"x\"}}"));
		Map<String, Object> expected = new HashMap<>();
		expected.put("req", null);
		expected.put("s", "x");

		Feature copied = context.executeFeatureDecorators(featureService, withoutDefault,
				new MutableRepositoryList(), List.of((f, r, b, d) -> b.setVariables(new HashMap<>(f.getVariables())).build()));
		Feature changed = context.executeFeatureDecorators(featureService, withoutDefault,
				new MutableRepositoryList(), List.of((f, r, b, d) -> b.setVariable("other", null).build()));

		assertEquals(expected, copied.getVariables());
		assertTrue(changed.getVariables().containsKey("other"));
		assertNull(changed.getVariables().get("other"));
	}

	@Test
	public void variablesMustBeAStringABooleanOrANumber() throws Exception {
		decorate((f, r, b, d) -> {
			assertThrows(IllegalArgumentException.class, () -> b.setVariable("bad", new Object()));
			assertThrows(IllegalArgumentException.class, () -> b.setVariables(Map.of("bad", List.of())));
			b.setVariable("string", "text").setVariable("boolean", false).setVariable("number", BigDecimal.TEN);
			return b.build();
		});
	}

	@Test
	public void replacingWithNothingDiscardsTheContent() throws Exception {
		Feature decorated = decorate((f, r, b, d) -> b.setBundles(List.of()).setConfigurations(List.of())
				.setVariables(Map.of()).setExtensions(List.of()).build());

		assertTrue(decorated.getBundles().isEmpty());
		assertTrue(decorated.getConfigurations().isEmpty());
		assertTrue(decorated.getVariables().isEmpty());
		assertTrue(decorated.getExtensions().isEmpty());
	}

	@Test
	public void setExtensionsReplacesTheExtensions() throws Exception {
		Feature decorated = decorate(
				(f, r, b, d) -> b.setExtensions(List.of(f.getExtensions().get("first"))).build());

		assertEquals(List.of("first"), new ArrayList<>(decorated.getExtensions().keySet()));
	}

	@Test
	public void unchangedBuildKeepsTheContent() throws Exception {
		Feature decorated = decorate((f, r, b, d) -> b.build());

		assertEquals(feature.getVariables(), decorated.getVariables());
		assertEquals(feature.getExtensions().keySet(), decorated.getExtensions().keySet());
		assertEquals(1, decorated.getBundles().size());
	}

	@Test
	public void eachDecoratorIsGivenTheResultOfThePreviousOne() throws Exception {
		List<Feature> given = new ArrayList<>();
		FeatureDecorator first = (f, r, b, d) -> b.setVariable("one", "from first").build();
		FeatureDecorator second = (f, r, b, d) -> {
			given.add(f);
			return b.setVariable("two", "from second").build();
		};

		Feature decorated = context.executeFeatureDecorators(featureService, feature, new MutableRepositoryList(),
				List.of(first, second));

		assertEquals("from first", given.get(0).getVariables().get("one"));
		// The builder of the second starts from what the first returned
		assertEquals(Map.of("one", "from first", "two", "from second"), decorated.getVariables());
	}

	@Test
	public void eachHandlerIsGivenTheResultOfThePreviousOne() throws Exception {
		List<Feature> given = new ArrayList<>();
		List<Feature> returned = new ArrayList<>();
		FeatureExtensionHandler handler = (f, e, r, b, d) -> {
			given.add(f);
			Feature built = b.setClassifier(e.getName()).build();
			returned.add(built);
			return built;
		};

		Feature handled = context.executeFeatureExtensionHandlers(featureService, feature,
				new MutableRepositoryList(), Map.of("first", handler, "second", handler));

		assertEquals(2, given.size());
		assertEquals(feature, given.get(0));
		assertEquals(returned.get(0), given.get(1));
		assertEquals(returned.get(1), handled);
	}
}
