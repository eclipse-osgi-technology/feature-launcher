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

import static org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.FeatureDecorationConstants.DEFAULT_DECORATED_TYPE;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.osgi.service.feature.Feature;
import org.osgi.service.feature.FeatureBuilder;
import org.osgi.service.feature.FeatureBundle;
import org.osgi.service.feature.FeatureConfiguration;
import org.osgi.service.feature.FeatureExtension;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.feature.ID;
import org.osgi.service.featurelauncher.decorator.BaseFeatureDecorationBuilder;

/**
 * Implementation of {@link org.osgi.service.featurelauncher.decorator.BaseFeatureDecorationBuilder<T>}
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Oct 18, 2024
 */
public abstract class AbstractBaseFeatureDecorationBuilder<T extends BaseFeatureDecorationBuilder<T>>
		implements BaseFeatureDecorationBuilder<T> {
	protected final FeatureService featureService;
	protected final Feature originalFeature;
	protected boolean isBuilt;
	/** <code>null</code> until set, when the content of the original is used */
	protected List<FeatureBundle> bundles;
	protected List<FeatureConfiguration> configs;
	protected Map<String, Object> variables;
	protected String classifier;

	public AbstractBaseFeatureDecorationBuilder(FeatureService featureService, Feature feature) {
		Objects.requireNonNull(featureService, "Feature Service cannot be null!");
		Objects.requireNonNull(feature, "Feature cannot be null!");

		this.featureService = featureService;
		this.originalFeature = feature;
		this.isBuilt = false;
		this.classifier = DEFAULT_DECORATED_CLASSIFIER;
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.decorator.BaseFeatureDecorationBuilder#setBundles(java.util.List)
	 */
	@Override
	public T setBundles(List<FeatureBundle> bundles) {
		Objects.requireNonNull(bundles, "Bundles cannot be null!");

		ensureNotBuiltYet();

		this.bundles = List.copyOf(bundles);

		return castThis();
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.decorator.BaseFeatureDecorationBuilder#setConfigurations(java.util.List)
	 */
	@Override
	public T setConfigurations(List<FeatureConfiguration> configs) {
		Objects.requireNonNull(configs, "Configurations cannot be null!");

		ensureNotBuiltYet();

		this.configs = List.copyOf(configs);

		return castThis();
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.decorator.BaseFeatureDecorationBuilder#setVariable(java.lang.String, java.lang.Object)
	 */
	@Override
	public T setVariable(String key, Object defaultValue) {
		Objects.requireNonNull(key, "Variable key cannot be null!");
		Objects.requireNonNull(defaultValue, "Variable default value cannot be null!");

		ensureNotBuiltYet();

		checkVariableType(key, defaultValue);

		if (this.variables == null) {
			// Only this variable is changed, the others are those of the original
			this.variables = new HashMap<>(originalFeature.getVariables());
		}

		this.variables.put(key, defaultValue);

		return castThis();
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.decorator.BaseFeatureDecorationBuilder#setVariables(java.util.Map)
	 */
	@Override
	public T setVariables(Map<String, Object> variables) {
		Objects.requireNonNull(variables, "Variables cannot be null!");

		ensureNotBuiltYet();

		variables.forEach(this::checkVariableType);

		this.variables = new HashMap<>(variables);

		return castThis();
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.decorator.BaseFeatureDecorationBuilder#setClassifier(java.lang.String)
	 */
	@Override
	public T setClassifier(String classifier) {
		// Classifier can be null
		ensureNotBuiltYet();

		this.classifier = classifier;

		return castThis();
	}

	protected FeatureBuilder prebuild() {
		ID originalFeatureID = originalFeature.getID();
		String group = originalFeatureID.getGroupId();
		String artifact = originalFeatureID.getArtifactId();
		String version = originalFeatureID.getVersion();
		ID decoratedFeatureID;
		if (classifier == null) {
			decoratedFeatureID = originalFeatureID.getType()
					.map(t -> featureService.getID(group, artifact, version, t))
					.orElseGet(() -> featureService.getID(group, artifact, version));
		} else {
			// An ID with a classifier must have a type, so a Feature without
			// one gets the default type of Maven
			decoratedFeatureID = featureService.getID(group, artifact, version,
					originalFeatureID.getType().orElse(DEFAULT_DECORATED_TYPE), classifier);
		}

		FeatureBuilder featureBuilder = featureService.getBuilderFactory().newFeatureBuilder(decoratedFeatureID);

		if (bundles != null) {
			featureBuilder.addBundles(bundles.toArray(FeatureBundle[]::new));
		} else if (originalFeature.getBundles() != null) {
			featureBuilder.addBundles(originalFeature.getBundles().toArray(FeatureBundle[]::new));
		}

		if (configs != null) {
			featureBuilder.addConfigurations(configs.toArray(FeatureConfiguration[]::new));
		} else if (originalFeature.getConfigurations() != null) {
			featureBuilder.addConfigurations(
					originalFeature.getConfigurations().values().toArray(FeatureConfiguration[]::new));
		}

		if (variables != null) {
			featureBuilder.addVariables(variables);
		} else if (originalFeature.getVariables() != null) {
			featureBuilder.addVariables(originalFeature.getVariables());
		}

		featureBuilder.setComplete(originalFeature.isComplete());

		if (originalFeature.getDescription().isPresent()) {
			featureBuilder.setDescription(originalFeature.getDescription().get());
		}

		if (originalFeature.getDocURL().isPresent()) {
			featureBuilder.setDocURL(originalFeature.getDocURL().get());
		}

		if (originalFeature.getName().isPresent()) {
			featureBuilder.setName(originalFeature.getName().get());
		}

		if (originalFeature.getLicense().isPresent()) {
			featureBuilder.setLicense(originalFeature.getLicense().get());
		}

		if (originalFeature.getSCM().isPresent()) {
			featureBuilder.setSCM(originalFeature.getSCM().get());
		}

		if (originalFeature.getVendor().isPresent()) {
			featureBuilder.setVendor(originalFeature.getVendor().get());
		}

		if (originalFeature.getCategories() != null && !originalFeature.getCategories().isEmpty()) {
			featureBuilder.addCategories(originalFeature.getCategories().toArray(String[]::new));
		}

		List<FeatureExtension> decoratedExtensions = extensions();
		if (decoratedExtensions != null && !decoratedExtensions.isEmpty()) {
			featureBuilder.addExtensions(decoratedExtensions.toArray(FeatureExtension[]::new));
		}

		return featureBuilder;
	}

	/**
	 * The extensions of the decorated feature, which are those of the original
	 * unless the builder allows them to be replaced
	 */
	protected List<FeatureExtension> extensions() {
		return originalFeature.getExtensions() == null ? null
				: List.copyOf(originalFeature.getExtensions().values());
	}

	private void checkVariableType(String key, Object value) {
		Objects.requireNonNull(key, "Variable key cannot be null!");
		Objects.requireNonNull(value, "Variable default value cannot be null!");
		if (!(value instanceof String || value instanceof Boolean || value instanceof BigDecimal)) {
			throw new IllegalArgumentException("The variable " + key + " has a value of type "
					+ value.getClass().getName() + ", which is not a String, a Boolean or a BigDecimal");
		}
	}

	@SuppressWarnings("unchecked")
	protected T castThis() {
		return (T) this;
	}

	protected void ensureNotBuiltYet() {
		if (this.isBuilt == true) {
			throw new IllegalStateException("Feature already built!");
		}
	}
	
	public abstract Feature getBuilt();
}
