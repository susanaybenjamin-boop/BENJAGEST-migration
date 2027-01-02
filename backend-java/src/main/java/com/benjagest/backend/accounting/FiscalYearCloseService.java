package com.benjagest.backend.accounting;

import com.benjagest.backend.auth.CurrentUserService;
import com.benjagest.backend.auth.RequiresRole;
import com.benjagest.backend.modules.RequiresModule;
import com.benjagest.backend.tenant.TenantContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Cierre de ejercicio fiscal. Estado simple: OPEN → PRE_CLOSE → CLOSED.
 *
 * - precalculate(year): suma ingresos (sales_invoices VALIDATED del año
 *   ventana) y gastos estimados (suma payslips + amortizaciones). Es una
 *   estimacion; el cierre real lo finaliza el operador revisando.
 * - close(year, manualValues): persiste resultado, IS estimado, aplicacion
 *   de resultado a reservas/dividendos. Marca como CLOSED.
 * - reopen(year): permite reabrir si OWNER lo decide (audit).
 *
 * Genera regularización, cierre y apertura del año siguiente; reabrir los anula.
 */
@Service
public class FiscalYearCloseService {

    private final JdbcTemplate jdbcTemplate;
    private final TenantContext tenantContext;
    private final CurrentUserService currentUserService;
    private final ClosingEntriesService closingEntries;
    private final com.benjagest.backend.audit.AuditService auditService;
    private final FiscalYearRolloverService fiscalYears;
    private final com.benjagest.backend.aeat.TaxRegimeResolver taxRegimes;

    public FiscalYearCloseService(JdbcTemplate jdbcTemplate,
                                   TenantContext tenantContext,
                                   CurrentUserService currentUserService,
                                   ClosingEntriesService closingEntries,
                                   com.benjagest.backend.audit.AuditService auditService,
                                   FiscalYearRolloverService fiscalYears,
                                   com.benjagest.backend.aeat.TaxRegimeResolver taxRegimes) {
        this.jdbcTemplate = jdbcTemplate;
        this.tenantContext = tenantContext;
        this.currentUserService = currentUserService;
        this.closingEntries = closingEntries;
        this.auditService = auditService;
        this.fiscalYears = fiscalYears;
        this.taxRegimes = taxRegimes;
    }

    public List<CloseView> list() {
        return jdbcTemplate.query("""
                SELECT id, period_year, status,
                       income_total, expense_total, result_amount,
                       tax_amount, result_after_tax,
                       reserves_allocation, dividends_allocation,
                       accumulated_losses_allocation,
                       closed_at, closed_by, reopened_at, reopened_by,
                       notes, created_at, updated_at
                  FROM fiscal_year_closes
                 WHERE company_id = ?
                 ORDER BY period_year DESC
                """, this::mapView, tenantContext.getCurrentCompanyId());
    }

    public CloseView get(int year) {
        return jdbcTemplate.query("""
                SELECT id, period_year, status,
                       income_total, expense_total, result_amount,
                       tax_amount, result_after_tax,
                       reserves_allocation, dividends_allocation,
                       accumulated_losses_allocation,
                       closed_at, closed_by, reopened_at, reopened_by,
                       notes, created_at, updated_at
                  FROM fiscal_year_closes
                 WHERE company_id = ? AND period_year = ?
                """, this::mapView, tenantContext.getCurrentCompanyId(), year)
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "No hay cierre para " + year));
    }

    @Transactional
    public CloseView precalculate(int year) {
        Figures fig = figures(year);
        BigDecimal income = fig.income(), expenses = fig.expenses(), result = fig.result();
        BigDecimal estimatedTax = fig.tax(), afterTax = result.subtract(fig.tax());

        Integer existing = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM fiscal_year_closes
                 WHERE company_id = ? AND period_year = ?
                """, Integer.class, tenantContext.getCurrentCompanyId(), year);

        if (existing != null && existing > 0) {
            jdbcTemplate.update("""
                    UPDATE fiscal_year_closes
                       SET income_total = ?, expense_total = ?, result_amount = ?,
                           tax_amount = ?, result_after_tax = ?,
                           status = CASE WHEN status = 'CLOSED' THEN 'CLOSED'
                                          ELSE 'PRE_CLOSE' END
                     WHERE company_id = ? AND period_year = ?
                    """,
                    income, expenses, result, estimatedTax, afterTax,
                    tenantContext.getCurrentCompanyId(), year);
        } else {
            jdbcTemplate.update("""
                    INSERT INTO fiscal_year_closes (
                        id, company_id, period_year, status,
                        income_total, expense_total, result_amount,
                        tax_amount, result_after_tax
                    ) VALUES (?, ?, ?, 'PRE_CLOSE', ?, ?, ?, ?, ?)
                    """,
                    UUID.randomUUID().toString(),
                    tenantContext.getCurrentCompanyId(), year,
                    income, expenses, result, estimatedTax, afterTax);
        }
        return get(year);
    }

    @Transactional
    public CloseView close(int year, CloseRequest req) {
        CloseView current = get(year);
        if ("CLOSED".equals(current.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El ejercicio ya está cerrado");
        }
        requireClosable(year);
        // Lo que se cierra tiene que ser lo que el usuario ha visto.
        if (current.resultAmount() == null
                || figures(year).result().subtract(current.resultAmount()).abs()
                        .compareTo(new BigDecimal("0.01")) > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Las cifras de " + year + " han cambiado desde el precálculo. "
                            + "Pulsa Precalcular otra vez y revisa el resultado.");
        }
        BigDecimal reserves = req.reservesAllocation() == null ? BigDecimal.ZERO : req.reservesAllocation();
        BigDecimal divs = req.dividendsAllocation() == null ? BigDecimal.ZERO : req.dividendsAllocation();
        BigDecimal losses = req.accumulatedLossesAllocation() == null ? BigDecimal.ZERO : req.accumulatedLossesAllocation();
        BigDecimal after = current.resultAfterTax() == null ? BigDecimal.ZERO : current.resultAfterTax();
        // Reparto a reservas o dividendos solo tiene sentido si paga Sociedades:
        // el resultado de un autónomo es suyo, no hay nada que repartir.
        boolean corporate = paysCorporateTax();
        if (!corporate) {
            reserves = divs = losses = BigDecimal.ZERO;
            jdbcTemplate.update("""
                    UPDATE fiscal_year_closes SET tax_amount = 0, result_after_tax = result_amount
                     WHERE company_id = ? AND period_year = ?
                    """, tenantContext.getCurrentCompanyId(), year);
        }
        BigDecimal totalAlloc = reserves.add(divs).add(losses);
        if (corporate && after.subtract(totalAlloc).abs().compareTo(new BigDecimal("0.01")) > 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La suma de aplicaciones (" + totalAlloc + ") debe coincidir con el resultado tras IS ("
                            + after + ")");
        }

        String userId;
        try { userId = currentUserService.require().userId(); }
        catch (Exception ex) { userId = null; }

        // Todo en esta transacción: si un asiento falla, no se cierra nada.
        fiscalYears.ensureYear(tenantContext.getCurrentCompanyId(), year + 1);
        String regEntryId = closingEntries.generateRegularizationEntry(year, userId);
        String closeEntryId = closingEntries.generateClosingAndOpening(year, userId);

        jdbcTemplate.update("""
                UPDATE fiscal_year_closes
                   SET status = 'CLOSED',
                       reserves_allocation = ?, dividends_allocation = ?,
                       accumulated_losses_allocation = ?,
                       notes = ?,
                       regularization_entry_id = ?, closing_entry_id = ?,
                       closed_at = CURRENT_TIMESTAMP, closed_by = ?
                 WHERE company_id = ? AND period_year = ?
                """,
                reserves, divs, losses, blank(req.notes()),
                regEntryId, closeEntryId, userId,
                tenantContext.getCurrentCompanyId(), year);

        // Sincronizar fiscal_years.status = CLOSED si existe la fila.
        jdbcTemplate.update("""
                UPDATE fiscal_years
                   SET status = 'CLOSED'
                 WHERE company_id = ? AND year_number = ?
                """, tenantContext.getCurrentCompanyId(), year);

        // LOCK (2026-07-07): quién y cuándo cerró, en la auditoría.
        auditService.recordFiscalYearClosed(userId,
                tenantContext.getCurrentCompanyId(), year);

        return get(year);
    }

    @Transactional
    public CloseView reopen(int year, String reason) {
        CloseView current = get(year);
        if (!"CLOSED".equals(current.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "El ejercicio no está cerrado");
        }
        if ("CLOSED".equals(yearStatus(year + 1))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "El ejercicio " + (year + 1) + " también está cerrado. Reabre antes ese.");
        }
        String userId;
        try { userId = currentUserService.require().userId(); }
        catch (Exception ex) { userId = null; }
        String newNotes = (current.notes() == null ? "" : current.notes() + "\n")
                + "[REABIERTO " + Instant.now() + "] " + (reason == null ? "" : reason);
        jdbcTemplate.update("""
                UPDATE fiscal_year_closes
                   SET status = 'REOPENED',
                       reopened_at = CURRENT_TIMESTAMP, reopened_by = ?,
                       notes = ?
                 WHERE company_id = ? AND period_year = ?
                """, userId, newNotes, tenantContext.getCurrentCompanyId(), year);

        // LOCK (2026-07-07): reabrir de verdad. close() marca
        // fiscal_years.status='CLOSED' (que es lo que mira
        // FiscalYearGuardService), pero reopen no lo devolvía a OPEN →
        // tras reabrir, TODO seguía bloqueado con 409. Estado
        // inconsistente detectado en la auditoría integral 2026-07-07.
        jdbcTemplate.update("""
                UPDATE fiscal_years
                   SET status = 'OPEN'
                 WHERE company_id = ? AND year_number = ?
                """, tenantContext.getCurrentCompanyId(), year);

        closingEntries.voidCloseEntries(year);

        auditService.recordFiscalYearReopened(userId,
                tenantContext.getCurrentCompanyId(), year, reason);

        return get(year);
    }

    /** Motivos por los que cerrar ahora dejaría los libros mal. */
    private void requireClosable(int year) {
        String companyId = tenantContext.getCurrentCompanyId();
        if (year >= java.time.LocalDate.now().getYear()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "El ejercicio " + year + " todavía no ha terminado.");
        }
        if (yearStatus(year) == null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "No hay contabilidad del ejercicio " + year + " en esta empresa.");
        }
        Integer drafts = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM journal_entries
                 WHERE company_id = ? AND status = 'DRAFT' AND YEAR(entry_date) = ?
                """, Integer.class, companyId, year);
        if (drafts != null && drafts > 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Quedan " + drafts + " asientos de " + year + " por validar. "
                            + "Valídalos o bórralos antes de cerrar: si no, quedarían fuera.");
        }
        Integer previous = jdbcTemplate.queryForObject("""
                SELECT MIN(f.year_number) FROM fiscal_years f
                 WHERE f.company_id = ? AND f.year_number < ? AND f.status <> 'CLOSED'
                   AND EXISTS (SELECT 1 FROM journal_entries je
                                WHERE je.fiscal_year_id = f.id AND je.status = 'POSTED')
                """, Integer.class, companyId, year);
        if (previous != null) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "El ejercicio " + previous + " sigue abierto. Ciérralo antes que " + year + ".");
        }
    }

    private String yearStatus(int year) {
        return jdbcTemplate.query("""
                SELECT status FROM fiscal_years WHERE company_id = ? AND year_number = ? LIMIT 1
                """, rs -> rs.next() ? rs.getString("status") : null,
                tenantContext.getCurrentCompanyId(), year);
    }

    private record Figures(BigDecimal income, BigDecimal expenses, BigDecimal result, BigDecimal tax) {}

    /**
     * Ingresos y gastos del año. Salen del DIARIO, que es lo que se cierra; las
     * facturas solo se usan si la empresa no lleva contabilidad aquí. Antes los
     * ingresos se sumaban con IVA y los gastos ignoraban las facturas de compra.
     */
    private Figures figures(int year) {
        BigDecimal income = BigDecimal.ZERO;
        BigDecimal expenses = BigDecimal.ZERO;
        if (yearStatus(year) != null) {
            ClosingEntriesService.RegularizationPreview p = closingEntries.previewRegularization(year);
            income = p.incomesTotal();
            expenses = p.expensesTotal();
        }
        if (income.signum() == 0 && expenses.signum() == 0) {
            income = sum("""
                    SELECT SUM(subtotal) FROM sales_invoices
                     WHERE company_id = ? AND YEAR(invoice_date) = ?
                       AND status IN ('VALIDATED', 'PAID', 'PARTIAL', 'OVERDUE')
                    """, year);
            expenses = sum("""
                    SELECT SUM(base_amount) FROM purchase_invoices
                     WHERE company_id = ? AND YEAR(invoice_date) = ? AND status = 'POSTED'
                    """, year)
                    .add(sum("SELECT SUM(gross_amount) FROM payslips WHERE company_id = ? AND period_year = ?", year))
                    .add(sum("SELECT SUM(depreciation_amount) FROM fixed_asset_depreciations "
                            + "WHERE company_id = ? AND period_year = ?", year));
        }
        BigDecimal result = income.subtract(expenses);
        BigDecimal tax = paysCorporateTax() && result.signum() > 0
                ? new com.benjagest.backend.params.TaxYearParams(jdbcTemplate)
                        .corporateTax(tenantContext.getCurrentCompanyId(), year, result)
                : BigDecimal.ZERO;
        return new Figures(income, expenses, result, tax);
    }

    /** El Impuesto de Sociedades no existe para un autónomo ni para una
     *  comunidad de bienes. Con la ficha vacía se supone que sí. */
    private boolean paysCorporateTax() {
        var regime = taxRegimes.resolve(tenantContext.getCurrentCompanyId());
        return regime == com.benjagest.backend.aeat.TaxRegimeResolver.Regime.SOCIEDAD
                || regime == com.benjagest.backend.aeat.TaxRegimeResolver.Regime.DESCONOCIDO;
    }

    private BigDecimal sum(String sql, int year) {
        BigDecimal v = jdbcTemplate.queryForObject(sql, BigDecimal.class,
                tenantContext.getCurrentCompanyId(), year);
        return v == null ? BigDecimal.ZERO : v;
    }

    private CloseView mapView(ResultSet rs, int rowNum) throws SQLException {
        Timestamp cl = rs.getTimestamp("closed_at");
        Timestamp rp = rs.getTimestamp("reopened_at");
        Timestamp ca = rs.getTimestamp("created_at");
        Timestamp ua = rs.getTimestamp("updated_at");
        return new CloseView(
                rs.getString("id"), rs.getInt("period_year"), rs.getString("status"),
                rs.getBigDecimal("income_total"),
                rs.getBigDecimal("expense_total"),
                rs.getBigDecimal("result_amount"),
                rs.getBigDecimal("tax_amount"),
                rs.getBigDecimal("result_after_tax"),
                rs.getBigDecimal("reserves_allocation"),
                rs.getBigDecimal("dividends_allocation"),
                rs.getBigDecimal("accumulated_losses_allocation"),
                cl == null ? null : cl.toInstant(),
                rs.getString("closed_by"),
                rp == null ? null : rp.toInstant(),
                rs.getString("reopened_by"),
                rs.getString("notes"),
                ca == null ? null : ca.toInstant(),
                ua == null ? null : ua.toInstant(),
                paysCorporateTax()
        );
    }

    private String blank(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    public record CloseView(
            String id, int periodYear, String status,
            BigDecimal incomeTotal, BigDecimal expenseTotal, BigDecimal resultAmount,
            BigDecimal taxAmount, BigDecimal resultAfterTax,
            BigDecimal reservesAllocation, BigDecimal dividendsAllocation,
            BigDecimal accumulatedLossesAllocation,
            Instant closedAt, String closedBy,
            Instant reopenedAt, String reopenedBy,
            String notes, Instant createdAt, Instant updatedAt,
            boolean corporateTax
    ) {}

    public record CloseRequest(
            BigDecimal reservesAllocation,
            BigDecimal dividendsAllocation,
            BigDecimal accumulatedLossesAllocation,
            String notes
    ) {}

    public record ReopenRequest(String reason) {}

    @RestController
    @RequestMapping("/api/accounting/year-close")
    @RequiresModule("accounting")
    @RequiresRole({"OWNER", "ADMIN", "ACCOUNTANT", "EMPLOYEE"})
    public static class FiscalYearCloseController {
        private final FiscalYearCloseService service;
        private final ClosingEntriesService closingEntries;
        public FiscalYearCloseController(FiscalYearCloseService service,
                                          ClosingEntriesService closingEntries) {
            this.service = service;
            this.closingEntries = closingEntries;
        }

        @GetMapping
        public List<CloseView> list() { return service.list(); }

        @GetMapping("/{year}")
        public CloseView get(@PathVariable("year") int year) { return service.get(year); }

        @PostMapping("/{year}/precalculate")
        public CloseView precalculate(@PathVariable("year") int year) {
            return service.precalculate(year);
        }

        // LOCK (2026-07-07): cerrar/reabrir un ejercicio cambia qué puede
        // tocarse en la contabilidad de todo un año — no es operativa
        // diaria. Cerrar queda para quien lleva los libros; reabrir un
        // cierre definitivo, SOLO el OWNER (mismo criterio que el javadoc
        // de FiscalYearGuardService). Antes cualquier EMPLOYEE podía
        // reabrir, tocar y volver a cerrar sin dejar rastro.
        @PutMapping("/{year}/close")
        @RequiresRole({"OWNER", "ADMIN", "ACCOUNTANT"})
        public CloseView close(@PathVariable("year") int year, @RequestBody CloseRequest req) {
            return service.close(year, req);
        }

        @PutMapping("/{year}/reopen")
        @RequiresRole({"OWNER"})
        public CloseView reopen(@PathVariable("year") int year, @RequestBody ReopenRequest req) {
            return service.reopen(year, req == null ? null : req.reason());
        }

        /**
         * Vista previa de la regularización contable (6x/7x → 129).
         * Devuelve totales de gastos, ingresos y diferencia (resultado)
         * sin crear ningún asiento. Útil para mostrar en UI antes de
         * confirmar el cierre.
         */
        @GetMapping("/{year}/preview-regularization")
        public ClosingEntriesService.RegularizationPreview previewRegularization(
                @PathVariable("year") int year) {
            return closingEntries.previewRegularization(year);
        }
    }
}
