package com.benjagest.backend.purchases.pdfimport;

import static org.junit.jupiter.api.Assertions.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/**
 * OCR-UPLOAD (2026-12-19) — texto que devuelve Tesseract para la factura
 * escaneada de ropa de trabajo que Benjamin no pudo importar el 18-12-2026.
 * Formato típico de programa de tienda: totales "Base Imponible % IVA % RE"
 * con el total en la línea de debajo y DNI del emisor con guion.
 */
class InvoiceFieldsExtractorScannedTest {

    private final InvoiceFieldsExtractor extractor = new InvoiceFieldsExtractor();

    private static final String OCR_TEXT = """
            SERGIO RODRIGUEZ a F ACTU R A
            AVDA/MOTRIL 25 1º D
            : 18680-SALOBRENA
            23803500-H BENJAMIN RECIO LOPEZ
            C/HERRERIA Nº59
            18140-LA ZUBIA
            [Número | 26383 | Fecha 18/12/2026 74668351-R 000574
            ' Pag. 1
            Código Descripción . Cant. Precio/u Dto. %l Importe
            103030X PANTALON MULTIBOLSILLOS PRO 2 25,00 0 21 50,00
            ANETO SUDADERA CREMALLERA PERSO. 2 13,00 o 21 26,00
            DOGO CAMISETA ALGODON PERSO. 5 7,00 0 21 35,00
            WOERKTEAM CINTURON ELASTICO 1 7,00 O 21 7,00
            REPORTER CHALECO MULTIBOLSILLOS PERSO. 1 22,00 0 21 22,00
            oe
            Descuento Base Imponible % IVA % RE
            % 140,00 21 29,40 0 0,00
            169,40 Euros
            FORMA DE PAGO: Fecha Concepto Importe
            DOMICILIACIÓN:
            C.C.C.:
            """;

    @Test
    void ropaTrabajo_totalesConRecargoYTotalDebajo() {
        var r = extractor.extract(OCR_TEXT);
        assertEquals(0, new BigDecimal("140.00").compareTo(r.baseAmount()), "base");
        assertEquals(0, new BigDecimal("29.40").compareTo(r.vatAmount()), "cuota IVA");
        assertEquals(0, new BigDecimal("169.40").compareTo(r.totalAmount()), "total");
        assertEquals(LocalDate.of(2026, 12, 18), r.invoiceDate(), "fecha");
    }

    @Test
    void ropaTrabajo_detectaDniConGuion() {
        var r = extractor.extract(OCR_TEXT);
        assertTrue(r.allDetectedNifs().contains("23803500H"), "NIF detectados: " + r.allDetectedNifs());
    }

    @Test
    void ropaTrabajo_volcado() {
        var r = extractor.extract(OCR_TEXT);
        System.out.println("NIF emisor=" + r.emitterNif() + " num=" + r.invoiceNumber()
                + " fecha=" + r.invoiceDate() + " base=" + r.baseAmount() + " iva%=" + r.vatPercent()
                + " cuota=" + r.vatAmount() + " total=" + r.totalAmount() + " conf=" + r.confidence());
    }
}
