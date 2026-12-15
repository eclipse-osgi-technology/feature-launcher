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
package org.eclipse.osgi.technology.featurelauncher.launch.launcher;

import static org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.FrameworkLaunchingPropertiesFeatureExtensionHandlerImpl.getDefaultFrameworkProperties;

import java.io.IOException;
import java.io.Reader;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;

import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.DecorationContext;
import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.LaunchFrameworkFeatureExtensionHandler;
import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.MutableRepositoryList;
import org.eclipse.osgi.technology.featurelauncher.common.util.impl.FileSystemUtil;
import org.eclipse.osgi.technology.featurelauncher.launch.secondstage.SecondStageLauncherImpl;
import org.osgi.framework.launch.Framework;
import org.osgi.service.feature.Feature;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.featurelauncher.FeatureLauncher;
import org.osgi.service.featurelauncher.LaunchException;
import org.osgi.service.featurelauncher.decorator.AbandonOperationException;
import org.osgi.service.featurelauncher.decorator.FeatureDecorator;
import org.osgi.service.featurelauncher.decorator.FeatureExtensionHandler;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.repository.ArtifactRepositoryFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 160.4 The Feature Launcher
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Sep 15, 2024
 */
public class FeatureLauncherImpl implements FeatureLauncher {
	private static final Logger LOG = LoggerFactory.getLogger(FeatureLauncherImpl.class);
	
	/**
	 * The services of the launcher are found with its own class loader, and only
	 * then with the Thread Context Class Loader. The caller may set the latter
	 * for the framework (160.4.3.2), and it need not see the services of the
	 * launcher.
	 */
	private final ClassLoader serviceClassLoader;

	public FeatureLauncherImpl() {
		this(FeatureLauncherImpl.class.getClassLoader());
	}

	/** For the tests, which choose where the services are found */
	FeatureLauncherImpl(ClassLoader serviceClassLoader) {
		this.serviceClassLoader = serviceClassLoader;
	}

	private <T> Optional<T> findService(Class<T> type) {
		Optional<T> service = ServiceLoader.load(type, serviceClassLoader).findFirst();
		if (service.isEmpty()) {
			ClassLoader contextClassLoader = Thread.currentThread().getContextClassLoader();
			if (contextClassLoader != null && contextClassLoader != serviceClassLoader) {
				service = ServiceLoader.load(type, contextClassLoader).findFirst();
			}
		}
		return service;
	}

	/**
	 * Looked up when it is needed, so that a missing Feature Service is reported
	 * to the caller of the launcher and does not fail the creation of it. Each
	 * operation looks it up once and uses that one throughout.
	 */
	private FeatureService featureService() {
		return findService(FeatureService.class)
				.orElseThrow(() -> new NoSuchElementException(
						"No Feature Service available: the launcher needs an implementation of "
								+ "org.osgi.service.feature.FeatureService that ServiceLoader can find"));
	}

	private ArtifactRepositoryFactory repoFactory() {
		return findService(ArtifactRepositoryFactory.class)
				.orElseThrow(() -> new NoSuchElementException("No Repository Factory available"));
	}

	@Override
	public ArtifactRepository createRepository(Path path) {
		return repoFactory().createRepository(path);
	}

	@Override
	public ArtifactRepository createRepository(URI uri, Map<String, Object> props) {
		return repoFactory().createRepository(uri, props);
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.FeatureLauncher#launch(org.osgi.service.feature.Feature)
	 */
	@Override
	public LaunchBuilder launch(Feature feature) {
		Objects.requireNonNull(feature, "Feature cannot be null!");

		return new LaunchBuilderImpl(feature);
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.FeatureLauncher#launch(java.io.Reader)
	 */
	@Override
	public LaunchBuilder launch(Reader jsonReader) {
		Objects.requireNonNull(jsonReader, "Feature JSON cannot be null!");

		try {
			Feature feature = featureService().readFeature(jsonReader);

			return launch(feature);

		} catch (IOException e) {
			throw new LaunchException("Error reading feature!", e);
		}
	}

	class LaunchBuilderImpl implements LaunchBuilder {
		private final Feature originalFeature;
		private boolean isLaunched;
		private List<ArtifactRepository> artifactRepositories;
		private Map<String, Object> configuration;
		private Map<String, Object> variables;
		private Map<String, String> frameworkProps;
		private List<FeatureDecorator> decorators;
		private Map<String, FeatureExtensionHandler> extensionHandlers;

		LaunchBuilderImpl(Feature feature) {
			Objects.requireNonNull(feature, "Feature cannot be null!");

			this.originalFeature = feature;
			this.isLaunched = false;
			this.artifactRepositories = new ArrayList<>();
			this.configuration = new HashMap<>();
			this.variables = new HashMap<>();
			this.frameworkProps = new HashMap<>();
			this.decorators = new ArrayList<>();
			this.extensionHandlers = new HashMap<>();
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.FeatureLauncher.LaunchBuilder#withRepository(org.osgi.service.featurelauncher.repository.ArtifactRepository)
		 */
		@Override
		public LaunchBuilder withRepository(ArtifactRepository repository) {
			Objects.requireNonNull(repository, "Artifact Repository cannot be null!");

			ensureNotLaunchedYet();

			this.artifactRepositories.add(repository);

			return this;
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.FeatureLauncher.LaunchBuilder#withConfiguration(java.util.Map)
		 */
		@Override
		public LaunchBuilder withConfiguration(Map<String, Object> configuration) {
			Objects.requireNonNull(configuration, "Configuration cannot be null!");

			ensureNotLaunchedYet();

			this.configuration = Map.copyOf(configuration);

			return this;
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.FeatureLauncher.LaunchBuilder#withVariables(java.util.Map)
		 */
		@Override
		public LaunchBuilder withVariables(Map<String, Object> variables) {
			Objects.requireNonNull(variables, "Variables cannot be null!");

			ensureNotLaunchedYet();

			this.variables = Map.copyOf(variables);

			return this;
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.FeatureLauncher.LaunchBuilder#withFrameworkProperties(java.util.Map)
		 */
		@Override
		public LaunchBuilder withFrameworkProperties(Map<String, String> frameworkProps) {
			Objects.requireNonNull(frameworkProps, "Framework launch properties cannot be null!");

			ensureNotLaunchedYet();

			// A null value removes a property of the feature, which Map.copyOf rejects
			this.frameworkProps = Collections.unmodifiableMap(new HashMap<>(frameworkProps));

			return this;
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.FeatureLauncher.LaunchBuilder#withDecorator(org.osgi.service.featurelauncher.decorator.FeatureDecorator)
		 */
		@Override
		public LaunchBuilder withDecorator(FeatureDecorator decorator) {
			Objects.requireNonNull(decorator, "Feature Decorator cannot be null!");

			ensureNotLaunchedYet();

			this.decorators.add(decorator);

			return this;
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.FeatureLauncher.LaunchBuilder#withExtensionHandler(java.lang.String, org.osgi.service.featurelauncher.decorator.FeatureExtensionHandler)
		 */
		@Override
		public LaunchBuilder withExtensionHandler(String extensionName, FeatureExtensionHandler extensionHandler) {
			Objects.requireNonNull(extensionName, "Feature extension name cannot be null!");
			Objects.requireNonNull(extensionHandler, "Feature extension handler cannot be null!");

			ensureNotLaunchedYet();

			this.extensionHandlers.put(extensionName, extensionHandler);

			return this;
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.FeatureLauncher.LaunchBuilder#launchFramework()
		 */
		@Override
		public Framework launchFramework() {

			ensureNotLaunchedYet();

			this.isLaunched = true;
			
			Objects.requireNonNull(originalFeature, "Feature is required!");

			// TODO default repos
			if (this.artifactRepositories.isEmpty()) {
				throw new NullPointerException("At least one Artifact Repository is required!");
			}

			Path defaultFrameworkStorageDir;
			try {
				defaultFrameworkStorageDir = createDefaultFrameworkStorageDir();
			} catch (IOException e) {
				throw new LaunchException("Could not create default framework storage directory!", e);
			}

			try {
				Map<String, String> fwkProperties = new HashMap<String, String>();
					
				fwkProperties.putAll(getDefaultFrameworkProperties(defaultFrameworkStorageDir));
				fwkProperties.putAll(frameworkProps);
				fwkProperties = Collections.unmodifiableMap(fwkProperties);

				LOG.info("Launching feature {}", originalFeature.getID());

				if(LOG.isDebugEnabled()) {
					LOG.debug("Using artifact repositories: {}", artifactRepositories);
					LOG.debug("Using framework properties: {}", fwkProperties);
					LOG.debug("Using configuration properties: {}", configuration);
					LOG.debug("Using variable overrides: {}", variables);
					LOG.debug("Using decorators {}", decorators);
					LOG.debug("Using extension handlers {}", extensionHandlers);
				}

				MutableRepositoryList repositories = new MutableRepositoryList(artifactRepositories);
				LaunchFrameworkFeatureExtensionHandler lffehi = new LaunchFrameworkFeatureExtensionHandler();
				DecorationContext<LaunchFrameworkFeatureExtensionHandler> context = new DecorationContext<>(lffehi);
			
				Feature feature = originalFeature;
				try {
					//////////////////////////////////////
					// 160.4.3.1: Feature Decoration
					FeatureService featureService = featureService();
					feature = context.executeFeatureDecorators(featureService, feature, repositories, decorators);
					feature = context.executeFeatureExtensionHandlers(featureService, feature, repositories, extensionHandlers);
				} catch (AbandonOperationException aoe) {
					throw new LaunchException("Feature Decoration failed", aoe);
				}
			
				/////////////////////////////////////////////////
				// 160.4.3.2: Locating a framework implementation
				Optional<Object> locatedFrameworkFactory = lffehi.getLocatedFrameworkFactory();
			
				if(locatedFrameworkFactory.isEmpty()) {
					LOG.info("The feature {} does not include a launch framework. A framework must be available on the current classpath", feature.getID());
				} else {
					LOG.warn("The feature {} includes a launch framework. This will be used.", feature.getID());
				}
			
				// Use instance directly
				SecondStageLauncherImpl secondStage = new SecondStageLauncherImpl();

				// 160.3.4.2: the repositories include any that a decorator has added
				return secondStage.launchFramework(feature, context, repositories, locatedFrameworkFactory, 
						variables, configuration, fwkProperties);
			} catch (RuntimeException | Error e) {
				// The directory was created for this launch, so it must not outlive a failure
				deleteQuietly(defaultFrameworkStorageDir);
				throw e;
			}
		}

		private void ensureNotLaunchedYet() {
			if (this.isLaunched == true) {
				throw new IllegalStateException("Framework already launched!");
			}
		}
		
		private Path createDefaultFrameworkStorageDir() throws IOException {
			return Files.createTempDirectory("osgi_");
		}

		private void deleteQuietly(Path dir) {
			try {
				FileSystemUtil.recursivelyDelete(dir);
			} catch (IOException | RuntimeException e) {
				LOG.warn("Could not delete the default framework storage directory {}", dir, e);
			}
		}
	}
}
