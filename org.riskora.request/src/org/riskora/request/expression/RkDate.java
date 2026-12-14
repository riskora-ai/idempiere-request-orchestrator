package org.riskora.request.expression;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeFormatterBuilder;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoField;
import java.time.temporal.ChronoUnit;
import java.time.temporal.Temporal;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Funções de data para fórmulas JEXL do motor, expostas no namespace {@code datas}.
 *
 * <p><b>Por que existe:</b> o JEXL do motor não faz aritmética de data. Regras de
 * crédito que dependem da idade de um evento (restrição &gt; 24 meses, empresa
 * fundada há menos de 6 meses, CLT há mais de 1 ano, QSA alterado há menos de 30
 * dias) não eram automatizáveis — vinham sendo contornadas com simplificações
 * conservadoras + análise manual. O único apoio era {@code ANO_ATUAL}
 * (do {@code FormulaParser} da Riskora), que só resolve contas de ano inteiro (idade de veículo).</p>
 *
 * <p>Espelha {@link RkMath}: os avaliadores de expressão registram uma instância desta
 * classe no namespace {@code datas}, normaliza {@code Datas.} → {@code datas:} antes
 * de avaliar e libera o acesso reflexivo via {@code ClassPermissions} escopado (só
 * esta classe), preservando o sandbox {@code RESTRICTED} do JEXL pro resto. API
 * exposta às fórmulas (nomes em PT, público das políticas):</p>
 *
 * <pre>
 * Datas.mesesDesde(DATA)   → BigDecimal, meses completos entre DATA e hoje
 * Datas.diasDesde(DATA)    → BigDecimal, dias corridos entre DATA e hoje
 * Datas.anosDesde(DATA)    → BigDecimal, anos completos (idade, tempo de fundação)
 * Datas.mesesEntre(A, B)   → BigDecimal, meses completos entre duas datas
 * Datas.diasEntre(A, B)    → BigDecimal, dias corridos entre duas datas
 * Datas.valida(DATA)       → boolean, true se o valor é uma data parseável
 * </pre>
 *
 * <p><b>Semântica strict (fail-loud):</b> valor null, vazio ou não parseável
 * <b>lança</b> {@link IllegalArgumentException} com o valor recebido + formatos
 * aceitos — coerente com o modo strict do parser e o fail-closed do motor
 * (componente mandatory com data quebrada → revisão manual forçada, nunca valor
 * inventado; anti-padrão do zero-válido). Campo opcional se trata explicitamente na
 * fórmula com {@link #valida(Object)} em curto-circuito:
 * {@code Datas.valida(D) ? Datas.mesesDesde(D) : 999} (JEXL {@code ?:} é lazy).</p>
 *
 * <p><b>Relógio e determinismo:</b> "hoje" usa o fuso do servidor (o do JVM), como o resto do
 * iDempiere; o servidor precisa rodar no fuso do negócio. O {@link Clock} é injetável pra teste
 * determinístico
 * ({@code Clock.fixed(...)}). Funções relativas a "hoje" tornam o score dependente da
 * data de execução — reprocessar meses depois muda o resultado (a restrição
 * envelhece). É o comportamento correto pra crédito; a análise expira via
 * {@code z_ValidityDays} de todo jeito.</p>
 */
public final class RkDate {

    /** Nome do namespace registrado no JEXL ({@code datas:func(...)}). */
    public static final String NAMESPACE = "datas";

    /** Mesmo objeto com os nomes em inglês ({@code dates:func(...)}, grafia {@code Dates.}). */
    public static final String NAMESPACE_EN = "dates";

    // uuuu (ano proleptico) em vez de yyyy (ano-de-era) pra não exigir era no resolver.
    private static final DateTimeFormatter FMT_DDMMYYYY =
            DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);
    private static final DateTimeFormatter FMT_ISO =
            DateTimeFormatter.ofPattern("uuuu-MM-dd", Locale.ROOT);
    private static final DateTimeFormatter FMT_YYYYMMDD =
            DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ROOT);
    private static final DateTimeFormatter FMT_MMYYYY =
            DateTimeFormatter.ofPattern("MM/uuuu", Locale.ROOT); // sumários Serasa → dia 1
    // Janela 2000: dd/MM/yy mapeia o ano de 2 dígitos pra 2000-2099.
    private static final DateTimeFormatter FMT_DDMMYY = new DateTimeFormatterBuilder()
            .appendPattern("dd/MM/")
            .appendValueReduced(ChronoField.YEAR, 2, 2, 2000)
            .toFormatter(Locale.ROOT);

    private static final Pattern P_DDMMYYYY = Pattern.compile("\\d{2}/\\d{2}/\\d{4}");
    private static final Pattern P_DDMMYY = Pattern.compile("\\d{2}/\\d{2}/\\d{2}");
    private static final Pattern P_MMYYYY = Pattern.compile("\\d{2}/\\d{4}");
    private static final Pattern P_ISO = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern P_YYYYMMDD = Pattern.compile("\\d{8}");

    private final Clock clock;

    /** Relógio de sistema no fuso do servidor. */
    public RkDate() {
        this(Clock.systemDefaultZone());
    }

    /** Relógio injetável — testes usam {@code Clock.fixed(...)} pra determinismo. */
    public RkDate(Clock clock) {
        this.clock = clock;
    }

    // ================= API exposta às fórmulas (namespace datas:) =================

    /** Meses completos entre {@code data} e hoje (24m − 1 dia → 23). */
    public BigDecimal mesesDesde(Object data) {
        return BigDecimal.valueOf(ChronoUnit.MONTHS.between(parse(data), hoje()));
    }

    /** Dias corridos entre {@code data} e hoje. */
    public BigDecimal diasDesde(Object data) {
        return BigDecimal.valueOf(ChronoUnit.DAYS.between(parse(data), hoje()));
    }

    /** Anos completos entre {@code data} e hoje (idade, tempo de fundação). */
    public BigDecimal anosDesde(Object data) {
        return BigDecimal.valueOf(ChronoUnit.YEARS.between(parse(data), hoje()));
    }

    /** Meses completos entre duas datas (A → B). Negativo se B anterior a A. */
    public BigDecimal mesesEntre(Object a, Object b) {
        return BigDecimal.valueOf(ChronoUnit.MONTHS.between(parse(a), parse(b)));
    }

    /** Dias corridos entre duas datas (A → B). Negativo se B anterior a A. */
    public BigDecimal diasEntre(Object a, Object b) {
        return BigDecimal.valueOf(ChronoUnit.DAYS.between(parse(a), parse(b)));
    }

    /** {@code true} se o valor é uma data parseável (null/vazio/lixo → false). */
    public boolean valida(Object data) {
        try {
            parse(data);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // ===================== same API, English names (dates:) =====================

    /** Full months between {@code date} and today. */
    public BigDecimal monthsSince(Object date) {
        return mesesDesde(date);
    }

    /** Days between {@code date} and today. */
    public BigDecimal daysSince(Object date) {
        return diasDesde(date);
    }

    /** Full years between {@code date} and today. */
    public BigDecimal yearsSince(Object date) {
        return anosDesde(date);
    }

    /** Full months from {@code a} to {@code b}; negative when {@code b} is before {@code a}. */
    public BigDecimal monthsBetween(Object a, Object b) {
        return mesesEntre(a, b);
    }

    /** Days from {@code a} to {@code b}; negative when {@code b} is before {@code a}. */
    public BigDecimal daysBetween(Object a, Object b) {
        return diasEntre(a, b);
    }

    /** {@code true} when the value is a parseable date. */
    public boolean isValid(Object date) {
        return valida(date);
    }

    // ============================== internals ==============================

    private LocalDate hoje() {
        return LocalDate.now(clock);
    }

    private ZoneId clockZone() {
        return clock.getZone();
    }

    /**
     * Parser multi-formato tolerante (os bureaus misturam formatos). Aceita String
     * e objetos java.time/java.util.Date; lança {@link IllegalArgumentException} com
     * mensagem clara pra null/vazio/não-parseável.
     */
    private LocalDate parse(Object value) {
        if (value == null) {
            throw new IllegalArgumentException(errMsg(null));
        }
        if (value instanceof LocalDate) {
            return (LocalDate) value;
        }
        if (value instanceof LocalDateTime) {
            return ((LocalDateTime) value).toLocalDate();
        }
        if (value instanceof Temporal) {
            try {
                return LocalDate.from((Temporal) value);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(errMsg(value), e);
            }
        }
        if (value instanceof java.util.Date) {
            return ((java.util.Date) value).toInstant().atZone(clockZone()).toLocalDate();
        }

        String s = value.toString().trim();
        if (s.isEmpty()) {
            throw new IllegalArgumentException(errMsg(value));
        }

        // ISO datetime (yyyy-MM-dd'T'HH:mm:ss...) — trunca a hora.
        int t = s.indexOf('T');
        if (t < 0) {
            t = s.indexOf('t');
        }
        if (t > 0) {
            s = s.substring(0, t);
        }

        try {
            // Ordem: específico primeiro. .matches() é full-anchor, então dd/MM/yyyy
            // não colide com dd/MM/yy nem MM/yyyy com dd/MM/yyyy.
            if (P_DDMMYYYY.matcher(s).matches()) {
                return LocalDate.parse(s, FMT_DDMMYYYY);
            }
            if (P_DDMMYY.matcher(s).matches()) {
                return LocalDate.parse(s, FMT_DDMMYY);
            }
            if (P_MMYYYY.matcher(s).matches()) {
                return YearMonth.parse(s, FMT_MMYYYY).atDay(1);
            }
            if (P_ISO.matcher(s).matches()) {
                return LocalDate.parse(s, FMT_ISO);
            }
            if (P_YYYYMMDD.matcher(s).matches()) {
                return LocalDate.parse(s, FMT_YYYYMMDD);
            }
        } catch (DateTimeParseException e) {
            // Casou o shape mas é data impossível (ex.: 32/13/2024) — fail-loud.
            throw new IllegalArgumentException(errMsg(value), e);
        }
        throw new IllegalArgumentException(errMsg(value));
    }

    private static String errMsg(Object value) {
        return "invalid date in datas:* — value received: "
                + (value == null ? "null" : "'" + value + "'")
                + ". Accepted formats: dd/MM/yyyy, yyyy-MM-dd, yyyyMMdd, MM/yyyy, dd/MM/yy, ISO datetime.";


    }
}
