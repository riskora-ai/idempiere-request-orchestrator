package org.riskora.request.expression;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Math functions for JEXL expressions, registered under the {@code math} namespace.
 *
 * <p><b>Why:</b> expressions are written with {@code Math.max/min/abs/...} as if it were
 * {@code java.lang.Math}, but (1) JEXL has no {@code Math} namespace by default and (2)
 * operands are usually {@link BigDecimal}, while {@code java.lang.Math} only has primitive
 * overloads that JEXL does not coerce from BigDecimal ("unsolvable abs(BigDecimal)"), so
 * such expressions would silently evaluate to null.</p>
 *
 * <p>The expression evaluators register one instance of this class under {@code math} and
 * rewrite {@code Math.} → {@code math:} before evaluating, so expressions work unchanged.
 * Reflective access is allowed for this class only via a scoped {@code ClassPermissions},
 * keeping the JEXL {@code RESTRICTED} sandbox for everything else.</p>
 *
 * <p>All methods take {@link Object} (JEXL passes Byte/Integer/Long for literals and
 * BigDecimal for variables) and return BigDecimal, coercing via {@link #bd(Object)}. A null
 * operand throws an explicit error instead of failing silently.</p>
 */
public final class RkMath {

    /** JEXL namespace name ({@code math:func(...)}). */
    public static final String NAMESPACE = "math";

    private static BigDecimal bd(Object o) {
        if (o == null) {
            throw new IllegalArgumentException("null operand in math:* (variable without value)");


        }
        if (o instanceof BigDecimal) {
            return (BigDecimal) o;
        }
        if (o instanceof Number) {
            return new BigDecimal(o.toString());
        }
        return new BigDecimal(o.toString().trim());
    }

    public BigDecimal max(Object a, Object b) { return bd(a).max(bd(b)); }

    public BigDecimal min(Object a, Object b) { return bd(a).min(bd(b)); }

    public BigDecimal abs(Object a) { return bd(a).abs(); }

    public BigDecimal round(Object a) { return bd(a).setScale(0, RoundingMode.HALF_UP); }

    public BigDecimal floor(Object a) { return bd(a).setScale(0, RoundingMode.FLOOR); }

    public BigDecimal ceil(Object a) { return bd(a).setScale(0, RoundingMode.CEILING); }

    /**
     * Power. An integer exponent uses {@link BigDecimal#pow(int)} (exact); a fractional
     * exponent uses {@link Math#pow(double, double)} (result scale 6).
     */
    public BigDecimal pow(Object a, Object b) {
        BigDecimal base = bd(a);
        BigDecimal exp = bd(b);
        try {
            if (exp.stripTrailingZeros().scale() <= 0) {
                return base.pow(exp.intValueExact());
            }
        } catch (ArithmeticException e) {
            // Integer exponent out of int range: fall back to double
        }
        return new BigDecimal(Math.pow(base.doubleValue(), exp.doubleValue()))
                .setScale(6, RoundingMode.HALF_UP);
    }

    /** Square root, computed via double (result scale 6). */
    public BigDecimal sqrt(Object a) {
        return new BigDecimal(Math.sqrt(bd(a).doubleValue())).setScale(6, RoundingMode.HALF_UP);
    }
}
