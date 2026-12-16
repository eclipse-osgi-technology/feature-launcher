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

import static org.eclipse.osgi.technology.featurelauncher.common.osgi.util.impl.ConfigurationUtil.CONFIGURATIONS_FILTER;
import static org.eclipse.osgi.technology.featurelauncher.common.osgi.util.impl.ConfigurationUtil.CONFIGURATION_DEFAULT_LOCATION;
import static org.eclipse.osgi.technology.featurelauncher.common.osgi.util.impl.ConfigurationUtil.constructConfigurationsFilter;
import static org.eclipse.osgi.technology.featurelauncher.common.osgi.util.impl.ConfigurationUtil.normalizePid;

import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.Dictionary;
import java.util.HashMap;
import java.util.Hashtable;
import java.util.List;
import java.util.Map;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.eclipse.osgi.technology.featurelauncher.common.util.impl.VariablesUtil;
import org.osgi.framework.InvalidSyntaxException;
import org.osgi.framework.Constants;
import org.osgi.service.cm.Configuration;
import org.osgi.service.featurelauncher.runtime.FeatureRuntimeException;
import org.osgi.service.cm.Configuration.ConfigurationAttribute;
import org.osgi.service.cm.ConfigurationAdmin;
import org.osgi.service.component.annotations.Component;
import org.osgi.service.component.annotations.Reference;
import org.osgi.service.feature.FeatureConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;


/**
 * Manages feature configurations via Configuration Admin Service for
 * {@link org.eclipse.osgi.technology.featurelauncher.impl.runtime.FeatureRuntimeImpl}
 * 
 * As defined in the following sections of the "160. Feature Launcher Service
 * Specification": - 160.4.3.4 - 160.4.3.5 - 160.5.2.1.3
 * 
 * @author Michael H. Siemaszko (mhs@into.software)
 * @since Oct 4, 2024
 */
@Component(service = FeatureRuntimeConfigurationManager.class)
public class FeatureRuntimeConfigurationManager {
	private static final Logger LOG = LoggerFactory.getLogger(FeatureRuntimeConfigurationManager.class);

	@Reference
	ConfigurationAdmin configurationAdmin;

	public void createConfigurations(List<FeatureConfiguration> featureConfigurations,
			Map<String, Object> featureVariables) {
		featureConfigurations.forEach(fc -> createConfiguration(fc, featureVariables));
	}

	/**
	 * Deletes the configurations
	 *
	 * @return the pids of the configurations that were not deleted because they
	 *         are read only
	 */
	public Set<String> removeConfigurations(Set<String> featuresConfigurationsPids) {
		Set<String> retained = new HashSet<>();
		try {
			Map<String, Configuration> existingConfigurations = getFeatureLauncherConfigurations();

			if (!existingConfigurations.isEmpty()) {
				for (String featuresConfigurationsPid : featuresConfigurationsPids) {
					if (existingConfigurations.containsKey(featuresConfigurationsPid)) {
						Configuration existing = existingConfigurations.remove(featuresConfigurationsPid);
						if (isReadOnly(existing)) {
							// 160.5.6: a read only configuration is not changed
							LOG.warn(String.format("Configuration %s is read only and is not deleted!", featuresConfigurationsPid));
							retained.add(featuresConfigurationsPid);
							continue;
						}
						existing.delete();
					}
				}
			}

		} catch (IOException | InvalidSyntaxException e) {
			LOG.error("Error removing configurations!", e);
		}
		return retained;
	}

	/** The properties of a configuration, as a map */
	public static Map<String, Object> propertiesOf(Configuration configuration) {
		Map<String, Object> properties = new HashMap<>();
		Dictionary<String, Object> dictionary = configuration.getProperties();
		if (dictionary != null) {
			for (String key : Collections.list(dictionary.keys())) {
				properties.put(key, dictionary.get(key));
			}
		}
		return properties;
	}

	/**
	 * Puts back the properties that a configuration had, creating it if it was
	 * deleted. A read only configuration is not changed.
	 */
	public void restoreConfiguration(String pid, Optional<String> factoryPid, Map<String, Object> properties) {
		try {
			Configuration configuration = factoryPid.isPresent()
					? configurationAdmin.getFactoryConfiguration(factoryPid.get(), normalizePid(pid),
							CONFIGURATION_DEFAULT_LOCATION)
					: configurationAdmin.getConfiguration(pid, CONFIGURATION_DEFAULT_LOCATION);
			if (isReadOnly(configuration)) {
				return;
			}
			Map<String, Object> restored = new HashMap<>(properties);
			restored.remove(Constants.SERVICE_PID);
			restored.remove("service.factoryPid");
			configuration.updateIfDifferent(new Hashtable<>(restored));
		} catch (IllegalArgumentException | IOException e) {
			throw new FeatureRuntimeException(String.format("Error restoring configuration %s", pid), e);
		}
	}

	public List<Configuration> getConfigurations(String filter) {
		try {
			Configuration[] configurations = configurationAdmin.listConfigurations(filter);

			if (configurations != null) {
				return Stream.of(configurations).collect(Collectors.toList());
			}

		} catch (IOException | InvalidSyntaxException e) {
			LOG.error("Error retrieving configurations!", e);
		}

		return Collections.emptyList();
	}

	public Map<String, Configuration> getAllConfigurations() throws IOException, InvalidSyntaxException {
		// @formatter:off
		return Optional.ofNullable(configurationAdmin.listConfigurations(null))
				.map(Arrays::stream)
				.map(s -> s.collect(Collectors.toMap(Configuration::getPid, Function.identity())))
				.orElse(Map.of());
		// @formatter:on
	}

	public void createConfiguration(FeatureConfiguration featureConfiguration, Map<String, Object> featureVariables) {
		if (featureConfiguration.getFactoryPid().isPresent()) {
			createFactoryConfiguration(featureConfiguration, featureVariables);
			return;
		}

		try {
			LOG.info(String.format("Creating configuration %s", featureConfiguration.getPid()));

			Configuration configuration = configurationAdmin.getConfiguration(featureConfiguration.getPid(),
					CONFIGURATION_DEFAULT_LOCATION);

			if (!isReadOnly(configuration)) {
				updateConfigurationProperties(configuration, featureConfiguration, featureVariables);
			} else {
				LOG.warn(String.format("Configuration %s is read only!", featureConfiguration.getPid()));
			}

		} catch (IllegalArgumentException | IOException e) {
			LOG.error(String.format("Error creating configuration %s!", featureConfiguration.getPid()), e);
		}
	}

	private void createFactoryConfiguration(FeatureConfiguration featureConfiguration,
			Map<String, Object> featureVariables) {
		try {
			LOG.info(String.format("Creating factory configuration %s", featureConfiguration.getPid()));

			Configuration configuration = configurationAdmin.getFactoryConfiguration(
					featureConfiguration.getFactoryPid().get(), normalizePid(featureConfiguration.getPid()),
					CONFIGURATION_DEFAULT_LOCATION);

			if (!isReadOnly(configuration)) {
				updateConfigurationProperties(configuration, featureConfiguration, featureVariables);
			} else {
				LOG.warn(String.format("Configuration %s is read only!", featureConfiguration.getPid()));
			}

		} catch (IllegalArgumentException | IOException e) {
			LOG.error(String.format("Error creating configuration %s!", featureConfiguration.getPid()), e);
		}
	}

	/**
	 * Sets the properties of a configuration, as given by a merge strategy,
	 * replacing the properties that it has. A read only configuration is skipped.
	 *
	 * @return <code>false</code> if the configuration was not changed
	 */
	public boolean applyConfiguration(String pid, Optional<String> factoryPid, Map<String, Object> properties) {
		try {
			LOG.info(String.format("Setting configuration %s", pid));

			Configuration configuration = factoryPid.isPresent()
					? configurationAdmin.getFactoryConfiguration(factoryPid.get(), normalizePid(pid),
							CONFIGURATION_DEFAULT_LOCATION)
					: configurationAdmin.getConfiguration(pid, CONFIGURATION_DEFAULT_LOCATION);

			if (isReadOnly(configuration)) {
				// 160.5.6: no warning if nothing would change
				if (!sameProperties(configuration.getProperties(), properties)) {
					LOG.warn(String.format("Configuration %s is read only!", pid));
				}
				return false;
			}

			Map<String, Object> configurationProperties = new HashMap<>(properties);
			configurationProperties.put(CONFIGURATIONS_FILTER, Boolean.TRUE);
			configuration.updateIfDifferent(new Hashtable<>(configurationProperties));
			return true;
		} catch (IllegalArgumentException | IOException e) {
			LOG.error(String.format("Error setting configuration %s!", pid), e);
			return false;
		}
	}

	private void updateConfigurationProperties(Configuration configuration, FeatureConfiguration featureConfiguration,
			Map<String, Object> featureVariables) {
		Map<String, Object> configurationProperties = VariablesUtil
				.maybeSubstituteConfigurationVariables(featureConfiguration.getValues(), featureVariables);

		configurationProperties.put(CONFIGURATIONS_FILTER, Boolean.TRUE);

		try {
			configuration.updateIfDifferent(new Hashtable<>(configurationProperties));
		} catch (IOException e) {
			LOG.error(String.format("Error updating configuration properties %s!", featureConfiguration.getPid()), e);
		}
	}

	private Map<String, Configuration> getFeatureLauncherConfigurations() throws IOException, InvalidSyntaxException {
		// @formatter:off
		return Optional.ofNullable(configurationAdmin.listConfigurations(constructConfigurationsFilter()))
				.map(Arrays::stream)
				.map(s -> s.collect(Collectors.toMap(Configuration::getPid, Function.identity())))
				.orElse(Map.of());
		// @formatter:on
	}

	private static boolean sameProperties(Dictionary<String, Object> existing, Map<String, Object> properties) {
		Map<String, Object> current = new HashMap<>();
		if (existing != null) {
			for (String key : Collections.list(existing.keys())) {
				current.put(key, existing.get(key));
			}
		}
		current.remove(Constants.SERVICE_PID);
		current.remove("service.factoryPid");
		current.remove(CONFIGURATIONS_FILTER);
		return current.equals(properties);
	}

	private boolean isReadOnly(Configuration configuration) {
		Set<ConfigurationAttribute> configurationAttributes = configuration.getAttributes();
		return (configurationAttributes != null && configurationAttributes.contains(ConfigurationAttribute.READ_ONLY));
	}
}
