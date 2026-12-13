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
 * Avaliador JEXL padrão do orquestrador — o que faz condições de gatilho e regras
 * VALIDATE funcionarem quando o bundle roda sozinho num iDempiere limpo.
 *
 * <p>Registrado com {@code service.ranking=0}. Quando o {@code org.riskora.base} está
 * instalado, o {@code RequestExpressionProvider} dele (ranking 1, sobre o FormulaParser
 * com os namespaces math:/datas:/conform:) tem precedência e este fica inativo — o
 * comportamento na Riskora não muda.
 *
 * <p>Mesma semântica do provider da Riskora para o que é comum: contexto = colunas do PO
 * de origem + variáveis extras; namespaces math:/datas: (grafia Math./Datas. aceita);
 * modo strict (variável inexistente = erro → condição falsa); sandbox RESTRICTED (sem
 * reflexão, só as classes dos namespaces liberadas); falha nunca derruba o registro de
 * origem. Só o conform: (dados da Riskora) fica de fora.
 */
public class DefaultRequestExpressionEvaluator implements IRequestExpressionEvaluator {

    private static final CLogger log = CLogger.getCLogger(DefaultRequestExpressionEvaluator.class);

    private static final JexlEngine JEXL = new JexlBuilder()
            .cache(256)
            .strict(true)
            .silent(false)
            // math:/datas: (grafia Math./Datas. reescrita em eval) — mesmos namespaces do
            // FormulaParser da Riskora; a sandbox RESTRICTED libera só essas classes.
            .namespaces(ExpressionNamespaces.namespaces())
            .permissions(new JexlPermissions.ClassPermissions(
                    JexlPermissions.RESTRICTED, ExpressionNamespaces.classNames()))
            .create();

    @Override
    public boolean evaluateBoolean(PO source, String jexl, Map<String, Object> vars) {
        if (Util.isEmpty(jexl, true))
            return true; // sem condição = sempre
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

    /** Colunas do PO de origem + variáveis extras (as extras sobrescrevem). */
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
