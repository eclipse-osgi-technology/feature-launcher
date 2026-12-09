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
package org.eclipse.osgi.technology.featurelauncher.repository.maven;

import java.util.Map;

import javax.net.ssl.SSLContext;

import org.eclipse.aether.repository.Authentication;
import org.eclipse.aether.repository.AuthenticationContext;
import org.eclipse.aether.repository.AuthenticationDigest;

/**
 * Gives the SSL context of the trust store to the transport of the resolver.
 */
final class SslContextAuthentication implements Authentication {

	private final SSLContext sslContext;

	SslContextAuthentication(SSLContext sslContext) {
		this.sslContext = sslContext;
	}

	@Override
	public void fill(AuthenticationContext context, String key, Map<String, String> data) {
		context.put(AuthenticationContext.SSL_CONTEXT, sslContext);
	}

	@Override
	public void digest(AuthenticationDigest digest) {
		// Repositories with different trust stores must not share connections
		digest.update(AuthenticationContext.SSL_CONTEXT, Integer.toString(System.identityHashCode(sslContext)));
	}
}
