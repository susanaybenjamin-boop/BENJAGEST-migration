package com.benjagest.backend.tax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import ch.vorburger.mariadb4j.DB;
import ch.vorburger.mariadb4j.DBConfigurationBuilder;
import com.benjagest.backend.accounting.FiscalYearGuardService;
import com.benjagest.backend.accounting.FiscalYearRolloverService;
import com.benjagest.backend.aeat.TaxRegimeResolver;
import com.benjagest.backend.auth.CurrentUserService;
import com.benjagest.backend.fiscal.TaxCalendarService;
import com.benjagest.backend.tenant.TenantContext;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

/** CAL-PAGO / MODELOS-TIPO sobre MariaDB real con las migraciones del proyecto. */
class TaxCalendarPaymentIntegrationTest {

    private static DB db;
    private static JdbcTemplate jdbc;
    private static TaxFilingService tax;
    private static String co;
    private static final int Y = LocalDate.now().getYear() - 1;

    @BeforeAll
    static void boot() throws Exception {
        DBConfigurationBuilder cfg = DBConfigurationBuilder.newBuilder();
        cfg.setPort(0);
        db = DB.newEmbeddedDB(cfg.build());
        db.start();
        db.createDB("calpago");
        var ds = new DriverManagerDataSource(cfg.getURL("calpago"), "root", "");
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").outOfOrder(true).load().migrate();
        jdbc = new JdbcTemplate(ds);
        TenantContext tenant = mock(TenantContext.class);
        when(tenant.getCurrentCompanyId()).thenAnswer(i -> co);
        CurrentUserService user = mock(CurrentUserService.class);
        when(user.require()).thenThrow(new RuntimeException("sin usuario en test"));
        var guard = new FiscalYearGuardService(jdbc, tenant);
        tax = new TaxFilingService(jdbc, tenant, new TaxLedgerService(jdbc, tenant, user, guard),
                new TaxRegimeResolver(jdbc), guard);
    }

    @AfterAll
    static void stop() throws Exception {
        if (db != null) db.stop();
    }

    @BeforeEach
    void company() {
        co = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO companies (id, legal_name, company_type, legal_form) VALUES (?, 'X', 'INTERNAL', 'AUTONOMO')", co);
        for (String[] a : new String[][]{{"473", "ASSET"}, {"475", "LIABILITY"}, {"4751", "LIABILITY"},
                {"572", "ASSET"}, {"621", "EXPENSE"}, {"623", "EXPENSE"}}) {
            jdbc.update("INSERT INTO accounting_accounts (id, company_id, code, name, account_type, active) "
                    + "VALUES (UUID(), ?, ?, ?, ?, TRUE)", co, a[0], a[0], a[1]);
        }
        var years = new FiscalYearRolloverService(jdbc, null, null);
        years.ensureYear(co, Y);
        years.ensureYear(co, Y + 1);
    }

    private Set<String> shown() {
        return tax.calendar(Y).stream().filter(TaxFilingService.DueDate::applies)
                .map(TaxFilingService.DueDate::taxModelCode).collect(Collectors.toCollection(TreeSet::new));
    }

    private void form(String form) {
        jdbc.update("UPDATE companies SET legal_form = ? WHERE id = ?", form, co);
    }

    private void purchase(String expenseAccount) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO journal_entries (id, company_id, fiscal_year_id, entry_number, entry_date, concept,
                       source_type, source_id, status, reviewed, auto_proposed)
                SELECT ?, ?, id, ?, ?, 'x', 'PURCHASE_INVOICE', UUID(), 'POSTED', TRUE, FALSE
                  FROM fiscal_years WHERE company_id = ? AND year_number = ?
                """, id, co, expenseAccount, LocalDate.of(Y, 5, 1), co, Y);
        jdbc.update("INSERT INTO journal_entry_lines (id, journal_entry_id, account_id, description, debit, credit) "
                + "SELECT UUID(), ?, id, 'x', IF(code = '4751', 0, 19), IF(code = '4751', 19, 0) "
                + "FROM accounting_accounts WHERE company_id = ? AND code IN ('4751', ?)", id, co, expenseAccount);
    }

    private Set<Integer> periods(String model) {
        return tax.calendar(Y).stream().filter(d -> d.applies() && d.taxModelCode().equals(model))
                .map(d -> d.periodMonth() != null ? d.periodMonth() : d.periodQuarter())
                .collect(Collectors.toCollection(TreeSet::new));
    }

    private String employee(boolean active) {
        String id = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO employees (id, company_id, full_name, active) VALUES (?, ?, 'E', ?)", id, co, active);
        return id;
    }

    private void contract(String employee, LocalDate from, LocalDate to, String status) {
        jdbc.update("INSERT INTO employment_contracts (id, company_id, employee_id, contract_type, start_date, "
                + "end_date, status) VALUES (UUID(), ?, ?, 'INDEFINIDO', ?, ?, ?)", co, employee, from, to, status);
    }

    private void payslip(String employee, int month, String status) {
        jdbc.update("INSERT INTO payslips (id, company_id, employee_id, period_year, period_month, status) "
                + "VALUES (UUID(), ?, ?, ?, ?, ?)", co, employee, Y, month, status);
    }

    private static TaxFilingService.UpsertRequest req(String model, Integer q, String status, String total) {
        return new TaxFilingService.UpsertRequest(model, Y, q, null, status, "{\"ingresos\":\"10\"}",
                total == null ? null : new BigDecimal(total), null, null);
    }

    private String presented(String model, Integer q, String total) {
        String id = tax.create(req(model, q, "DRAFT", null)).id();
        tax.update(id, req(model, q, "PRESENTED", total));
        return id;
    }

    @Test
    void elCalendarioDependeDelTipoDeEmpresa() {
        assertEquals(Set.of("100", "130", "303", "347", "390"), shown());
        form("SL");
        assertEquals(Set.of("200", "202", "303", "347", "390"), shown());
        assertEquals(3, tax.calendar(Y).stream().filter(d -> d.taxModelCode().equals("202")).count());
        form("CB");
        assertEquals(Set.of("184", "303", "347", "390"), shown());
        form(null);
        jdbc.update("UPDATE companies SET tax_identifier = 'B76543210' WHERE id = ?", co);
        assertTrue(shown().contains("200"), "sin forma jurídica manda la letra del NIF");
    }

    @Test
    void lasRetencionesDeAlquilerYDeProfesionalesVanAModelosDistintos() {
        purchase("621");
        assertTrue(shown().containsAll(Set.of("115", "180")));
        assertFalse(shown().contains("111"));
        purchase("623");
        assertTrue(shown().containsAll(Set.of("111", "190", "115", "180")));
    }

    /** El caso real: una nómina en junio pedía el 111 de los cuatro trimestres. */
    @Test
    void el111SoloSaleLosTrimestresConNomina() {
        String gone = employee(false);
        contract(gone, LocalDate.of(Y, 6, 1), LocalDate.of(Y, 6, 23), "FINISHED");
        payslip(gone, 6, "PAID");
        contract(employee(false), LocalDate.of(Y, 9, 18), null, "FINISHED");
        payslip(gone, 11, "CANCELLED");
        assertEquals(Set.of(2), periods("111"));
        assertTrue(shown().contains("190"), "el resumen anual sí: hubo una nómina en el año");
        assertEquals(Set.of("130-4", "190", "303-4", "390"), notices(LocalDate.of(Y + 1, 1, 10), false));
    }

    @Test
    void unEmpleadoSinContratoNoObligaYUnoConContratoSi() {
        String owner = employee(true);
        assertFalse(shown().contains("111"), "la ficha del dueño para fichar no es un trabajador");
        assertFalse(shown().contains("190"));
        contract(owner, LocalDate.of(Y, 8, 15), null, "ACTIVE");
        assertEquals(Set.of(3, 4), periods("111"), "aunque falten las nóminas por hacer");
        contract(employee(true), LocalDate.of(Y - 1, 3, 1), LocalDate.of(Y, 2, 10), "ACTIVE");
        assertEquals(Set.of(1, 3, 4), periods("111"));
    }

    @Test
    void alquilerYProfesionalesSoloEnSuPeriodo() {
        purchase("621");
        assertEquals(Set.of(2), periods("115"));
        purchase("623");
        assertEquals(Set.of(2), periods("111"));
        jdbc.update("INSERT INTO client_advisory_config (company_id, fiscal_period) VALUES (?, 'MONTHLY')", co);
        assertEquals(Set.of(5), periods("111"));
        assertEquals(12, periods("303").size());
    }

    @Test
    void clienteMensualYModeloConDeclaracionNuncaSeOculta() {
        tax.create(req("303", 2, "DRAFT", null));
        tax.create(req("200", null, "DRAFT", null));
        jdbc.update("INSERT INTO client_advisory_config (company_id, fiscal_period) VALUES (?, 'MONTHLY')", co);
        var cal = tax.calendar(Y);
        assertEquals(12, cal.stream().filter(d -> d.taxModelCode().equals("303") && d.periodMonth() != null).count());
        assertEquals(1, cal.stream().filter(d -> d.taxModelCode().equals("303") && d.periodQuarter() != null).count());
        assertTrue(shown().contains("200"), "tiene declaración: se ve aunque sea autónomo");
    }

    @Test
    void elPagoLlevaSuFechaYNoLaDeHoy() {
        String id = presented("130", 3, "120.50");
        LocalDate paid = LocalDate.of(Y, 10, 20);
        var r = tax.pay(id, paid);
        assertTrue(r.entryCreated());
        var e = jdbc.queryForMap("""
                SELECT je.entry_date, SUM(IF(a.code = '473', l.debit, 0)) d, SUM(IF(a.code = '572', l.credit, 0)) h
                  FROM journal_entries je JOIN journal_entry_lines l ON l.journal_entry_id = je.id
                  JOIN accounting_accounts a ON a.id = l.account_id
                 WHERE je.source_id = ? AND je.source_type = 'TAX_PAYMENT' GROUP BY je.id, je.entry_date
                """, id);
        assertEquals(paid, ((java.sql.Date) e.get("entry_date")).toLocalDate());
        assertEquals(0, new BigDecimal("120.50").compareTo((BigDecimal) e.get("d")));
        assertEquals(0, new BigDecimal("120.50").compareTo((BigDecimal) e.get("h")));
        assertThrows(ResponseStatusException.class, () -> tax.pay(id, paid), "no se paga dos veces");
    }

    @Test
    void conElEjercicioCerradoNoSeMarcaNada() {
        String id = presented("130", 4, "50");
        jdbc.update("UPDATE fiscal_years SET status = 'CLOSED' WHERE company_id = ? AND year_number = ?", co, Y);
        assertThrows(ResponseStatusException.class, () -> tax.pay(id, LocalDate.of(Y, 12, 30)));
        assertEquals("PRESENTED", tax.list(Y, null, "130").get(0).status());
        assertTrue(tax.pay(id, LocalDate.of(Y + 1, 1, 1)).entryCreated(), "en el año nuevo sí");
    }

    @Test
    void loQueNoSeDebePagarSeRechaza() {
        String negative = presented("303", 1, "-30");
        assertThrows(ResponseStatusException.class, () -> tax.pay(negative, LocalDate.of(Y, 4, 20)));
        String informative = presented("347", null, "9000");
        assertThrows(ResponseStatusException.class, () -> tax.pay(informative, LocalDate.of(Y, 4, 20)));
        String ok = presented("115", 1, "19");
        assertThrows(ResponseStatusException.class, () -> tax.pay(ok, LocalDate.now().plusDays(1)));
        assertThrows(ResponseStatusException.class, () -> tax.pay(ok, null));
        assertTrue(tax.pay(ok, LocalDate.of(Y, 4, 20)).entryCreated());
        assertFalse(tax.pay(presented("200", null, "80"), LocalDate.now()).entryCreated(),
                "el 200 se paga sin asiento y la pantalla lo avisa");
    }

    @Test
    void unaAnuladaDejaCrearLaCorrecta() {
        String id = presented("303", 2, "10");
        assertEquals(id, tax.create(req("303", 2, "DRAFT", null)).id());
        tax.update(id, req("303", 2, "CANCELLED", null));
        assertNotEquals(id, tax.create(req("303", 2, "DRAFT", null)).id());
        assertTrue(tax.data(id).data().contains("ingresos"));
    }

    private static Set<String> notices(LocalDate today, boolean overdue) {
        return new TaxCalendarService(jdbc, null, tax).forCompany(co, today, 30).stream()
                .filter(n -> n.overdue() == overdue)
                .map(n -> n.modelCode() + (n.periodQuarter() == null ? "" : "-" + n.periodQuarter()))
                .collect(Collectors.toCollection(TreeSet::new));
    }

    /** AVISOS-TIPO: los avisos salen del mismo calendario que la pantalla. */
    @Test
    void losAvisosSiguenElTipoDeEmpresaYLoPresentado() {
        LocalDate jan = LocalDate.of(Y + 1, 1, 10);
        assertEquals(Set.of("130-4", "303-4", "390"), notices(jan, false));
        assertEquals(Set.of(), notices(jan, true), "lo del año pasado sin empezar no se arrastra");
        presented("303", 4, "10");
        tax.create(req("130", 4, "DRAFT", null));
        assertEquals(Set.of("130-4", "390"), notices(jan, false), "un borrador sigue por presentar");
        jdbc.update("""
                INSERT INTO tax_calendar_events (id, company_id, model_code, period_label, due_date,
                       description, fiscal_year, status)
                VALUES (UUID(), ?, '390', ?, ?, 'x', ?, 'SUBMITTED')""",
                co, "ANNUAL-" + Y, LocalDate.of(Y + 1, 1, 30), Y);
        assertEquals(Set.of("130-4"), notices(jan, false), "se respeta lo marcado a mano antes");
        form("SL");
        assertEquals(Set.of("202", "303-3"), notices(LocalDate.of(Y, 10, 1), false));
    }

    @Test
    void loVencidoAntesDelAltaNoSeAvisaSalvoQueEsteEmpezado() {
        LocalDate aug = LocalDate.of(Y, 8, 1);
        jdbc.update("UPDATE companies SET created_at = ? WHERE id = ?", LocalDate.of(Y, 6, 1).atStartOfDay(), co);
        assertEquals(Set.of("100", "130-2", "303-2"), notices(aug, true));
        tax.create(req("303", 1, "DRAFT", null));
        assertTrue(notices(aug, true).contains("303-1"));
    }
}
