package com.benjagest.backend.purchases;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

/**
 * DUP-GUARDAR (2026-12-19) — el NIF del gasto se guarda limpio. Benjamin
 * metio a mano "23803500 H" y el escaneo leyo "23803500H": eran el mismo
 * proveedor pero el programa los veia distintos.
 */
class PurchaseInvoiceNifNormalizeTest {

    @Test
    void quitaEspaciosGuionesYPuntos() {
        assertEquals("23803500H", PurchaseInvoiceService.normalize("23803500 H"));
        assertEquals("23803500H", PurchaseInvoiceService.normalize(" 23803500-h "));
        assertEquals("23803500H", PurchaseInvoiceService.normalize("23.803.500-H"));
        assertEquals("B12345674", PurchaseInvoiceService.normalize("B-12345674"));
        assertEquals("ESW0184081H", PurchaseInvoiceService.normalize("ES W0184081H"));
    }

    @Test
    void vacioEsNulo() {
        assertNull(PurchaseInvoiceService.normalize(null));
        assertNull(PurchaseInvoiceService.normalize("   "));
        assertNull(PurchaseInvoiceService.normalize(" - "));
    }

    @Test
    void sqlLimpiaIgual() {
        assertEquals("REPLACE(REPLACE(REPLACE(UPPER(p.supplier_nif),' ',''),'-',''),'.','')",
                PurchaseInvoiceService.nifSql("p.supplier_nif"));
    }
}
