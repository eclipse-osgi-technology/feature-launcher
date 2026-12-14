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
package org.eclipse.osgi.technology.featurelauncher.repository.spi;

import java.net.URI;

/**
 * Defines constants for repositories, supplementing or restating those
 * defined in the main API
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Sep 25, 2024
 */
public class RepositoryConstants {
	
	/**
	 * Non-instantiable constants class
	 */
	private RepositoryConstants() {}
	
	/**
	 * Duplicates the name property from the real API
	 */
	public static final String ARTIFACT_REPOSITORY_NAME = "name";

	/**
	 * Duplicates the user name property from the real API (used for Basic
	 * authentication against a remote repository)
	 */
	public static final String ARTIFACT_REPOSITORY_USER = "user";

	/**
	 * Duplicates the password property from the real API (used for Basic
	 * authentication against a remote repository)
	 */
	public static final String ARTIFACT_REPOSITORY_PASSWORD = "password";

	/**
	 * Duplicates the bearer token property from the real API (used for Bearer
	 * authentication against a remote repository)
	 */
	public static final String ARTIFACT_REPOSITORY_BEARER_TOKEN = "token";
	/** The trust store to use when validating the certificate of a server: a file system path or a data URI */
	public static final String ARTIFACT_REPOSITORY_TRUST_STORE = "truststore";
	/** The format of the trust store */
	public static final String ARTIFACT_REPOSITORY_TRUST_STORE_FORMAT = "truststoreFormat";
	/** The password that validates the integrity of the trust store */
	public static final String ARTIFACT_REPOSITORY_TRUST_STORE_PASSWORD = "truststorePassword";

	/** Whether SNAPSHOT versions are enabled: a Boolean or the String true or false */
	public static final String ARTIFACT_REPOSITORY_SNAPSHOTS_ENABLED = "snapshot";
	/** Whether release versions are enabled: a Boolean or the String true or false */
	public static final String ARTIFACT_REPOSITORY_RELEASES_ENABLED = "release";

	public static final String REMOTE_ARTIFACT_REPOSITORY_TYPE = "type";

	public static final String DEFAULT_REMOTE_ARTIFACT_REPOSITORY_TYPE = "default";

	public static final URI REMOTE_ARTIFACT_REPOSITORY_URI = URI.create("https://repo1.maven.org/maven2/");

	public static final String LOCAL_ARTIFACT_REPOSITORY_PATH = "localRepositoryPath";

	public static final String DEFAULT_LOCAL_ARTIFACT_REPOSITORY_NAME = "local";

	public static final String DEFAULT_REMOTE_ARTIFACT_REPOSITORY_NAME = "central";
}
