/**
 * Copyright (c) 2024 Kentyou and others.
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

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Util for variables substitution operations.
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Nov 2, 2024
 */
public class VariablesUtil {

	private static final Pattern PLACEHOLDER_PATTERN = Pattern.compile("\\$\\{(.+?)\\}");

	/**
	 * The scalar types of the Configurator syntax. A Feature Service retains the
	 * type of a configuration key whose value contains a placeholder, so that the
	 * type is applied after the variables are replaced (Feature Service 159.6).
	 */
	private static final Map<String, Function<String, Object>> TYPES = Map.ofEntries(
			Map.entry("String", v -> v),
			Map.entry("Integer", v -> new BigDecimal(v).intValueExact()),
			Map.entry("int", v -> new BigDecimal(v).intValueExact()),
			Map.entry("Long", v -> new BigDecimal(v).longValueExact()),
			Map.entry("long", v -> new BigDecimal(v).longValueExact()),
			Map.entry("Short", v -> new BigDecimal(v).shortValueExact()),
			Map.entry("short", v -> new BigDecimal(v).shortValueExact()),
			Map.entry("Byte", v -> new BigDecimal(v).byteValueExact()),
			Map.entry("byte", v -> new BigDecimal(v).byteValueExact()),
			Map.entry("Double", Double::valueOf),
			Map.entry("double", Double::valueOf),
			Map.entry("Float", Float::valueOf),
			Map.entry("float", Float::valueOf),
			Map.entry("Boolean", VariablesUtil::toBoolean),
			Map.entry("boolean", VariablesUtil::toBoolean),
			Map.entry("Character", VariablesUtil::toCharacter),
			Map.entry("char", VariablesUtil::toCharacter));
	
	public static Map<String, Object> maybeSubstituteVariables(Map<String, Object> properties, Map<String, Object> variables) throws IllegalArgumentException {
		return substitute(properties, variables, false);
	}

	/**
	 * Replaces the variables in configuration properties. A key with a type, for
	 * example {@code port:Integer}, loses the type and its value is converted to
	 * it after the replacement.
	 */
	public static Map<String, Object> maybeSubstituteConfigurationVariables(Map<String, Object> properties,
			Map<String, Object> variables) throws IllegalArgumentException {
		return substitute(properties, variables, true);
	}

	private static Map<String, Object> substitute(Map<String, Object> properties, Map<String, Object> variables,
			boolean typedKeys) throws IllegalArgumentException {
		if (!properties.isEmpty() && !variables.isEmpty()) {
			Map<String, Object> substituted = new HashMap<>();

			for (Map.Entry<String, Object> propertyEntry : properties.entrySet()) {
				String propertyName = propertyEntry.getKey();

				Object rawPropertyValue = propertyEntry.getValue();
				
				if (rawPropertyValue instanceof String s) {
					Matcher matcher = PLACEHOLDER_PATTERN.matcher(s);
					StringBuilder sb = new StringBuilder();
					int from = 0;
					while(matcher.find()) {
						sb.append(s, from, matcher.start());
						String name = matcher.group(1);
						if(!variables.containsKey(name)) {
							throw new IllegalArgumentException("There is no variable defined for name " + name);
						}
						sb.append(variables.get(name));
						from = matcher.end();
					}
					if(s.length() > from) {
						sb.append(s, from, s.length());
					}
					if (typedKeys) {
						putTyped(substituted, propertyName, sb.toString());
					} else {
						substituted.put(propertyName, sb.toString());
					}
				} else {
					substituted.put(propertyName, rawPropertyValue);
				}

			}

			return substituted;
		}

		return new HashMap<>(properties);
	}

	private static void putTyped(Map<String, Object> properties, String key, String value) {
		int idx = key.indexOf(':');
		Function<String, Object> type = idx > 0 ? TYPES.get(key.substring(idx + 1)) : null;
		if (type == null) {
			properties.put(key, value);
			return;
		}
		try {
			properties.put(key.substring(0, idx), type.apply(value));
		} catch (RuntimeException e) {
			throw new IllegalArgumentException(
					"The value " + value + " of the configuration property " + key + " cannot be converted", e);
		}
	}

	private static Boolean toBoolean(String value) {
		if ("true".equalsIgnoreCase(value) || "false".equalsIgnoreCase(value)) {
			return Boolean.valueOf(value);
		}
		throw new IllegalArgumentException("Not a boolean: " + value);
	}

	private static Character toCharacter(String value) {
		if (value.length() == 1) {
			return value.charAt(0);
		}
		throw new IllegalArgumentException("Not a single character: " + value);
	}
}
