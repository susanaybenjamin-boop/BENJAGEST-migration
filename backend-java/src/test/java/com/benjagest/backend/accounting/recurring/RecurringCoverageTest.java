package com.benjagest.backend.accounting.recurring;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

/** REC-YA-EXISTE — el aviso no debe ofrecer un recurrente que ya existe. */
class RecurringCoverageTest {

    private static BigDecimal eur(String v) { return new BigDecimal(v); }

    private static RecurringCoverage purchase(String nif, String amounts) {
        return RecurringCoverage.of("PURCHASE",
                "{\"supplierNif\":\"" + nif + "\",\"supplierName\":\"Tesorería General\"," + amounts + "}");
    }

    @Test
    void importeAcabadoEnCeroSeReconoce() {
        var c = purchase("Q0000000A", "\"baseAmount\":472.0,\"vatPercent\":0.0,\"totalAmount\":472.0");
        assertTrue(c.covers(null, "Q0000000A", "Tesorería General", eur("472.00")));
        assertFalse(c.covers(null, "Q0000000A", "Tesorería General", eur("328.11")));
        assertFalse(c.covers(null, "B11111111", "Tesorería General", eur("472.00")));
    }

    @Test
    void sinNifDecideElNombre() {
        var c = purchase("", "\"baseAmount\":50.0,\"vatPercent\":0");
        assertTrue(c.covers(null, "", "TESORERIA GENERAL", eur("50.00")));
        assertTrue(c.covers(null, "Q0000000A", "Tesorería General", eur("50")));
        assertFalse(c.covers(null, "", "Otra", eur("50.00")));
        assertFalse(c.covers(null, "", "", eur("50.00")));
    }

    @Test
    void ventaComparaElTotalConIvaYRetencion() {
        var c = RecurringCoverage.of("SALES_INVOICE",
                "{\"customerNif\":\"B-11111111\",\"customerLegalName\":\"Acme, S.L.\",\"lines\":"
                + "[{\"quantity\":1.0,\"unitPrice\":150.0,\"vatPercent\":21.0,\"retentionPercent\":15.0}]}");
        assertTrue(c.covers("id", "b11111111", "Acme", eur("159.00")));
        assertTrue(c.covers(null, null, "ACME SL", eur("159.00")));
        assertFalse(c.covers("id", "b11111111", "Acme", eur("181.50")));
    }

    @Test
    void jsonIlegibleNoCubreNada() {
        assertFalse(RecurringCoverage.of("PURCHASE", "{mal").covers(null, "X", "Y", eur("1")));
        assertFalse(RecurringCoverage.of("PURCHASE", null).covers(null, "X", "Y", eur("0")));
    }
}
