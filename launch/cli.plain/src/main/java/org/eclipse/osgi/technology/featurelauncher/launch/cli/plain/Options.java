/**
 * Copyright (c) 2025 Contributors to the Eclipse Foundation.
 * All rights reserved.
 *
 * This program and the accompanying materials are made
 * available under the terms of the Eclipse Public License 2.0
 * which is available at https://www.eclipse.org/legal/epl-2.0/
 *
 * SPDX-License-Identifier: EPL-2.0
 *
 * Contributors:
 *     Stefan Bischof - initial implementation
 */

package org.eclipse.osgi.technology.featurelauncher.launch.cli.plain;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

import org.eclipse.osgi.technology.featurelauncher.common.util.impl.CommandLineArguments;
import org.eclipse.osgi.technology.featurelauncher.common.util.impl.CommandLineArguments.InvalidArgumentsException;
import org.osgi.service.feature.Feature;
import org.osgi.service.featurelauncher.decorator.FeatureDecorator;
import org.osgi.service.featurelauncher.decorator.FeatureExtensionHandler;

/**
 * Immutable carrier for everything the CLI can configure and Parser.
 */
public record Options(Feature feature, Map<URI, Map<String, Object>> userRepos, boolean useDefaultRepos,
        List<Class<?>> decorators, Map<String, Class<?>> extensionHandlers, Map<String, String> frameworkProps,
        Map<String, Object> variables, Map<String, Object> configuration, boolean dryRun) {

	static Options parse(String[] argv) {
		List<String> args = new ArrayList<>(Arrays.asList(argv));
		Iterator<String> it = args.iterator();

		String featureFile = null;
		String featureJson = null;
		List<String> repoValues = new ArrayList<>();
		boolean useDefaults = false;
		List<String> decoratorValues = new ArrayList<>();
		List<String> extHandlerValues = new ArrayList<>();
		List<String> fwkPropValues = new ArrayList<>();
		List<String> varValues = new ArrayList<>();
		List<String> cfgValues = new ArrayList<>();
		boolean dryRun = false;

		while (it.hasNext()) {
			String raw = it.next();

			String tok = raw;
			String tail = null;

			if (raw.startsWith("-")) {
				int eq = raw.indexOf('=');
				int spc = raw.indexOf(' ');

				if (eq < 0) {
					eq = Integer.MAX_VALUE;

				}
				if (spc < 0) {
					spc = Integer.MAX_VALUE;
				}
				int sep = eq > spc ? spc : eq;
				if (sep > 1 && sep < Integer.MAX_VALUE) { // at least "-x=" or "--x="
					tok = raw.substring(0, sep);
					tail = raw.substring(sep + 1);
				}
			}

			if (tail != null) {
				it = prependTailToIterator(tail, it);
			}

			switch (tok) {

			case "-f", "--feature-file" -> {

				if (featureFile != null || featureJson != null) {
					throw new InvalidArgumentsException("Feature already specified");
				}
				if (it.hasNext()) {
					featureFile = it.next();
				} else {
					throw new InvalidArgumentsException(
					        Help.MISSING_REQUIRED_PARAMETER_FOR_OPTION_FEATURE_FILE_FEATURE_FILE_PATH);
				}
			}
			case "-a", "--artifact-repository" -> {
				ensureHasNext(it, tok);
				repoValues.add(it.next());
			}
			case "--impl-default-repos" -> useDefaults = true;
			case "--impl-dry-run" -> dryRun = true;

			case "-d", "--decorator" -> {
				ensureHasNext(it, tok);
				decoratorValues.add(it.next());
			}
			case "-e", "--extension-handler" -> {
				ensureHasNext(it, tok);
				extHandlerValues.add(it.next());
			}
			case "-l", "--launch-property" -> {
				ensureHasNext(it, tok);
				fwkPropValues.add(it.next());
			}
			case "-v", "--variable-override" -> {
				ensureHasNext(it, tok);
				varValues.add(it.next());
			}
			case "-c", "--configuration" -> {
				ensureHasNext(it, tok);
				cfgValues.add(it.next());
			}

			default -> {
				if (tok.startsWith("-")) {
					throw new InvalidArgumentsException("Unknown option: " + tok);
				}
				if (featureFile != null || featureJson != null) {
					throw new InvalidArgumentsException("Feature already specified");
				}
				StringBuilder sb = new StringBuilder(tok);
				while (it.hasNext()) {
					sb.append(" ");
					sb.append(it.next());
				}
				featureJson = sb.toString();
			}
			}
		}

		if (featureFile == null && featureJson == null) {
			throw new InvalidArgumentsException("No feature specified (JSON or --feature-file)");
		}

		ClassLoader loader = FeatureLauncherCli.class.getClassLoader();
		Map<URI, Map<String, Object>> repos = CommandLineArguments.artifactRepositories(repoValues);
		List<Class<?>> decorators = CommandLineArguments.decorators(decoratorValues, FeatureDecorator.class, loader);
		Map<String, Class<?>> extHandlers = CommandLineArguments.extensionHandlers(extHandlerValues,
				FeatureExtensionHandler.class, loader);
		Map<String, String> fwkProps = CommandLineArguments.launchProperties(fwkPropValues);
		Map<String, Object> cfg = CommandLineArguments.configuration(cfgValues);

		Feature feature = featureFile != null ? Help.readFeatureFromFile(featureFile) : Help.readFeature(featureJson);

		// Converted to the types of the defaults in the feature
		Map<String, Object> vars = CommandLineArguments.variableOverrides(varValues, feature.getVariables());

		return new Options(feature, repos, useDefaults, decorators, extHandlers, fwkProps, vars, cfg, dryRun);
	}

	private static void ensureHasNext(Iterator<String> it, String opt) {
		if (!it.hasNext()) {
			throw new InvalidArgumentsException(opt + " requires an argument");
		}
	}

	private static Iterator<String> prependTailToIterator(String first, Iterator<String> rest) {
		return new Iterator<>() {
			boolean done = false;

			@Override
			public boolean hasNext() {
				return !done || rest.hasNext();
			}

			@Override
			public String next() {
				if (!done) {
					done = true;
					return first;
				}
				return rest.next();
			}
		};
	}
}
