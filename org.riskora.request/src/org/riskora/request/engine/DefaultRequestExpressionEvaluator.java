package org.riskora.request.engine;

import java.util.HashMap;
import java.util.Map;

import org.apache.commons.jexl3.JexlBuilder;
import org.apache.commons.jexl3.JexlEngine;
import org.apache.commons.jexl3.MapContext;
import org.apache.commons.jexl3.introspection.JexlPermissions;
import org.compiere.model.PO;
import org.compiere.util.CLogger;
import org.compiere.util.Util;
import org.riskora.request.expression.ExpressionNamespaces;
import org.riskora.request.spi.IRequestExpressionEvaluator;

/**
 * Default JEXL evaluator of the orchestrator, so that trigger conditions and VALIDATE
 * rules work on a plain iDempiere with only this bundle installed.
 *
 * <p>Registered with {@code service.ranking=0}; a host platform can replace it by
 * registering its own {@link IRequestExpressionEvaluator} with a higher ranking.
 *
 * <p>Semantics: the context holds the source PO's columns plus the extra variables;
 * {@code math:}/{@code datas:} namespaces (the {@code Math.}/{@code Datas.} spelling is
 * also accepted); strict mode (an undefined variable is an error, so the condition is
 * false); RESTRICTED sandbox (no reflection, only the namespace classes are allowed).
 * Evaluation failures never make the source record's save fail.
 */
public class DefaultRequestExpressionEvaluator implements IRequestExpressionEvaluator {

    private static final CLogger log = CLogger.getCLogger(DefaultRequestExpressionEvaluator.class);

    private static final JexlEngine JEXL = new JexlBuilder()
            .cache(256)
            .strict(true)
            .silent(false)
            // math:/datas: namespaces (Math./Datas. spelling is rewritten in eval); the
            // RESTRICTED sandbox allows only these classes.
            .namespaces(ExpressionNamespaces.namespaces())
            .permissions(new JexlPermissions.ClassPermissions(
                    JexlPermissions.RESTRICTED, ExpressionNamespaces.classNames()))
            .create();

    @Override
    public boolean evaluateBoolean(PO source, String jexl, Map<String, Object> vars) {
        if (Util.isEmpty(jexl, true))
            return true; // no condition = always true
        try {
            return Boolean.TRUE.equals(eval(source, jexl, vars));
        } catch (Exception ex) {
            log.warning("JEXL condition failed [" + jexl + "]: " + ex.getMessage());
            return false;
        }
    }

    @Override
    public Object evaluate(PO source, String jexl, Map<String, Object> vars) {
        if (Util.isEmpty(jexl, true))
            return null;
        try {
            return eval(source, jexl, vars);
        } catch (Exception ex) {
            log.warning("JEXL expression failed [" + jexl + "]: " + ex.getMessage());

            return null;
        }
    }

    private static Object eval(PO source, String jexl, Map<String, Object> vars) {
        String expr = ExpressionNamespaces.mapOutsideLiterals(jexl.trim(), ExpressionNamespaces::rewrite);
        return JEXL.createExpression(expr).evaluate(new MapContext(buildContext(source, vars)));
    }

    /** Source PO columns plus extra variables (extra variables take precedence). */
    static Map<String, Object> buildContext(PO src, Map<String, Object> vars) {
        Map<String, Object> ctx = new HashMap<>();
        if (src != null) {
            int n = src.get_ColumnCount();
            for (int i = 0; i < n; i++) {
                String col = src.get_ColumnName(i);
                if (!Util.isEmpty(col, true))
                    ctx.put(col, src.get_Value(i));
            }
        }
        if (vars != null)
            ctx.putAll(vars);
        return ctx;
    }
}
