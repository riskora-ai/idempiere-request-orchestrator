package org.riskora.request;

import java.util.logging.Level;

import org.adempiere.plugin.utils.Incremental2PackActivator;

/**
 * Installs the plugin 2Packs ({@code META-INF/2Pack_<version>.zip}) on server start.
 * <p>
 * The p2 director starts the whole iDempiere runtime while installing the feature, so the
 * stock activator would pack in from inside the director: concurrently with the bundle
 * installation, in a process that is shut down right after, and with the SQL Mandatory blocks
 * (access functions, {@code RKR_Request_Read}, indexes) silently skipped while the version is
 * still recorded as installed. Here the director is ignored and the next server boot installs
 * every pending version.
 */
public class RequestPackActivator extends Incremental2PackActivator {

	static final String P2_DIRECTOR = "org.eclipse.equinox.p2.director";

	@Override
	protected void frameworkStarted() {
		if (isP2Director()) {
			if (service != null)
				logger.log(Level.WARNING, getName() + ": running inside the p2 director, 2Pack install deferred to the next server start");
			service = null;
			return;
		}
		super.frameworkStarted();
	}

	static boolean isP2Director() {
		return P2_DIRECTOR.equals(System.getProperty("eclipse.application"));
	}
}
