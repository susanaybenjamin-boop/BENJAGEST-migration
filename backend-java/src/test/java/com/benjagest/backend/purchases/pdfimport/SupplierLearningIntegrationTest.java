package com.benjagest.backend.purchases.pdfimport;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.vorburger.mariadb4j.DB;
import ch.vorburger.mariadb4j.DBConfigurationBuilder;
import com.benjagest.backend.auth.CurrentUserService;
import com.benjagest.backend.purchases.pdfimport.SupplierTemplateService.Corrections;
import com.benjagest.backend.purchases.pdfimport.SupplierTemplateService.LearnResult;
import com.benjagest.backend.tenant.TenantContext;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * APR — al guardar un gasto importado se aprende lo corregido. PDF reales (datos
 * inventados) leídos por el camino de la importación, contra MariaDB real.
 */
class SupplierLearningIntegrationTest {

    private static final String COMPANY = "11111111-1111-1111-1111-111111111111";
    private static final String OTHER_COMPANY = "22222222-2222-2222-2222-222222222222";

    private static DB db;
    private static JdbcTemplate jdbc;
    private static PdfInvoiceReader reader;
    private static SupplierTemplateService service;
    private static String activeCompany = COMPANY;

    @BeforeAll
    static void boot() throws Exception {
        DBConfigurationBuilder cfg = DBConfigurationBuilder.newBuilder();
        cfg.setPort(0);
        db = DB.newEmbeddedDB(cfg.build());
        db.start();
        db.createDB("learning");
        DriverManagerDataSource ds = new DriverManagerDataSource(cfg.getURL("learning"), "root", "");
        Flyway.configure().dataSource(ds).locations("classpath:db/migration")
                .outOfOrder(true).load().migrate();
        jdbc = new JdbcTemplate(ds);
        jdbc.update("INSERT INTO companies (id, legal_name, tax_identifier) VALUES (?, ?, ?)",
                COMPANY, "Cliente Inventado SL", "B11111111");
        jdbc.update("INSERT INTO companies (id, legal_name, tax_identifier) VALUES (?, ?, ?)",
                OTHER_COMPANY, "Otra Inventada SL", "B22222222");
        TenantContext tenant = Mockito.mock(TenantContext.class);
        Mockito.when(tenant.getCurrentCompanyId()).thenAnswer(i -> activeCompany);
        reader = new PdfInvoiceReader(new PdfTextExtractor(), new InvoiceFieldsExtractor(), jdbc, tenant);
        service = new SupplierTemplateService(jdbc, tenant, Mockito.mock(CurrentUserService.class));
    }

    @AfterAll
    static void stop() throws Exception {
        if (db != null) db.stop();
    }

    @BeforeEach
    void clean() {
        activeCompany = COMPANY;
        jdbc.update("DELETE FROM supplier_extraction_templates");
    }

    // ------------------------------------------------------------------

    @Test
    void corregirElNumeroEnLaPrimeraArreglaLaSegunda() throws Exception {
        byte[] first = ferreteria("FV 26/0098", "4471", "05/01/2026", "100,00", "21,00", "121,00");
        byte[] second = ferreteria("FV 26/0131", "4471", "09/02/2026", "200,00", "42,00", "242,00");
        assertNotEquals("FV 26/0098", shown(first).invoiceNumber(), "el lector ya lo leía bien: caso inútil");

        LearnResult r = learn(first, c -> c.number = "FV 26/0098");

        assertEquals(List.of("INVOICE_NUMBER"), r.learned());
        assertEquals("FV 26/0131", shown(second).invoiceNumber());
        assertEquals(LocalDate.of(2026, 2, 9), shown(second).invoiceDate());
        assertEquals(0, shown(second).totalAmount().compareTo(new BigDecimal("242.00")));
    }

    @Test
    void numeroBajoSuCabecera() throws Exception {
        byte[] first = columnas("7/1204", "15/01/2026");
        byte[] second = columnas("7/1388", "15/02/2026");
        assertNotEquals("7/1204", shown(first).invoiceNumber());
        learn(first, c -> c.number = "7/1204");
        assertEquals("7/1388", shown(second).invoiceNumber());
    }

    @Test
    void otroProveedorYOtraEmpresaNoCambian() throws Exception {
        byte[] first = ferreteria("FV 26/0098", "4471", "05/01/2026", "100,00", "21,00", "121,00");
        byte[] other = normal("2026-015");
        var before = shown(other);
        assertEquals("2026-015", before.invoiceNumber());
        learn(first, c -> c.number = "FV 26/0098");
        assertEquals(before, shown(other));

        activeCompany = OTHER_COMPANY;
        assertEquals(reader.read(first).get(0).result(), shown(first));
    }

    @Test
    void numeroQueNoEstaEnElPdfNoSeAprende() throws Exception {
        byte[] first = ferreteria("FV 26/0098", "4471", "05/01/2026", "100,00", "21,00", "121,00");
        LearnResult r = learn(first, c -> c.number = "ZZ-999");
        assertEquals(List.of(), r.learned());
        assertEquals(List.of("INVOICE_NUMBER"), r.notFound());
        assertEquals(0, rows());
    }

    @Test
    void sinCorreccionesNoSeGuardaNada() throws Exception {
        LearnResult r = learn(normal("2026-015"), c -> { });
        assertEquals(List.of(), r.learned());
        assertEquals(List.of(), r.notFound());
        assertEquals(0, rows());
    }

    @Test
    void facturaDelMismoProveedorConOtroFormatoSigueLeyendoseBien() throws Exception {
        learn(ferreteria("FV 26/0098", "4471", "05/01/2026", "100,00", "21,00", "121,00"),
                c -> c.number = "FV 26/0098");
        byte[] otherLayout = pdf(
                new Object[]{50, 60, "FERRETERIA INVENTADA SL"},
                new Object[]{50, 75, "CIF: B12345674"},
                new Object[]{50, 120, "Factura nº: 2026/77"},
                new Object[]{50, 135, "Fecha factura: 01/03/2026"},
                new Object[]{350, 700, "Base imponible: 10,00"},
                new Object[]{350, 715, "IVA 21%: 2,10"},
                new Object[]{350, 730, "Total factura: 12,10"});
        assertEquals("2026/77", shown(otherLayout).invoiceNumber());
    }

    @Test
    void elNifCorregidoYDespuesElNumeroSeSuman() throws Exception {
        byte[] first = ferreteria("FV 26/0098", "4471", "05/01/2026", "100,00", "21,00", "121,00");
        byte[] second = ferreteria("FV 26/0131", "4471", "09/02/2026", "200,00", "42,00", "242,00");
        // Con el botón de siempre, aunque el NIF bueno no esté impreso.
        LearnResult button = service.learn(reader.read(first).get(0),
                edit(first, c -> c.nif = "B87654321"), "B11111111", true);
        assertTrue(button.learned().contains("EMITTER_NIF"));
        assertEquals("B87654321", shown(second).emitterNif());

        learn(first, c -> c.number = "FV 26/0098");
        assertEquals("B87654321", shown(second).emitterNif());
        assertEquals("FV 26/0131", shown(second).invoiceNumber());
        assertEquals(1, rows());
    }

    @Test
    void nifCorregidoSoloValeSiEstaImpreso() throws Exception {
        byte[] first = dosNif("B87654321", "31");
        byte[] second = dosNif("B87654321", "32");
        byte[] another = dosNif("B55555555", "9");
        String detected = reader.read(first).get(0).result().emitterNif();
        assertNotEquals("B87654321", detected);

        LearnResult r = learn(first, c -> c.nif = "B-87654321");
        assertEquals(List.of("EMITTER_NIF"), r.learned());
        assertEquals("B87654321", shown(second).emitterNif());
        assertEquals(detected, shown(another).emitterNif());

        LearnResult missing = learn(another, c -> c.nif = "A99999999");
        assertEquals(List.of("EMITTER_NIF"), missing.notFound());
    }

    @Test
    void fechaEImportes() throws Exception {
        byte[] first = importes("03/01/2026", "28/02/2026", "50,00", "10,50", "60,50", "300,00");
        byte[] second = importes("04/02/2026", "31/03/2026", "80,00", "16,80", "96,80", "500,00");
        learn(first, c -> {
            c.date = LocalDate.of(2026, 1, 3);
            c.base = new BigDecimal("50.00");
            c.vat = new BigDecimal("10.50");
            c.total = new BigDecimal("60.50");
            c.pct = new BigDecimal("21");
        });
        var s = shown(second);
        assertEquals(LocalDate.of(2026, 2, 4), s.invoiceDate());
        assertEquals(new BigDecimal("80.00"), s.baseAmount());
        assertEquals(new BigDecimal("16.80"), s.vatAmount());
        assertEquals(new BigDecimal("96.80"), s.totalAmount());
        assertEquals(0, s.vatPercent().compareTo(new BigDecimal("21")));
    }

    @Test
    void escaneadoSinPosiciones() {
        String ocr = """
                TALLER INVENTADO SL
                CIF B12345674
                Cliente 000574
                Orden %s
                Fecha 18/12/2026
                Base imponible 100,00
                IVA 21 21,00
                Total 121,00
                """;
        var first = PdfTextExtractor.syntheticLayoutFromText(ocr.formatted("TR-0450"));
        var second = PdfTextExtractor.syntheticLayoutFromText(ocr.formatted("TR-0512"));
        var rule = FieldRules.learn(first, FieldRules.Field.NUMBER, "TR-0450");
        assertEquals("TR-0512", FieldRules.find(second, FieldRules.Field.NUMBER, rule));
    }

    @Test
    void unTrozoDeOtroNumeroNoCuenta() {
        var doc = PdfTextExtractor.syntheticLayoutFromText("Documento 2026-0012\nTotal 121,00\n");
        assertEquals(null, FieldRules.learn(doc, FieldRules.Field.NUMBER, "0012"));
        assertEquals(null, FieldRules.learn(doc, FieldRules.Field.NUMBER, "121"));
        assertFalse(FieldRules.shapeOf("FV 26/0098").isEmpty());
    }

    // ------------------------------------------------------------------

    private static final class Form {
        String nif, name, number;
        LocalDate date;
        BigDecimal base, pct, vat, total;
    }

    private InvoiceFieldsExtractor.ExtractionResult shown(byte[] pdf) throws Exception {
        return service.applyLearned(reader.read(pdf).get(0));
    }

    private Corrections edit(byte[] pdf, java.util.function.Consumer<Form> change) throws Exception {
        var s = shown(pdf);
        Form f = new Form();
        f.nif = s.emitterNif();
        f.name = s.supplierName();
        f.number = s.invoiceNumber();
        f.date = s.invoiceDate();
        f.base = s.baseAmount();
        f.pct = s.vatPercent();
        f.vat = s.vatAmount();
        f.total = s.totalAmount();
        change.accept(f);
        return new Corrections(f.nif, f.name, f.number, f.date, f.base, f.pct, f.vat, f.total);
    }

    private LearnResult learn(byte[] pdf, java.util.function.Consumer<Form> change) throws Exception {
        return service.learn(reader.readAgain(pdf).get(0), edit(pdf, change), "B11111111", false);
    }

    private static int rows() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM supplier_extraction_templates", Integer.class);
    }

    private static byte[] ferreteria(String number, String customer, String date,
                                     String base, String vat, String total) throws Exception {
        return pdf(
                new Object[]{50, 60, "FERRETERIA INVENTADA SL"},
                new Object[]{50, 75, "CIF: B12345674"},
                new Object[]{350, 60, "CLIENTE INVENTADO SL"},
                new Object[]{350, 75, "NIF: B11111111"},
                new Object[]{50, 120, "Documento"}, new Object[]{150, 120, number},
                new Object[]{50, 135, "Nº"}, new Object[]{150, 135, customer},
                new Object[]{50, 150, "Fecha factura:"}, new Object[]{150, 150, date},
                new Object[]{50, 300, "Tornillos inventados"},
                new Object[]{350, 700, "Base imponible:"}, new Object[]{460, 700, base},
                new Object[]{350, 715, "Cuota IVA:"}, new Object[]{460, 715, vat},
                new Object[]{350, 730, "Total factura:"}, new Object[]{460, 730, total});
    }

    private static byte[] columnas(String number, String date) throws Exception {
        return pdf(
                new Object[]{50, 60, "PINTURAS INVENTADAS SL"},
                new Object[]{50, 75, "CIF: B12345674"},
                new Object[]{50, 120, "Cliente"}, new Object[]{150, 120, "Doc."}, new Object[]{250, 120, "Fecha"},
                new Object[]{50, 135, "4/3300"}, new Object[]{150, 135, number}, new Object[]{250, 135, date},
                new Object[]{350, 700, "Base imponible: 100,00"},
                new Object[]{350, 715, "Cuota IVA: 21,00"},
                new Object[]{350, 730, "Total factura: 121,00"});
    }

    private static byte[] normal(String number) throws Exception {
        return pdf(
                new Object[]{50, 60, "PAPELERIA INVENTADA SL"},
                new Object[]{50, 75, "CIF: B76543214"},
                new Object[]{50, 120, "Factura nº: " + number},
                new Object[]{50, 135, "Fecha factura: 05/01/2026"},
                new Object[]{350, 700, "Base imponible: 100,00"},
                new Object[]{350, 715, "Cuota IVA: 21,00"},
                new Object[]{350, 730, "Total factura: 121,00"});
    }

    /** El lector coge el primer NIF (la gestora de cobros), no el del proveedor. */
    private static byte[] dosNif(String supplierNif, String number) throws Exception {
        return pdf(
                new Object[]{50, 60, "COBROS INVENTADOS SL"},
                new Object[]{50, 75, "CIF: B12345674"},
                new Object[]{50, 120, "Factura nº: 2026/" + number},
                new Object[]{50, 135, "Fecha factura: 05/01/2026"},
                new Object[]{50, 500, "Emitida por cuenta de " + supplierNif},
                new Object[]{350, 700, "Base imponible: 100,00"},
                new Object[]{350, 715, "Cuota IVA: 21,00"},
                new Object[]{350, 730, "Total factura: 121,00"});
    }

    private static byte[] importes(String date, String due, String net, String vat,
                                   String total, String pending) throws Exception {
        return pdf(
                new Object[]{50, 60, "SUMINISTROS INVENTADOS SL"},
                new Object[]{50, 75, "CIF: B12345674"},
                new Object[]{50, 120, "Factura nº: 2026/1"},
                new Object[]{50, 135, "Vence"}, new Object[]{150, 135, due},
                new Object[]{50, 150, "Expedida"}, new Object[]{150, 150, date},
                new Object[]{50, 400, "Consumo"}, new Object[]{200, 400, net},
                new Object[]{50, 415, "Tributos"}, new Object[]{200, 415, vat},
                new Object[]{50, 430, "Importe recibo"}, new Object[]{200, 430, total},
                new Object[]{50, 600, "Total pendiente"}, new Object[]{200, 600, pending});
    }

    /** Cada elemento: x, y desde arriba, texto. */
    private static byte[] pdf(Object[]... texts) throws Exception {
        try (PDDocument doc = new PDDocument(); ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                for (Object[] t : texts) {
                    cs.beginText();
                    cs.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 10);
                    cs.newLineAtOffset((int) t[0], PDRectangle.A4.getHeight() - (int) t[1]);
                    cs.showText((String) t[2]);
                    cs.endText();
                }
            }
            doc.save(out);
            return out.toByteArray();
        }
    }
}
