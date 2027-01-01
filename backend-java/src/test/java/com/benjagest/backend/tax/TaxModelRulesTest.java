package com.benjagest.backend.tax;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.benjagest.backend.aeat.TaxRegimeResolver;
import com.benjagest.backend.aeat.TaxRegimeResolver.Regime;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import org.junit.jupiter.api.Test;

/** MODELOS-TIPO — qué modelos salen a cada empresa y cuándo vencen. */
class TaxModelRulesTest {

    private static final List<String> ALL = List.of("100", "111", "115", "123", "130", "131", "180",
            "184", "190", "200", "202", "303", "322", "347", "349", "390", "411", "720");

    private static Set<String> models(Regime r, boolean retains, boolean rent, boolean intra) {
        var p = new TaxModelRules.Profile(r, false, retains, rent, intra);
        return new TreeSet<>(ALL.stream().filter(m -> TaxModelRules.applies(m, p)).toList());
    }

    @Test
    void cadaTipoDeEmpresaTieneLosSuyos() {
        assertEquals(Set.of("100", "130", "303", "347", "390"),
                models(Regime.ESTIMACION_DIRECTA, false, false, false));
        assertEquals(Set.of("100", "131", "303", "347", "390"),
                models(Regime.MODULOS, false, false, false));
        assertEquals(Set.of("200", "202", "303", "347", "390"),
                models(Regime.SOCIEDAD, false, false, false));
        assertEquals(Set.of("184", "303", "347", "390"),
                models(Regime.ATRIBUCION, false, false, false));
        assertEquals(Set.of("303", "347", "390"),
                models(Regime.DESCONOCIDO, false, false, false));
    }

    @Test
    void laActividadAnadeRetencionesEIntracomunitarias() {
        assertEquals(Set.of("100", "111", "115", "130", "180", "190", "303", "347", "349", "390"),
                models(Regime.ESTIMACION_DIRECTA, true, true, true));
    }

    @Test
    void formaJuridicaYRegimen() {
        assertEquals(Regime.ATRIBUCION, TaxRegimeResolver.classify("CB", null));
        assertEquals(Regime.ATRIBUCION, TaxRegimeResolver.classify("CB", "MODULOS"));
        assertEquals(Regime.SOCIEDAD, TaxRegimeResolver.classify("SC", null));
        assertEquals(Regime.SOCIEDAD, TaxRegimeResolver.classify("SC", "SOCIEDADES"));
        assertEquals(Regime.ATRIBUCION, TaxRegimeResolver.classify("SC", "ESTIMACION_DIRECTA"));
        assertEquals(Regime.SOCIEDAD, TaxRegimeResolver.classify("COOPERATIVA", null));
    }

    @Test
    void sinFormaJuridicaSeMiraLaLetraDelNif() {
        assertEquals("AUTONOMO", TaxRegimeResolver.legalFormFromNif("12345678Z"));
        assertEquals("AUTONOMO", TaxRegimeResolver.legalFormFromNif("X-1234567-L"));
        assertEquals("SL", TaxRegimeResolver.legalFormFromNif("ESB12345678"));
        assertEquals("CB", TaxRegimeResolver.legalFormFromNif("E12345678"));
        assertEquals("SC", TaxRegimeResolver.legalFormFromNif("J12345678"));
        assertNull(TaxRegimeResolver.legalFormFromNif("G12345678"));
        assertNull(TaxRegimeResolver.legalFormFromNif("PENDIENTE"));
        assertNull(TaxRegimeResolver.legalFormFromNif(null));
    }

    private static void due(String expected, String model, int year, Integer q, Integer m) {
        assertEquals(LocalDate.parse(expected), TaxFilingService.computeDeadline(model, year, q, m),
                model + " " + year + " T" + q + " M" + m);
    }

    /** Fechas leídas en el calendario del contribuyente 2027 de la AEAT. */
    @Test
    void plazosDelCalendarioOficial2027() {
        for (String m : List.of("303", "130", "131", "349")) due("2027-02-01", m, 2026, 4, null);
        for (String m : List.of("390", "190", "180", "184")) due("2027-02-01", m, 2026, null, null);
        for (String m : List.of("111", "115", "123")) due("2027-01-20", m, 2026, 4, null);
        due("2027-03-01", "347", 2026, null, null);
        due("2027-03-31", "720", 2026, null, null);
        due("2027-06-30", "100", 2026, null, null);
        due("2027-07-26", "200", 2026, null, null);
        due("2027-04-20", "202", 2027, null, 4);
        due("2027-10-20", "202", 2027, null, 10);
        due("2027-12-20", "202", 2027, null, 12);
        due("2027-04-20", "303", 2027, 1, null);
        due("2027-07-20", "130", 2027, 2, null);
        // Mensuales
        due("2027-02-01", "303", 2026, null, 12);
        due("2027-03-01", "303", 2027, null, 1);
        due("2027-08-30", "303", 2027, null, 7);
        due("2027-11-02", "303", 2027, null, 9); // sábado + domingo + 1 de noviembre
        due("2027-02-22", "111", 2027, null, 1);
        due("2027-08-20", "111", 2027, null, 7);
        due("2027-02-01", "349", 2026, null, 12);
        due("2027-02-22", "349", 2027, null, 1);
        due("2027-11-22", "349", 2027, null, 10);
    }
}
