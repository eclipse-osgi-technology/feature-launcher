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
package org.eclipse.osgi.technology.featurelauncher.impl.runtime;

import static org.osgi.service.feature.FeatureExtension.Kind.MANDATORY;
import static org.osgi.service.featurelauncher.FeatureLauncherConstants.BUNDLE_START_LEVEL_METADATA;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.io.StringReader;
import java.net.URI;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Optional;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.jar.JarFile;
import java.util.jar.Manifest;
import java.util.stream.Collectors;

import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.DecorationContext;
import org.eclipse.osgi.technology.featurelauncher.common.util.impl.VariablesUtil;
import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.FeatureDecorationConstants;
import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.LaunchFrameworkFeatureExtensionHandler;
import org.eclipse.osgi.technology.featurelauncher.common.decorator.impl.MutableRepositoryList;
import org.eclipse.osgi.technology.featurelauncher.repository.common.osgi.ArtifactRepositoryAdapter;
import org.eclipse.osgi.technology.featurelauncher.repository.spi.FileSystemRepository;
import org.osgi.framework.Bundle;
import org.osgi.framework.BundleContext;
import org.osgi.framework.BundleException;
import org.osgi.framework.InvalidSyntaxException;
import org.osgi.framework.ServiceRegistration;
import org.osgi.framework.hooks.resolver.ResolverHookFactory;
import org.osgi.framework.startlevel.BundleStartLevel;
import org.osgi.framework.startlevel.FrameworkStartLevel;
import org.osgi.framework.wiring.BundleRevision;
import org.osgi.service.cm.Configuration;
import org.osgi.service.component.annotations.Activate;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.feature.Feature;
import org.osgi.service.feature.FeatureBuilder;
import org.osgi.service.feature.FeatureBundle;
import org.osgi.service.feature.FeatureConfiguration;
import org.osgi.service.feature.FeatureExtension;
import org.osgi.service.feature.FeatureService;
import org.osgi.service.feature.ID;
import org.osgi.service.featurelauncher.decorator.AbandonOperationException;
import org.osgi.service.featurelauncher.decorator.FeatureDecorator;
import org.osgi.service.featurelauncher.decorator.FeatureExtensionHandler;
import org.osgi.service.featurelauncher.repository.ArtifactRepository;
import org.osgi.service.featurelauncher.repository.ArtifactRepositoryFactory;
import org.osgi.service.featurelauncher.runtime.FeatureRuntime;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeConstants;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;
import org.osgi.service.featurelauncher.runtime.InstalledBundle;
import org.osgi.service.featurelauncher.runtime.InstalledConfiguration;
import org.osgi.service.featurelauncher.runtime.InstalledFeature;
import org.osgi.service.featurelauncher.runtime.MergeOperationType;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge.BundleMapping;
import org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge.FeatureBundleDefinition;
import org.osgi.service.featurelauncher.runtime.RuntimeMerges;
import org.osgi.service.featurelauncher.runtime.RuntimeConfigurationMerge;
import org.osgi.service.featurelauncher.runtime.RuntimeConfigurationMerge.FeatureConfigurationDefinition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


/**
 * 160.5 The Feature Runtime Service
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Sep 15, 2024
 */
@Component(configurationPid = "osgi.technology.featurelauncher.runtime")
public class FeatureRuntimeImpl implements FeatureRuntime {
	private static final Logger LOG = LoggerFactory.getLogger(FeatureRuntimeImpl.class);

	// A start level change that never completes must not block the caller forever
	private static final long START_LEVEL_CHANGE_TIMEOUT_SECONDS = 60;

	private final FeatureRuntimeConfigurationManager featureRuntimeConfigurationManager;
	
	private final ArtifactRepositoryFactory artifactRepositoryFactory;

	private FeatureService featureService;

	private BundleContext bundleContext;

	private final Map<String, ArtifactRepository> defaultArtifactRepositories;

	// Bundles installed by this feature runtime
	private final Map<ID, Bundle> installedBundlesByIdentifier;

	// Lists of bundles for each feature installed
	private final Map<ID, List<ID>> installedFeaturesToBundles;

	// List of configurations for each feature installed
	private final Map<ID, Collection<String>> installedFeaturesToConfigurations;

	// List of installed features
	private final List<InstalledFeature> installedFeatures;

	// Configurations that were in Configuration Admin before a Feature defined them,
	// and are owned by the external feature id so that they are never deleted (160.5)
	private final Set<String> externallyOwnedConfigurationPids = new HashSet<>();

	// Bundles already present in running framework
	private final Map<Map.Entry<String, String>, Long> existingBundles;

	// Allows faster lookup of bundle symbolic name and version
	private final Map<ID, Map.Entry<String, String>> bundleIdsToSymbolicNamesVersions;
	// Wrappers of the repositories that are not on the file system, so that each artifact is read once
	private final Map<ArtifactRepository, FileSystemRepository> wrappedRepositories = Collections
			.synchronizedMap(new IdentityHashMap<>());

	// ID of the virtual external feature representing ownership of a bundle or
	// configuration that was deployed by another management agent
	private ID externalFeatureId;

	
	public static @interface Config {
		
		public String[] local_repositories() default { "~/.m2/repository" };
		
		public String[] remote_repositories() default {"https://repo1.maven.org/maven2/,localRepositoryPath=~/.m2/repository"};
		
		public boolean local_repositories_enabled() default false;
		
		public boolean remote_repositories_enabled() default false;
	}
	
	@Activate
	public FeatureRuntimeImpl(BundleContext context, Config config,
			@Reference ArtifactRepositoryFactory arf, @Reference FeatureRuntimeConfigurationManager frcm) {
		this.bundleContext = context;
		this.artifactRepositoryFactory = arf;
		this.featureRuntimeConfigurationManager = frcm;

		try {
			Map<String, ArtifactRepository> repos = new HashMap<>();
			String userHome = System.getProperty("user.home");
			if(config.local_repositories_enabled()) {
				for(String localRepo : config.local_repositories()) {
					if(localRepo.startsWith("~/")) {
						localRepo = userHome + localRepo.substring(1);
					}
					ArtifactRepository ar = artifactRepositoryFactory.createRepository(Paths.get(localRepo));
					if(ar instanceof ArtifactRepositoryAdapter ara) {
						repos.put(ara.unwrap().getName(), ara);
					} else {
						repos.put("Local " + localRepo, ar);
					}
				}
			}
			if(config.remote_repositories_enabled()) {
				for(String remoteRepo : config.remote_repositories()) {
					String[] remote = remoteRepo.split(",");
					URI uri = URI.create(remote[0]);
					Map<String, Object> props = new HashMap<>();
					for(int i = 1; i < remote.length; i++) {
						String[] tokens = remote[i].split("=", 2);
						if(tokens.length == 2) {
							props.put(tokens[0], tokens[1]);
						}
					}
					
					ArtifactRepository ar = artifactRepositoryFactory.createRepository(uri, props);
					if(ar instanceof ArtifactRepositoryAdapter ara) {
						repos.put(ara.unwrap().getName(), ara);
					} else {
						repos.put("Remote " + uri, ar);
					}
				}
			}
			
			this.defaultArtifactRepositories = Map.copyOf(repos);
			
			// collect symbolic names of bundles already present in running framework
			this.existingBundles = getExistingBundles();
		} catch (Exception e) {
			throw new FeatureRuntimeException("Could not create default artifact repositories!");
		}

		this.installedBundlesByIdentifier = new HashMap<>();
		this.installedFeaturesToBundles = new HashMap<>();
		this.installedFeaturesToConfigurations = new HashMap<>();
		this.installedFeatures = new ArrayList<>();
		this.bundleIdsToSymbolicNamesVersions = new HashMap<>();

		LOG.info("Started FeatureRuntime!");
	}

	@Reference
	void setFeatureService(FeatureService featureService) {
		this.featureService = featureService;
		setExternalFeatureId();
		registerLaunchedFeature();
	}

	/**
	 * 160.5: a framework started by the launcher of this implementation has the
	 * launched Feature in the snapshot list, and it cannot be removed or updated
	 */
	private void registerLaunchedFeature() {
		String json = bundleContext.getProperty(FeatureDecorationConstants.LAUNCHED_FEATURE_PROPERTY);
		if (json == null) {
			return;
		}

		try {
			Feature launched = featureService.readFeature(new StringReader(json));

			List<ID> bundleIds = new ArrayList<>();
			List<InstalledBundle> bundles = new ArrayList<>();
			for (FeatureBundle featureBundle : launched.getBundles()) {
				ID bundleId = featureBundle.getID();
				// The launcher installs each bundle with its ID as the location
				Bundle bundle = bundleContext.getBundle(bundleId.toString());
				if (bundle != null) {
					bundleIds.add(bundleId);
					installedBundlesByIdentifier.put(bundleId, bundle);
					bundles.add(new InstalledBundleImpl(bundleId, List.of(), bundle,
							bundle.adapt(BundleStartLevel.class).getStartLevel(),
							new ArrayList<>(List.of(launched.getID()))));
				}
			}

			// The owning features are changed when another Feature shares a bundle or a
			// configuration, so they must be modifiable
			// The configurations are those of the Feature, as for any installed Feature
			List<InstalledConfiguration> configurations = new ArrayList<>();
			for (FeatureConfiguration configuration : launched.getConfigurations().values()) {
				configurations.add(new InstalledConfigurationImpl(configuration.getPid(),
						configuration.getFactoryPid(), configuration.getValues(),
						new ArrayList<>(List.of(launched.getID()))));
			}

			installedFeaturesToBundles.put(launched.getID(), bundleIds);
			installedFeaturesToConfigurations.put(launched.getID(),
					new ArrayList<>(launched.getConfigurations().keySet()));
			installedFeatures.add(0,
					new InstalledFeatureImpl(launched, launched, false, true, bundles, configurations));
		} catch (IOException | RuntimeException e) {
			LOG.warn("The launched feature could not be represented", e);
		}
	}

	@Override
	public ArtifactRepository createRepository(Path path) {
		return artifactRepositoryFactory.createRepository(path);
	}

	@Override
	public ArtifactRepository createRepository(URI uri, Map<String, Object> props) {
		return artifactRepositoryFactory.createRepository(uri, props);
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime#getDefaultRepositories()
	 */
	@Override
	public Map<String, ArtifactRepository> getDefaultRepositories() {
		return defaultArtifactRepositories;
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime#install(org.osgi.service.feature.Feature)
	 */
	@Override
	public InstallOperationBuilder install(Feature feature) {
		Objects.requireNonNull(feature, "Feature cannot be null!");

		return new InstallOperationBuilderImpl(feature);
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime#install(java.io.Reader)
	 */
	@Override
	public InstallOperationBuilder install(Reader jsonReader) {
		Objects.requireNonNull(jsonReader, "Feature JSON cannot be null!");

		try {
			Feature feature = featureService.readFeature(jsonReader);

			return install(feature);

		} catch (IOException e) {
			throw new FeatureRuntimeException("Error reading feature!", e);
		}
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime#getInstalledFeatures()
	 */
	@Override
	public List<InstalledFeature> getInstalledFeatures() {
		// Return a snapshot of the current state rather than the live internal
		// list (160.5).
		return List.copyOf(installedFeatures);
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime#remove(org.osgi.service.feature.ID)
	 */
	@Override
	public void remove(ID featureId) {
		Objects.requireNonNull(featureId, "Feature ID cannot be null!");

		InstalledFeature installedFeature = getInstalledFeatureById(featureId);

		// It is not an error to remove a feature which is not known to the
		// Feature Runtime; this must return without altering the system.
		if (installedFeature == null) {
			LOG.warn(String.format("No feature matching %s ID could be found!", featureId.toString()));
			return;
		}

		if (installedFeature.isInitialLaunch()) {
			throw new FeatureRuntimeException(
					String.format("The feature %s was launched with the framework and cannot be removed", featureId));
		}

		new RemoveOperationBuilderImpl(installedFeature.getFeature()).remove();
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime#update(org.osgi.service.feature.ID, org.osgi.service.feature.Feature)
	 */
	@Override
	public UpdateOperationBuilder update(ID featureId, Feature feature) {
		Objects.requireNonNull(featureId, "Feature ID cannot be null!");
		Objects.requireNonNull(feature, "Feature cannot be null!");

		// Updating a feature that is not known to the Feature Runtime is an
		// error (160.5).
		InstalledFeature installedFeature = getInstalledFeatureById(featureId);
		if (installedFeature == null) {
			throw new FeatureRuntimeException(
					String.format("No feature matching %s ID could be found to update!", featureId));
		}
		if (installedFeature.isInitialLaunch()) {
			throw new FeatureRuntimeException(
					String.format("The feature %s was launched with the framework and cannot be updated", featureId));
		}

		return new UpdateOperationBuilderImpl(featureId, feature);
	}

	/* 
	 * (non-Javadoc)
	 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime#update(org.osgi.service.feature.ID, java.io.Reader)
	 */
	@Override
	public UpdateOperationBuilder update(ID featureId, Reader jsonReader) {
		Objects.requireNonNull(featureId, "Feature ID cannot be null!");
		Objects.requireNonNull(jsonReader, "Feature JSON cannot be null!");

		try {
			Feature feature = featureService.readFeature(jsonReader);

			return update(featureId, feature);

		} catch (IOException e) {
			throw new FeatureRuntimeException("Error reading feature!", e);
		}
	}

	abstract class AbstractOperationBuilderImpl<T extends OperationBuilder<T>> implements OperationBuilder<T> {
		protected DecorationContext<?> decorationUtil;
		protected Feature feature;
		protected boolean isCompleted;
		protected boolean useDefaultRepositories;
		protected Map<String, ArtifactRepository> artifactRepositories;
		// 160.5.6: the default when no strategy is set, or when null is given
		protected RuntimeBundleMerge runtimeBundleMerge = RuntimeMerges.preferExistingBundles();
		protected RuntimeConfigurationMerge runtimeConfigurationMerge = RuntimeMerges.replaceExistingProperties();

		// The kind of operation, which a merge strategy is told
		protected MergeOperationType operationType = MergeOperationType.INSTALL;

		// The installed configurations of a feature that is replaced by one with the
		// same id, which stay in Configuration Admin so that they can be merged
		protected final Map<String, InstalledConfiguration> retainedConfigurations = new HashMap<>();
		protected Map<String, Object> variables;
		protected List<FeatureDecorator> decorators;
		protected Map<String, FeatureExtensionHandler> extensionHandlers;
		
		protected final MutableRepositoryList completedRepositories = new MutableRepositoryList();

		// Tracks work done by this operation so it can be undone if the
		// operation fails part way through (160.5 rollback).
		protected final List<ID> newlyInstalledBundleIds = new ArrayList<>();

		// The bundles that a merge strategy removed. They are uninstalled when the
		// operation has succeeded, so a failed operation has nothing to restore.
		protected final Map<ID, Bundle> mergedOutBundles = new LinkedHashMap<>();

		// A Feature that is updated to one with the same id is removed from the
		// bookkeeping first, but its bundles stay installed, and take part in the
		// merge, until the operation has succeeded
		protected InstalledFeature replacedFeature;
		protected final List<ID> replacedBundleIds = new ArrayList<>();

		// What a failed same-id update puts back
		protected List<ID> replacedFeatureBundleIds;
		protected Collection<String> replacedFeatureConfigurationPids;
		protected final Map<List<ID>, List<ID>> ownerSnapshots = new IdentityHashMap<>();

		// Hides the bundles that are going to be removed from the bundles that this
		// operation installs. Registered with the first such bundle.
		protected final PendingRemovalResolverHook pendingRemoval = new PendingRemovalResolverHook();
		private ServiceRegistration<ResolverHookFactory> pendingRemovalRegistration;

		// The start level that the Feature gives to each of its bundles
		protected final Map<ID, Integer> featureBundleStartLevels = new HashMap<>();

		// The lower start levels of bundles that are already installed, which are
		// applied when the bundles are started, as a change can start or stop them
		protected final Map<Bundle, Integer> pendingStartLevels = new LinkedHashMap<>();
		protected final List<String> newlyCreatedConfigurationPids = new ArrayList<>();

		/** What a configuration was before the operation changed it */
		protected record ConfigurationSnapshot(boolean existed, Optional<String> factoryPid,
				Map<String, Object> properties) {
		}

		// What the operation changed, to put it back on failure (160.5 rollback)
		protected final Map<String, ConfigurationSnapshot> configurationSnapshots = new LinkedHashMap<>();
		protected Map<InstalledFeature, List<InstalledConfiguration>> installedConfigurationSnapshots;
		protected final Map<InstalledConfigurationImpl, Map<String, Object>> installedPropertiesSnapshots = new IdentityHashMap<>();
		protected Set<String> externallyOwnedSnapshot;

		// For an update operation, the id of the existing feature that is being
		// replaced; null for an install.
		protected ID featureIdToReplace;

		public AbstractOperationBuilderImpl(Feature feature) {
			Objects.requireNonNull(feature, "Feature cannot be null!");

			this.feature = feature;
			this.isCompleted = false;
			this.useDefaultRepositories = true;
			this.artifactRepositories = new LinkedHashMap<>();
			this.variables = new HashMap<>();
			this.decorators = new ArrayList<>();
			this.extensionHandlers = new HashMap<>();
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime.OperationBuilder#addRepository(java.lang.String, org.osgi.service.featurelauncher.repository.ArtifactRepository)
		 */
		@Override
		public T addRepository(String name, ArtifactRepository repository) {
			Objects.requireNonNull(name, "Artifact Repository name cannot be null!");

			ensureNotCompletedYet();

			// A null repository removes any repository previously registered
			// under this name (160.5).
			if (repository == null) {
				this.artifactRepositories.remove(name);
			} else {
				this.artifactRepositories.put(name, repository);
			}

			return castThis();
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime.OperationBuilder#useDefaultRepositories(boolean)
		 */
		@Override
		public T useDefaultRepositories(boolean include) {
			ensureNotCompletedYet();

			this.useDefaultRepositories = include;

			return castThis();
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime.OperationBuilder#withBundleMerge(org.osgi.service.featurelauncher.runtime.RuntimeBundleMerge)
		 */
		@Override
		public T withBundleMerge(RuntimeBundleMerge merge) {
			ensureNotCompletedYet();

			this.runtimeBundleMerge = merge != null ? merge : RuntimeMerges.preferExistingBundles();

			return castThis();
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime.OperationBuilder#withConfigurationMerge(org.osgi.service.featurelauncher.runtime.RuntimeConfigurationMerge)
		 */
		@Override
		public T withConfigurationMerge(RuntimeConfigurationMerge merge) {
			ensureNotCompletedYet();

			// null restores the default, which is applied when no strategy is set
			this.runtimeConfigurationMerge = merge != null ? merge : RuntimeMerges.replaceExistingProperties();

			return castThis();
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime.OperationBuilder#withVariables(java.util.Map)
		 */
		@Override
		public T withVariables(Map<String, Object> variables) {
			Objects.requireNonNull(variables, "Variables cannot be null!");

			ensureNotCompletedYet();

			this.variables = variables;

			return castThis();
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime.OperationBuilder#withDecorator(org.osgi.service.featurelauncher.decorator.FeatureDecorator)
		 */
		@Override
		public T withDecorator(FeatureDecorator decorator) {
			Objects.requireNonNull(decorator, "Feature Decorator cannot be null!");

			ensureNotCompletedYet();

			this.decorators.add(decorator);

			return castThis();
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime.OperationBuilder#withExtensionHandler(java.lang.String, org.osgi.service.featurelauncher.decorator.FeatureExtensionHandler)
		 */
		@Override
		public T withExtensionHandler(String extensionName, FeatureExtensionHandler extensionHandler) {
			Objects.requireNonNull(extensionName, "Feature extension name cannot be null!");
			Objects.requireNonNull(extensionHandler, "Feature extension handler cannot be null!");

			ensureNotCompletedYet();

			this.extensionHandlers.put(extensionName, extensionHandler);

			return castThis();
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime.OperationBuilder#complete()
		 */
		@Override
		public InstalledFeature complete() throws FeatureRuntimeException {
			// Operation builders are single use: once completed every method,
			// including complete()/install()/update(), must throw (160.5).
			ensureNotCompletedYet();

			this.isCompleted = true;

			if (this.useDefaultRepositories) {
				getDefaultRepositories().forEach((k, v) -> this.artifactRepositories.putIfAbsent(k, v));
			}
			
			this.completedRepositories.addAll(this.artifactRepositories.values());

			FeatureExtensionHandler launchHandler = (f, fe, r, x, y) -> {
				LOG.warn("The feature {} defines a launch extension, but is being installed into a running framework.", f.getID());
				return f;
			};
			decorationUtil = new DecorationContext<>(launchHandler);

			return addOrUpdateFeature(feature);
		}

		protected InstalledFeature addOrUpdateFeature(Feature feature) {
			try {
				return doAddOrUpdateFeature(feature);
			} finally {
				releasePendingRemoval();
			}
		}

		private InstalledFeature doAddOrUpdateFeature(Feature feature) {
			ID featureId = feature.getID();

			// @formatter:off
	        List<ID> featureBundlesIDs = feature.getBundles().stream()
	        		.map(featureBundle -> featureBundle.getID())
	        		.collect(Collectors.toList());
	        // @formatter:on

			// Installing a feature that is already known to the Feature Runtime
			// is an error; callers must use update() to change it (160.5.2.1.5).
			// Update operations set featureIdToReplace and are permitted to
			// re-install a feature with the same id.
			if (featureIdToReplace == null
					&& installedFeaturesToBundles.containsKey(featureId)) {
				throw new FeatureRuntimeException(
						String.format("The feature %s is already installed", featureId));
			}

			// Check if feature is already installed or out of date
			if (installedFeaturesToBundles.containsKey(featureId)) {
				LOG.info(String.format("Updating feature %s", featureId));

				if (installedFeaturesToBundles.get(featureId).equals(featureBundlesIDs)
						&& sameConfigurations(getInstalledFeatureById(featureId), feature)) {
					// No work to do, already installed
					LOG.info(String.format("The feature %s is already up to date", featureId));

					return getInstalledFeatureById(featureId);
				} else {
					// Feature is out of date - remove and re-install
					LOG.info(String.format("The feature %s is out of date and will be removed and re-installed",
							featureId));

					// The bundles of a Feature that is replaced by one with the same id
					// are available to the merge, as they are for any other update
					snapshotReplacedFeature(featureId);
					try {
						removeFeature(featureId, MergeOperationType.UPDATE, feature.getConfigurations().keySet(),
								true);
					} catch (RuntimeException e) {
						List<Exception> restoreFailures = new ArrayList<>();
						restoreReplacedFeature(featureId, restoreFailures);
						restoreFailures.forEach(e::addSuppressed);
						throw e;
					}
				}
			}

			// Feature Decoration
			Feature originalFeature = feature;
			try {
				feature = decorationUtil.executeFeatureDecorators(featureService,
						feature, this.completedRepositories, decorators);

				feature = decorationUtil.executeFeatureExtensionHandlers(featureService, feature,
						this.completedRepositories, extensionHandlers);
			} catch (AbandonOperationException e) {
				throw new FeatureRuntimeException("Feature decoration handling failed!", e);
			}

			boolean decorated = feature != originalFeature;

			// Apply variable overrides and validate that every required variable
			// has a value (160.3); a missing required variable fails the
			// operation. Only rebuild the feature when the merged variables
			// actually differ, so an undecorated feature keeps its identity.
			Map<String, Object> mergedVariables = mergeVariables(feature);
			if (!mergedVariables.equals(feature.getVariables())) {
				feature = rebuildWithVariables(feature, mergedVariables);
			}

			hideBundlesOfReplacedFeature(featureId);

			InstalledFeature installedFeature;
			try {
				// Install bundles
				List<InstalledBundle> installedBundles = installBundles(feature, featureBundlesIDs);

				// Install configurations
				List<InstalledConfiguration> installedConfigurations = installConfigurations(feature);

				// Start bundles
				startBundles(featureId, installedBundles);

				raiseFrameworkStartLevel();

				// construct installed feature
				installedFeature = constructInstalledFeature(feature, originalFeature,
						decorated, false, installedBundles, installedConfigurations);

				// update "owning features" in other 'installedFeatures'
				updateInstalledFeaturesOnAddOrUpdate(installedFeature);

				installedFeatures.add(installedFeature);
			} catch (RuntimeException e) {
				// On failure make every effort to return the system to its
				// pre-operation state (160.5). The feature being replaced (for an
				// update) has not been touched yet, so the previous feature
				// remains installed.
				List<Exception> rollbackFailures = rollbackFailedOperation(featureId);
				// A Feature with the same id that was replaced is put back, with the
				// bundles that were kept for it
				restoreReplacedFeature(featureId, rollbackFailures);

				// The first failure is the cause; failures while undoing are
				// suppressed on it (160.1)
				RuntimeException failure = (e instanceof FeatureRuntimeException) ? e
						: new FeatureRuntimeException(String.format("Failed to install feature %s", featureId), e);
				rollbackFailures.forEach(failure::addSuppressed);
				throw failure;
			}

			// The bundles that a merge strategy removed are only uninstalled now that
			// the operation has succeeded, so that a failure leaves them as they were.
			uninstallMergedOutBundles();

			// For an update the new feature is now installed; remove the feature
			// it replaces. Bundles and configurations shared with the new feature
			// (or with other features) have had ownership transferred and are not
			// removed. This happens after the new feature is committed, so a
			// failure during the install phase rolls back to the pre-update state.
			if (featureIdToReplace != null && !featureIdToReplace.equals(featureId)
					&& getInstalledFeatureById(featureIdToReplace) != null) {
				removeFeature(featureIdToReplace, MergeOperationType.UPDATE,
						installedFeature.getFeature().getConfigurations().keySet());
			}

			return installedFeature;
		}

		/** Records what is needed to put back a Feature that is replaced by one with the same id */
		private void snapshotReplacedFeature(ID featureId) {
			replacedFeatureBundleIds = new ArrayList<>(installedFeaturesToBundles.get(featureId));
			Collection<String> pids = installedFeaturesToConfigurations.get(featureId);
			replacedFeatureConfigurationPids = pids == null ? null : new ArrayList<>(pids);
			ownerSnapshots.clear();
			for (InstalledFeature installed : installedFeatures) {
				installed.getInstalledBundles()
						.forEach(ib -> ownerSnapshots.put(ib.getOwningFeatures(), new ArrayList<>(ib.getOwningFeatures())));
				installed.getInstalledConfigurations()
						.forEach(ic -> ownerSnapshots.put(ic.getOwningFeatures(), new ArrayList<>(ic.getOwningFeatures())));
			}
			// The configurations of the replaced Feature are put back with the others
			InstalledFeature previous = getInstalledFeatureById(featureId);
			if (previous != null) {
				try {
					snapshotConfigurations(previous.getFeature(), featureRuntimeConfigurationManager.getAllConfigurations());
				} catch (IOException | InvalidSyntaxException e) {
					throw new FeatureRuntimeException("Error retrieving existing configurations!", e);
				}
			}
		}

		/**
		 * Makes the Feature that a failed update replaced the installed Feature
		 * again: its bundles were kept, so only the bookkeeping and the
		 * configurations are put back.
		 */
		private void restoreReplacedFeature(ID featureId, List<Exception> failures) {
			if (replacedFeature == null || replacedFeatureBundleIds == null) {
				return;
			}
			try {
				// The new bundles are gone, so the old ones are not hidden any more
				for (ID bundleId : replacedBundleIds) {
					Bundle bundle = installedBundlesByIdentifier.get(bundleId);
					if (bundle != null && pendingRemoval != null) {
						pendingRemoval.remove(bundle);
					}
				}
				mergedOutBundles.keySet().removeAll(replacedBundleIds);
				installedFeaturesToBundles.put(featureId, replacedFeatureBundleIds);
				if (replacedFeatureConfigurationPids != null) {
					installedFeaturesToConfigurations.put(featureId, replacedFeatureConfigurationPids);
				}
				installedFeatures.removeIf(f -> featureId.equals(f.getFeature().getID()));
				installedFeatures.add(replacedFeature);
				ownerSnapshots.forEach((list, owners) -> {
					list.clear();
					list.addAll(owners);
				});
				replacedFeature = null;
				replacedBundleIds.clear();
			} catch (RuntimeException e) {
				LOG.warn(String.format("Error restoring feature %s during rollback", featureId), e);
				failures.add(e);
			}
		}

		/**
		 * Undo the partial work performed by a failed install operation: stop and
		 * uninstall the bundles installed by this operation, delete the
		 * configurations it created (unless owned by another feature) and drop any
		 * bookkeeping for the feature.
		 */
		protected List<Exception> rollbackFailedOperation(ID featureId) {
			List<Exception> failures = new ArrayList<>();
			// Uninstall bundles installed by this operation, in reverse order.
			for (int i = newlyInstalledBundleIds.size() - 1; i >= 0; i--) {
				ID bundleId = newlyInstalledBundleIds.get(i);
				Bundle bundle = installedBundlesByIdentifier.remove(bundleId);
				if (bundle != null) {
					try {
						bundle.uninstall();
					} catch (BundleException be) {
						LOG.warn(String.format("Error uninstalling bundle %s during rollback", bundleId), be);
						failures.add(be);
					}
				}
			}

			restoreConfigurations(failures);

			// Delete configurations created by this operation that are not owned
			// by any other feature.
			Set<String> configurationPidsToRemove = new HashSet<>();
			for (String pid : newlyCreatedConfigurationPids) {
				boolean ownedByOther = installedFeaturesToConfigurations.entrySet().stream()
						.anyMatch(en -> !featureId.equals(en.getKey()) && en.getValue().contains(pid));
				if (!ownedByOther) {
					configurationPidsToRemove.add(pid);
				}
			}
			if (!configurationPidsToRemove.isEmpty()) {
				try {
					removeFeatureConfigurations(configurationPidsToRemove);
				} catch (RuntimeException re) {
					LOG.warn("Error removing configurations during rollback", re);
					failures.add(re);
				}
			}

			// Drop bookkeeping for the failed feature.
			installedFeaturesToBundles.remove(featureId);
			installedFeaturesToConfigurations.remove(featureId);
			installedFeatures.removeIf(f -> featureId.equals(f.getFeature().getID()));
			updateInstalledFeaturesOnRemove(featureId);
			return failures;
		}

		/**
		 * Makes the bundles of the Feature that an update replaces unavailable to
		 * the new bundles, unless the new Feature owns them as well (160.5). A
		 * bundle that the new Feature adopts is made available again.
		 */
		private void hideBundlesOfReplacedFeature(ID featureId) {
			if (featureIdToReplace == null || featureIdToReplace.equals(featureId)) {
				return;
			}
			for (InstalledFeature installed : installedFeatures) {
				if (!featureIdToReplace.equals(installed.getFeature().getID())) {
					continue;
				}
				for (InstalledBundle installedBundle : installed.getInstalledBundles()) {
					Bundle bundle = installedBundle.getBundle();
					if (bundle != null && installedBundle.getOwningFeatures().stream()
							.allMatch(featureIdToReplace::equals)) {
						hideBundle(bundle);
					}
				}
			}
		}

		/** Stops a bundle that is going to be removed from providing capabilities */
		private void hideBundle(Bundle bundle) {
			pendingRemoval.add(bundle);
			if (pendingRemovalRegistration == null && bundleContext != null) {
				pendingRemoval.existing(bundleContext.getBundles());
				pendingRemovalRegistration = bundleContext.registerService(ResolverHookFactory.class,
						pendingRemoval, null);
			}
		}

		/** The bundle is not going to be removed after all */
		private void keepBundle(ID bundleId, Bundle bundle) {
			mergedOutBundles.remove(bundleId);
			if (bundle != null) {
				pendingRemoval.remove(bundle);
			}
		}

		private void releasePendingRemoval() {
			if (pendingRemovalRegistration != null) {
				try {
					pendingRemovalRegistration.unregister();
				} catch (IllegalStateException e) {
					// Already unregistered, for example because the framework stopped
				}
				pendingRemovalRegistration = null;
			}
		}

		/** Uninstalls the bundles that a merge strategy removed */
		private void uninstallMergedOutBundles() {
			mergedOutBundles.forEach((id, bundle) -> {
				installedBundlesByIdentifier.remove(id);
				try {
					bundle.uninstall();
				} catch (BundleException | IllegalStateException e) {
					LOG.warn(String.format("Error uninstalling merged-out bundle %s", id), e);
				}
			});
			mergedOutBundles.clear();
		}

		/** Records what the operation is about to change in the configurations */
		protected void snapshotConfigurations(Feature feature, Map<String, Configuration> existing) {
			for (String pid : feature.getConfigurations().keySet()) {
				Configuration configuration = existing.get(pid);
				configurationSnapshots.putIfAbsent(pid,
						configuration == null ? new ConfigurationSnapshot(false, Optional.empty(), Map.of())
								: new ConfigurationSnapshot(true, Optional.ofNullable(configuration.getFactoryPid()),
										FeatureRuntimeConfigurationManager.propertiesOf(configuration)));
			}
			if (installedConfigurationSnapshots == null) {
				installedConfigurationSnapshots = new HashMap<>();
				for (InstalledFeature installed : installedFeatures) {
					installedConfigurationSnapshots.put(installed, new ArrayList<>(installed.getInstalledConfigurations()));
					for (InstalledConfiguration ic : installed.getInstalledConfigurations()) {
						if (ic instanceof InstalledConfigurationImpl impl) {
							installedPropertiesSnapshots.put(impl, impl.getProperties());
						}
					}
				}
				externallyOwnedSnapshot = new HashSet<>(externallyOwnedConfigurationPids);
			}
		}

		/** Puts back the configurations, and what is known of them, that a failed operation changed */
		protected void restoreConfigurations(List<Exception> failures) {
			List<String> pids = new ArrayList<>(configurationSnapshots.keySet());
			Collections.reverse(pids);
			for (String pid : pids) {
				ConfigurationSnapshot snapshot = configurationSnapshots.get(pid);
				if (!snapshot.existed()) {
					continue;
				}
				try {
					featureRuntimeConfigurationManager.restoreConfiguration(pid, snapshot.factoryPid(),
							snapshot.properties());
				} catch (RuntimeException re) {
					LOG.warn(String.format("Error restoring configuration %s during rollback", pid), re);
					failures.add(re);
				}
			}
			if (installedConfigurationSnapshots != null) {
				installedConfigurationSnapshots.forEach((installed, configurations) -> {
					installed.getInstalledConfigurations().clear();
					installed.getInstalledConfigurations().addAll(configurations);
				});
				installedPropertiesSnapshots.forEach(InstalledConfigurationImpl::setProperties);
				externallyOwnedConfigurationPids.clear();
				externallyOwnedConfigurationPids.addAll(externallyOwnedSnapshot);
			}
		}

		// TODO: clarify with Tim understanding / how this is currently implemented and
		// integrate this then
		/**
		 * Returns the installed bundles which overlap the supplied feature bundle,
		 * i.e. have the same groupId and artifactId but a different id (160.5.6).
		 */
		protected List<InstalledBundle> findOverlappingInstalledBundles(ID featureBundleId) {
			List<InstalledBundle> overlapping = new ArrayList<>();
			for (InstalledFeature existingFeature : installedFeatures) {
				for (InstalledBundle existingInstalledBundle : existingFeature.getInstalledBundles()) {
					ID existingId = existingInstalledBundle.getBundleId();
					boolean isInConflict = featureBundleId.getGroupId().equals(existingId.getGroupId())
							&& featureBundleId.getArtifactId().equals(existingId.getArtifactId())
							&& !featureBundleId.equals(existingId);
					if (isInConflict && !overlapping.contains(existingInstalledBundle)) {
						overlapping.add(existingInstalledBundle);
					}
				}
			}
			if (replacedFeature != null) {
				// The bundles that only the replaced Feature had come without owners
				for (InstalledBundle replaced : replacedFeature.getInstalledBundles()) {
					ID replacedId = replaced.getBundleId();
					boolean isInConflict = replacedBundleIds.contains(replacedId)
							&& featureBundleId.getGroupId().equals(replacedId.getGroupId())
							&& featureBundleId.getArtifactId().equals(replacedId.getArtifactId())
							&& !featureBundleId.equals(replacedId);
					if (isInConflict) {
						List<ID> aliases = replaced.getAliases().stream().filter(a -> !a.equals(replacedId))
								.collect(Collectors.toList());
						overlapping.add(constructInstalledBundle(replacedId, aliases, replaced.getBundle(),
								new ArrayList<>()));
					}
				}
			}
			return overlapping;
		}

		/**
		 * Runs the configured {@link RuntimeBundleMerge} for a single overlapping
		 * feature bundle and returns the resulting bundle mappings. Returns an
		 * empty list if no merge strategy is configured or there is no overlap.
		 */
		protected List<BundleMapping> runBundleMergeForBundle(MergeOperationType operation, Feature feature,
				FeatureBundle featureBundle, List<InstalledBundle> overlapping) {
			if (runtimeBundleMerge == null || overlapping.isEmpty()) {
				return Collections.emptyList();
			}

			List<FeatureBundleDefinition> conflictingFeatureBundles = new ArrayList<>();
			for (InstalledFeature existingFeature : installedFeatures) {
				for (InstalledBundle existingInstalledBundle : existingFeature.getInstalledBundles()) {
					if (overlapping.contains(existingInstalledBundle)) {
						conflictingFeatureBundles.add(new FeatureBundleDefinition() {
							@Override
							public FeatureBundle getFeatureBundle() {
								return getFeature().getBundles().stream()
										.filter(fb -> existingInstalledBundle.getBundleId().equals(fb.getID()))
										.findFirst()
										.orElse(featureBundle);
							}

							@Override
							public Feature getFeature() {
								return existingFeature.isDecorated() ? existingFeature.getOriginalFeature()
										: existingFeature.getFeature();
							}
						});
					}
				}
			}

			try {
				return runtimeBundleMerge
						.mergeBundle(operation, feature, featureBundle, overlapping, conflictingFeatureBundles)
						.collect(Collectors.toList());
			} catch (RuntimeException e) {
				// 160.1: the exception of a merge strategy is always the cause, even
				// if it is a FeatureRuntimeException
				throw new FeatureRuntimeException(
						String.format("The bundle merge failed for bundle %s", featureBundle.getID()), e);
			}
		}


		protected void removeFeature(ID featureId) {
			removeFeature(featureId, operationType, Set.of());
		}

		/**
		 * @param retain the pids of configurations that the operation installs
		 *            again, which the installation merges and so are not removed
		 */
		protected void removeFeature(ID featureId, MergeOperationType operation, Set<String> retain) {
			removeFeature(featureId, operation, retain, false);
		}

		/**
		 * @param keepBundles whether the bundles that only this Feature has stay
		 *            installed, and are uninstalled when the operation has
		 *            succeeded unless the new Feature keeps them
		 */
		protected void removeFeature(ID featureId, MergeOperationType operation, Set<String> retain,
				boolean keepBundles) {
			InstalledFeature removing = getInstalledFeatureById(featureId);

			// remove only those bundles which are not referenced by other features
			Deque<ID> bundleIDsForRemoval = getBundleIDsForRemoval(featureId);

			if (keepBundles) {
				replacedFeature = removing;
				for (ID bundleId : bundleIDsForRemoval) {
					Bundle bundle = installedBundlesByIdentifier.get(bundleId);
					if (bundle != null) {
						replacedBundleIds.add(0, bundleId);
						mergedOutBundles.put(bundleId, bundle);
						hideBundle(bundle);
					}
				}
			} else {
				stopBundles(bundleIDsForRemoval);

				uninstallBundles(bundleIDsForRemoval);
			}

			// the configurations that other features still define are merged, and
			// the others are removed
			List<RuntimeException> failures = new ArrayList<>();
			Set<String> configurationPIDsForRemoval = removeFeatureConfigurationsOrMerge(featureId,
					removing != null ? removing.getFeature() : null, operation, retain, failures);

			removeFeatureConfigurations(configurationPIDsForRemoval);

			// remove feature from list of installed features
			installedFeatures.removeIf(f -> featureId.equals(f.getFeature().getID()));

			// update "owning features" in other installed features
			updateInstalledFeaturesOnRemove(featureId);

			if (!failures.isEmpty()) {
				FeatureRuntimeException failure = new FeatureRuntimeException(
						String.format("Failed to merge the configurations of the feature %s", featureId),
						failures.get(0));
				failures.stream().skip(1).forEach(failure::addSuppressed);
				throw failure;
			}
		}

		protected List<InstalledBundle> installBundles(Feature feature, List<ID> featureBundles) {
			// The merges are all made, and the bundles that they remove hidden, before
			// the first bundle is installed. A bundle that is listed before the one
			// that replaces an old bundle must not be able to wire to the old one.
			Map<ID, List<BundleMapping>> merges = new HashMap<>();
			if (runtimeBundleMerge != null) {
				for (FeatureBundle featureBundle : feature.getBundles()) {
					ID bundleId = featureBundle.getID();
					List<InstalledBundle> overlapping = findOverlappingInstalledBundles(bundleId);
					if (overlapping.isEmpty()) {
						continue;
					}
					List<BundleMapping> mappings = runBundleMergeForBundle(operationType, feature, featureBundle,
							overlapping);
					merges.put(bundleId, mappings);
					Set<ID> keptIds = mappings.stream().map(m -> m.bundleId).collect(Collectors.toSet());
					if (keptIds.contains(bundleId)) {
						// This bundle is installed and any overlapping bundle that
						// the merge did not keep is removed when the operation succeeds
						for (InstalledBundle existing : overlapping) {
							if (!keptIds.contains(existing.getBundleId())) {
								Bundle obsolete = installedBundlesByIdentifier.get(existing.getBundleId());
								if (obsolete != null) {
									mergedOutBundles.put(existing.getBundleId(), obsolete);
									hideBundle(obsolete);
								}
							}
						}
					}
				}
			}

			List<InstalledBundle> installedBundles = new ArrayList<>();
			for (FeatureBundle featureBundle : feature.getBundles()) {
				ID bundleId = featureBundle.getID();
				int startLevel = getFeatureBundleStartLevel(featureBundle);
				featureBundleStartLevels.put(bundleId, startLevel);

				// Adopt the overlapping bundles that the merge strategy kept (160.5.6)
				List<BundleMapping> mappings = merges.get(bundleId);
				if (mappings != null) {
					List<InstalledBundle> overlapping = findOverlappingInstalledBundles(bundleId);
					Set<ID> keptIds = mappings.stream().map(m -> m.bundleId).collect(Collectors.toSet());

					if (!keptIds.contains(bundleId)) {
						// The merge keeps existing bundle(s) instead of
						// installing this one: adopt each kept overlapping
						// bundle for this feature, recording this bundle id as
						// an alias.
						for (InstalledBundle kept : overlapping) {
							if (keptIds.contains(kept.getBundleId())) {
								Bundle keptBundle = installedBundlesByIdentifier.get(kept.getBundleId());
								keepBundle(kept.getBundleId(), keptBundle);
								featureBundleStartLevels.put(kept.getBundleId(), startLevel);
								deferBundleStartLevel(keptBundle, startLevel);
								installedBundles.add(constructInstalledBundle(kept.getBundleId(), List.of(bundleId),
										keptBundle, constructBundleOwningFeatures(feature.getID(),
												kept.getBundleId())));
							}
						}
						continue;
					}
				}

				boolean bundleAlreadyInstalledByRuntime = installedBundlesByIdentifier.containsKey(bundleId);

				if (!bundleAlreadyInstalledByRuntime) {

					Bundle bundle = null;

					try {
						bundle = installBundle(bundleId);

						if (bundle != null) {
							installedBundlesByIdentifier.put(bundleId, bundle);
							newlyInstalledBundleIds.add(bundleId);

							setBundleStartLevel(bundle, startLevel);

							installedBundles.add(constructInstalledBundle(bundleId, bundle,
									constructOwningFeatures(feature.getID())));
						} else {
							// No artifact could be located in any configured
							// repository: this is a failure (160.5).
							throw new FeatureRuntimeException(String.format(
									"Could not find bundle '%s' in any configured artifact repository!", bundleId));
						}

					} catch (BundleException e) {
						if (BundleException.DUPLICATE_BUNDLE_ERROR == e.getType()
								|| (BundleException.REJECTED_BY_HOOK == e.getType())) {
							LOG.info(String.format("Bundle %s duplicates bundle already present in running framework!",
									bundleId));

							ID aliasBundleId = getAliasBundleId(bundleId);

							deferBundleStartLevel(findExternallyInstalledBundle(bundleId), startLevel);
							installedBundles.add(constructExternallyInstalledBundle(feature.getID(), bundleId,
									(aliasBundleId != null) ? List.of(aliasBundleId) : Collections.emptyList()));

						} else {
							throw new FeatureRuntimeException(String.format("Could not install bundle '%s'!", bundleId),
									e);
						}

					} catch (IOException e) {
						throw new FeatureRuntimeException(String.format("Could not install bundle '%s'!", bundleId), e);
					}

				} else {
					LOG.info(String.format("Bundle %s duplicates bundle already installed by feature runtime!",
							bundleId));

					Bundle existing = installedBundlesByIdentifier.get(bundleId);
					keepBundle(bundleId, existing);
					deferBundleStartLevel(existing, startLevel);
					installedBundles.add(constructAlreadyInstalledBundle(feature.getID(), bundleId));
				}
			}

			installedFeaturesToBundles.put(feature.getID(), featureBundles);

			return installedBundles;
		}

		protected ID getAliasBundleId(ID bundleId) {
			final Map.Entry<String, String> bundleSymbolicNameAndVersion = getBundleSymbolicNameAndVersion(bundleId);
			if (bundleSymbolicNameAndVersion != null) {
				// @formatter:off
				return bundleIdsToSymbolicNamesVersions.entrySet().stream()
						.filter(entry -> ((bundleSymbolicNameAndVersion.getKey())
								.equals(entry.getValue().getKey())
								&& (bundleSymbolicNameAndVersion.getValue())
										.equals(entry.getValue().getValue())))
						.map(entry -> entry.getKey())
						.findFirst()
						.orElse(null);
				// @formatter:on
			}
			return null;
		}

		protected Bundle installBundle(ID featureBundleID) throws IOException, BundleException {
			try (InputStream featureBundleIs = getArtifact(featureBundleID)) {
				if (featureBundleIs.available() != 0) {
					Bundle installedBundle = bundleContext.installBundle(featureBundleID.toString(), featureBundleIs);

					LOG.info(String.format("Installed bundle '%s'", installedBundle.getSymbolicName()));

					return installedBundle;
				}
			}

			return null;
		}

		protected List<InstalledConfiguration> installConfigurations(Feature feature) {
			List<InstalledConfiguration> installedConfigurations = new ArrayList<>();

			Map<String, Configuration> allExistingConfigurations;

			try {
				allExistingConfigurations = featureRuntimeConfigurationManager.getAllConfigurations();
			} catch (IOException | InvalidSyntaxException e) {
				throw new FeatureRuntimeException("Error retrieving existing configurations!", e);
			}

			snapshotConfigurations(feature, allExistingConfigurations);

			// A feature that is replaced is still installed while its replacement is, and
			// is not a party to the merge
			Set<ID> replaced = featureIdToReplace == null ? Set.of() : Set.of(featureIdToReplace);

			for (Map.Entry<String, FeatureConfiguration> featureConfigurationEntry : feature.getConfigurations()
					.entrySet()) {
				String configurationPid = featureConfigurationEntry.getKey();
				FeatureConfiguration featureConfiguration = featureConfigurationEntry.getValue();

				List<FeatureConfigurationDefinition> others = definitionsOf(configurationPid, replaced);
				InstalledConfiguration existing = existingConfiguration(configurationPid, feature.getID(), replaced);

				// 160.5: the configuration merge strategy resolves the conflict between the
				// features that define a configuration, or that of an installed configuration
				if (!others.isEmpty() || existing != null) {
					boolean existedBefore = allExistingConfigurations.containsKey(configurationPid);
					Map<String, Object> merged = runConfigurationMerge(operationType, feature, featureConfiguration,
							existing, others);

					List<ID> owners = constructConfigurationOwningFeatures(feature.getID(), configurationPid);
					if (externallyOwnedConfigurationPids.contains(configurationPid)) {
						owners.add(externalFeatureId);
					}

					boolean applied = applyMergedConfiguration(configurationPid, featureConfiguration, merged);
					if (applied && merged != null && !existedBefore) {
						newlyCreatedConfigurationPids.add(configurationPid);
					}
					if (merged != null || !applied) {
						// what is in Configuration Admin if the merge was not applied
						Map<String, Object> actual = applied ? merged
								: existing != null ? existing.getProperties() : merged == null ? Map.of() : merged;
						installedConfigurations.add(new InstalledConfigurationImpl(configurationPid,
								featureConfiguration.getFactoryPid(), Collections.unmodifiableMap(new HashMap<>(actual)),
								owners));
					}
					continue;
				}

				if (!allExistingConfigurations.containsKey(configurationPid)) {

					featureRuntimeConfigurationManager.createConfiguration(featureConfiguration,
							mergeVariables(feature));
					newlyCreatedConfigurationPids.add(configurationPid);

					installedConfigurations.add(constructInstalledConfiguration(featureConfiguration,
							constructOwningFeatures(feature.getID())));

					LOG.info(String.format("Installed configuration %s", configurationPid));

				} else {
					// 160.5: a configuration that exists but that no feature defined is
					// replaced, unless it is read only, and is owned by the external id
					// so that it is not deleted with the feature
					LOG.info(String.format(
							"Configuration %s duplicates configuration already present in running framework!",
							configurationPid));

					featureRuntimeConfigurationManager.createConfiguration(featureConfiguration,
							mergeVariables(feature));
					externallyOwnedConfigurationPids.add(configurationPid);

					installedConfigurations
							.add(constructExternallyInstalledConfiguration(feature.getID(), featureConfiguration));
				}
			}

			List<String> featureConfigurationsPIDs = feature.getConfigurations().keySet().stream()
					.collect(Collectors.toList());

			installedFeaturesToConfigurations.put(feature.getID(), featureConfigurationsPIDs);

			return installedConfigurations;
		}

		protected void startBundles(ID featureId, List<InstalledBundle> installedBundles) {
			// The new start levels of the bundles that were already installed, now
			// that the configurations exist
			pendingStartLevels.forEach(this::lowerBundleStartLevel);
			pendingStartLevels.clear();

			// 160.5: lowest start level first, and in the order of the Feature for
			// the same start level (the sort is stable)
			List<InstalledBundle> ordered = new ArrayList<>(installedBundles);
			ordered.sort(Comparator.comparingInt(
					ib -> featureBundleStartLevels.getOrDefault(ib.getBundleId(), ib.getStartLevel())));

			for (InstalledBundle installedBundle : ordered) {
				Bundle bundle = installedBundle.getBundle();
				if (bundle == null) {
					continue;
				}
				BundleRevision rev = bundle.adapt(BundleRevision.class);
				boolean isFragment = rev != null && (rev.getTypes() & BundleRevision.TYPE_FRAGMENT) != 0;
				if (isFragment) {
					LOG.info(String.format("Not starting bundle %s as it is a fragment", bundle.getSymbolicName()));
					continue;
				}
				if (bundle.getState() == Bundle.INSTALLED || bundle.getState() == Bundle.RESOLVED) {
					try {
						bundle.start();
					} catch (BundleException e) {
						// A resolved, non-fragment bundle that fails to start is an
						// error (160.5) and must fail the operation.
						throw new FeatureRuntimeException(
								String.format("Bundle %s in feature %s failed to start", bundle.getSymbolicName(),
										featureId),
								e);
					}
				}
			}
		}

		/**
		 * 160.5: the framework start level must be at least the minimum start level
		 * of the Feature, and is never lowered
		 */
		protected void raiseFrameworkStartLevel() {
			decorationUtil.getStartLevelHandler().getMinimumFrameworkStartLevel().ifPresent(minimum -> {
				FrameworkStartLevel frameworkStartLevel = getFrameworkStartLevel();
				if (frameworkStartLevel.getStartLevel() < minimum) {
					CountDownLatch changed = new CountDownLatch(1);
					frameworkStartLevel.setStartLevel(minimum, event -> changed.countDown());
					try {
						if (!changed.await(START_LEVEL_CHANGE_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
							throw new FeatureRuntimeException("The framework start level was not raised to " + minimum
									+ " within " + START_LEVEL_CHANGE_TIMEOUT_SECONDS + " seconds");
						}
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						throw new FeatureRuntimeException("Interrupted while raising the framework start level", e);
					}
				}
			});
		}

		protected void stopBundles(Deque<ID> bundleIDsToStop) {
			for (ID bundleIDToStop : bundleIDsToStop) {
				Bundle bundleForRemoval = installedBundlesByIdentifier.get(bundleIDToStop);
				if (bundleForRemoval != null) {
					try {
						BundleRevision rev = bundleForRemoval.adapt(BundleRevision.class);
						if (rev != null && (rev.getTypes() & BundleRevision.TYPE_FRAGMENT) == 0) {
							bundleForRemoval.stop();
						}
					} catch (BundleException e) {
						LOG.warn(String.format("An error occurred stopping bundle %s", bundleIDToStop), e);
					}
				}
			}
		}

		protected void uninstallBundles(Deque<ID> bundleIDsToUninstall) {
			for (ID bundleIDToRemove : bundleIDsToUninstall) {
				Bundle bundleForRemoval = installedBundlesByIdentifier.remove(bundleIDToRemove);
				if (bundleForRemoval != null) {
					try {
						bundleForRemoval.uninstall();
					} catch (BundleException e) {
						LOG.warn(String.format("An error occurred uninstalling bundle %s", bundleIDToRemove), e);
					}
				}
			}
		}

		protected Deque<ID> getBundleIDsForRemoval(ID featureId) {
			// Get all the bundles to remove in "install order", clearing the features map
			Set<ID> bundlesToRemove = installedFeaturesToBundles.remove(featureId).stream()
					.collect(Collectors.toCollection(LinkedHashSet::new));

			// Create a deque of bundles to remove, in the order they should be removed
			Deque<ID> orderedBundleIDsForRemoval = new LinkedList<>();
			for (ID bundleToRemove : bundlesToRemove) {
				// Only remove the bundle if no remaining features reference it
				if (installedFeaturesToBundles.values().stream().noneMatch(c -> c.contains(bundleToRemove))) {
					// Add to the start of the deque, so that we reverse the install order
					orderedBundleIDsForRemoval.addFirst(bundleToRemove);

					LOG.info(String.format("Bundle %s is no longer required and will be removed", bundleToRemove));
				}
			}

			return orderedBundleIDsForRemoval;
		}

		protected void removeFeatureConfigurations(Set<String> configurationPIDsForRemoval) {
			featureRuntimeConfigurationManager.removeConfigurations(configurationPIDsForRemoval);
		}

		/** Whether the installed feature has the configurations that the feature defines */
		private boolean sameConfigurations(InstalledFeature installed, Feature updated) {
			if (installed == null) {
				return true;
			}
			Map<String, FeatureConfiguration> current = installed.getFeature().getConfigurations();
			Map<String, FeatureConfiguration> defined = updated.getConfigurations();
			if (!current.keySet().equals(defined.keySet())) {
				return false;
			}
			for (Map.Entry<String, FeatureConfiguration> entry : defined.entrySet()) {
				if (!entry.getValue().getValues().equals(current.get(entry.getKey()).getValues())) {
					return false;
				}
			}
			return true;
		}

		/**
		 * Merges the configurations of the feature that other features still
		 * define, and returns the pids of those that nothing else owns
		 */
		protected Set<String> removeFeatureConfigurationsOrMerge(ID featureId, Feature removing,
				MergeOperationType operation, Set<String> retain, List<RuntimeException> failures) {
			Set<String> configurationPIDsForRemoval = new HashSet<>();

			Collection<String> pids = installedFeaturesToConfigurations.remove(featureId);
			if (pids == null) {
				return configurationPIDsForRemoval;
			}

			for (String pid : new ArrayList<>(pids)) {
				InstalledConfiguration existing = existingConfiguration(pid, featureId, Set.of(featureId));
				if (retain.contains(pid)) {
					// The installation that follows merges it
					if (existing != null) {
						retainedConfigurations.put(pid, existing);
					}
					continue;
				}

				List<FeatureConfigurationDefinition> others = definitionsOf(pid, Set.of(featureId));
				if (others.isEmpty()) {
					if (!externallyOwnedConfigurationPids.contains(pid)) {
						configurationPIDsForRemoval.add(pid);
						LOG.info(String.format("Configuration %s will be removed", pid));
					}
					continue;
				}

				FeatureConfiguration removed = removing == null ? null : removing.getConfigurations().get(pid);
				if (removed == null) {
					continue;
				}
				try {
					Map<String, Object> merged = runConfigurationMerge(operation, removing, removed, existing, others);
					applyMergedConfiguration(pid, removed, merged);
				} catch (RuntimeException e) {
					LOG.error(String.format("The merge of configuration %s failed", pid), e);
					failures.add(e);
				}
			}

			return configurationPIDsForRemoval;
		}

		/** The installed features, in installation order, that define a configuration */
		protected List<FeatureConfigurationDefinition> definitionsOf(String pid, Collection<ID> excluded) {
			List<FeatureConfigurationDefinition> definitions = new ArrayList<>();
			for (InstalledFeature installed : installedFeatures) {
				Feature definer = installed.getFeature();
				// as for the bundle merge, a decorated Feature is reported as it was before
				Feature reported = installed.isDecorated() ? installed.getOriginalFeature() : definer;
				FeatureConfiguration defined = definer.getConfigurations().get(pid);
				if (defined == null || excluded.contains(definer.getID())) {
					continue;
				}
				FeatureConfiguration substituted = substituted(defined, definer.getVariables());
				definitions.add(new FeatureConfigurationDefinition() {
					@Override
					public FeatureConfiguration getFeatureConfiguration() {
						return substituted;
					}

					@Override
					public Feature getFeature() {
						return reported;
					}
				});
			}
			return definitions;
		}

		/** The configuration with the values of its variables replaced */
		protected FeatureConfiguration substituted(FeatureConfiguration configuration,
				Map<String, Object> featureVariables) {
			Map<String, Object> values = VariablesUtil.maybeSubstituteVariables(configuration.getValues(),
					featureVariables);
			return featureService.getBuilderFactory().newConfigurationBuilder(configuration.getPid())
					.addValues(values).build();
		}

		/**
		 * The Installed Configuration that exists for a pid, without the owners that
		 * the operation excludes, or <code>null</code> if there is none
		 */
		protected InstalledConfiguration existingConfiguration(String pid, ID operated, Collection<ID> excluded) {
			InstalledConfiguration found = null;
			for (InstalledFeature installed : installedFeatures) {
				for (InstalledConfiguration candidate : installed.getInstalledConfigurations()) {
					if (pid.equals(candidate.getPid())) {
						found = candidate;
						break;
					}
				}
				if (found != null) {
					break;
				}
			}
			if (found == null) {
				found = retainedConfigurations.get(pid);
			}
			if (found == null) {
				return null;
			}

			List<ID> owners = found.getOwningFeatures().stream()
					.filter(id -> !excluded.contains(id) && !operated.equals(id)).toList();
			return new InstalledConfigurationImpl(pid, found.getFactoryPid(),
					Collections.unmodifiableMap(new HashMap<>(found.getProperties())), owners);
		}

		/**
		 * Asks the configuration merge strategy for the properties of a shared
		 * configuration
		 *
		 * @return the properties, or <code>null</code> if the configuration is to be
		 *         deleted
		 */
		protected Map<String, Object> runConfigurationMerge(MergeOperationType operation, Feature operated,
				FeatureConfiguration toMerge, InstalledConfiguration existing,
				List<FeatureConfigurationDefinition> others) {
			FeatureConfiguration substitutedToMerge = substituted(toMerge, mergeVariables(operated));
			try {
				return runtimeConfigurationMerge.mergeConfiguration(operation, operated, substitutedToMerge, existing,
						List.copyOf(others));
			} catch (RuntimeException e) {
				// 160.1: the exception of a merge strategy is always the cause, even
				// if it is a FeatureRuntimeException
				throw new FeatureRuntimeException(
						String.format("The configuration merge failed for configuration %s", toMerge.getPid()), e);
			}
		}

		/** Sets or deletes a configuration as a merge strategy decided */
		protected boolean applyMergedConfiguration(String pid, FeatureConfiguration configuration,
				Map<String, Object> merged) {
			if (merged == null) {
				if (featureRuntimeConfigurationManager.removeConfigurations(Set.of(pid)).contains(pid)) {
					// read only: nothing changed
					return false;
				}
				externallyOwnedConfigurationPids.remove(pid);
				for (InstalledFeature installed : installedFeatures) {
					installed.getInstalledConfigurations().removeIf(ic -> pid.equals(ic.getPid()));
				}
				return true;
			}

			if (!featureRuntimeConfigurationManager.applyConfiguration(pid, configuration.getFactoryPid(), merged)) {
				// read only or not applied: the Installed Configurations are as they were
				return false;
			}
			for (InstalledFeature installed : installedFeatures) {
				for (InstalledConfiguration installedConfiguration : installed.getInstalledConfigurations()) {
					if (pid.equals(installedConfiguration.getPid())
							&& installedConfiguration instanceof InstalledConfigurationImpl impl) {
						impl.setProperties(Collections.unmodifiableMap(new HashMap<>(merged)));
					}
				}
			}
			return true;
		}

		protected InstalledFeature constructInstalledFeature(Feature feature, Feature originalFeature,
				boolean isDecorated, boolean isInitialLaunch, List<InstalledBundle> installedBundles,
				List<InstalledConfiguration> installedConfigurations) {
			// @formatter:off
			return new InstalledFeatureImpl(
					feature, 
					originalFeature, 
					isDecorated, 
					isInitialLaunch, 
					installedBundles,
					installedConfigurations);
			// @formatter:on
		}

		protected int getBundleStartLevel(Bundle bundle) {
			if (bundle == null) {
				return 1;
			}
			BundleStartLevel bundleStartLevel = bundle.adapt(BundleStartLevel.class);
			return bundleStartLevel != null ? bundleStartLevel.getStartLevel() : 1;
		}

		/**
		 * 160.3, 160.5: the start level that the Feature gives to a bundle is its
		 * start level metadata or, if it has none, the default start level of the
		 * bundle start levels extension or, if there is none, the current start
		 * level of the framework (or 1 if that is 0)
		 */
		protected int getFeatureBundleStartLevel(FeatureBundle featureBundle) {
			Map<String, Object> metadata = featureBundle.getMetadata();
			if (metadata.containsKey(BUNDLE_START_LEVEL_METADATA)) {
				Object rawStartLevel = metadata.get(BUNDLE_START_LEVEL_METADATA);

				int startlevel;
				try {
					startlevel = Integer.parseInt(String.valueOf(rawStartLevel));
				} catch (NumberFormatException e) {
					throw new FeatureRuntimeException(
							String.format("Invalid %s metadata value '%s' for bundle %s: not an integer",
									BUNDLE_START_LEVEL_METADATA, rawStartLevel, featureBundle.getID()),
							e);
				}

				// A bundle start level must be between 1 and Integer.MAX_VALUE
				// inclusive; 0 is reserved by the framework for the System Bundle.
				if (startlevel < 1) {
					throw new FeatureRuntimeException(
							String.format("Invalid %s metadata value '%d' for bundle %s: must be between 1 and %d",
									BUNDLE_START_LEVEL_METADATA, startlevel, featureBundle.getID(),
									Integer.MAX_VALUE));
				}
				return startlevel;
			}

			return decorationUtil.getStartLevelHandler().getDefaultBundleStartLevel()
					.orElseGet(() -> Math.max(getFrameworkStartLevel().getStartLevel(), 1));
		}

		protected FrameworkStartLevel getFrameworkStartLevel() {
			return bundleContext.getBundle(0).adapt(FrameworkStartLevel.class);
		}

		protected void setBundleStartLevel(Bundle bundle, int startLevel) {
			bundle.adapt(BundleStartLevel.class).setStartLevel(startLevel);
		}

		/**
		 * 160.5: the start level of a bundle that was already installed is
		 * changed if, and only if, the new start level is lower
		 */
		protected void deferBundleStartLevel(Bundle bundle, int startLevel) {
			if (bundle != null) {
				pendingStartLevels.merge(bundle, startLevel, Math::min);
			}
		}

		protected void lowerBundleStartLevel(Bundle bundle, int startLevel) {
			if (bundle != null) {
				BundleStartLevel bundleStartLevel = bundle.adapt(BundleStartLevel.class);
				if (bundleStartLevel != null && startLevel < bundleStartLevel.getStartLevel()) {
					bundleStartLevel.setStartLevel(startLevel);
				}
			}
		}

		protected InstalledBundle constructInstalledBundle(ID bundleId, Bundle bundle, List<ID> owningFeatures) {
			return constructInstalledBundle(bundleId, Collections.emptyList(), bundle, owningFeatures);
		}

		protected InstalledBundle constructInstalledBundle(ID bundleId, List<ID> aliases, Bundle bundle,
				List<ID> owningFeatures) {
			// The level that the bundle has, or has once a lower one is applied
			int startLevel = Math.min(getBundleStartLevel(bundle),
					pendingStartLevels.getOrDefault(bundle, Integer.MAX_VALUE));

			return new InstalledBundleImpl(bundleId, aliases, bundle, startLevel, owningFeatures);
		}

		protected InstalledBundle constructAlreadyInstalledBundle(ID featureId, ID bundleId) {
			return constructInstalledBundle(bundleId, Collections.emptyList(),
					installedBundlesByIdentifier.get(bundleId), constructBundleOwningFeatures(featureId, bundleId));
		}

		protected InstalledBundle constructExternallyInstalledBundle(ID featureId, ID bundleId, List<ID> aliases) {
			return constructInstalledBundle(bundleId, aliases, findExternallyInstalledBundle(bundleId),
					constructOwningFeatures(featureId, externalFeatureId));
		}

		protected Bundle findExternallyInstalledBundle(ID bundleId) {
			Bundle bundle = null;

			Map.Entry<String, String> bundleSymbolicNameAndVersion = getBundleSymbolicNameAndVersion(bundleId);
			if (bundleSymbolicNameAndVersion != null) {
				if (existingBundles.containsKey(bundleSymbolicNameAndVersion)) {
					bundle = bundleContext.getBundle(existingBundles.get(bundleSymbolicNameAndVersion).longValue());
				} else {
					// The bundle may have been installed into the framework after
					// this runtime started (so it is not in the initial snapshot);
					// resolve it from the live framework by symbolic name/version.
					bundle = findFrameworkBundle(bundleSymbolicNameAndVersion.getKey(),
							bundleSymbolicNameAndVersion.getValue());
				}
			}

			return bundle;
		}

		protected Bundle findFrameworkBundle(String symbolicName, String version) {
			for (Bundle frameworkBundle : bundleContext.getBundles()) {
				if (symbolicName.equals(frameworkBundle.getSymbolicName())
						&& version.equals(frameworkBundle.getVersion().toString())) {
					return frameworkBundle;
				}
			}
			return null;
		}

		protected List<ID> constructOwningFeatures(ID... featureIds) {
			List<ID> owningFeatures = new ArrayList<>();
			owningFeatures.addAll(List.of(featureIds));
			return owningFeatures;
		}

		protected List<ID> constructBundleOwningFeatures(ID featureId, ID bundleId) {
			List<ID> owningFeatures = new ArrayList<>();
			owningFeatures.add(featureId);
			owningFeatures.addAll(getBundleOwningFeatures(bundleId));
			return owningFeatures;
		}

		protected List<ID> getBundleOwningFeatures(ID bundleId) {
			// @formatter:off
			return installedFeaturesToBundles.entrySet().stream()
					.filter(e -> e.getValue().contains(bundleId))
					.map(e -> e.getKey())
					.toList();
			// @formatter:on
		}

		protected InstalledConfiguration constructInstalledConfiguration(FeatureConfiguration featureConfiguration,
				List<ID> owningFeatures) {
			return new InstalledConfigurationImpl(featureConfiguration.getPid(), featureConfiguration.getFactoryPid(),
					featureConfiguration.getValues(), owningFeatures);
		}

		protected InstalledConfiguration constructAlreadyInstalledConfiguration(ID featureId, String configurationPid,
				FeatureConfiguration featureConfiguration) {
			return constructInstalledConfiguration(featureConfiguration,
					constructConfigurationOwningFeatures(featureId, configurationPid));
		}

		protected InstalledConfiguration constructExternallyInstalledConfiguration(ID featureId,
				FeatureConfiguration featureConfiguration) {
			return constructInstalledConfiguration(featureConfiguration,
					constructOwningFeatures(featureId, externalFeatureId));
		}

		protected List<ID> constructConfigurationOwningFeatures(ID featureId, String configurationPid) {
			List<ID> owningFeatures = new ArrayList<>();
			owningFeatures.add(featureId);
			owningFeatures.addAll(getConfigurationOwningFeatures(configurationPid));
			return owningFeatures;
		}

		protected List<ID> getConfigurationOwningFeatures(String configurationPid) {
			// @formatter:off
			return installedFeaturesToConfigurations.entrySet().stream()
					.filter(e -> e.getValue().contains(configurationPid))
					.map(e -> e.getKey())
					.toList();
			// @formatter:on
		}

		protected Map.Entry<String, String> getBundleSymbolicNameAndVersion(ID featureBundleID) {
			if (bundleIdsToSymbolicNamesVersions.containsKey(featureBundleID)) {
				return bundleIdsToSymbolicNamesVersions.get(featureBundleID);
			} else {
				Path featureBundlePath = LaunchFrameworkFeatureExtensionHandler.getArtifactPath(featureBundleID, completedRepositories, wrappedRepositories);
				if (featureBundlePath != null) {
					try (JarFile featureBundleJarFile = new JarFile(featureBundlePath.toFile())) {
						Manifest featureBundleJarMf = featureBundleJarFile.getManifest();
						if ((featureBundleJarMf != null) && (featureBundleJarMf.getMainAttributes() != null)) {
							String featureBundleSymbolicName = featureBundleJarMf.getMainAttributes()
									.getValue("Bundle-SymbolicName");
							String featureBundleVersion = featureBundleJarMf.getMainAttributes()
									.getValue("Bundle-Version");

							if ((featureBundleSymbolicName != null) && (featureBundleVersion != null)) {
								Map.Entry<String, String> bundleSymbolicNameAndVersion = Map
										.entry(featureBundleSymbolicName, featureBundleVersion);

								bundleIdsToSymbolicNamesVersions.put(featureBundleID, bundleSymbolicNameAndVersion);

								return bundleSymbolicNameAndVersion;
							}
						}
					} catch (IOException e) {
						LOG.error(
								String.format("Error getting symbolic name and version for bundle %s", featureBundleID),
								e);
					}
				}
			}

			return null;
		}

		protected boolean isConfigurationInstalledByRuntime(String configurationPid) {
			// @formatter:off
			return installedFeaturesToConfigurations.values().stream()
					.flatMap(pids -> pids.stream())
					.anyMatch(pid -> configurationPid.equals(pid));
			// @formatter:on
		}

//		protected Path getArtifactPath(ID featureBundleID) {
//			for (ArtifactRepository artifactRepository : completedRepositories) {
//				Repository r;
//				if(ArtifactRepositoryAdapter.class.isInstance(artifactRepository)) {
//					r = ((ArtifactRepositoryAdapter)artifactRepository).unwrap();
//				} else {
//					r = new RepositoryAdapter(artifactRepository);
//				}
//				FileSystemRepository fsr;
//				if(r instanceof FileSystemRepository) {
//					fsr = (FileSystemRepository) r;
//				} else {
//					fsr = new WrappingRepository(r, r.getName());
//				}
//				
//				Path featureBundlePath = fsr.getArtifactPath(featureBundleID);
//				if (featureBundlePath != null) {
//					return featureBundlePath;
//				}
//			}
//
//			return null;
//		}

		protected InputStream getArtifact(ID featureBundleID) {
			for (ArtifactRepository artifactRepository : completedRepositories) {
				InputStream featureBundleIs;
				try {
					featureBundleIs = artifactRepository.getArtifact(featureBundleID);
				} catch (RuntimeException e) {
					// 160.2: a repository that throws is treated as one without the artifact
					LOG.error("The artifact repository {} failed to get the artifact {}", artifactRepository,
							featureBundleID, e);
					continue;
				}
				if (featureBundleIs != null) {
					return featureBundleIs;
				}
			}

			return InputStream.nullInputStream();
		}

		/**
		 * Returns a copy of the feature whose variables are replaced by the
		 * supplied (already merged and validated) variables, so that the
		 * installed feature reflects any overrides supplied via
		 * {@link #withVariables(Map)}. All other feature content is preserved and
		 * the feature ID is unchanged.
		 */
		protected Feature rebuildWithVariables(Feature feature, Map<String, Object> variables) {
			FeatureBuilder builder = featureService.getBuilderFactory()
					.newFeatureBuilder(feature.getID())
					.setComplete(feature.isComplete());

			feature.getName().ifPresent(builder::setName);
			feature.getDescription().ifPresent(builder::setDescription);
			feature.getDocURL().ifPresent(builder::setDocURL);
			feature.getLicense().ifPresent(builder::setLicense);
			feature.getSCM().ifPresent(builder::setSCM);
			feature.getVendor().ifPresent(builder::setVendor);

			builder.addCategories(feature.getCategories().toArray(new String[0]));
			builder.addBundles(feature.getBundles().toArray(new FeatureBundle[0]));
			builder.addConfigurations(
					feature.getConfigurations().values().toArray(new FeatureConfiguration[0]));
			builder.addExtensions(feature.getExtensions().values().toArray(new FeatureExtension[0]));
			builder.addVariables(variables);

			return builder.build();
		}

		protected Map<String, Object> mergeVariables(Feature feature) {
			Map<String, Object> allVariables = new HashMap<>(feature.getVariables());

			if (!variables.isEmpty()) {
				allVariables.putAll(variables);
			}

			ensureVariablesNotNull(allVariables);

			return allVariables;
		}

		private void ensureVariablesNotNull(Map<String, Object> allVariables) {
			for (Map.Entry<String, Object> variable : allVariables.entrySet()) {
				if (variable.getValue() == null) {
					throw new FeatureRuntimeException(
							String.format("No value provided for variable %s!", variable.getKey()));
				}
			}
		}

		protected void ensureNotCompletedYet() {
			if (this.isCompleted == true) {
				throw new IllegalStateException("Operation already completed!");
			}
		}

		@SuppressWarnings("unchecked")
		protected T castThis() {
			return (T) this;
		}
	}

	public class InstallOperationBuilderImpl extends AbstractOperationBuilderImpl<InstallOperationBuilder>
			implements InstallOperationBuilder {

		public InstallOperationBuilderImpl(Feature feature) {
			super(feature);
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime.InstallOperationBuilder#install()
		 */
		@Override
		public InstalledFeature install() {
			return complete();
		}
	}

	public class UpdateOperationBuilderImpl extends AbstractOperationBuilderImpl<UpdateOperationBuilder>
			implements UpdateOperationBuilder {

		public UpdateOperationBuilderImpl(ID featureIdToReplace, Feature feature) {
			super(feature);
			this.featureIdToReplace = featureIdToReplace;
			this.operationType = MergeOperationType.UPDATE;
		}

		/* 
		 * (non-Javadoc)
		 * @see org.osgi.service.featurelauncher.runtime.FeatureRuntime.UpdateOperationBuilder#update()
		 */
		@Override
		public InstalledFeature update() {
			return complete();
		}
	}

	public class RemoveOperationBuilderImpl extends AbstractOperationBuilderImpl<RemoveOperationBuilder>
			implements RemoveOperationBuilder {

		public RemoveOperationBuilderImpl(Feature feature) {
			super(feature);
			this.operationType = MergeOperationType.REMOVE;
		}

		/* 
		 * (non-Javadoc)
		 * @see org.eclipse.osgi.technology.featurelauncher.impl.runtime.FeatureRuntimeImpl.RemoveOperationBuilder#remove()
		 */
		@Override
		public void remove() {
			removeFeature(this.feature.getID());
		}
	}

	protected InstalledFeature getInstalledFeatureById(ID featureId) {
		// @formatter:off
		return installedFeatures.stream()
				.filter(f -> ((f.isDecorated() && featureId.equals(f.getOriginalFeature().getID())) 
						|| (!f.isDecorated() && featureId.equals(f.getFeature().getID()))))
				.findFirst()
				.orElse(null);
		// @formatter:on
	}

	private void updateInstalledFeaturesOnAddOrUpdate(InstalledFeature installedFeature) {
		ID featureId = installedFeature.getFeature().getID();

		// @formatter:off
		List<ID> installedFeatureBundlesIDs = installedFeature.getInstalledBundles().stream()
				.map(ib -> ib.getBundleId())
				.toList();
		// @formatter:on

		// @formatter:off
		List<String> installedFeatureConfigurationsPIDs = installedFeature.getInstalledConfigurations().stream()
				.map(ic -> ic.getPid())
				.toList();
		// @formatter:on

		for (InstalledFeature existingFeature : installedFeatures) {
			for (InstalledBundle existingFeatureBundle : existingFeature.getInstalledBundles()) {
				if (installedFeatureBundlesIDs.contains(existingFeatureBundle.getBundleId())) {
					existingFeatureBundle.getOwningFeatures().add(featureId);
					LOG.info(String.format("Added feature %s to owning features of bundle %s", featureId,
							existingFeatureBundle.getBundleId()));
				}
			}

			for (InstalledConfiguration existingFeatureConfiguration : existingFeature.getInstalledConfigurations()) {
				if (installedFeatureConfigurationsPIDs.contains(existingFeatureConfiguration.getPid())) {
					existingFeatureConfiguration.getOwningFeatures().add(featureId);
					LOG.info(String.format("Added feature %s to owning features of configuration %s", featureId,
							existingFeatureConfiguration.getPid()));
				}
			}
		}
	}

	private void updateInstalledFeaturesOnRemove(ID featureId) {
		for (InstalledFeature existingFeature : installedFeatures) {
			// @formatter:off
			boolean isFeatureBundlesReferenced = existingFeature.getInstalledBundles().stream()
					.flatMap(ib -> ib.getOwningFeatures().stream())
					.anyMatch(ofId -> featureId.equals(ofId));
			// @formatter:on

			// @formatter:off
			boolean isFeatureConfigurationsReferenced = existingFeature.getInstalledConfigurations().stream()
					.flatMap(ic -> ic.getOwningFeatures().stream())
					.anyMatch(ofId -> featureId.equals(ofId));
			// @formatter:on

			if (isFeatureBundlesReferenced) {

				// update bundles' "owning features"
				for (InstalledBundle installedFeatureBundle : existingFeature.getInstalledBundles()) {
					if (installedFeatureBundle.getOwningFeatures().removeIf(ofId -> featureId.equals(ofId))) {
						LOG.info(String.format("Removed feature %s from owning features of bundle %s", featureId,
								installedFeatureBundle.getBundleId()));
					}
				}
			}

			if (isFeatureConfigurationsReferenced) {

				// update configurations' "owning features"
				for (InstalledConfiguration installedFeatureConfiguration : existingFeature
						.getInstalledConfigurations()) {
					if (installedFeatureConfiguration.getOwningFeatures().removeIf(ofId -> featureId.equals(ofId))) {
						LOG.info(String.format("Removed feature %s from owning features of configuration %s", featureId,
								installedFeatureConfiguration.getPid()));
					}
				}
			}
		}
	}

	private Map<Map.Entry<String, String>, Long> getExistingBundles() {
		// @formatter:off
		return Arrays.stream(bundleContext.getBundles()).collect(Collectors.toMap(
				b -> Map.entry(b.getSymbolicName(), b.getVersion().toString()), 
				b -> Long.valueOf(b.getBundleId())));
		// @formatter:on
	}

	private void setExternalFeatureId() {
		externalFeatureId = featureService.getIDfromMavenCoordinates(FeatureRuntimeConstants.EXTERNAL_FEATURE_ID);
	}

	// TODO: maybe add this to org.osgi.service.featurelauncher.runtime.FeatureRuntime ?
	public interface RemoveOperationBuilder extends OperationBuilder<RemoveOperationBuilder> {
		void remove();
	}
}
