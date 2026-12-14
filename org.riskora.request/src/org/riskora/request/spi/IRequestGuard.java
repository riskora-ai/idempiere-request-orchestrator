package org.riskora.request.spi;

import java.util.Properties;

/**
 * Optional SPI for transition guards (VALIDATE effect). The engine natively evaluates a set
 * of simple NAMED guards ({@code HAS_RESPONSIBLE}, {@code NO_OPEN_CHILDREN},
 * {@code FIELD_SET:<column>}); other rules are delegated to an implementation registered
 * as an OSGi service by a host platform and located via {@code Service.locator()}. Without
 * an implementation an unknown rule is ignored (logged), so it never blocks by mistake.
 *
 * <p><b>Contract:</b> runs BEFORE any mutating effect of the transition. Returns the
 * blocking message when the rule FAILS (the engine throws {@code AdempiereException} and
 * aborts the action); {@code null} or empty = OK.
 */
public interface IRequestGuard {

    /**
     * @param requestId the request being acted on
     * @param rule      the rule configured in {@code RKR_ValidateRule}
     * @param ctx       session context
     * @param trxName   transaction of the action (evaluation must be read-only)
     * @return the blocking message if the rule fails; {@code null} or empty if OK
     */
    String evaluate(int requestId, String rule, Properties ctx, String trxName);
}
