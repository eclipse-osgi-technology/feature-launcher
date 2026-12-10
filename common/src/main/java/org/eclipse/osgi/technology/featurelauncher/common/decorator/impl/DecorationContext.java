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

import static org.osgi.service.featurelauncher.FeatureLauncherConstants.BUNDLE_START_LEVELS;
import static org.osgi.service.featurelauncher.FeatureLauncherConstants.FRAMEWORK_LAUNCHING_PROPERTIES;
import static org.osgi.service.featurelauncher.FeatureLauncherConstants.LAUNCH_FRAMEWORK;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import com.grack.nanojson.JsonParser;
import com.grack.nanojson.JsonParserException;

import org.osgi.service.feature.Feature;
import org.osgi.service.feature.FeatureExtension;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.decorator.AbandonOperationException;
import org.osgi.service.featurelauncher.decorator.FeatureDecorator;
import org.osgi.service.featurelauncher.decorator.FeatureExtensionHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


/**
 * Util for {@link org.osgi.service.featurelauncher.decorator.FeatureDecorator}
 * and {@link org.osgi.service.feature.FeatureExtension} operations.
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Oct 27, 2024
 */
public class DecorationContext<T extends FeatureExtensionHandler> {

	private static final Logger LOG = LoggerFactory.getLogger(DecorationContext.class);
	
	private final T launchHandler;
	private final FrameworkLaunchingPropertiesFeatureExtensionHandlerImpl frameworkHandler = new FrameworkLaunchingPropertiesFeatureExtensionHandlerImpl();
	private final BundleStartLevelsFeatureExtensionHandlerImpl startLevelHandler = new BundleStartLevelsFeatureExtensionHandlerImpl();
	private final Map<String, FeatureExtensionHandler> handlers;
	
	public DecorationContext(T launchHandler) {
		this.launchHandler = launchHandler;
		// @formatter:off
		handlers = Map.ofEntries(
				Map.entry(LAUNCH_FRAMEWORK, launchHandler),
				Map.entry(FRAMEWORK_LAUNCHING_PROPERTIES, frameworkHandler),
				Map.entry(BUNDLE_START_LEVELS, startLevelHandler));
		// @formatter:on
	}
	
	public T getLaunchHandler() {
		return launchHandler;
	}

	public FrameworkLaunchingPropertiesFeatureExtensionHandlerImpl getFrameworkHandler() {
		return frameworkHandler;
	}

	public BundleStartLevelsFeatureExtensionHandlerImpl getStartLevelHandler() {
		return startLevelHandler;
	}

	public Feature executeFeatureDecorators(FeatureService featureService, Feature feature,
			MutableRepositoryList repositories,
			List<FeatureDecorator> decorators) throws AbandonOperationException {

		Feature updatedFeature = feature;

		for (FeatureDecorator decorator : decorators) {
			Feature loopFeature = updatedFeature;
			FeatureDecoratorBuilderImpl decoratedFeatureBuilder = new FeatureDecoratorBuilderImpl(featureService, loopFeature);
			updatedFeature = decorator.decorate(loopFeature, repositories, decoratedFeatureBuilder,
					new DecoratorBuilderFactoryImpl(featureService));
			enforceValidFeature(loopFeature, updatedFeature, decoratedFeatureBuilder.getBuilt());
		}

		return updatedFeature;
	}

	public Feature executeFeatureExtensionHandlers(FeatureService featureService, final Feature feature,
			MutableRepositoryList repositories,
			Map<String, FeatureExtensionHandler> extensionHandlers) throws AbandonOperationException {
		Map<String, FeatureExtensionHandler> toUse = new HashMap<String, FeatureExtensionHandler>(extensionHandlers);
		
		handlers.entrySet().forEach(e -> {
			String extension = e.getKey();
			if(toUse.containsKey(extension)) {
				LOG.warn("The extension handler {} is provided by the implementation and may not be overridden.", extension);
			}
			toUse.put(extension, e.getValue());
		});
		
		Feature updatedFeature = feature;

		for (Map.Entry<String, FeatureExtension> featureExtensionEntry : feature.getExtensions().entrySet()) {
			Feature loopFeature = updatedFeature;
			String extensionName = featureExtensionEntry.getKey();
			FeatureExtension featureExtension = featureExtensionEntry.getValue();

			FeatureExtensionHandler handlerForExtension = toUse.get(extensionName);

			if (handlerForExtension != null) {
				FeatureExtensionHandlerBuilderImpl decoratedFeatureBuilder = new FeatureExtensionHandlerBuilderImpl(featureService, loopFeature);
				updatedFeature = handlerForExtension.handle(loopFeature, featureExtension, repositories,
						decoratedFeatureBuilder, new DecoratorBuilderFactoryImpl(featureService));

				enforceValidFeature(loopFeature, updatedFeature, decoratedFeatureBuilder.getBuilt());
			} else if (isExtensionMandatory(featureExtension)) {
				throw new AbandonOperationException(String
						.format("Feature extension handler for mandatory extension %s not found!", extensionName));
			}
		}

		return updatedFeature;
	}

	public static boolean isExtensionMandatory(FeatureExtension featureExtension) {
		return featureExtension.getKind() == FeatureExtension.Kind.MANDATORY;
	}

	/**
	 * Reads a JSON object. Strings, booleans and <code>null</code> are read as
	 * themselves and a number as a <code>Number</code> whose text is as it was
	 * written. Arrays and objects are kept as a <code>List</code> and a
	 * <code>Map</code> so that callers can reject them.
	 */
	public static Map<String, Object> readFeatureExtensionJSON(String jsonString) {
		try {
			// Lazy numbers keep the text of a number exactly as it is written
			return new HashMap<>(JsonParser.object().withLazyNumbers().from(jsonString));
		} catch (JsonParserException e) {
			throw new IllegalArgumentException("The extension is not a JSON object: " + e.getMessage(), e);
		}
	}

	private static void enforceValidFeature(Feature originalFeature, Feature returnedFeature, Feature builtFeature)
			throws AbandonOperationException {
		if (!((originalFeature == returnedFeature) || (builtFeature == returnedFeature))) {
			throw new AbandonOperationException(
					"The feature returned by the decorator was not the original, or one created by the supplied builder");
		}
	}
}
