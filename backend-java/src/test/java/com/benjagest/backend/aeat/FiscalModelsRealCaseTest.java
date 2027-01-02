package com.benjagest.backend.aeat;

import static org.junit.jupiter.api.Assertions.assertEquals;

import ch.vorburger.mariadb4j.DB;
import ch.vorburger.mariadb4j.DBConfigurationBuilder;
import com.benjagest.backend.tenant.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Date;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * FISC (2026-11-29) — el caso REAL de producción que Benjamin detectó mirando
 * el simulador: <i>"no está calculando bien el 303 ni el 130, fíjate en el
 * cuadro de mando que sí está acorde con los gastos y ventas"</i>.
 *
 * <p><b>Lo que pasaba.</b> El 303 derivaba el IVA repercutido del campo
 * {@code vat_rate} de las líneas 7xx del asiento. Ese campo puede quedar vacío.
 * En su 4T de 2026, de nueve facturas validadas e idénticas, <b>ocho</b> tenían
 * ese campo a NULL, así que el modelo solo veía el IVA de una: 220,50 € de
 * cuota devengada en lugar de 1.937,25 €. Se perdían <b>1.716,75 €</b>. Y el
 * 130 sumaba los gastos solo desde las facturas de compra, así que las
 * <b>nóminas</b> (640/642), que se contabilizan con un asiento y no con una
 * factura, no restaban.
 *
 * <p>Las cifras de este test son las suyas, para que se reconozcan de un
 * vistazo si alguien vuelve aquí: nueve facturas, ocho de 1.050 € y una de
 * 825 €, a las que se suma la novena de 1.050 € que sí tenía el tipo grabado.
 *
 * <p><b>Este test falla con el código anterior</b>, que es lo que lo hace
 * valer: no comprueba que el cálculo "haga algo", comprueba que da el número
 * que la contabilidad dice.
 */
class FiscalModelsRealCaseTest {

    private static final String COMPANY = "f15ca100-0000-0000-0000-000000000001";

    private static DB db;
    private static JdbcTemplate jdbc;
    private static AeatExtraModelsService service;

    private static String fy;
    private static String cuenta705;
    private static String cuenta477;
    private static String cuenta640;
    private static String cuenta572;
    private static String customerId;
    private static int entryNumber = 0;

    private static final class FixedTenant implements TenantContext {
        @Override public String getCurrentCompanyId() { return COMPANY; }
        @Override public void setCurrentCompanyId(String id) { /* fijo */ }
    }

    @BeforeAll
    static void boot() throws Exception {
        DBConfigurationBuilder cfg = DBConfigurationBuilder.newBuilder();
        cfg.setPort(0);
        db = DB.newEmbeddedDB(cfg.build());
        db.start();
        db.createDB("benjagestfisctest");

        DriverManagerDataSource ds =
                new DriverManagerDataSource(cfg.getURL("benjagestfisctest"), "root", "");
        Flyway.configure().dataSource(ds).locations("classpath:db/migration")
                .outOfOrder(true).load().migrate();
        jdbc = new JdbcTemplate(ds);
        // persist=false en todas las llamadas, asi que no hace falta el
        // servicio de usuario (solo lo usa al guardar la declaracion).
        service = new AeatExtraModelsService(jdbc, new FixedTenant(), new ObjectMapper(), null);

        jdbc.update("INSERT INTO companies (id, legal_name, company_type) "
                + "VALUES (?, 'Benjamin Recio', 'CLIENT')", COMPANY);
        fy = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO fiscal_years (id, company_id, year_number, start_date, end_date, status)
                VALUES (?, ?, 2026, ?, ?, 'OPEN')
                """, fy, COMPANY, Date.valueOf("2026-01-01"), Date.valueOf("2026-12-31"));

        // El tipo de cuenta no interviene en estas consultas, que filtran por
        // el CODIGO; se usa ASSET como en los demas tests de integracion.
        cuenta705 = cuenta("705", "Prestaciones de servicios", true);
        cuenta477 = cuenta("477", "H.P. IVA repercutido", true);
        cuenta640 = cuenta("640", "Sueldos y salarios", true);
        cuenta572 = cuenta("572", "Bancos", true);

        customerId = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO customers (id, company_id, legal_name, tax_identifier)
                VALUES (?, ?, 'Cliente unico', 'X1111111X')
                """, customerId, COMPANY);

        // --- Las nueve facturas del 4T, todas VALIDADAS ---
        // Ocho con el asiento SIN el tipo de IVA (el caso roto) y una con el
        // tipo grabado (la unica que el 303 veia).
        factura("FRA-2026-0017", "2026-10-02", "1050.00", "220.50", null);
        factura("FRA-2026-0018", "2026-10-09", "1050.00", "220.50", null);
        factura("FRA-2026-0019", "2026-10-16", "825.00", "173.25", null);
        factura("FRA-2026-0020", "2026-10-23", "1050.00", "220.50", null);
        factura("FRA-2026-0021", "2026-10-30", "1050.00", "220.50", new BigDecimal("21"));
        factura("FRA-2026-0022", "2026-11-06", "1050.00", "220.50", null);
        factura("FRA-2026-0023", "2026-11-13", "1050.00", "220.50", null);
        factura("FRA-2026-0024", "2026-11-20", "1050.00", "220.50", null);
        factura("FRA-2026-0025", "2026-11-27", "1050.00", "220.50", null);

        // --- Una nomina del 4T: asiento, sin factura de compra detras ---
        String nomina = asiento("2026-10-31", "Nomina octubre");
        linea(nomina, cuenta640, "1560.41", "0", null);
        linea(nomina, cuenta572, "0", "1560.41", null);

        // --- El PAGO de un 303 anterior, contabilizado en el 4T ---
        // Liquida la cuenta 477 con un cargo. Lo detecto Benjamin: "ten en
        // cuenta que se hacen los pagos de los modelos, quizas por eso te sale
        // a cero". No lleva ninguna cuenta de ingresos, asi que no es una venta
        // y no puede tocar el IVA repercutido del trimestre.
        String pago = asiento("2026-10-20", "Pago del 303 del 3T");
        linea(pago, cuenta477, "900.00", "0", null);
        linea(pago, cuenta572, "0", "900.00", null);
    }

    @AfterAll
    static void stop() throws Exception {
        if (db != null) db.stop();
    }

    // ====================================================================
    //  303
    // ====================================================================

    /**
     * La cuota devengada tiene que ser la de las NUEVE facturas, no la de la
     * única cuyo asiento llevaba el tipo grabado.
     *
     * <p>8 × 220,50 + 173,25 = 1.937,25 €, que es exactamente lo que marca la
     * cuenta 477 en su contabilidad.
     */
    @Test
    void elIvaRepercutidoSaleDeLasFacturas_noDelTipoGrabadoEnElAsiento() {
        AeatExtraModelsService.Model303View v = service.generate303(2026, 4, false);

        assertEquals(0, new BigDecimal("1937.25").compareTo(v.repercutido().totalIva()),
                "antes salia 220,50: solo veia la factura cuyo asiento tenia el tipo. "
                + "Obtenido: " + v.repercutido().totalIva());
    }

    /** Y las bases, repartidas por tipo, tienen que ser las de las facturas. */
    @Test
    void lasBasesPorTipoSonLasDeLasFacturas() {
        AeatExtraModelsService.Model303View v = service.generate303(2026, 4, false);

        // 8 × 1.050 + 825 = 9.225, el mismo importe que el cuadro de mando da
        // como ingresos del periodo.
        assertEquals(0, new BigDecimal("9225.00").compareTo(v.repercutido().base21()),
                "obtenido: " + v.repercutido().base21());
    }

    /**
     * El resultado del modelo, que es lo que se paga. Sin IVA soportado ni
     * compensaciones, coincide con la cuota devengada.
     */
    @Test
    void elResultadoDelTrimestreYaNoSePierdeMilSetecientos() {
        AeatExtraModelsService.Model303View v = service.generate303(2026, 4, false);

        assertEquals(0, new BigDecimal("1937.25").compareTo(v.resultadoRegimen()),
                "obtenido: " + v.resultadoRegimen());
    }

    /**
     * El asiento del PAGO de un modelo anterior NO puede bajar el IVA
     * repercutido del trimestre.
     *
     * <p>Lo encontró Benjamin, no estos tests. Al leer también las ventas
     * contabilizadas a mano, se colaba el asiento con el que se liquida la
     * cuenta 477 al pagar el 303: su cargo entraba en negativo y <b>anulaba el
     * IVA del trimestre entero</b>. En producción, el 1T, el 2T y el 3T daban
     * 0,00 € de cuota devengada —porque esos modelos ya estaban pagados— y el
     * 4T no, porque todavía no lo estaba. Una venta de verdad lleva una línea
     * de ingresos en el haber; un pago de impuestos, no.
     */
    @Test
    void elAsientoDelPagoDeUnModeloNoAnulaElIvaDelTrimestre() {
        AeatExtraModelsService.Model303View v = service.generate303(2026, 4, false);

        assertEquals(0, new BigDecimal("1937.25").compareTo(v.repercutido().totalIva()),
                "el cargo en la 477 del pago se estaba restando del IVA repercutido. "
                + "Obtenido: " + v.repercutido().totalIva());
    }

    // ====================================================================
    //  130
    // ====================================================================

    /**
     * Las nóminas son gasto deducible en IRPF, se contabilicen con factura o
     * sin ella. Antes, al leer solo {@code purchase_invoices}, no restaban.
     */
    @Test
    void elCientoTreintaRestaLasNominasAunqueNoHayaFactura() {
        AeatExtraModelsService.Model130View v = service.generate130(2026, 4, false);

        assertEquals(0, new BigDecimal("1560.41").compareTo(v.gastos()),
                "antes salia 0,00: la nomina no tiene factura de compra detras. "
                + "Obtenido: " + v.gastos());
    }

    /** Los ingresos del 130 siguen siendo los de las facturas validadas. */
    @Test
    void losIngresosDelCientoTreintaSonLasFacturasValidadas() {
        AeatExtraModelsService.Model130View v = service.generate130(2026, 4, false);

        assertEquals(0, new BigDecimal("9225.00").compareTo(v.ingresos()),
                "obtenido: " + v.ingresos());
    }

    /** PAR: 4T de 2026 al 10 %, y en 2027 se mantiene el tipo ya presentado. */
    @Test
    void elCientoTreintaUsaLasReglasDelTrimestreYMantieneElTipoDelAnio() {
        assertEquals(0, new BigDecimal("10").compareTo(service.generate130(2026, 4, false).hardExpensePct()));
        assertEquals(0, new BigDecimal("19").compareTo(service.generate130(2027, 2, false).tipo()));
        jdbc.update("""
                INSERT INTO tax_filings (id, company_id, tax_model_code, period_year,
                                         period_quarter, status, total_amount, data)
                VALUES (UUID(), ?, '130', 2027, 1, 'PRESENTED', 100, '{"tipo":"20"}')
                """, COMPANY);
        AeatExtraModelsService.Model130View v = service.generate130(2027, 2, false);
        assertEquals(0, new BigDecimal("20").compareTo(v.tipo()));
        assertEquals(true, v.tipoMantenido());
    }

    // ====================================================================
    //  Ayudas
    // ====================================================================

    private static String cuenta(String code, String name, boolean irpfDeducible) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO accounting_accounts
                       (id, company_id, code, name, account_type, active, irpf_deductible_default)
                VALUES (?, ?, ?, ?, 'ASSET', TRUE, ?)
                """, id, COMPANY, code, name, irpfDeducible);
        return id;
    }

    private static String asiento(String date, String concept) {
        String id = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO journal_entries (id, company_id, fiscal_year_id, entry_number,
                        entry_date, concept, status)
                VALUES (?, ?, ?, ?, ?, ?, 'POSTED')
                """, id, COMPANY, fy, ++entryNumber, Date.valueOf(date), concept);
        return id;
    }

    private static void linea(String entryId, String accountId, String debit, String credit,
                              BigDecimal vatRate) {
        jdbc.update("""
                INSERT INTO journal_entry_lines
                       (id, journal_entry_id, account_id, debit, credit, vat_rate)
                VALUES (?, ?, ?, ?, ?, ?)
                """, UUID.randomUUID().toString(), entryId, accountId,
                new BigDecimal(debit), new BigDecimal(credit), vatRate);
    }

    /**
     * Una factura validada con su asiento. {@code vatRateEnElAsiento} a
     * {@code null} reproduce el caso roto: la factura lleva su IVA, pero la
     * línea de ingreso del asiento no dice a qué tipo tributa.
     */
    private static void factura(String number, String date, String base, String iva,
                                BigDecimal vatRateEnElAsiento) {
        String id = UUID.randomUUID().toString();
        BigDecimal b = new BigDecimal(base);
        BigDecimal i = new BigDecimal(iva);
        String entry = asiento(date, "Factura " + number);

        // sales_invoices no tiene journal_entry_id (solo lo tiene
        // purchase_invoices); el vinculo va del asiento a la factura.
        jdbc.update("""
                INSERT INTO sales_invoices (id, company_id, customer_id, invoice_number,
                        invoice_date, status, subtotal, vat_total, total)
                VALUES (?, ?, ?, ?, ?, 'VALIDATED', ?, ?, ?)
                """, id, COMPANY, customerId, number, Date.valueOf(date), b, i, b.add(i));
        jdbc.update("""
                INSERT INTO sales_invoice_lines (id, invoice_id, description, quantity,
                        unit_price, vat_percent, line_subtotal, line_vat, line_total)
                VALUES (?, ?, 'Servicios', 1, ?, 21.00, ?, ?, ?)
                """, UUID.randomUUID().toString(), id, b, b, i, b.add(i));

        jdbc.update("UPDATE journal_entries SET source_type='SALES_INVOICE', source_id=? WHERE id=?",
                id, entry);
        linea(entry, cuenta705, "0", base, vatRateEnElAsiento);
        linea(entry, cuenta477, "0", iva, null);
    }
}
