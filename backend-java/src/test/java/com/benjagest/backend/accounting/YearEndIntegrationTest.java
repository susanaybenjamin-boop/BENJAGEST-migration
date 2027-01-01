package com.benjagest.backend.accounting;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

import ch.vorburger.mariadb4j.DB;
import ch.vorburger.mariadb4j.DBConfigurationBuilder;
import com.benjagest.backend.aeat.TaxRegimeResolver;
import com.benjagest.backend.audit.AuditService;
import com.benjagest.backend.auth.CurrentUserService;
import com.benjagest.backend.tenant.TenantContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

/** ANIO-NUEVO: cierre, apertura, reapertura y ejercicio automático con MariaDB real. */
class YearEndIntegrationTest {

    private static final int Y = LocalDate.now().getYear() - 1;
    private static DB db;
    private static JdbcTemplate jdbc;

    private String co;
    private TenantContext tenant;
    private TaxRegimeResolver regimes;
    private BackfillJournalService backfill;
    private FiscalYearRolloverService years;
    private FiscalYearCloseService closes;

    @BeforeAll
    static void boot() throws Exception {
        DBConfigurationBuilder cfg = DBConfigurationBuilder.newBuilder();
        cfg.setPort(0);
        db = DB.newEmbeddedDB(cfg.build());
        db.start();
        db.createDB("yearend");
        DriverManagerDataSource ds = new DriverManagerDataSource(cfg.getURL("yearend"), "root", "");
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").outOfOrder(true).load().migrate();
        jdbc = new JdbcTemplate(ds);
    }

    @AfterAll
    static void stop() throws Exception { if (db != null) db.stop(); }

    @BeforeEach
    void company() {
        co = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO companies (id, legal_name, company_type) VALUES (?, 'Cierre Test', 'INTERNAL')", co);
        String[][] accounts = {{"129", "EQUITY"}, {"430", "ASSET"}, {"472", "ASSET"}, {"477", "LIABILITY"},
                {"572", "ASSET"}, {"600", "EXPENSE"}, {"608", "EXPENSE"}, {"700", "INCOME"}};
        for (String[] a : accounts) {
            jdbc.update("INSERT INTO accounting_accounts (id, company_id, code, name, account_type, active) "
                    + "VALUES (UUID(), ?, ?, ?, ?, TRUE)", co, a[0], a[0], a[1]);
        }
        tenant = mock(TenantContext.class);
        when(tenant.getCurrentCompanyId()).thenReturn(co);
        regimes = mock(TaxRegimeResolver.class);
        when(regimes.resolve(any())).thenReturn(TaxRegimeResolver.Regime.ESTIMACION_DIRECTA);
        backfill = mock(BackfillJournalService.class);
        when(backfill.runSince(any())).thenReturn(
                new BackfillJournalService.BackfillResult(0, 0, 0, 0, 0, 0, java.util.Map.of()));
        CurrentUserService user = mock(CurrentUserService.class);
        when(user.require()).thenThrow(new RuntimeException("sin usuario"));
        years = new FiscalYearRolloverService(jdbc, backfill, tenant);
        years.ensureYear(co, Y);
        closes = new FiscalYearCloseService(jdbc, tenant, user, new ClosingEntriesService(jdbc, tenant),
                mock(AuditService.class), years, regimes);
    }

    /** Venta 1000+210, compra 300+63, devolución de compra 50: resultado 750. */
    private void seedYear() {
        entry(Y, "POSTED", "430", 1210, "700", -1000, "477", -210);
        entry(Y, "POSTED", "600", 300, "472", 63, "572", -363);
        entry(Y, "POSTED", "572", 50, "608", -50);
    }

    private void entry(int year, String status, Object... lines) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO journal_entries (id, company_id, fiscal_year_id, entry_number, entry_date,
                                             concept, source_type, status, reviewed)
                SELECT ?, ?, id, (SELECT COALESCE(MAX(x.entry_number),0)+1 FROM journal_entries x
                                   WHERE x.fiscal_year_id = f.id), ?, 'x', 'MANUAL', ?, TRUE
                  FROM fiscal_years f WHERE company_id = ? AND year_number = ?
                """, id, co, LocalDate.of(year, 6, 1), status, co, year);
        for (int i = 0; i < lines.length; i += 2) {
            int v = (Integer) lines[i + 1];
            jdbc.update("""
                    INSERT INTO journal_entry_lines (id, journal_entry_id, account_id, description, debit, credit)
                    SELECT UUID(), ?, id, 'x', ?, ? FROM accounting_accounts WHERE company_id = ? AND code = ?
                    """, id, Math.max(v, 0), Math.max(-v, 0), co, lines[i]);
        }
    }

    private BigDecimal net(String source, String code) {
        return jdbc.queryForObject("""
                SELECT COALESCE(SUM(l.debit - l.credit), 0) FROM journal_entry_lines l
                  JOIN journal_entries e ON e.id = l.journal_entry_id
                  JOIN accounting_accounts a ON a.id = l.account_id
                 WHERE e.company_id = ? AND e.status = 'POSTED' AND e.source_type = ? AND a.code LIKE ?
                """, BigDecimal.class, co, source, code);
    }

    private int live(String source) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM journal_entries WHERE company_id = ? "
                + "AND source_type = ? AND status = 'POSTED'", Integer.class, co, source);
    }

    private static void eq(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "esperado " + expected + ", sale " + actual);
    }

    private void close(String result) {
        closes.precalculate(Y);
        closes.close(Y, new FiscalYearCloseService.CloseRequest(
                new BigDecimal(result), BigDecimal.ZERO, BigDecimal.ZERO, null));
    }

    @Test
    void cifrasDelDiarioSinIvaYSinSociedadesParaAutonomo() {
        seedYear();
        var v = closes.precalculate(Y);
        eq("1000", v.incomeTotal());
        eq("250", v.expenseTotal());
        eq("750", v.resultAmount());
        eq("0", v.taxAmount());
        when(regimes.resolve(any())).thenReturn(TaxRegimeResolver.Regime.SOCIEDAD);
        eq("187.50", closes.precalculate(Y).taxAmount());
    }

    @Test
    void unAutonomoCierraSinRepartirElResultado() {
        seedYear();
        assertEquals(false, closes.precalculate(Y).corporateTax());
        var v = closes.close(Y, new FiscalYearCloseService.CloseRequest(null, null, null, null));
        assertEquals("CLOSED", v.status());
        eq("750", v.resultAfterTax());
        eq("0", v.reservesAllocation());
    }

    @Test
    void unaSociedadTieneQueRepartirlo() {
        seedYear();
        when(regimes.resolve(any())).thenReturn(TaxRegimeResolver.Regime.SOCIEDAD);
        assertEquals(true, closes.precalculate(Y).corporateTax());
        assertThrows(ResponseStatusException.class, () -> closes.close(Y,
                new FiscalYearCloseService.CloseRequest(null, null, null, null)));
    }

    @Test
    void cierreRegularizaCierraYAbre() {
        seedYear();
        close("750");
        eq("-750", net("YEAR_CLOSE_REGULARIZATION", "129"));
        eq("50", net("YEAR_CLOSE_REGULARIZATION", "608"));
        eq("1210", net("YEAR_CLOSE_OPENING", "430"));
        eq("-210", net("YEAR_CLOSE_OPENING", "477"));
        eq("-750", net("YEAR_CLOSE_OPENING", "129"));
        eq("-1210", net("YEAR_CLOSE_CLOSING", "430"));
        for (String s : new String[]{"YEAR_CLOSE_REGULARIZATION", "YEAR_CLOSE_CLOSING", "YEAR_CLOSE_OPENING"}) {
            eq("0", net(s, "%"));
        }
    }

    @Test
    void informesNoCambianPorCerrar() {
        seedYear();
        var reports = new FinancialReportsService(jdbc, tenant);
        var antes = reports.profitAndLoss(LocalDate.of(Y, 1, 1), LocalDate.of(Y, 12, 31));
        close("750");
        assertEquals(antes, reports.profitAndLoss(LocalDate.of(Y, 1, 1), LocalDate.of(Y, 12, 31)));
        // Mismo balance el 31/12 y el 1/1: la apertura no duplica saldos.
        assertEquals(reports.balanceSheet(LocalDate.of(Y, 12, 31)).toString().replace(Y + "-12-31", ""),
                reports.balanceSheet(LocalDate.of(Y + 1, 1, 1)).toString().replace((Y + 1) + "-01-01", ""));
    }

    @Test
    void reabrirAnulaYVolverACerrarUsaLasCifrasNuevas() {
        seedYear();
        close("750");
        closes.reopen(Y, "falta una factura");
        assertEquals(0, live("YEAR_CLOSE_REGULARIZATION") + live("YEAR_CLOSE_CLOSING") + live("YEAR_CLOSE_OPENING"));
        entry(Y, "POSTED", "600", 100, "572", -100);
        close("650");
        eq("-650", net("YEAR_CLOSE_REGULARIZATION", "129"));
        assertEquals(1, live("YEAR_CLOSE_OPENING"));
    }

    @Test
    void noCierraConBorradoresNiConCifrasViejasNiElAnioEnCurso() {
        seedYear();
        closes.precalculate(Y);
        entry(Y, "POSTED", "600", 10, "572", -10);
        assertThrows(ResponseStatusException.class, () -> closes.close(Y,
                new FiscalYearCloseService.CloseRequest(new BigDecimal("750"), null, null, null)));
        entry(Y, "DRAFT", "600", 10, "572", -10);
        assertThrows(ResponseStatusException.class, () -> close("740"));
        years.ensureYear(co, Y + 1);
        closes.precalculate(Y + 1);
        assertThrows(ResponseStatusException.class, () -> closes.close(Y + 1,
                new FiscalYearCloseService.CloseRequest(BigDecimal.ZERO, null, null, null)));
    }

    @Test
    void sinMovimientosTambienCierra() {
        close("0");
        assertEquals("CLOSED", closes.get(Y).status());
        assertEquals(0, live("YEAR_CLOSE_OPENING"));
    }

    @Test
    void abreElEjercicioUnaVezYRespetaElCerrado() {
        years.ensureCurrentYear();
        years.ensureCurrentYear();
        assertEquals(1, jdbc.queryForObject("SELECT COUNT(*) FROM fiscal_years WHERE company_id = ? "
                + "AND year_number = ? AND status = 'OPEN'", Integer.class, co, Y + 1));
        verify(tenant, times(1)).setCurrentCompanyId(co);
        jdbc.update("UPDATE fiscal_years SET status = 'CLOSED' WHERE company_id = ? AND year_number = ?", co, Y + 1);
        years.ensureCurrentYear();
        assertEquals("CLOSED", jdbc.queryForObject("SELECT status FROM fiscal_years WHERE company_id = ? "
                + "AND year_number = ?", String.class, co, Y + 1));
    }
}
