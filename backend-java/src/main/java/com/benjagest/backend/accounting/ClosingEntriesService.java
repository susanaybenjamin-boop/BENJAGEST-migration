package com.benjagest.backend.accounting;

import com.benjagest.backend.tenant.TenantContext;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Generador de asientos contables del cierre de ejercicio.
 *
 * <p>Tres asientos clásicos del PGC español (RD 1514/2007):
 *
 * <ol>
 *   <li><b>Regularización</b>: lleva el saldo neto de los grupos 6 (gastos) y
 *       7 (ingresos) a la cuenta 129 (Resultado del ejercicio).
 *       <pre>
 *         Debe   700x (ingresos)  saldo acreedor
 *                       Haber  129              ingresos
 *         Debe   129              gastos
 *                       Haber  600x (gastos)    saldo deudor
 *       </pre>
 *       Resultado: si los ingresos &gt; gastos, 129 queda con saldo acreedor
 *       (beneficio); si gastos &gt; ingresos, 129 queda con saldo deudor
 *       (pérdida).</li>
 *
 *   <li><b>Cierre</b>: pone TODAS las cuentas con saldo a 0.
 *       <pre>
 *         Debe (todas las cuentas con saldo acreedor) por su saldo
 *                       Haber (todas las cuentas con saldo deudor) por su saldo
 *       </pre>
 *       Tras este asiento, ninguna cuenta tiene saldo. La balanza es 0.</li>
 *
 *   <li><b>Apertura</b> (1 de enero siguiente): el inverso del cierre.</li>
 * </ol>
 *
 * <p>Idempotencia: si ya existe un asiento de regularización o cierre para
 * ese fiscal_year_id, el servicio devuelve el existente sin volver a crearlo.
 * Para regenerar, primero se debe anular el asiento (status='VOIDED').
 */
@Service
public class ClosingEntriesService {

    public static final String SRC_REGULARIZATION = "YEAR_CLOSE_REGULARIZATION";
    public static final String SRC_CLOSING = "YEAR_CLOSE_CLOSING";
    public static final String SRC_OPENING = "YEAR_CLOSE_OPENING";

    /**
     * Filtros para quien sume el diario (alias {@code je}). Todos los saldos
     * del programa son ACUMULADOS, así que cierre y apertura son formales: se
     * ven en el Diario pero no suman. La regularización sí cuenta en los saldos
     * (lleva el resultado a la 129), pero no en ingresos/gastos ni en modelos.
     */
    public static final String NOT_CLOSING_OPENING =
            " AND COALESCE(je.source_type, '') NOT IN ('YEAR_CLOSE_CLOSING','YEAR_CLOSE_OPENING') ";
    public static final String NOT_YEAR_CLOSE =
            " AND COALESCE(je.source_type, '') NOT LIKE 'YEAR\\_CLOSE\\_%' ";

    /** Cuenta donde va el resultado del ejercicio (PGC: 129). */
    private static final String RESULT_ACCOUNT_CODE = "129";

    private final JdbcTemplate jdbcTemplate;
    private final TenantContext tenantContext;

    public ClosingEntriesService(JdbcTemplate jdbcTemplate, TenantContext tenantContext) {
        this.jdbcTemplate = jdbcTemplate;
        this.tenantContext = tenantContext;
    }

    /**
     * Devuelve el resumen de saldos que se van a usar para regularizar.
     * Útil para mostrar en UI antes de cerrar. No genera asientos.
     */
    public RegularizationPreview previewRegularization(int periodYear) {
        String companyId = tenantContext.getCurrentCompanyId();
        FiscalYearRef fy = findFiscalYear(companyId, periodYear);

        BigDecimal expenses = sumGroupBalance(companyId, fy, "6"); // Debe - Haber
        BigDecimal incomes = sumGroupBalance(companyId, fy, "7").negate(); // Haber - Debe
        BigDecimal result = incomes.subtract(expenses);

        return new RegularizationPreview(fy.id(), periodYear, expenses, incomes, result);
    }

    /**
     * Genera (si no existe) el asiento de regularización para el ejercicio
     * indicado. Si ya hay uno DRAFT/POSTED, lo devuelve.
     */
    // Sin @Transactional propio: lo abre FiscalYearCloseService.close(), y el
    // cierre va entero o no va.
    public String generateRegularizationEntry(int periodYear, String userId) {
        String companyId = tenantContext.getCurrentCompanyId();
        FiscalYearRef fy = findFiscalYear(companyId, periodYear);

        String existing = findExistingEntry(companyId, fy.id(), SRC_REGULARIZATION);
        if (existing != null) return existing;

        List<AccountBalance> balances = new ArrayList<>(listAccountBalances(companyId, fy, "6"));
        balances.addAll(listAccountBalances(companyId, fy, "7"));
        // Empresa sin gastos ni ingresos: no hay nada que regularizar.
        if (balances.stream().allMatch(b -> b.net().signum() == 0)) return null;

        String acc129 = findAccountByCode(companyId, RESULT_ACCOUNT_CODE);
        if (acc129 == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "No existe la cuenta 129 (Resultado del ejercicio) en el plan contable.");
        }

        String entryId = insertEntry(companyId, fy, fy.endDate(),
                "Regularización ejercicio " + periodYear, SRC_REGULARIZATION, periodYear, userId);

        // Cada cuenta se salda por el lado que toque, sea cual sea su signo
        // (una devolución de compras deja un 6xx acreedor). Antes esas cuentas
        // se saltaban y el asiento no recogía el resultado real.
        BigDecimal net = BigDecimal.ZERO;
        for (AccountBalance ab : balances) {
            insertReversal(entryId, ab, "Cierre " + ab.code());
            net = net.add(ab.net());
        }
        if (net.signum() < 0) {
            insertLine(entryId, acc129, "Beneficio del ejercicio " + periodYear,
                    BigDecimal.ZERO, net.negate());
        } else if (net.signum() > 0) {
            insertLine(entryId, acc129, "Pérdida del ejercicio " + periodYear,
                    net, BigDecimal.ZERO);
        }
        return entryId;
    }

    /**
     * Asiento de cierre (todas las cuentas a 0) el último día del ejercicio y
     * el de apertura, su inverso, el primero del siguiente. Devuelve el id del
     * cierre, o null si no hay saldos.
     */
    public String generateClosingAndOpening(int periodYear, String userId) {
        String companyId = tenantContext.getCurrentCompanyId();
        FiscalYearRef fy = findFiscalYear(companyId, periodYear);
        String existing = findExistingEntry(companyId, fy.id(), SRC_CLOSING);
        if (existing != null) return existing;

        List<AccountBalance> all = listAllAccountBalances(companyId, fy);
        if (all.isEmpty()) return null;
        BigDecimal check = all.stream().map(AccountBalance::net)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        if (check.abs().compareTo(new BigDecimal("0.02")) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "La contabilidad de " + periodYear + " no cuadra por " + check
                            + " €: hay algún asiento descuadrado. Corrígelo antes de cerrar.");
        }

        String closing = insertEntry(companyId, fy, fy.endDate(),
                "Cierre ejercicio " + periodYear, SRC_CLOSING, periodYear, userId);
        FiscalYearRef next = findFiscalYear(companyId, periodYear + 1);
        String opening = insertEntry(companyId, next, next.startDate(),
                "Apertura ejercicio " + (periodYear + 1), SRC_OPENING, periodYear, userId);
        for (AccountBalance ab : all) {
            insertReversal(closing, ab, "Cierre " + ab.code());
            BigDecimal n = ab.net();
            insertLine(opening, ab.accountId(), "Apertura " + ab.code(),
                    n.signum() > 0 ? n : BigDecimal.ZERO,
                    n.signum() < 0 ? n.negate() : BigDecimal.ZERO);
        }
        return closing;
    }

    /**
     * Anula los tres asientos del cierre de ese año al reabrirlo. Sin esto, al
     * volver a cerrar se reutilizaban los viejos, con las cifras de antes.
     */
    public void voidCloseEntries(int periodYear) {
        jdbcTemplate.update("""
                UPDATE journal_entries
                   SET status = 'VOIDED', concept = CONCAT(LEFT(concept, 200), ' [ANULADO — reapertura]')
                 WHERE company_id = ? AND source_id = ? AND status <> 'VOIDED'
                   AND source_type IN ('YEAR_CLOSE_REGULARIZATION','YEAR_CLOSE_CLOSING','YEAR_CLOSE_OPENING')
                """, tenantContext.getCurrentCompanyId(), String.valueOf(periodYear));
    }

    private String insertEntry(String companyId, FiscalYearRef fy, LocalDate date, String concept,
                               String sourceType, int periodYear, String userId) {
        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO journal_entries (
                    id, company_id, fiscal_year_id, entry_number,
                    entry_date, concept, source_type, source_id,
                    status, reviewed, created_by
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'POSTED', TRUE, ?)
                """, id, companyId, fy.id(), nextEntryNumber(companyId, fy.id()),
                Date.valueOf(date), concept, sourceType, String.valueOf(periodYear), userId);
        return id;
    }

    /** Línea que deja la cuenta a cero. */
    private void insertReversal(String entryId, AccountBalance ab, String description) {
        BigDecimal n = ab.net();
        if (n.signum() == 0) return;
        insertLine(entryId, ab.accountId(), description,
                n.signum() < 0 ? n.negate() : BigDecimal.ZERO,
                n.signum() > 0 ? n : BigDecimal.ZERO);
    }

    // ====================================================================
    //  Helpers de consulta
    // ====================================================================

    private FiscalYearRef findFiscalYear(String companyId, int year) {
        List<FiscalYearRef> ids = jdbcTemplate.query("""
                SELECT id, status, start_date, end_date
                  FROM fiscal_years
                 WHERE company_id = ?
                   AND year_number = ?
                 LIMIT 1
                """,
                (rs, n) -> new FiscalYearRef(
                        rs.getString("id"), rs.getString("status"),
                        rs.getDate("start_date").toLocalDate(),
                        rs.getDate("end_date").toLocalDate()),
                companyId, year);
        if (ids.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND,
                    "No existe fiscal_year " + year + " para la empresa.");
        }
        return ids.get(0);
    }

    private String findAccountByCode(String companyId, String code) {
        List<String> ids = jdbcTemplate.query("""
                SELECT id FROM accounting_accounts
                 WHERE company_id = ? AND code = ? AND active = TRUE
                 LIMIT 1
                """, (rs, n) -> rs.getString("id"), companyId, code);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private String findExistingEntry(String companyId, String fiscalYearId, String sourceType) {
        List<String> ids = jdbcTemplate.query("""
                SELECT id FROM journal_entries
                 WHERE company_id = ?
                   AND fiscal_year_id = ?
                   AND source_type = ?
                   AND status != 'VOIDED'
                 LIMIT 1
                """, (rs, n) -> rs.getString("id"),
                companyId, fiscalYearId, sourceType);
        return ids.isEmpty() ? null : ids.get(0);
    }

    private int nextEntryNumber(String companyId, String fiscalYearId) {
        Integer max = jdbcTemplate.queryForObject("""
                SELECT COALESCE(MAX(entry_number), 0)
                  FROM journal_entries
                 WHERE company_id = ? AND fiscal_year_id = ?
                """, Integer.class, companyId, fiscalYearId);
        return (max == null ? 0 : max) + 1;
    }

    /** Saldos por cuenta para un prefijo de código (grupo 6 o 7). */
    private List<AccountBalance> listAccountBalances(String companyId, FiscalYearRef fy, String prefix) {
        return jdbcTemplate.query("""
                SELECT a.id AS account_id, a.code AS code,
                       COALESCE(SUM(l.debit), 0)  AS total_debit,
                       COALESCE(SUM(l.credit), 0) AS total_credit
                  FROM accounting_accounts a
                  JOIN journal_entry_lines l ON l.account_id = a.id
                  JOIN journal_entries je   ON je.id = l.journal_entry_id
                 WHERE a.company_id = ?
                   AND je.fiscal_year_id = ?
                   AND je.status = 'POSTED'
                   AND (je.source_type IS NULL
                        OR je.source_type NOT LIKE 'YEAR_CLOSE%')
                   AND a.code LIKE ?
                 GROUP BY a.id, a.code
                HAVING (COALESCE(SUM(l.debit), 0) <> 0
                     OR COALESCE(SUM(l.credit), 0) <> 0)
                """,
                (rs, n) -> new AccountBalance(
                        rs.getString("account_id"),
                        rs.getString("code"),
                        rs.getBigDecimal("total_debit"),
                        rs.getBigDecimal("total_credit")),
                companyId, fy.id(), prefix + "%");
    }

    /** Saldos acumulados a fin de ejercicio de TODAS las cuentas, ya regularizadas. */
    private List<AccountBalance> listAllAccountBalances(String companyId, FiscalYearRef fy) {
        return jdbcTemplate.query("""
                SELECT a.id AS account_id, a.code AS code,
                       COALESCE(SUM(l.debit), 0)  AS total_debit,
                       COALESCE(SUM(l.credit), 0) AS total_credit
                  FROM accounting_accounts a
                  JOIN journal_entry_lines l ON l.account_id = a.id
                  JOIN journal_entries je   ON je.id = l.journal_entry_id
                 WHERE a.company_id = ?
                   AND je.entry_date <= ?
                   AND je.status = 'POSTED'
                   AND (je.source_type IS NULL
                        OR je.source_type NOT IN ('YEAR_CLOSE_CLOSING','YEAR_CLOSE_OPENING'))
                 GROUP BY a.id, a.code
                HAVING COALESCE(SUM(l.debit), 0) <> COALESCE(SUM(l.credit), 0)
                """,
                (rs, n) -> new AccountBalance(
                        rs.getString("account_id"),
                        rs.getString("code"),
                        rs.getBigDecimal("total_debit"),
                        rs.getBigDecimal("total_credit")),
                companyId, Date.valueOf(fy.endDate()));
    }

    private BigDecimal sumGroupBalance(String companyId, FiscalYearRef fy, String prefix) {
        BigDecimal v = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(l.debit), 0) - COALESCE(SUM(l.credit), 0)
                  FROM journal_entry_lines l
                  JOIN journal_entries je   ON je.id = l.journal_entry_id
                  JOIN accounting_accounts a ON a.id = l.account_id
                 WHERE a.company_id = ?
                   AND je.fiscal_year_id = ?
                   AND je.status = 'POSTED'
                   AND (je.source_type IS NULL
                        OR je.source_type NOT LIKE 'YEAR_CLOSE%')
                   AND a.code LIKE ?
                """, BigDecimal.class, companyId, fy.id(), prefix + "%");
        return v == null ? BigDecimal.ZERO : v;
    }

    private void insertLine(String entryId, String accountId, String description,
                              BigDecimal debit, BigDecimal credit) {
        jdbcTemplate.update("""
                INSERT INTO journal_entry_lines (
                    id, journal_entry_id, account_id, description,
                    debit, credit
                ) VALUES (?, ?, ?, ?, ?, ?)
                """,
                UUID.randomUUID().toString(), entryId, accountId,
                description, debit, credit);
    }

    // ====================================================================
    //  DTOs públicos
    // ====================================================================

    public record RegularizationPreview(
            String fiscalYearId,
            int periodYear,
            BigDecimal expensesTotal,
            BigDecimal incomesTotal,
            BigDecimal resultAmount
    ) {}

    private record FiscalYearRef(String id, String status, LocalDate startDate, LocalDate endDate) {}

    private record AccountBalance(String accountId, String code, BigDecimal debit, BigDecimal credit) {
        /** Debe − haber. */
        BigDecimal net() { return debit.subtract(credit); }
    }

    /** Sentinel — placeholder para futuras métricas. */
    @SuppressWarnings("unused")
    private static Map<String, Object> _sentinel() { return Map.of(); }

    /** Sentinel — futuras listas de detalle. */
    @SuppressWarnings("unused")
    private static List<Object> _sentinelList() { return new ArrayList<>(); }
}
