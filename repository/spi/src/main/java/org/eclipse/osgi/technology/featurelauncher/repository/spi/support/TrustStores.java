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

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.KeyStoreException;
import java.util.Base64;
import java.util.Collections;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;

/**
 * Creates the SSL context for the trust store of a remote repository, which is
 * a file system path or a <code>data</code> URI (160.2.1.3).
 */
public final class TrustStores {

	private TrustStores() {
	}

	public static SSLContext createSslContext(String trustStore, String format, String password) {
		try (InputStream in = open(trustStore)) {
			KeyStore keyStore = KeyStore.getInstance(format != null ? format : KeyStore.getDefaultType());
			keyStore.load(in, password != null ? password.toCharArray() : null);
			// A format such as PKCS12 gives no certificates if it is read without its
			// password, and an empty trust store would trust nothing
			if (!hasCertificate(keyStore)) {
				throw new IllegalArgumentException(
						"The trust store of the repository contains no certificates, check its password and format");
			}
			TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
			factory.init(keyStore);
			SSLContext context = SSLContext.getInstance("TLS");
			context.init(null, factory.getTrustManagers(), null);
			return context;
		} catch (IOException | GeneralSecurityException e) {
			throw new IllegalArgumentException("The trust store of the repository could not be read: " + e.getMessage(),
					e);
		}
	}

	private static boolean hasCertificate(KeyStore keyStore) throws KeyStoreException {
		for (String alias : Collections.list(keyStore.aliases())) {
			if (keyStore.isCertificateEntry(alias)) {
				return true;
			}
		}
		return false;
	}

	private static InputStream open(String trustStore) throws IOException {
		if (!trustStore.regionMatches(true, 0, "data:", 0, 5)) {
			return Files.newInputStream(Path.of(trustStore));
		}
		int comma = trustStore.indexOf(',');
		if (comma < 0) {
			throw new IOException("The data URI has no data");
		}
		String header = trustStore.substring(5, comma);
		String data = trustStore.substring(comma + 1);
		// 160.2.1.3: the content of a trust store is binary so must be base64
		if (!header.toLowerCase().endsWith(";base64")) {
			throw new IOException("The content of the data URI must be base64");
		}
		return new ByteArrayInputStream(Base64.getDecoder().decode(data));
	}
}
