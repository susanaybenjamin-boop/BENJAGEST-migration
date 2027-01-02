package com.benjagest.backend.worklogs;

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

/**
 * TRB-R — Lo que la pantalla de Trabajos necesita del servidor: en qué factura
 * está cada trabajo, y que editar un parte no borre los minutos del empleado.
 */
class WorkLogServiceIntegrationTest {

    private static final String COMPANY = "c0trbr00-0000-0000-0000-000000000001";
    private static final String CUSTOMER = "c1trbr00-0000-0000-0000-000000000001";

    private static DB db;
    private static JdbcTemplate jdbc;
    private static WorkLogService service;

    @BeforeAll
    static void boot() throws Exception {
        DBConfigurationBuilder cfg = DBConfigurationBuilder.newBuilder();
        cfg.setPort(0);
        db = DB.newEmbeddedDB(cfg.build());
        db.start();
        db.createDB("benjagesttrbrtest");
        DriverManagerDataSource ds =
                new DriverManagerDataSource(cfg.getURL("benjagesttrbrtest"), "root", "");
        Flyway.configure().dataSource(ds).locations("classpath:db/migration")
                .outOfOrder(true).load().migrate();
        jdbc = new JdbcTemplate(ds);
        jdbc.update("INSERT INTO companies (id, legal_name, company_type) "
                + "VALUES (?, 'Empresa', 'INTERNAL')", COMPANY);
        jdbc.update("INSERT INTO customers (id, company_id, legal_name) VALUES (?, ?, 'Cliente')",
                CUSTOMER, COMPANY);
        TenantContext tenant = (TenantContext) Proxy.newProxyInstance(
                TenantContext.class.getClassLoader(), new Class<?>[] {TenantContext.class},
                (p, m, a) -> "getCurrentCompanyId".equals(m.getName()) ? COMPANY : null);
        service = new WorkLogService(jdbc, null, tenant, null);
    }

    @AfterAll
    static void stop() throws Exception {
        if (db != null) db.stop();
    }

    private static WorkLogService.UpsertRequest request(Integer minutes) {
        return new WorkLogService.UpsertRequest(null, LocalDate.of(2026, 12, 29), minutes, CUSTOMER,
                "Mano de obra", true, "HOURS", new BigDecimal("9"), new BigDecimal("25"), null);
    }

    private static String invoice(String number, String status) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO sales_invoices (id, company_id, customer_id, invoice_number, invoice_date, status)
                VALUES (?, ?, ?, ?, ?, ?)
                """, id, COMPANY, CUSTOMER, number, Date.valueOf("2026-12-31"), status);
        return id;
    }

    @Test
    void trabajoFacturadoDiceEnQueFacturaEsta() {
        String invoiceId = invoice("F-2026-0042", "VALIDATED");
        String id = service.create(request(0)).id();
        service.markBilled(java.util.List.of(id), invoiceId);

        WorkLogService.WorkLog w = service.listForCompany(
                LocalDate.of(2026, 1, 1), LocalDate.of(2026, 12, 31), null, "BILLED", false)
                .stream().filter(x -> x.id().equals(id)).findFirst().orElseThrow();
        assertEquals(invoiceId, w.invoiceId());
        assertEquals("F-2026-0042", w.invoiceNumber());
        assertEquals("VALIDATED", w.invoiceStatus());
    }

    @Test
    void trabajoPendienteNoTieneFactura() {
        WorkLogService.WorkLog w = service.create(request(0));
        assertNull(w.invoiceId());
        assertNull(w.invoiceNumber());
    }

    @Test
    void editarSinMinutosConservaLosQueApuntoElEmpleado() {
        String id = service.create(request(450)).id();
        assertEquals(450, service.update(id, request(null)).minutesWorked());
        assertEquals(300, service.update(id, request(300)).minutesWorked());
    }

    @Test
    void facturarUsaElIvaYLaRetencionDeLaFicha() {
        assertEquals(0, new java.math.BigDecimal("21").compareTo(service.customerTaxes(CUSTOMER).vat()));
        jdbc.update("UPDATE customers SET default_vat_percent = 10, default_retention_percent = 15 WHERE id = ?", CUSTOMER);
        assertEquals(0, new java.math.BigDecimal("10").compareTo(service.customerTaxes(CUSTOMER).vat()));
        assertEquals(0, new java.math.BigDecimal("15").compareTo(service.customerTaxes(CUSTOMER).retention()));
        jdbc.update("UPDATE customers SET vat_exempt = TRUE WHERE id = ?", CUSTOMER);
        assertEquals(0, service.customerTaxes(CUSTOMER).vat().signum());
        jdbc.update("UPDATE customers SET default_vat_percent = NULL, default_retention_percent = NULL, vat_exempt = FALSE WHERE id = ?", CUSTOMER);
    }
}
