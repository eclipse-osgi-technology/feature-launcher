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

import java.util.List;
import java.util.Objects;

import org.osgi.service.feature.Feature;
import org.osgi.service.feature.FeatureExtension;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.decorator.FeatureDecorator.FeatureDecoratorBuilder;

/**
 * Implementation of {@link FeatureDecoratorBuilder}
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Oct 19, 2024
 */
public class FeatureDecoratorBuilderImpl extends AbstractBaseFeatureDecorationBuilder<FeatureDecoratorBuilder>
		implements FeatureDecoratorBuilder {
	/** <code>null</code> until set, when the extensions of the original are used */
	private List<FeatureExtension> extensions;
	private Feature built;

	public FeatureDecoratorBuilderImpl(FeatureService featureService, Feature feature) {
		super(featureService, feature);

	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.decorator.FeatureDecorator.FeatureDecoratorBuilder#setExtensions(java.util.List)
	 */
	@Override
	public FeatureDecoratorBuilder setExtensions(List<FeatureExtension> extensions) {
		Objects.requireNonNull(extensions, "Extensions cannot be null!");

		ensureNotBuiltYet();

		this.extensions = List.copyOf(extensions);

		return castThis();
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.decorator.BaseFeatureDecorationBuilder#build()
	 */
	@Override
	public Feature build() {
		ensureNotBuiltYet();

		this.isBuilt = true;

		built = prebuild().build();
		
		return built;
	}

	@Override
	protected List<FeatureExtension> extensions() {
		return extensions != null ? extensions : super.extensions();
	}

	@Override
	public Feature getBuilt() {
		return built;
	}
}
