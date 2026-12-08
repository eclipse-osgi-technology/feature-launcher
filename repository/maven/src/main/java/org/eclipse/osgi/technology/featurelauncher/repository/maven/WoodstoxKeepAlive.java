/*********************************************************************
* Copyright (c) 2026 Contributors to the Eclipse Foundation.
*
* This program and the accompanying materials are made
* available under the terms of the Eclipse Public License 2.0
* which is available at https://www.eclipse.org/legal/epl-2.0/
*
* SPDX-License-Identifier: EPL-2.0
**********************************************************************/
package org.eclipse.osgi.technology.featurelauncher.repository.maven;

import java.util.List;

import com.ctc.wstx.stax.WstxEventFactory;
import com.ctc.wstx.stax.WstxInputFactory;
import com.ctc.wstx.stax.WstxOutputFactory;

/**
 * Keeps the Woodstox StAX factories in the shaded JAR.
 * <p>
 * Woodstox registers these classes only through
 * {@code META-INF/services/javax.xml.stream.*}. The shade plugin option
 * {@code minimizeJar} cannot see a ServiceLoader lookup, so without a
 * compile time reference it drops the classes while keeping the services
 * entries, and the Maven metadata and POM readers then fail with
 * "Provider ... not found". The shade plugin never removes classes of this
 * module, so the references here are enough to keep the factories and
 * everything they need. Nothing has to use this class.
 */
final class WoodstoxKeepAlive {

	/** The classes named by the Woodstox services entries that must survive shading. */
	static final List<Class<?>> FACTORIES = List.of(WstxInputFactory.class, WstxOutputFactory.class,
			WstxEventFactory.class);

	private WoodstoxKeepAlive() {
	}
}
