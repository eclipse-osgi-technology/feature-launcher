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
package org.eclipse.osgi.technology.featurelauncher.repository.spi.support;

import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_BEARER_TOKEN;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_NAME;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_PASSWORD;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_RELEASES_ENABLED;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_SNAPSHOTS_ENABLED;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_TRUST_STORE;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_TRUST_STORE_FORMAT;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_TRUST_STORE_PASSWORD;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_USER;

import java.util.List;
import java.util.Map;

/**
 * Reads the values of the configuration properties of a repository (160.2.1.3).
 */
public final class RepositoryProperties {

	private static final List<String> STRINGS = List.of(ARTIFACT_REPOSITORY_NAME, ARTIFACT_REPOSITORY_USER,
			ARTIFACT_REPOSITORY_PASSWORD, ARTIFACT_REPOSITORY_BEARER_TOKEN, ARTIFACT_REPOSITORY_TRUST_STORE,
			ARTIFACT_REPOSITORY_TRUST_STORE_FORMAT, ARTIFACT_REPOSITORY_TRUST_STORE_PASSWORD);

	private static final List<String> BOOLEANS = List.of(ARTIFACT_REPOSITORY_SNAPSHOTS_ENABLED,
			ARTIFACT_REPOSITORY_RELEASES_ENABLED);

	private RepositoryProperties() {
	}

	/**
	 * Checks the type of the value of each recognised property
	 * 
	 * @throws IllegalArgumentException if a value is not valid
	 */
	public static void validate(Map<String, Object> properties) {
		for (String key : STRINGS) {
			Object value = properties.get(key);
			if (value != null && !(value instanceof String)) {
				throw new IllegalArgumentException(
						String.format("The property '%s' must be a String but was %s", key, value.getClass().getName()));
			}
		}
		for (String key : BOOLEANS) {
			if (properties.get(key) != null) {
				parseBoolean(key, properties.get(key));
			}
		}
	}

	/** @return the value of a Boolean property, which is true if it is not set */
	public static boolean isEnabled(Map<String, Object> properties, String key) {
		Object value = properties.get(key);
		return value == null || parseBoolean(key, value);
	}

	private static boolean parseBoolean(String key, Object value) {
		if (value instanceof Boolean) {
			return (Boolean) value;
		}
		if (value instanceof String) {
			if ("true".equalsIgnoreCase((String) value)) {
				return true;
			}
			if ("false".equalsIgnoreCase((String) value)) {
				return false;
			}
		}
		throw new IllegalArgumentException(
				String.format("The property '%s' must be a Boolean, or true or false, but was '%s'", key, value));
	}
}
