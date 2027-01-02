package com.benjagest.backend.params;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.web.server.ResponseStatusException;

/**
 * PAR — Lectura de los valores fiscales que cambian cada año (V186). Siempre
 * devuelve la fila del año pedido o la del último año anterior; si no hay
 * ninguna, falla con un mensaje claro en vez de calcular con un cero.
 *
 * <p>No es un bean: quien lo necesita lo crea con su {@link JdbcTemplate}.
 */
public final class TaxYearParams {

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final JdbcTemplate jdbc;

    public TaxYearParams(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    // ---------------------------------------------------------------- 130

    /** Reglas del 130 ya resueltas para un trimestre: porcentajes en %, tope en euros. */
    public record Rules130(BigDecimal hardExpensePct, BigDecimal hardExpenseCap, BigDecimal rate) {}

    /** Reglas aplicables a una empresa y por qué le toca ese tipo. */
    public record Applied130(Rules130 rules, BigDecimal generalRate, BigDecimal reducedRate,
                             BigDecimal turnoverLimit, int turnoverYear, BigDecimal turnover) {
        public Applied130 withRate(BigDecimal rate) {
            return new Applied130(new Rules130(rules.hardExpensePct(), rules.hardExpenseCap(), rate),
                    generalRate, reducedRate, turnoverLimit, turnoverYear, turnover);
        }
    }

    /**
     * Reglas del 130 de una empresa. El tipo reducido (LIRPF art. 101.11) mira la
     * cifra de negocios del último ejercicio ya declarado antes del 1T, que es el
     * de <b>dos años antes</b>; sin actividad en ese año también se aplica.
     */
    public Applied130 model130(String companyId, int year, int quarter) {
        int turnoverYear = year - 2;
        return one("tax_model130_params", year, (rs, n) -> {
            boolean q4 = quarter == 4;
            BigDecimal general = rs.getBigDecimal("rate");
            BigDecimal reduced = rs.getBigDecimal("reduced_rate");
            BigDecimal limit = rs.getBigDecimal("reduced_turnover_limit");
            BigDecimal turnover = limit.signum() > 0 ? turnover(companyId, turnoverYear) : BigDecimal.ZERO;
            BigDecimal rate = limit.signum() > 0 && turnover.compareTo(limit) < 0 ? reduced : general;
            return new Applied130(
                    new Rules130(rs.getBigDecimal(q4 ? "q4_hard_expense_pct" : "hard_expense_pct"),
                            rs.getBigDecimal(q4 ? "q4_hard_expense_cap" : "hard_expense_cap"), rate),
                    general, reduced, limit, turnoverYear, turnover);
        });
    }

    // --------------------------------------------------------- Sociedades

    public record Corporate(BigDecimal generalRate, BigDecimal microTurnoverLimit,
                            BigDecimal microFirstBand, BigDecimal microFirstRate,
                            BigDecimal microRestRate, BigDecimal smallTurnoverLimit,
                            BigDecimal smallRate) {

        /** Cuota estimada sobre un beneficio, según la cifra de negocios del año anterior. */
        public BigDecimal tax(BigDecimal profit, BigDecimal turnover) {
            if (profit == null || profit.signum() <= 0) return BigDecimal.ZERO;
            if (turnover.compareTo(microTurnoverLimit) < 0) {
                BigDecimal first = profit.min(microFirstBand);
                return pct(first, microFirstRate).add(pct(profit.subtract(first), microRestRate));
            }
            return pct(profit, turnover.compareTo(smallTurnoverLimit) < 0 ? smallRate : generalRate);
        }
    }

    public Corporate corporate(int year) {
        return one("tax_corporate_params", year, (rs, n) -> new Corporate(
                rs.getBigDecimal("general_rate"), rs.getBigDecimal("micro_turnover_limit"),
                rs.getBigDecimal("micro_first_band"), rs.getBigDecimal("micro_first_rate"),
                rs.getBigDecimal("micro_rest_rate"), rs.getBigDecimal("small_turnover_limit"),
                rs.getBigDecimal("small_rate")));
    }

    /** Sociedades estimado de un año. Sin ventas el año anterior se usan las del propio año. */
    public BigDecimal corporateTax(String companyId, int year, BigDecimal profit) {
        BigDecimal turnover = turnover(companyId, year - 1);
        if (turnover.signum() <= 0) turnover = turnover(companyId, year);
        return corporate(year).tax(profit, turnover);
    }

    // -------------------------------------------------------------- Otros

    public BigDecimal threshold347(int year) {
        return one("tax_other_params", year, (rs, n) -> rs.getBigDecimal("m347_threshold"));
    }

    public BigDecimal simplifiedInvoiceLimit(int year) {
        return one("tax_other_params", year, (rs, n) -> rs.getBigDecimal("simplified_invoice_limit"));
    }

    public BigDecimal arrearsIrpfRate(int year) {
        return one("tax_other_params", year, (rs, n) -> rs.getBigDecimal("arrears_irpf_rate"));
    }

    /** Gastos genéricos que se restan al rendimiento de un autónomo (LGSS art. 308), en %. */
    public BigDecimal retaGenericPct(int year, boolean corporate) {
        return one("tax_other_params", year, (rs, n) ->
                rs.getBigDecimal(corporate ? "reta_generic_corporate_pct" : "reta_generic_pct"));
    }

    /**
     * Cifra de negocios de un año: la mayor entre facturas emitidas y ventas del
     * diario, porque hay empresas que solo llevan una de las dos cosas aquí.
     */
    private BigDecimal turnover(String companyId, int year) {
        BigDecimal invoices = jdbc.queryForObject("""
                SELECT COALESCE(SUM(subtotal), 0) FROM sales_invoices
                 WHERE company_id = ? AND YEAR(invoice_date) = ?
                   AND status IN ('VALIDATED', 'PAID', 'PARTIAL', 'OVERDUE')
                """, BigDecimal.class, companyId, year);
        BigDecimal journal = jdbc.queryForObject("""
                SELECT COALESCE(SUM(l.credit - l.debit), 0)
                  FROM journal_entry_lines l
                  JOIN journal_entries e ON e.id = l.journal_entry_id
                  JOIN accounting_accounts a ON a.id = l.account_id
                 WHERE e.company_id = ? AND e.status = 'POSTED' AND a.code LIKE '70%'
                   AND COALESCE(e.source_type, '') NOT LIKE 'YEAR_CLOSE%'
                   AND YEAR(e.entry_date) = ?
                """, BigDecimal.class, companyId, year);
        return invoices.max(journal);
    }

    private <T> T one(String table, int year, RowMapper<T> mapper) {
        List<T> rows = jdbc.query("SELECT * FROM " + table
                + " WHERE year <= ? ORDER BY year DESC LIMIT 1", mapper, year);
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "Faltan valores fiscales para " + year + ". Revísalos en Parámetros por año.");
        }
        return rows.get(0);
    }

    private static BigDecimal pct(BigDecimal base, BigDecimal percent) {
        return base.multiply(percent).divide(HUNDRED, 2, RoundingMode.HALF_UP);
    }
}
