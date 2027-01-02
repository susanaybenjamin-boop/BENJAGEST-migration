package com.benjagest.backend.reta;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import ch.vorburger.mariadb4j.DB;
import ch.vorburger.mariadb4j.DBConfigurationBuilder;
import com.benjagest.backend.tenant.TenantContext;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/** RETA-3 — La revisión compara con un año entero, no con lo ganado hasta hoy. */
class RetaReviewIntegrationTest {

    private static DB db;
    private static JdbcTemplate jdbc;
    private static String company;
    private static RetaService service;

    @BeforeAll
    static void boot() throws Exception {
        DBConfigurationBuilder cfg = DBConfigurationBuilder.newBuilder();
        cfg.setPort(0);
        db = DB.newEmbeddedDB(cfg.build());
        db.start();
        db.createDB("retareview");
        DriverManagerDataSource ds = new DriverManagerDataSource(cfg.getURL("retareview"), "root", "");
        Flyway.configure().dataSource(ds).locations("classpath:db/migration").outOfOrder(true).load().migrate();
        jdbc = new JdbcTemplate(ds);
        TenantContext tenant = (TenantContext) Proxy.newProxyInstance(TenantContext.class.getClassLoader(),
                new Class<?>[] {TenantContext.class},
                (p, m, a) -> "getCurrentCompanyId".equals(m.getName()) ? company : null);
        service = new RetaService(jdbc, tenant);
    }

    @AfterAll
    static void stop() throws Exception {
        if (db != null) db.stop();
    }

    @Test
    void periodos() {
        LocalDate ene26 = LocalDate.of(2026, 1, 10);
        assertPeriod("PREVIOUS_YEAR", 2026, 12, 2027, LocalDate.of(2027, 1, 2), ene26, null);
        assertPeriod("PREVIOUS_YEAR", 2026, 12, 2027, LocalDate.of(2027, 3, 31), ene26, null);
        assertPeriod("FORECAST", 2027, 3, 2027, LocalDate.of(2027, 4, 1), ene26, null);
        assertPeriod("REAL", 2026, 12, 2026, LocalDate.of(2027, 1, 2), ene26, null);
        // El programa se empezó a usar en agosto, o se dio de alta en octubre.
        assertPeriod("REAL", 2026, 5, 2026, LocalDate.of(2027, 1, 2), LocalDate.of(2026, 8, 3), null);
        assertPeriod("REAL", 2026, 3, 2026, LocalDate.of(2027, 1, 2), ene26, LocalDate.of(2026, 10, 15));
        // Con dos meses del año anterior no se puede estimar.
        assertPeriod("NONE", 0, 0, 2027, LocalDate.of(2027, 1, 2), LocalDate.of(2026, 11, 1), null);
        assertPeriod("NONE", 0, 0, 2027, LocalDate.of(2027, 1, 2), null, null);
    }

    @Test
    void computable() {
        assertAmount("25110.00", RetaReview.computable(new BigDecimal("23400"), new BigDecimal("3600"), new BigDecimal("7")));
        assertAmount("-500", RetaReview.computable(new BigDecimal("-800"), new BigDecimal("300"), new BigDecimal("7")));
    }

    @Test
    void enEneroUsaElAnioAnteriorEnteroYSumaLasCuotas() {
        company("AUTONOMO", "00000000T");
        entry("2026-01-15", "705", 0, 30000);
        entry("2026-06-15", "628", 3000, 0);
        entry("2026-06-30", "642", 3600, 0);
        entry("2027-01-01", "705", 0, 500); // lo único de 2027: antes daba "cotiza de más"
        profile("00000000T", 1500, null);

        var r = service.scanRegularization(2027, LocalDate.of(2027, 1, 2)).get(0);
        assertEquals("PREVIOUS_YEAR", r.basis());
        assertAmount("23400", r.profit());
        assertAmount("3600", r.quotas());
        assertAmount("25110.00", r.netIncome()); // (23.400 + 3.600) − 7 %
        assertEquals("OK", r.status()); // 2.092,50 al mes: base entre 1.274,51 y 2.330
    }

    @Test
    void unAnioAMediasSeLlevaADoceMeses() {
        company("AUTONOMO", "00000000T");
        entry("2026-01-15", "705", 0, 1);
        entry("2027-03-15", "705", 0, 9000);
        profile("00000000T", 5000, null);
        var r = service.scanRegularization(2027, LocalDate.of(2027, 5, 10)).get(0);
        assertEquals("FORECAST", r.basis());
        assertEquals(4, r.basisMonths());
        assertAmount("25110.00", r.netIncome()); // 9.000 − 7 % = 8.370, por 12 / 4
        assertEquals("OVER", r.status());
    }

    @Test
    void elBeneficioDeUnaSociedadNoEsElDeSuAutonomo() {
        company("SL", "B12345674");
        entry("2026-02-01", "705", 0, 900000);
        profile("00000000T", 1000, null);
        var r = service.scanRegularization(2027, LocalDate.of(2027, 1, 2)).get(0);
        assertEquals("NO_INCOME", r.status());
        assertNull(r.netIncome());

        jdbc.update("UPDATE reta_profiles SET expected_net_income = 15000 WHERE company_id = ?", company);
        r = service.scanRegularization(2027, LocalDate.of(2027, 1, 2)).get(0);
        assertEquals("EXPECTED", r.basis());
        assertAmount("15000", r.netIncome());
        assertEquals("OK", r.status());
    }

    @Test
    void unAnioPasadoMiraLaBaseDeEntonces() {
        company("AUTONOMO", "00000000T");
        entry("2026-01-15", "705", 0, 27000);
        String id = profile("00000000T", 5000, null);
        jdbc.update("""
                INSERT INTO reta_base_changes (id, company_id, profile_id, effective_date, new_base)
                VALUES (UUID(), ?, ?, '2026-03-01', 1500), (UUID(), ?, ?, '2027-01-01', 5000)
                """, company, id, company, id);
        assertAmount("1500", service.scanRegularization(2026, LocalDate.of(2027, 1, 2)).get(0).currentBase());
        assertAmount("5000", service.scanRegularization(2027, LocalDate.of(2027, 1, 2)).get(0).currentBase());
    }

    @Test
    void laCalculadoraAplicaElSieteOElTres() {
        assertAmount("25110.00", service.suggestFromProfit(2027, new BigDecimal("23400"), new BigDecimal("3600"), false).annualNetIncome());
        assertAmount("26190.00", service.suggestFromProfit(2027, new BigDecimal("23400"), new BigDecimal("3600"), true).annualNetIncome());
    }

    // ---------------------------------------------------------------- Ayudas

    private static void company(String legalForm, String nif) {
        company = UUID.randomUUID().toString();
        jdbc.update("INSERT INTO companies (id, legal_name, company_type, legal_form, tax_identifier) "
                + "VALUES (?, 'Prueba', 'CLIENT', ?, ?)", company, legalForm, nif);
        for (int y = 2026; y <= 2027; y++) {
            jdbc.update("INSERT INTO fiscal_years (id, company_id, year_number, start_date, end_date, status) "
                    + "VALUES (UUID(), ?, ?, ?, ?, 'OPEN')", company, y,
                    Date.valueOf(y + "-01-01"), Date.valueOf(y + "-12-31"));
        }
        for (String code : new String[] {"705", "628", "642"}) {
            jdbc.update("INSERT INTO accounting_accounts (id, company_id, code, name, account_type, active) "
                    + "VALUES (UUID(), ?, ?, ?, 'ASSET', TRUE)", company, code, code);
        }
    }

    private static int number = 1;

    private static void entry(String date, String account, double debit, double credit) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO journal_entries (id, company_id, fiscal_year_id, entry_number, entry_date, concept, status)
                SELECT ?, ?, id, ?, ?, 'Prueba', 'POSTED' FROM fiscal_years
                 WHERE company_id = ? AND year_number = ?
                """, id, company, number++, Date.valueOf(date), company, Integer.parseInt(date.substring(0, 4)));
        jdbc.update("""
                INSERT INTO journal_entry_lines (id, journal_entry_id, account_id, debit, credit)
                SELECT UUID(), ?, id, ?, ? FROM accounting_accounts WHERE company_id = ? AND code = ?
                """, id, debit, credit, company, account);
    }

    private static String profile(String nif, double base, Double expected) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO reta_profiles (id, company_id, full_name, tax_identifier, current_base,
                                           expected_net_income, active)
                VALUES (?, ?, 'Autónomo', ?, ?, ?, TRUE)
                """, id, company, nif, base, expected);
        return id;
    }

    private static void assertPeriod(String basis, int year, int months, int reviewed, LocalDate today,
                                     LocalDate dataStart, LocalDate retaStart) {
        RetaReview.Period p = RetaReview.period(reviewed, today, dataStart, retaStart);
        assertEquals(basis, p.basis().name());
        assertEquals(months, p.months());
        if (months > 0) assertEquals(year, p.from().getYear());
    }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, new BigDecimal(expected).compareTo(actual), "esperado " + expected + ", obtenido " + actual);
    }
}
