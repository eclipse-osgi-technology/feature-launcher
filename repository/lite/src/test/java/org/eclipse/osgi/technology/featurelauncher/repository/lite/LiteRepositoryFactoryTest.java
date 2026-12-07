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
package org.eclipse.osgi.technology.featurelauncher.repository.lite;

import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * 160.2.1 The Artifact Repository Factory: a URI scheme that is not file, http
 * or https is rejected
 */
public class LiteRepositoryFactoryTest {

	@Test
	void unsupportedSchemeIsRejected() {
		assertThrows(IllegalArgumentException.class,
				() -> new LiteRepositoryFactory().createRepository(URI.create("unsupported://host/"), Map.of()));
	}

	@Test
	void relativeUriIsRejected() {
		assertThrows(IllegalArgumentException.class,
				() -> new LiteRepositoryFactory().createRepository(URI.create("relative/path"), Map.of()));
	}
}
