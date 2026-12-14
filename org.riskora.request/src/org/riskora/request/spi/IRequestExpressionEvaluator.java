package org.riskora.request.spi;

import java.util.Map;

import org.compiere.model.PO;

/**
 * SPI for evaluating JEXL expressions in the orchestrator. Used by:
 * <ul>
 *   <li>the <b>condition</b> of an {@code RKR_Request_Trigger} ({@code RKR_Condition});</li>
 *   <li>the <b>field map</b> ({@code RKR_Effect_FieldMap}, type {@code EXPRESSION}) and the
 *       <b>record locator</b> of {@code UPDATE_RECORD}.</li>
 * </ul>
 *
 * <p>Located via {@code Service.locator()}; the plugin provides a default implementation,
 * and a host platform can override it with a higher {@code service.ranking} (for example to
 * evaluate with its own formula engine, sharing the namespaces from
 * {@code ExpressionNamespaces}). <b>Without a registered implementation the condition or
 * expression is a safe no-op</b> (the trigger does not fire / the value is null); it never
 * breaks the creation or update of the source record.
 */
public interface IRequestExpressionEvaluator {

    /**
     * Evaluates a boolean condition against the source record.
     *
     * @param source record that fired the event (may NOT be saved yet in BEFORE_* events)
     * @param jexl   expression (e.g. {@code R_RequestType_ID == 5000019 && Summary =~ '.*urgent.*'})
     * @param vars   extra variables (session context, tokens); may be empty
     * @return the boolean result; {@code false} on error or missing value (fail-safe)
     */
    boolean evaluateBoolean(PO source, String jexl, Map<String, Object> vars);

    /**
     * Evaluates an expression that returns a value ({@code EXPRESSION} field map, target
     * record locator).
     *
     * @param source source record
     * @param jexl   expression
     * @param vars   extra variables; may be empty
     * @return the evaluated value, or {@code null} on error or missing value
     */
    Object evaluate(PO source, String jexl, Map<String, Object> vars);
}
