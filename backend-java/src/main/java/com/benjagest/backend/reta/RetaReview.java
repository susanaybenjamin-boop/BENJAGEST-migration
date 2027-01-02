package com.benjagest.backend.reta;

import com.benjagest.backend.aeat.TaxRegimeResolver;
import com.benjagest.backend.params.TaxYearParams;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * RETA-3 — Con qué rendimiento se compara la base de un autónomo.
 *
 * <p>Rendimiento computable (LGSS art. 308.1.c): beneficio + cuotas de autónomo
 * pagadas − gastos genéricos (7 %, o 3 % si es societario). Se pasa a un año
 * entero según los meses que cubre, porque lo ganado hasta hoy no es lo del año:
 * <ul>
 *   <li>Año terminado: el real.</li>
 *   <li>Año en curso con 3 meses completos o más: previsión con esos meses.</li>
 *   <li>Año en curso con menos: el año anterior; si no hay, lo previsto en la ficha.</li>
 * </ul>
 * El beneficio de una sociedad o comunidad de bienes no es el rendimiento de su
 * autónomo: ahí solo vale lo previsto en su ficha.
 */
final class RetaReview {

    static final int MIN_MONTHS = 3;

    enum Basis { REAL, FORECAST, PREVIOUS_YEAR, EXPECTED, NONE }

    /** Meses que cubre el cálculo; {@code months} = 0 si no hay periodo útil. */
    record Period(Basis basis, LocalDate from, LocalDate to, int months) {}

    /** {@code annual} es el rendimiento computable llevado a 12 meses. */
    record Income(Basis basis, int year, int months, BigDecimal profit, BigDecimal quotas,
                  BigDecimal genericPct, BigDecimal annual) {}

    private final JdbcTemplate jdbc;
    private final TaxYearParams params;

    RetaReview(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.params = new TaxYearParams(jdbc);
    }

    /** PURO — (beneficio + cuotas) menos los gastos genéricos. */
    static BigDecimal computable(BigDecimal profit, BigDecimal quotas, BigDecimal genericPct) {
        BigDecimal gross = profit.add(quotas);
        // Con pérdidas no hay gastos genéricos que restar.
        if (gross.signum() <= 0) return gross.setScale(2, RoundingMode.HALF_UP);
        return gross.multiply(BigDecimal.valueOf(100).subtract(genericPct))
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    /**
     * PURO — Periodo con el que se revisa {@code year}. {@code dataStart} es el
     * primer mes con contabilidad: lo anterior no son meses sin ganar, son meses
     * que no están en el programa.
     */
    static Period period(int year, LocalDate today, LocalDate dataStart, LocalDate retaStart) {
        if (dataStart == null) return new Period(Basis.NONE, null, null, 0);
        if (year < today.getYear()) {
            return slice(Basis.REAL, year, LocalDate.of(year, 12, 31), dataStart, retaStart);
        }
        LocalDate lastFullMonth = YearMonth.from(today).minusMonths(1).atEndOfMonth();
        if (lastFullMonth.getYear() == year) {
            Period p = slice(Basis.FORECAST, year, lastFullMonth, dataStart, retaStart);
            if (p.months() >= MIN_MONTHS) return p;
        }
        Period p = slice(Basis.PREVIOUS_YEAR, year - 1, LocalDate.of(year - 1, 12, 31), dataStart, retaStart);
        return p.months() >= MIN_MONTHS ? p : new Period(Basis.NONE, null, null, 0);
    }

    private static Period slice(Basis basis, int year, LocalDate to, LocalDate dataStart, LocalDate retaStart) {
        LocalDate from = LocalDate.of(year, 1, 1);
        if (dataStart.isAfter(from)) from = dataStart.withDayOfMonth(1);
        if (retaStart != null && retaStart.isAfter(from)) from = retaStart.withDayOfMonth(1);
        if (from.isAfter(to)) return new Period(Basis.NONE, null, null, 0);
        return new Period(basis, from, to,
                (int) ChronoUnit.MONTHS.between(YearMonth.from(from), YearMonth.from(to)) + 1);
    }

    /** Rendimiento de un perfil para revisar {@code year}. */
    Income income(String companyId, Map<String, Object> profile, boolean companyIsTheSelfEmployed,
                  int year, LocalDate today) {
        if (companyIsTheSelfEmployed) {
            LocalDate start = toDate(profile.get("reta_start_date"));
            Period p = period(year, today, firstEntry(companyId), start);
            if (p.months() > 0) {
                BigDecimal profit = group(companyId, p, "7", true).subtract(group(companyId, p, "6", false));
                BigDecimal quotas = quotas(companyId, p, (BigDecimal) profile.get("current_quota"));
                BigDecimal pct = params.retaGenericPct(p.from().getYear(), false);
                BigDecimal annual = computable(profit, quotas, pct).multiply(BigDecimal.valueOf(12))
                        .divide(BigDecimal.valueOf(p.months()), 2, RoundingMode.HALF_UP);
                return new Income(p.basis(), p.from().getYear(), p.months(), profit, quotas, pct, annual);
            }
        }
        BigDecimal expected = (BigDecimal) profile.get("expected_net_income");
        return new Income(expected == null ? Basis.NONE : Basis.EXPECTED, year, 0, null, null, null, expected);
    }

    /**
     * ¿El beneficio de la empresa es el rendimiento de este perfil? Solo si la
     * empresa es una persona física; con varios perfiles, el que lleva su NIF.
     */
    boolean companyIsTheSelfEmployed(String companyId, Map<String, Object> profile, int profiles) {
        var regime = new TaxRegimeResolver(jdbc).resolve(companyId);
        if (regime == TaxRegimeResolver.Regime.SOCIEDAD
                || regime == TaxRegimeResolver.Regime.ATRIBUCION) return false;
        if (profiles == 1) return true;
        String own = jdbc.query("SELECT tax_identifier FROM companies WHERE id = ?",
                rs -> rs.next() ? rs.getString(1) : null, companyId);
        Object nif = profile.get("tax_identifier");
        return own != null && nif != null && own.trim().equalsIgnoreCase(nif.toString().trim());
    }

    /** Base que tenía en ese año: la del último cambio hasta su 31 de diciembre. */
    BigDecimal baseOf(Map<String, Object> profile, int year, LocalDate today) {
        if (year < today.getYear()) {
            List<BigDecimal> past = jdbc.queryForList("""
                    SELECT new_base FROM reta_base_changes
                     WHERE profile_id = ? AND effective_date <= ?
                     ORDER BY effective_date DESC, created_at DESC LIMIT 1
                    """, BigDecimal.class, profile.get("id"), Date.valueOf(LocalDate.of(year, 12, 31)));
            if (!past.isEmpty()) return past.get(0);
        }
        return (BigDecimal) profile.get("current_base");
    }

    private LocalDate firstEntry(String companyId) {
        return toDate(jdbc.queryForObject("""
                SELECT MIN(e.entry_date)
                  FROM journal_entries e
                  JOIN journal_entry_lines l ON l.journal_entry_id = e.id
                  JOIN accounting_accounts a ON a.id = l.account_id
                 WHERE e.company_id = ? AND e.status = 'POSTED'
                   AND (a.code LIKE '6%' OR a.code LIKE '7%')
                   AND COALESCE(e.source_type, '') NOT LIKE 'YEAR_CLOSE%'
                """, Date.class, companyId));
    }

    private BigDecimal group(String companyId, Period p, String prefix, boolean credit) {
        return sum(companyId, p, prefix, "", credit ? "l.credit - l.debit" : "l.debit - l.credit");
    }

    /**
     * Cuotas de autónomo del periodo: la 642 que no viene de nóminas. Si hay
     * plantilla, la 642 puede llevar también sus seguros sociales importados, así
     * que no se suma más que la cuota de la ficha por los meses.
     */
    private BigDecimal quotas(String companyId, Period p, BigDecimal monthlyQuota) {
        BigDecimal booked = sum(companyId, p, "642",
                " AND COALESCE(e.source_type, '') NOT LIKE 'PAYSLIP%'", "l.debit - l.credit")
                .max(BigDecimal.ZERO);
        Integer staff = jdbc.queryForObject(
                "SELECT COUNT(*) FROM employment_contracts WHERE company_id = ?", Integer.class, companyId);
        if (staff == null || staff == 0) return booked;
        BigDecimal cap = monthlyQuota == null ? BigDecimal.ZERO
                : monthlyQuota.multiply(BigDecimal.valueOf(p.months()));
        return booked.min(cap);
    }

    private BigDecimal sum(String companyId, Period p, String prefix, String extra, String amount) {
        return jdbc.queryForObject("SELECT COALESCE(SUM(" + amount + "), 0)"
                + "  FROM journal_entry_lines l"
                + "  JOIN journal_entries e ON e.id = l.journal_entry_id"
                + "  JOIN accounting_accounts a ON a.id = l.account_id"
                + " WHERE e.company_id = ? AND e.status = 'POSTED'"
                + "   AND e.entry_date BETWEEN ? AND ? AND a.code LIKE ?"
                + "   AND COALESCE(e.source_type, '') NOT LIKE 'YEAR_CLOSE%'" + extra,
                BigDecimal.class, companyId, Date.valueOf(p.from()), Date.valueOf(p.to()), prefix + "%");
    }

    private static LocalDate toDate(Object d) {
        return d instanceof Date sql ? sql.toLocalDate() : d instanceof LocalDate l ? l : null;
    }
}
