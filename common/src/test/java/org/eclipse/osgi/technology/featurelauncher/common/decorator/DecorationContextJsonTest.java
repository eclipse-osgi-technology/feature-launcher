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
package org.eclipse.osgi.technology.featurelauncher.common.decorator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;

import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.DecorationContext;
import org.junit.jupiter.api.Test;

/**
 * Tests how the JSON of a Feature extension is read, as defined in
 * "160.4.2.1 Providing Framework Launch Properties"
 */
public class DecorationContextJsonTest {

	@Test
	void scalarsAreRead() {
		Map<String, Object> read = DecorationContext
				.readFeatureExtensionJSON("{\"text\":\"hello\",\"flag\":true,\"off\":false,\"nothing\":null}");

		assertEquals("hello", read.get("text"));
		assertEquals(Boolean.TRUE, read.get("flag"));
		assertEquals(Boolean.FALSE, read.get("off"));
		assertTrue(read.containsKey("nothing"));
		assertNull(read.get("nothing"));
	}

	@Test
	void numbersKeepTheirText() {
		Map<String, Object> read = DecorationContext
				.readFeatureExtensionJSON("{\"one\":1.0,\"padded\":1.10,\"integer\":5000,\"exponent\":1E3}");

		assertEquals("1.0", String.valueOf(read.get("one")));
		assertEquals("1.10", String.valueOf(read.get("padded")));
		assertEquals("5000", String.valueOf(read.get("integer")));
		assertEquals("1E3", String.valueOf(read.get("exponent")));
		assertInstanceOf(Number.class, read.get("one"));
	}

	@Test
	void arraysAndObjectsAreKeptSoThatTheyCanBeRejected() {
		Map<String, Object> read = DecorationContext.readFeatureExtensionJSON("{\"list\":[\"a\"],\"map\":{\"b\":1}}");

		assertInstanceOf(List.class, read.get("list"));
		assertInstanceOf(Map.class, read.get("map"));
	}

	@Test
	void textThatIsNotAnObjectIsRejected() {
		assertThrows(IllegalArgumentException.class, () -> DecorationContext.readFeatureExtensionJSON("[1]"));
		assertThrows(IllegalArgumentException.class, () -> DecorationContext.readFeatureExtensionJSON("{"));
	}
}
