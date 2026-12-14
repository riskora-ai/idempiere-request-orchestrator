package org.riskora.request.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

import org.junit.Test;
import org.riskora.request.engine.DefaultRequestExpressionEvaluator;
import org.riskora.request.expression.ExpressionNamespaces;

/**
 * Avaliador padrão do plugin de solicitações (o que roda sem a Riskora): namespaces
 * {@code math:}/{@code datas:} da fonte única {@link ExpressionNamespaces}, grafia
 * {@code Math.}/{@code Datas.} aceita, literal intacto e sandbox fail-safe. Sem banco.
 */
public class DefaultRequestExpressionEvaluatorTest {

    private final DefaultRequestExpressionEvaluator ev = new DefaultRequestExpressionEvaluator();

    private static Map<String, Object> vars(Object... kv) {
        Map<String, Object> m = new HashMap<>();
        for (int i = 0; i < kv.length; i += 2)
            m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    @Test
    public void mathNamespaceAndDotSpelling() {
        assertTrue(ev.evaluateBoolean(null, "math:abs(-2) == 2", null));
        assertTrue(ev.evaluateBoolean(null, "Math.max(V, 3) == 7", vars("V", new BigDecimal("7"))));
    }

    @Test
    public void datasNamespaceAndDotSpelling() {
        assertTrue(ev.evaluateBoolean(null, "datas:diasEntre('2026-01-01', '2026-01-11') == 10", null));
        assertTrue(ev.evaluateBoolean(null, "Datas.mesesEntre('2025-01-10', '2026-01-10') == 12", null));
    }

    @Test
    public void literalIsNotRewritten() {
        assertEquals("Math.abs", ev.evaluate(null, "'Math.abs'", null));
    }

    @Test
    public void sandboxAndStrictFailSafe() {
        assertFalse("variavel inexistente = falso", ev.evaluateBoolean(null, "NAO_EXISTE > 1", null));
        assertFalse("reflexao bloqueada", ev.evaluateBoolean(null, "''.getClass().forName('java.lang.Runtime') != null", null));
        assertTrue("sem condicao = sempre", ev.evaluateBoolean(null, " ", null));
    }

    @Test
    public void namespacesHaveOnlyPluginClasses() {
        assertEquals(3, ExpressionNamespaces.namespaces().size());
        assertTrue(ExpressionNamespaces.namespaces().containsKey("math"));
        assertTrue(ExpressionNamespaces.namespaces().containsKey("dates"));
        assertTrue(ExpressionNamespaces.namespaces().containsKey("datas"));
    }

    @Test
    public void datesInEnglishAndPortuguese() {
        assertTrue(ev.evaluateBoolean(null, "Dates.monthsBetween('01/01/2026', '01/03/2026') == 2", null));
        assertTrue(ev.evaluateBoolean(null, "Datas.mesesEntre('01/01/2026', '01/03/2026') == 2", null));
        assertTrue(ev.evaluateBoolean(null, "Dates.isValid('2026-02-28') && !Dates.isValid('not a date')", null));
    }
}
