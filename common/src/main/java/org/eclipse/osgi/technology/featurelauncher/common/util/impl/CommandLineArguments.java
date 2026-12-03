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

import static org.osgi.service.featurelauncher.FeatureLauncherConstants.CONFIGURATION_TIMEOUT;
import static org.osgi.service.featurelauncher.repository.ArtifactRepositoryConstants.ARTIFACT_REPOSITORY_RELEASES_ENABLED;
import static org.osgi.service.featurelauncher.repository.ArtifactRepositoryConstants.ARTIFACT_REPOSITORY_SNAPSHOTS_ENABLED;

import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Reads the values of the options of the Feature Launcher command line, as
 * described in "160.4.2.4 The Feature Launcher Command Line", so that every
 * command line implementation reads them in the same way.
 */
public final class CommandLineArguments {

	/**
	 * The command line arguments are not valid, so the Feature must not be
	 * launched
	 */
	public static final class InvalidArgumentsException extends RuntimeException {

		private static final long serialVersionUID = 4113338120247349404L;

		public InvalidArgumentsException(String message) {
			super(message);
		}

		public InvalidArgumentsException(String message, Throwable cause) {
			super(message, cause);
		}
	}

	private static final Pattern	LONG	= Pattern.compile("-?[0-9]+");
	private static final Pattern	NUMBER	= Pattern
			.compile("-?(0|[1-9][0-9]*)(\\.[0-9]+)?([eE][+-]?[0-9]+)?");

	private CommandLineArguments() {
	}

	/**
	 * Splits a value at its first equals sign, without trimming or unescaping
	 * anything
	 */
	public static Map.Entry<String, String> keyValue(String option, String value) {
		int equals = value.indexOf('=');
		if (equals < 0) {
			throw invalid(option, value, "it has no equals sign");
		}
		if (equals == 0) {
			throw invalid(option, value, "the key is empty");
		}
		return Map.entry(value.substring(0, equals), value.substring(equals + 1));
	}

	/**
	 * The properties of <code>-l</code>, which are always Strings. The last
	 * occurrence of a key wins.
	 */
	public static Map<String, String> launchProperties(List<String> values) {
		Map<String, String> properties = new LinkedHashMap<>();
		for (String value : values) {
			Map.Entry<String, String> entry = keyValue("-l", value);
			properties.put(entry.getKey(), entry.getValue());
		}
		return properties;
	}

	/**
	 * The last occurrence of each key, so that a value which is replaced is
	 * never converted
	 */
	private static Map<String, String> lastValues(String option, List<String> values) {
		Map<String, String> last = new LinkedHashMap<>();
		for (String value : values) {
			Map.Entry<String, String> entry = keyValue(option, value);
			last.put(entry.getKey(), value);
		}
		return last;
	}

	/**
	 * The overrides of <code>-v</code>. Each takes the type of the default
	 * that the Feature gives that variable, which is a String if there is no
	 * default.
	 *
	 * @param featureVariables the variables of the Feature, with their defaults
	 */
	public static Map<String, Object> variableOverrides(List<String> values,
			Map<String, Object> featureVariables) {
		Map<String, Object> overrides = new LinkedHashMap<>();
		for (String value : lastValues("-v", values).values()) {
			Map.Entry<String, String> entry = keyValue("-v", value);
			Object type = featureVariables.get(entry.getKey());
			Object converted;
			if (type instanceof Boolean) {
				converted = toBoolean("-v", value, entry.getValue());
			} else if (type instanceof BigDecimal) {
				if (!NUMBER.matcher(entry.getValue()).matches()) {
					throw invalid("-v", value, "it is not a number");
				}
				converted = new BigDecimal(entry.getValue());
			} else {
				converted = entry.getValue();
			}
			overrides.put(entry.getKey(), converted);
		}
		return overrides;
	}

	/**
	 * The properties of <code>-c</code>. <code>configuration.timeout</code> is
	 * a Long and the rest are Strings.
	 */
	public static Map<String, Object> configuration(List<String> values) {
		Map<String, Object> configuration = new LinkedHashMap<>();
		for (String value : lastValues("-c", values).values()) {
			Map.Entry<String, String> entry = keyValue("-c", value);
			Object converted = entry.getValue();
			if (CONFIGURATION_TIMEOUT.equals(entry.getKey())) {
				converted = toLong("-c", value, entry.getValue());
			}
			configuration.put(entry.getKey(), converted);
		}
		return configuration;
	}

	/**
	 * The artifact repositories of <code>-a</code>. Each value is a URI that
	 * may be followed by a comma and one key and value. Repeating a URI gives
	 * more properties to the same repository.
	 */
	public static Map<URI, Map<String, Object>> artifactRepositories(List<String> values) {
		// The whole value of the last occurrence of each key, for each URI
		Map<URI, Map<String, String>> last = new LinkedHashMap<>();
		for (String value : values) {
			int comma = value.indexOf(',');
			String uri = comma < 0 ? value : value.substring(0, comma);
			if (uri.isEmpty()) {
				throw invalid("-a", value, "the URI is empty");
			}
			URI parsed;
			try {
				parsed = new URI(uri);
			} catch (java.net.URISyntaxException e) {
				throw new InvalidArgumentsException(
						"The value '" + value + "' of -a does not start with a URI", e);
			}
			Map<String, String> properties = last.computeIfAbsent(parsed, u -> new LinkedHashMap<>());
			if (comma >= 0) {
				properties.put(keyValue("-a", value.substring(comma + 1)).getKey(), value);
			}
		}

		Map<URI, Map<String, Object>> repositories = new LinkedHashMap<>();
		for (Map.Entry<URI, Map<String, String>> repository : last.entrySet()) {
			Map<String, Object> properties = new LinkedHashMap<>();
			for (String value : repository.getValue().values()) {
				Map.Entry<String, String> entry = keyValue("-a", value.substring(value.indexOf(',') + 1));
				Object converted = entry.getValue();
				if (ARTIFACT_REPOSITORY_SNAPSHOTS_ENABLED.equals(entry.getKey())
						|| ARTIFACT_REPOSITORY_RELEASES_ENABLED.equals(entry.getKey())) {
					converted = toBoolean("-a", value, entry.getValue());
				}
				properties.put(entry.getKey(), converted);
			}
			repositories.put(repository.getKey(), properties);
		}
		return repositories;
	}

	/**
	 * The classes of <code>-d</code>, each of which is checked to be usable
	 */
	public static List<Class<?>> decorators(List<String> values, Class<?> type,
			ClassLoader loader) {
		List<Class<?>> classes = new ArrayList<>();
		for (String value : values) {
			classes.add(usableClass("-d", value, value, type, loader));
		}
		return classes;
	}

	/**
	 * The extension names and classes of <code>-e</code>, each of which is
	 * checked to be usable
	 */
	public static Map<String, Class<?>> extensionHandlers(List<String> values, Class<?> type,
			ClassLoader loader) {
		Map<String, Class<?>> handlers = new LinkedHashMap<>();
		// A later handler replaces an earlier one for the same extension, so
		// only the last is used and needs to be valid
		for (String value : lastValues("-e", values).values()) {
			Map.Entry<String, String> entry = keyValue("-e", value);
			handlers.put(entry.getKey(),
					usableClass("-e", value, entry.getValue(), type, loader));
		}
		return handlers;
	}

	private static Class<?> usableClass(String option, String value, String name, Class<?> type,
			ClassLoader loader) {
		if (name.isEmpty()) {
			throw invalid(option, value, "the class name is empty");
		}
		Class<?> found;
		try {
			found = Class.forName(name, false, loader);
		} catch (ClassNotFoundException | LinkageError e) {
			throw new InvalidArgumentsException(
					"The class '" + name + "' given to " + option + " cannot be loaded", e);
		}
		if (!type.isAssignableFrom(found)) {
			throw invalid(option, value, "the class is not a " + type.getSimpleName());
		}
		if (!Modifier.isPublic(found.getModifiers())) {
			throw invalid(option, value, "the class is not public");
		}
		try {
			found.getConstructor();
		} catch (NoSuchMethodException e) {
			throw new InvalidArgumentsException("The class '" + name + "' given to " + option
					+ " has no public zero-argument constructor", e);
		}
		return found;
	}

	private static Boolean toBoolean(String option, String value, String text) {
		if ("true".equals(text)) {
			return Boolean.TRUE;
		} else if ("false".equals(text)) {
			return Boolean.FALSE;
		}
		throw invalid(option, value, "it is not exactly true or false");
	}

	private static Long toLong(String option, String value, String text) {
		if (LONG.matcher(text).matches()) {
			try {
				return Long.valueOf(text);
			} catch (NumberFormatException e) {
				// Too large, reported below
			}
		}
		throw invalid(option, value, "it is not a Long");
	}

	private static InvalidArgumentsException invalid(String option, String value, String reason) {
		return new InvalidArgumentsException(
				"The value '" + value + "' of " + option + " is not valid: " + reason);
	}
}
