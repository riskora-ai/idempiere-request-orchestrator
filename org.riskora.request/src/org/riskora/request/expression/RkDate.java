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
 * Date functions for JEXL expressions, registered under the {@code dates} namespace
 * (English names) and the {@code datas} namespace (Portuguese names, kept for
 * compatibility). JEXL has no date arithmetic of its own, so conditions based on the age
 * of an event (e.g. "opened more than 30 days ago") need these helpers.
 *
 * <p>Like {@link RkMath}, the expression evaluators register one instance of this class,
 * rewrite the dotted spelling ({@code Dates.} → {@code dates:}, {@code Datas.} →
 * {@code datas:}) before evaluating, and allow reflective access to this class only via a
 * scoped {@code ClassPermissions}, keeping the JEXL {@code RESTRICTED} sandbox for
 * everything else. API (Portuguese alias in parentheses):</p>
 *
 * <pre>
 * Dates.monthsSince(D)     (mesesDesde) → BigDecimal, full months between D and today
 * Dates.daysSince(D)       (diasDesde)  → BigDecimal, days between D and today
 * Dates.yearsSince(D)      (anosDesde)  → BigDecimal, full years between D and today
 * Dates.monthsBetween(A,B) (mesesEntre) → BigDecimal, full months from A to B
 * Dates.daysBetween(A,B)   (diasEntre)  → BigDecimal, days from A to B
 * Dates.isValid(D)         (valida)     → boolean, true if the value is a parseable date
 * </pre>
 *
 * <p><b>Strict (fail-loud) semantics:</b> a null, empty or unparseable value throws
 * {@link IllegalArgumentException} with the received value and the accepted formats; a
 * value is never invented. Optional fields must be guarded explicitly with
 * {@link #isValid(Object)}, which short-circuits:
 * {@code Dates.isValid(D) ? Dates.monthsSince(D) : 999} (JEXL {@code ?:} is lazy).</p>
 *
 * <p><b>Clock:</b> "today" uses the server (JVM) time zone, like the rest of iDempiere, so the
 * server must run in the business time zone. The {@link Clock} is injectable for
 * deterministic tests ({@code Clock.fixed(...)}). Functions relative to "today" make results
 * depend on the evaluation date: re-evaluating later can give a different result.</p>
 */
public final class RkDate {

    /** Namespace with the Portuguese names ({@code datas:func(...)}), kept for compatibility. */
    public static final String NAMESPACE = "datas";

    /** Namespace with the English names ({@code dates:func(...)}, dotted spelling {@code Dates.}). */
    public static final String NAMESPACE_EN = "dates";

    // uuuu (proleptic year) instead of yyyy (year-of-era) so the resolver does not require an era.
    private static final DateTimeFormatter FMT_DDMMYYYY =
            DateTimeFormatter.ofPattern("dd/MM/uuuu", Locale.ROOT);
    private static final DateTimeFormatter FMT_ISO =
            DateTimeFormatter.ofPattern("uuuu-MM-dd", Locale.ROOT);
    private static final DateTimeFormatter FMT_YYYYMMDD =
            DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ROOT);
    private static final DateTimeFormatter FMT_MMYYYY =
            DateTimeFormatter.ofPattern("MM/uuuu", Locale.ROOT); // resolved to day 1
    // dd/MM/yy maps the 2-digit year to 2000-2099.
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

    /** System clock in the server time zone. */
    public RkDate() {
        this(Clock.systemDefaultZone());
    }

    /** Injectable clock; tests use {@code Clock.fixed(...)} for determinism. */
    public RkDate(Clock clock) {
        this.clock = clock;
    }

    // ============== Portuguese names (datas:), kept for compatibility ==============

    /** Same as {@link #monthsSince(Object)}. */
    public BigDecimal mesesDesde(Object data) {
        return BigDecimal.valueOf(ChronoUnit.MONTHS.between(parse(data), hoje()));
    }

    /** Same as {@link #daysSince(Object)}. */
    public BigDecimal diasDesde(Object data) {
        return BigDecimal.valueOf(ChronoUnit.DAYS.between(parse(data), hoje()));
    }

    /** Same as {@link #yearsSince(Object)}. */
    public BigDecimal anosDesde(Object data) {
        return BigDecimal.valueOf(ChronoUnit.YEARS.between(parse(data), hoje()));
    }

    /** Same as {@link #monthsBetween(Object, Object)}. */
    public BigDecimal mesesEntre(Object a, Object b) {
        return BigDecimal.valueOf(ChronoUnit.MONTHS.between(parse(a), parse(b)));
    }

    /** Same as {@link #daysBetween(Object, Object)}. */
    public BigDecimal diasEntre(Object a, Object b) {
        return BigDecimal.valueOf(ChronoUnit.DAYS.between(parse(a), parse(b)));
    }

    /** Same as {@link #isValid(Object)}. */
    public boolean valida(Object data) {
        try {
            parse(data);
            return true;
        } catch (RuntimeException e) {
            return false;
        }
    }

    // =========================== English names (dates:) ===========================

    /** Full months between {@code date} and today (24 months minus 1 day → 23). */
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

    /** {@code true} when the value is a parseable date (null, empty or garbage → false). */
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
     * Lenient multi-format parser (data sources mix formats). Accepts String,
     * java.time and java.util.Date values; throws {@link IllegalArgumentException} for
     * null, empty or unparseable values.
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

        // ISO datetime (yyyy-MM-dd'T'HH:mm:ss...): drop the time part.
        int t = s.indexOf('T');
        if (t < 0) {
            t = s.indexOf('t');
        }
        if (t > 0) {
            s = s.substring(0, t);
        }

        try {
            // .matches() is fully anchored, so dd/MM/yyyy does not collide with dd/MM/yy
            // nor MM/yyyy with dd/MM/yyyy.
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
            // Shape matched but the date is impossible (e.g. 32/13/2024).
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
