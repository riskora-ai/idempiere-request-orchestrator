package org.riskora.request.test.support;

import java.util.Properties;

import org.adempiere.util.ServerContext;
import org.compiere.Adempiere;
import org.compiere.util.DB;
import org.junit.Assume;
import org.junit.BeforeClass;

/**
 * Base for tests that build real POs and therefore need a database, as in the iDempiere core
 * tests ({@code org.idempiere.test.AbstractTestCase}): no mocking of {@code POInfo}.
 * <p>
 * Starts iDempiere headless once ({@code idempiere.properties} from {@code IDEMPIERE_HOME} /
 * {@code -DPropertyFile}) and skips the class through {@link Assume} when there is no database,
 * so a build without a database still runs the pure tests.
 */
public abstract class RequiresDatabase {

    private static boolean started = false;

    @BeforeClass
    public static void requireDatabaseConnection() {
        assumeAvailable();
    }

    public static void assumeAvailable() {
        try {
            if (!started) {
                Adempiere.startup(false);
                ServerContext.setCurrentInstance(new Properties());
                started = true;
            }
        } catch (Throwable t) {
            // no database configured: skipped by the Assume below
        }
        Assume.assumeTrue("database not available", DB.getDatabase() != null);
    }
}
