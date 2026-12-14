package org.riskora.request.expression;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;

/**
 * Shared JEXL namespaces ({@code math:} → {@link RkMath}, {@code dates:}/{@code datas:} →
 * {@link RkDate}) and the rewrite of the dotted formula spelling ({@code Math.} /
 * {@code Dates.} / {@code Datas.}). Single source for the plugin's
 * {@code DefaultRequestExpressionEvaluator}; a host platform can reuse it in its own formula
 * engine and register additional namespaces on top.
 */
public final class ExpressionNamespaces {

    private ExpressionNamespaces() {}

    /** Instances to register via {@code JexlBuilder.namespaces(...)} (a new map on each call). */
    public static Map<String, Object> namespaces() {
        Map<String, Object> ns = new HashMap<>();
        ns.put(RkMath.NAMESPACE, new RkMath());
        RkDate dates = new RkDate();
        ns.put(RkDate.NAMESPACE, dates);
        ns.put(RkDate.NAMESPACE_EN, dates);
        return ns;
    }

    /** Classes to allow in {@code ClassPermissions} on top of the {@code RESTRICTED} base. */
    public static List<String> classNames() {
        return Arrays.asList(RkMath.class.getName(), RkDate.class.getName());
    }

    /**
     * Rewrites a segment that is OUTSIDE string literals: {@code Math.func(} →
     * {@code math:func(}, {@code Dates.func(} → {@code dates:func(} and {@code Datas.func(} →
     * {@code datas:func(} (formulas are written with the dotted spelling).
     */
    public static String rewrite(String segment) {
        String s = segment.replaceAll("\\bMath\\.", RkMath.NAMESPACE + ":");
        s = s.replaceAll("\\bDates\\.", RkDate.NAMESPACE_EN + ":");
        return s.replaceAll("\\bDatas\\.", RkDate.NAMESPACE + ":");
    }

    /**
     * Applies {@code op} only to the segments outside single-quoted string literals; literal
     * contents are left untouched.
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
