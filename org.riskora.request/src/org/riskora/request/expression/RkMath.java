package org.riskora.request.expression;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Funções matemáticas para fórmulas JEXL do motor, expostas no namespace {@code math}.
 *
 * <p><b>Por que existe:</b> as fórmulas de política (componentes, hard stops,
 * parâmetros calculados) usam {@code Math.max/min/abs/...} assumindo o
 * {@code java.lang.Math}. Mas (1) o JEXL não tem namespace {@code Math} por
 * padrão e (2) os operandos do motor são {@link BigDecimal} — e
 * {@code java.lang.Math} só tem overloads primitivos (int/long/double), que o
 * JEXL não coage a partir de BigDecimal (erro "unsolvable abs(BigDecimal)").
 * Resultado histórico: TODA fórmula com {@code Math.*} avaliava pra null e o
 * componente/hard stop era silenciosamente excluído do scoring.</p>
 *
 * <p>Os avaliadores de expressão (o {@code DefaultRequestExpressionEvaluator} do plugin
 * e o {@code FormulaParser} da Riskora) registram uma instância desta classe no namespace
 * {@code math} e normaliza {@code Math.} → {@code math:} antes de avaliar, então
 * as fórmulas existentes funcionam sem reescrita. O acesso reflexivo a esta
 * classe é liberado por um {@code ClassPermissions} escopado (só esta classe),
 * preservando o sandbox {@code RESTRICTED} do JEXL 3.3 pro resto.</p>
 *
 * <p>Todos os métodos recebem {@link Object} (o JEXL passa Byte/Integer/Long pra
 * literais e BigDecimal pras variáveis) e retornam BigDecimal, coagindo via
 * {@link #bd(Object)}. Operando null lança erro explícito — coerente com o modo
 * strict do parser (dado incompleto em motor financeiro = erro, não silêncio).</p>
 */
public final class RkMath {

    /** Nome do namespace registrado no JEXL ({@code math:func(...)}). */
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
     * Potência. Expoente inteiro usa {@link BigDecimal#pow(int)} (exato);
     * expoente fracionário usa {@link Math#pow(double, double)} — antes o
     * expoente era truncado via intValue() (2^2.5 virava 2^2 silenciosamente).
     */
    public BigDecimal pow(Object a, Object b) {
        BigDecimal base = bd(a);
        BigDecimal exp = bd(b);
        try {
            if (exp.stripTrailingZeros().scale() <= 0) {
                return base.pow(exp.intValueExact());
            }
        } catch (ArithmeticException e) {
            // Expoente inteiro fora do range de int — cai no caminho double
        }
        return new BigDecimal(Math.pow(base.doubleValue(), exp.doubleValue()))
                .setScale(6, RoundingMode.HALF_UP);
    }

    /** Raiz quadrada (via double — precisão suficiente pra scoring 0-1000). */
    public BigDecimal sqrt(Object a) {
        return new BigDecimal(Math.sqrt(bd(a).doubleValue())).setScale(6, RoundingMode.HALF_UP);
    }
}
