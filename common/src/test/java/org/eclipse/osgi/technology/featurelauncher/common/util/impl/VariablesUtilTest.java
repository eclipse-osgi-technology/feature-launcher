/**
 * Copyright (c) 2026 Contributors to the Eclipse Foundation.
 * All rights reserved.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 */
package org.eclipse.osgi.technology.featurelauncher.common.util.impl;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.Map;

import org.junit.jupiter.api.Test;

public class VariablesUtilTest {

	private static final Map<String, Object> VARIABLES = Map.of("port", new BigDecimal(5432), "enabled",
			Boolean.TRUE, "host", "db");

	@Test
	void configurationAppliesTheTypeOfTheKey() {
		Map<String, Object> result = VariablesUtil.maybeSubstituteConfigurationVariables(Map.of(
				"port:Integer", "${port}",
				"timeout:Long", "${port}",
				"enabled:Boolean", "${enabled}",
				"url", "jdbc:postgresql://${host}:${port}/x",
				"name:String", "${host}"), VARIABLES);

		assertEquals(Map.of(
				"port", 5432,
				"timeout", 5432L,
				"enabled", Boolean.TRUE,
				"url", "jdbc:postgresql://db:5432/x",
				"name", "db"), result);
	}

	@Test
	void configurationWithoutATypeIsAString() {
		assertEquals(Map.of("port", "5432"),
				VariablesUtil.maybeSubstituteConfigurationVariables(Map.of("port", "${port}"), VARIABLES));
	}

	@Test
	void configurationKeepsAKeyWithAnUnknownType() {
		assertEquals(Map.of("a:b", "db"),
				VariablesUtil.maybeSubstituteConfigurationVariables(Map.of("a:b", "${host}"), VARIABLES));
	}

	@Test
	void configurationRejectsAValueOfTheWrongType() {
		assertThrows(IllegalArgumentException.class,
				() -> VariablesUtil.maybeSubstituteConfigurationVariables(Map.of("port:Integer", "${host}"),
						VARIABLES));
		assertThrows(IllegalArgumentException.class,
				() -> VariablesUtil.maybeSubstituteConfigurationVariables(Map.of("enabled:Boolean", "${host}"),
						VARIABLES));
	}

	@Test
	void launchPropertiesKeepTheirKeys() {
		assertEquals(Map.of("port:Integer", "5432"),
				VariablesUtil.maybeSubstituteVariables(Map.of("port:Integer", "${port}"), VARIABLES));
	}
}
