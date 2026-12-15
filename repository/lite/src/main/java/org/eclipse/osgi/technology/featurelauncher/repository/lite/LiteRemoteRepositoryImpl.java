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
package org.eclipse.osgi.technology.featurelauncher.repository.lite;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_BEARER_TOKEN;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_NAME;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_PASSWORD;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_RELEASES_ENABLED;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_SNAPSHOTS_ENABLED;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_TRUST_STORE;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_TRUST_STORE_FORMAT;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_TRUST_STORE_PASSWORD;
import static org.eclipse.osgi.technology.featurelauncher.repository.spi.RepositoryConstants.ARTIFACT_REPOSITORY_USER;

import java.io.IOException;
import java.io.InputStream;
import java.net.Authenticator;
import java.net.InetAddress;
import java.net.PasswordAuthentication;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;

import javax.net.ssl.SSLContext;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.eclipse.osgi.technology.featurelauncher.repository.spi.Repository;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.support.RepositoryProperties;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.support.TrustStores;
import org.osgi.service.feature.ID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * 160.2.1.3 Remote Repositories, using the HTTP client of the JDK so that no
 * other library is needed. An artifact is downloaded into a local cache that
 * has the layout of a Maven repository.
 */
class LiteRemoteRepositoryImpl implements Repository {
	private static final Logger LOG = LoggerFactory.getLogger(LiteRemoteRepositoryImpl.class);

	private static final String SNAPSHOT = "-SNAPSHOT";

	// A timestamped snapshot such as 1.0.0-20261210.101010-1 is a snapshot
	private static final Pattern TIMESTAMPED_SNAPSHOT = Pattern.compile("-\\d{8}\\.\\d{6}-\\d+$");

	private static final Duration TIMEOUT = Duration.ofSeconds(30);

	private static final int MAX_REDIRECTS = 5;

	// The characters that Maven allows in the parts of an identifier, which
	// cannot form a path that leaves the repository
	private static final Pattern SAFE_PART = Pattern.compile("[A-Za-z0-9_][A-Za-z0-9_.+\\-]*");

	private final String name;
	private final URI baseUri;
	private final Path cache;
	private final boolean snapshotsEnabled;
	private final boolean releasesEnabled;
	private final String bearerToken;
	private final HttpClient client;

	/**
	 * @param localPath the directory to cache artifacts in, or <code>null</code>
	 *            to use a directory of the user cache
	 * @throws IllegalArgumentException if the properties are not valid, or the
	 *             local path is not a directory
	 */
	LiteRemoteRepositoryImpl(URI uri, Path localPath, Map<String, Object> properties) {
		RepositoryProperties.validate(properties);
		if (localPath != null && !Files.isDirectory(localPath)) {
			throw new IllegalArgumentException("The local repository directory " + localPath + " does not exist");
		}

		this.name = Optional.ofNullable(properties.get(ARTIFACT_REPOSITORY_NAME)).map(String::valueOf)
				.orElseGet(() -> "remote-" + UUID.randomUUID());
		String path = uri.getPath() == null ? "" : uri.getPath();
		this.baseUri = uri.resolve(path.endsWith("/") ? path : path + "/");
		this.cache = (localPath != null ? localPath : defaultCache(this.baseUri)).toAbsolutePath().normalize();
		this.snapshotsEnabled = RepositoryProperties.isEnabled(properties, ARTIFACT_REPOSITORY_SNAPSHOTS_ENABLED);
		this.releasesEnabled = RepositoryProperties.isEnabled(properties, ARTIFACT_REPOSITORY_RELEASES_ENABLED);

		// 160.2.1.3: the bearer token is used in preference to the user and password
		this.bearerToken = asString(properties.get(ARTIFACT_REPOSITORY_BEARER_TOKEN));
		String user = bearerToken != null ? null : asString(properties.get(ARTIFACT_REPOSITORY_USER));
		String password = bearerToken != null ? null : asString(properties.get(ARTIFACT_REPOSITORY_PASSWORD));

		// Credentials are never sent in clear over the network
		if ((bearerToken != null || user != null) && !isSecure(this.baseUri)) {
			throw new IllegalArgumentException("The credentials of the repository " + this.baseUri
					+ " would be sent without encryption: use https");
		}

		// Redirects are followed by this class so that the credentials are only
		// sent to the repository
		HttpClient.Builder builder = HttpClient.newBuilder().connectTimeout(TIMEOUT)
				.followRedirects(HttpClient.Redirect.NEVER);
		if (user != null) {
			// The credentials are given when the repository asks for them
			char[] secret = (password != null ? password : "").toCharArray();
			builder.authenticator(new Authenticator() {
				@Override
				protected PasswordAuthentication getPasswordAuthentication() {
					return getRequestorType() == RequestorType.SERVER && isRepository(getRequestingProtocol(), getRequestingHost(), getRequestingPort())
							? new PasswordAuthentication(user, secret)
							: null;
				}
			});
		}

		// 160.2.1.3: the trust store that validates the certificate of the server,
		// which only applies to https
		String trustStore = asString(properties.get(ARTIFACT_REPOSITORY_TRUST_STORE));
		if (trustStore != null && "https".equalsIgnoreCase(uri.getScheme())) {
			SSLContext sslContext = TrustStores.createSslContext(trustStore,
					asString(properties.get(ARTIFACT_REPOSITORY_TRUST_STORE_FORMAT)),
					asString(properties.get(ARTIFACT_REPOSITORY_TRUST_STORE_PASSWORD)));
			builder.sslContext(sslContext);
		}
		this.client = builder.build();
	}

	/** https, or a host of this machine for which nothing crosses the network */
	private static boolean isSecure(URI uri) {
		if ("https".equalsIgnoreCase(uri.getScheme())) {
			return true;
		}
		try {
			return uri.getHost() != null && InetAddress.getByName(uri.getHost()).isLoopbackAddress();
		} catch (IOException e) {
			return false;
		}
	}

	private static int port(URI uri) {
		if (uri.getPort() != -1) {
			return uri.getPort();
		}
		return "https".equalsIgnoreCase(uri.getScheme()) ? 443 : 80;
	}

	/** Whether the URI is served by the repository, which is the only server given credentials */
	private boolean isRepository(URI uri) {
		return uri != null && isRepository(uri.getScheme(), uri.getHost(), port(uri));
	}

	private boolean isRepository(String scheme, String host, int port) {
		return scheme != null && host != null && scheme.equalsIgnoreCase(baseUri.getScheme())
				&& host.equalsIgnoreCase(baseUri.getHost()) && port == port(baseUri);
	}

	private static String asString(Object value) {
		return value != null ? String.valueOf(value) : null;
	}

	@Override
	public String getName() {
		return name;
	}

	@Override
	public InputStream getArtifactData(ID id) {
		Objects.requireNonNull(id, "ID cannot be null!");

		// 160.2.1.3: a repository that is not enabled for this kind of version does
		// not have the artifact
		if (isSnapshot(id) ? !snapshotsEnabled : !releasesEnabled) {
			return null;
		}

		checkParts(id);
		String version = id.getVersion();
		String directory = id.getGroupId().replace('.', '/') + "/" + id.getArtifactId() + "/" + version + "/";
		boolean unresolvedSnapshot = version.endsWith(SNAPSHOT);
		String fileName = fileName(id, version);
		Path target = cache.resolve(directory).resolve(fileName).normalize();
		if (!target.startsWith(cache)) {
			throw new IllegalArgumentException("The artifact ID '" + id + "' is outside the repository");
		}

		// A snapshot can change, so it is always asked for again
		if (!unresolvedSnapshot && Files.isRegularFile(target)) {
			return open(target);
		}

		String remoteName = unresolvedSnapshot ? resolveSnapshotFileName(id, directory) : fileName;
		HttpResponse<InputStream> response = get(baseUri.resolve(directory + remoteName));
		try (InputStream body = response.body()) {
			int status = response.statusCode();
			if (status == 404 || status == 410) {
				LOG.warn("Artifact ID '{}' does not exist in the repository {}", id, name);
				return null;
			}
			if (status != 200) {
				throw new IllegalStateException(String.format("Unable to get artifact ID '%s' from repository '%s': HTTP %d",
						id, name, status));
			}
			Files.createDirectories(target.getParent());
			Path download = Files.createTempFile(target.getParent(), fileName, ".part");
			try {
				Files.copy(body, download, StandardCopyOption.REPLACE_EXISTING);
				Files.move(download, target, StandardCopyOption.REPLACE_EXISTING);
			} finally {
				Files.deleteIfExists(download);
			}
			return open(target);
		} catch (IOException e) {
			throw new IllegalStateException(
					String.format("Unable to get artifact ID '%s' from repository '%s'", id, name), e);
		}
	}

	private static InputStream open(Path file) {
		try {
			return Files.newInputStream(file);
		} catch (IOException e) {
			throw new IllegalStateException("Could not read " + file, e);
		}
	}

	private HttpResponse<InputStream> get(URI uri) {
		URI current = uri;
		try {
			for (int redirects = 0;; redirects++) {
				HttpRequest.Builder request = HttpRequest.newBuilder(current).timeout(TIMEOUT).GET();
				if (bearerToken != null && isRepository(current)) {
					request.header("Authorization", "Bearer " + bearerToken);
				}
				HttpResponse<InputStream> response = client.send(request.build(),
						HttpResponse.BodyHandlers.ofInputStream());
				int status = response.statusCode();
				Optional<String> location = response.headers().firstValue("Location");
				if (status < 300 || status > 399 || status == 304 || location.isEmpty()) {
					return response;
				}
				response.body().close();
				URI next = current.resolve(location.get());
				if (redirects == MAX_REDIRECTS) {
					throw new IllegalStateException("Too many redirects getting " + uri);
				}
				if (!"https".equalsIgnoreCase(next.getScheme()) && !"http".equalsIgnoreCase(next.getScheme())
						|| "https".equalsIgnoreCase(current.getScheme()) && !"https".equalsIgnoreCase(next.getScheme())) {
					throw new IllegalStateException("The redirect from " + current + " to " + next + " is refused");
				}
				current = next;
			}
		} catch (IOException e) {
			throw new IllegalStateException(String.format("Unable to reach repository '%s' at %s", name, uri), e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted getting " + uri, e);
		}
	}

	/** The parts of an ID become path segments, so they must not be able to leave the repository */
	private static void checkParts(ID id) {
		for (String group : id.getGroupId().split("\\.", -1)) {
			checkPart(id, group);
		}
		checkPart(id, id.getArtifactId());
		checkPart(id, id.getVersion());
		if (id.getClassifier().isPresent()) {
			checkPart(id, id.getClassifier().get());
		}
	}

	private static void checkPart(ID id, String part) {
		if (!SAFE_PART.matcher(part).matches() || part.contains("..")) {
			throw new IllegalArgumentException("The artifact ID '" + id + "' has a part that is not valid in a repository: '"
					+ part + "'");
		}
	}

	/**
	 * The file of a snapshot is named with the timestamp of its latest build, which
	 * the metadata of the version gives. If there is none then the file with the
	 * name of the version is used.
	 */
	private String resolveSnapshotFileName(ID id, String directory) {
		String plain = fileName(id, id.getVersion());
		HttpResponse<InputStream> response = get(baseUri.resolve(directory + "maven-metadata.xml"));
		try (InputStream body = response.body()) {
			if (response.statusCode() != 200) {
				return plain;
			}
			DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
			factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
			factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
			Document metadata = factory.newDocumentBuilder().parse(body);

			String extension = LiteRepositoryImpl.getExtensionForType(id.getType());
			String classifier = id.getClassifier().orElse("");
			NodeList versions = metadata.getElementsByTagName("snapshotVersion");
			for (int i = 0; i < versions.getLength(); i++) {
				Element element = (Element) versions.item(i);
				if (extension.equals(text(element, "extension")) && classifier.equals(text(element, "classifier"))) {
					String value = text(element, "value");
					if (!value.isEmpty()) {
						return fileName(id, value);
					}
				}
			}
			String timestamp = text(metadata.getDocumentElement(), "timestamp");
			String build = text(metadata.getDocumentElement(), "buildNumber");
			if (!timestamp.isEmpty() && !build.isEmpty()) {
				String version = id.getVersion();
				return fileName(id, version.substring(0, version.length() - SNAPSHOT.length()) + "-" + timestamp + "-"
						+ build);
			}
		} catch (Exception e) {
			LOG.warn("The metadata of {} in the repository {} could not be read: {}", id, name, e.toString());
		}
		return plain;
	}

	private static String text(Element parent, String tag) {
		NodeList nodes = parent.getElementsByTagName(tag);
		if (nodes.getLength() == 0) {
			return "";
		}
		Node node = nodes.item(0);
		return node.getTextContent() == null ? "" : node.getTextContent().trim();
	}

	private static String fileName(ID id, String version) {
		StringBuilder fileName = new StringBuilder(id.getArtifactId()).append('-').append(version);
		id.getClassifier().ifPresent(c -> fileName.append('-').append(c));
		return fileName.append('.').append(LiteRepositoryImpl.getExtensionForType(id.getType())).toString();
	}

	/** A snapshot version ends with -SNAPSHOT, or is a timestamped snapshot */
	static boolean isSnapshot(ID id) {
		String version = id.getVersion();
		return version != null && (version.endsWith(SNAPSHOT) || TIMESTAMPED_SNAPSHOT.matcher(version).find());
	}

	/**
	 * The cache of a repository that is given no directory: one per repository
	 * in the cache directory of the user, so that artifacts are not downloaded
	 * again by the next launch
	 */
	private static Path defaultCache(URI baseUri) {
		try {
			String key = HexFormat.of()
					.formatHex(MessageDigest.getInstance("SHA-256").digest(baseUri.toString().getBytes(UTF_8)), 0, 8);
			return Files.createDirectories(Paths.get(System.getProperty("user.home"), ".cache", "featurelauncher",
					"lite", key));
		} catch (IOException | NoSuchAlgorithmException | RuntimeException e) {
			throw new IllegalStateException(
					"Could not create the local artifact repository: give the local repository path property", e);
		}
	}

	@Override
	public String toString() {
		return "LiteRemoteRepositoryImpl [name=" + name + ", baseUri=" + baseUri + ", cache=" + cache + "]";
	}
}
