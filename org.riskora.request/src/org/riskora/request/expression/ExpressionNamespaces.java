package org.riskora.request.expression;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Namespaces JEXL comuns ({@code math:} → {@link RkMath}, {@code dates:}/{@code datas:} →
 * {@link RkDate}) e a reescrita da grafia das fórmulas ({@code Math.} / {@code Dates.} /
 * {@code Datas.}) — fonte única para o
 * {@code DefaultRequestExpressionEvaluator} do plugin e o {@code FormulaParser} da Riskora,
 * que registra por cima os namespaces dela (ex.: {@code conform:}).
 */
public final class ExpressionNamespaces {

    private ExpressionNamespaces() {}

    /** Instâncias a registrar no {@code JexlBuilder.namespaces(...)} (mapa novo a cada chamada). */
    public static Map<String, Object> namespaces() {
        Map<String, Object> ns = new HashMap<>();
        ns.put(RkMath.NAMESPACE, new RkMath());
        RkDate dates = new RkDate();
        ns.put(RkDate.NAMESPACE, dates);
        ns.put(RkDate.NAMESPACE_EN, dates);
        return ns;
    }

    /** Classes liberadas no {@code ClassPermissions} sobre a base {@code RESTRICTED}. */
    public static List<String> classNames() {
        return Arrays.asList(RkMath.class.getName(), RkDate.class.getName());
    }

    /**
     * Reescreve um trecho FORA de literal: {@code Math.func(} → {@code math:func(},
     * {@code Dates.func(} → {@code dates:func(} e {@code Datas.func(} → {@code datas:func(}
     * (as fórmulas usam a grafia com ponto).
     */
    public static String rewrite(String segment) {
        String s = segment.replaceAll("\\bMath\\.", RkMath.NAMESPACE + ":");
        s = s.replaceAll("\\bDates\\.", RkDate.NAMESPACE_EN + ":");
        return s.replaceAll("\\bDatas\\.", RkDate.NAMESPACE + ":");
    }

    /**
     * Aplica {@code op} só aos trechos fora de literal string (entre aspas simples); o
     * conteúdo dos literais passa intacto.
     */
    public static String mapOutsideLiterals(String expression, UnaryOperator<String> op) {
        String[] segments = expression.split("'", -1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < segments.length; i++) {
            if (i > 0)
                sb.append('\'');
            sb.append(i % 2 == 0 ? op.apply(segments[i]) : segments[i]);
        }
        return sb.toString();
    }
}
