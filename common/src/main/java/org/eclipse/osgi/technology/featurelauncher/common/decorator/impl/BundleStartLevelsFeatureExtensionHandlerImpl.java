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
package org.eclipse.osgi.technology.featurelauncher.common.decorator.impl;

import static org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.FeatureDecorationConstants.BUNDLE_START_LEVELS_DEFAULT;
import static org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.FeatureDecorationConstants.BUNDLE_START_LEVELS_MINIMUM;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;

import org.osgi.service.feature.Feature;
import org.osgi.service.feature.FeatureExtension;
import org.osgi.service.featurelauncher.decorator.AbandonOperationException;
import org.osgi.service.featurelauncher.decorator.DecoratorBuilderFactory;
import org.osgi.service.featurelauncher.decorator.FeatureExtensionHandler;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;

/**
 * Implementation of
// * {@link FeatureExtensionHandler}
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Oct 19, 2024
 */
public class BundleStartLevelsFeatureExtensionHandlerImpl implements FeatureExtensionHandler {

	private static final String BUNDLE_START_LEVELS_VERSION = "version";
	private static final String SUPPORTED_VERSION = "1.0.0";

	private Integer defaultBundleStartLevel;

	private Integer minimumFrameworkStartLevel;

	public BundleStartLevelsFeatureExtensionHandlerImpl() {
		this.defaultBundleStartLevel = null;
		this.minimumFrameworkStartLevel = null;
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.decorator.FeatureExtensionHandler#handle(org.osgi.service.feature.Feature, org.osgi.service.feature.FeatureExtension, org.osgi.service.featurelauncher.decorator.FeatureExtensionHandler.FeatureExtensionHandlerBuilder, org.osgi.service.featurelauncher.decorator.DecoratorBuilderFactory)
	 */
	@Override
	public Feature handle(Feature feature, FeatureExtension extension,
			List<ArtifactRepository> repositories,
			FeatureExtensionHandlerBuilder decoratedFeatureBuilder, DecoratorBuilderFactory factory)
			throws AbandonOperationException {

		Map<String, Object> properties = DecorationContext.readFeatureExtensionJSON(extension.getJSON());

		// 160.3.3: an extension version that is missing or not understood fails the operation
		if (!SUPPORTED_VERSION.equals(properties.get(BUNDLE_START_LEVELS_VERSION))) {
			throw new AbandonOperationException(String.format(
					"The version of the bundle start levels extension must be %s, not %s", SUPPORTED_VERSION,
					properties.get(BUNDLE_START_LEVELS_VERSION)));
		}

		// The minimum required framework start level after installing this feature
		if (properties.containsKey(BUNDLE_START_LEVELS_MINIMUM)) {
			minimumFrameworkStartLevel = startLevel(BUNDLE_START_LEVELS_MINIMUM, properties);

			if (minimumFrameworkStartLevel.intValue() < 1 || minimumFrameworkStartLevel > Integer.MAX_VALUE) {
				throw new AbandonOperationException(String.format(
						"Minimum required framework start level must be an integer greater than zero and less than Integer.MAX_VALUE, not %d",
						minimumFrameworkStartLevel));
			}
		}

		// The default start level to use for bundles in this feature
		if (properties.containsKey(BUNDLE_START_LEVELS_DEFAULT)) {
			defaultBundleStartLevel = startLevel(BUNDLE_START_LEVELS_DEFAULT, properties);

			if (defaultBundleStartLevel.intValue() < 1 || defaultBundleStartLevel > Integer.MAX_VALUE) {
				throw new AbandonOperationException(String.format(
						"Default start level to use for bundles must be an integer greater than zero and less than Integer.MAX_VALUE, not %d",
						defaultBundleStartLevel));
			}
		}

		return feature;
	}

	private static Integer startLevel(String name, Map<String, Object> properties) throws AbandonOperationException {
		Object value = properties.get(name);
		try {
			return Integer.valueOf(String.valueOf(value));
		} catch (NumberFormatException e) {
			throw new AbandonOperationException(
					String.format("The start level %s must be an integer, not %s", name, value), e);
		}
	}

	public OptionalInt getDefaultBundleStartLevel() {
		return defaultBundleStartLevel == null ? OptionalInt.empty() : OptionalInt.of(defaultBundleStartLevel);
	}

	public OptionalInt getMinimumFrameworkStartLevel() {
		return minimumFrameworkStartLevel == null ? OptionalInt.empty() : OptionalInt.of(minimumFrameworkStartLevel);
	}
}
