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
package org.eclipse.osgi.technology.featurelauncher.impl.runtime;

import java.util.Arrays;
import java.util.Collection;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.osgi.framework.Bundle;
import org.osgi.framework.hooks.resolver.ResolverHook;
import org.osgi.framework.hooks.resolver.ResolverHookFactory;
import org.osgi.framework.wiring.BundleCapability;
import org.osgi.framework.wiring.BundleRequirement;
import org.osgi.framework.wiring.BundleRevision;

/**
 * Stops the bundles that an operation of the Feature Runtime is going to
 * remove from providing capabilities to the bundles that the operation
 * installs, so that those cannot be wired to them (160.5). Other bundles are
 * not affected. The bundles stay installed until the operation has succeeded,
 * which lets a failed operation leave them as they were.
 */
class PendingRemovalResolverHook implements ResolverHookFactory, ResolverHook {

	private final Set<Bundle> bundles = ConcurrentHashMap.newKeySet();
	/** The bundles that were installed before the operation started */
	private final Set<Bundle> existing = ConcurrentHashMap.newKeySet();

	void add(Bundle bundle) {
		bundles.add(bundle);
	}

	/** The bundle is kept, for example because the new Feature owns it too */
	void remove(Bundle bundle) {
		bundles.remove(bundle);
	}

	/**
	 * The bundles that exist before the operation installs any. Any other bundle
	 * is installed by the operation, and must not see the removed bundles. This
	 * cannot be recorded as the bundles are installed, as a bundle may be
	 * resolved as soon as it is installed.
	 */
	void existing(Bundle... bundles) {
		existing.addAll(Arrays.asList(bundles));
	}

	boolean contains(Bundle bundle) {
		return bundles.contains(bundle);
	}

	@Override
	public ResolverHook begin(Collection<BundleRevision> triggers) {
		return this;
	}

	@Override
	public void filterResolvable(Collection<BundleRevision> candidates) {
		// Bundles that are going to be removed may still resolve
	}

	@Override
	public void filterSingletonCollisions(BundleCapability singleton,
			Collection<BundleCapability> collisionCandidates) {
		// Not relevant
	}

	@Override
	public void filterMatches(BundleRequirement requirement, Collection<BundleCapability> candidates) {
		if (!existing.contains(requirement.getRevision().getBundle())) {
			candidates.removeIf(c -> bundles.contains(c.getRevision().getBundle()));
		}
	}

	@Override
	public void end() {
		// Nothing to release
	}
}
