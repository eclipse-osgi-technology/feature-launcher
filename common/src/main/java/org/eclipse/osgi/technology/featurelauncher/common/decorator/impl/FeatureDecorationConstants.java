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

/**
 * Defines additional constants for feature decoration.
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Oct 28, 2024
 */
public interface FeatureDecorationConstants {
	String DEFAULT_DECORATED_TYPE = "jar";

	String BUNDLE_START_LEVELS_DEFAULT = "defaultStartLevel";

	String BUNDLE_START_LEVELS_MINIMUM = "minimumStartLevel";

	/**
	 * The framework property in which the launcher passes the JSON of the
	 * launched Feature to a Feature Runtime of the same implementation
	 */
	String LAUNCHED_FEATURE_PROPERTY = "org.eclipse.osgi.technology.featurelauncher.launched.feature";
}
