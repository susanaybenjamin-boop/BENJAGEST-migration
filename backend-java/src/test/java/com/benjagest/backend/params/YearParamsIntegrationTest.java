package com.benjagest.backend.params;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import ch.vorburger.mariadb4j.DB;
import ch.vorburger.mariadb4j.DBConfigurationBuilder;
import com.benjagest.backend.labor.irpf.IrpfRetentionService;
import com.benjagest.backend.labor.ss.SsContributionRatesService;
import com.benjagest.backend.tenant.TenantContext;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.web.server.ResponseStatusException;

/**
 * PAR — V186 y los valores por año contra MariaDB real. La base "editada" llega
 * a V185 con cifras puestas a mano (como la de producción) y comprueba que V186
 * no las pisa; la "limpia" migra del tirón.
 */
class YearParamsIntegrationTest {

    private static DB db;
    private static JdbcTemplate edited;
    private static JdbcTemplate clean;

    @BeforeAll
    static void boot() throws Exception {
        DBConfigurationBuilder cfg = DBConfigurationBuilder.newBuilder();
        cfg.setPort(0);
        db = DB.newEmbeddedDB(cfg.build());
        db.start();
        db.createDB("paredited");
        db.createDB("parclean");

        DriverManagerDataSource e = new DriverManagerDataSource(cfg.getURL("paredited"), "root", "");
        flyway(e, "185");
        edited = new JdbcTemplate(e);
        edited.update("UPDATE reta_tramos SET quota_min = 111.11 WHERE year_number = 2026 AND ord = 0");
        edited.update("""
                INSERT INTO reta_tramos (id, year_number, ord, label, income_max_monthly,
                                         base_min, base_max, quota_min)
                VALUES (UUID(), 2027, 0, 'A mano', 670, 600, 700, 222.22)""");
        edited.update("""
                INSERT INTO ss_contribution_group_bases
                    (id, year_number, cotiz_group, label, base_min, base_max, is_daily, pending_validation)
                SELECT UUID(), 2027, cotiz_group, label, 1, 2, is_daily, FALSE
                  FROM ss_contribution_group_bases WHERE year_number = 2026""");
        edited.update("UPDATE ss_contribution_rates SET ee_mei = 0.16 WHERE year = 2026");
        flyway(e, "latest");

        DriverManagerDataSource c = new DriverManagerDataSource(cfg.getURL("parclean"), "root", "");
        flyway(c, "latest");
        clean = new JdbcTemplate(c);
    }

    private static void flyway(DriverManagerDataSource ds, String target) {
        Flyway.configure().dataSource(ds).locations("classpath:db/migration")
                .outOfOrder(true).target(target).load().migrate();
    }

    @AfterAll
    static void stop() throws Exception {
        if (db != null) db.stop();
    }

    @Test
    void laMigracionNoPisaLoIntroducidoAMano() {
        assertAmount("111.11", num(edited, "SELECT quota_min FROM reta_tramos WHERE year_number = 2026 AND ord = 0"));
        assertAmount("1", num(edited, "SELECT COUNT(*) FROM reta_tramos WHERE year_number = 2027"));
        assertAmount("222.22", num(edited, "SELECT quota_min FROM reta_tramos WHERE year_number = 2027"));
        assertAmount("2", num(edited, "SELECT MAX(base_max) FROM ss_contribution_group_bases WHERE year_number = 2027"));
        assertAmount("0.16", num(edited, "SELECT ee_mei FROM ss_contribution_rates WHERE year = 2026"));
    }

    @Test
    void laMigracionCorrigeReta2026SiNadieLaToco_yCrea2027EnTodosLosBloques() {
        assertAmount("205.88", num(clean, "SELECT quota_min FROM reta_tramos WHERE year_number = 2026 AND ord = 0"));
        assertAmount("15", num(clean, "SELECT COUNT(*) FROM reta_tramos WHERE year_number = 2027"));
        for (var b : new YearParamsService(clean).blocks(2027)) {
            assertTrue(b.own(), b.code());
        }
    }

    @Test
    void modelo130_reglasPorTrimestreYTipoReducido() {
        TaxYearParams p = new TaxYearParams(clean);
        assertRules("5", "2000", "20", p.model130("x", 2026, 3));
        assertRules("10", "3000", "20", p.model130("x", 2026, 4));
        assertRules("7", "2000", "20", p.model130("x", 2023, 4));
        assertRules("5", "2000", "19", p.model130("x", 2027, 1)); // sin actividad en 2025
    }

    @Test
    void sociedades_segunTamano() {
        var c2026 = new TaxYearParams(clean).corporate(2026);
        // Micro: 50.000 al 19 % + 50.000 al 21 %.
        assertAmount("20000", c2026.tax(bd("100000"), bd("999999")));
        assertAmount("23000", c2026.tax(bd("100000"), bd("1000000")));
        assertAmount("25000", c2026.tax(bd("100000"), bd("10000000")));
        assertAmount("0", c2026.tax(bd("-5"), bd("10")));
        var c2027 = new TaxYearParams(clean).corporate(2027);
        assertAmount("18500", c2027.tax(bd("100000"), bd("999999")));
    }

    @Test
    void irpf_sinModelo145_noEsCeroEn2027NiEnAniosSinEscala() {
        IrpfRetentionService irpf = irpf(clean);
        BigDecimal t2026 = irpf.progressivePercent(bd("24000"), 2026);
        assertTrue(t2026.signum() > 0);
        assertAmount(t2026.toPlainString(), irpf.progressivePercent(bd("24000"), 2027));
        assertAmount(t2026.toPlainString(), irpf.progressivePercent(bd("24000"), 2031));
    }

    @Test
    void irpf_reduccionParaSueldosBajosSoloDesde2027() {
        IrpfRetentionService irpf = irpf(clean);
        // 1.033,58 − 0,20 × (23.000 − 18.004) = 34,38 → 0,15 puntos sobre 23.000.
        assertClose("0.15", irpf.computeRate(2026, bd("23000"), bd("1495"), null)
                .subtract(irpf.computeRate(2027, bd("23000"), bd("1495"), null)));
        // Con 20.000, en 2026 manda el límite del 43 % (1.773 EUR) y en 2027 la cuota
        // ya reducida (2.044 − 634 = 1.410): 1,81 puntos. La reducción va ANTES del límite.
        assertClose("1.81", irpf.computeRate(2026, bd("20000"), bd("1300"), null)
                .subtract(irpf.computeRate(2027, bd("20000"), bd("1300"), null)));
        assertAmount("0", irpf.computeRate(2026, bd("30000"), bd("1950"), null)
                .subtract(irpf.computeRate(2027, bd("30000"), bd("1950"), null)));
    }

    @Test
    void solidaridad_tramosDelAnio_yNingunoAntesDe2026() {
        var ss = new SsContributionRatesService(clean);
        assertEquals(3, ss.solidarityBands(2026).size());
        assertAmount("1.15", ss.solidarityBands(2027).get(0).employerRate());
        assertTrue(ss.solidarityBands(2024).isEmpty());
    }

    @Test
    void clonar_creaSoloLoQueFalta_yNuncaSobrescribe() {
        YearParamsService s = new YearParamsService(edited);
        // 2030 ya tiene tramos RETA propios: clonar no debe tocarlos.
        List<Map<String, String>> reta = new ArrayList<>(s.rows(2030, "RETA"));
        Map<String, String> row = new LinkedHashMap<>(reta.get(0));
        row.put("quota_min", "333.33");
        s.save(2030, "RETA", List.of(row));

        List<String> created = s.cloneInto(2030);
        assertFalse(created.contains("RETA"));
        assertEquals(YearParamBlock.values().length - 1, created.size());
        assertEquals("333.33", s.rows(2030, "RETA").get(0).get("quota_min"));
        assertTrue(s.blocks(2030).stream().allMatch(YearParamsService.BlockInfo::own));
        // Lo copiado es igual que el origen, salvo la referencia, marcada sin revisar.
        assertEquals(s.rows(2027, "IRPF_SCALE"), s.rows(2030, "IRPF_SCALE"));
        assertEquals("Copiado de 2027, sin revisar", s.rows(2030, "MODEL130").get(0).get("legal_reference"));
        assertEquals("true", s.rows(2030, "SS_GROUPS").get(0).get("pending_validation"));

        var ex = assertThrows(ResponseStatusException.class, () -> s.cloneInto(2030));
        assertEquals(HttpStatus.CONFLICT, ex.getStatusCode());
        assertEquals("333.33", s.rows(2030, "RETA").get(0).get("quota_min"));
    }

    @Test
    void guardar_rechazaVaciosNegativosYFilasDeMenos_sinPerderLoAnterior() {
        YearParamsService s = new YearParamsService(clean);
        for (String malo : List.of("", "-1", "abc", "1,5", "101", "1.23456")) {
            Map<String, String> row = new LinkedHashMap<>(s.rows(2027, "MODEL130").get(0));
            row.put("rate", malo);
            assertEquals(HttpStatus.BAD_REQUEST, assertThrows(ResponseStatusException.class,
                    () -> s.save(2027, "MODEL130", List.of(row)), malo).getStatusCode());
        }
        assertThrows(ResponseStatusException.class,
                () -> s.save(2027, "SS_GROUPS", s.rows(2027, "SS_GROUPS").subList(0, 5)));
        assertThrows(ResponseStatusException.class,
                () -> s.save(2027, "IRPF_SCALE", s.rows(2027, "IRPF_SCALE").subList(1, 3)));
        assertEquals("20.00", s.rows(2027, "MODEL130").get(0).get("rate"));
        assertEquals(11, s.rows(2027, "SS_GROUPS").size());
    }

    @Test
    void todosLosBloquesSePuedenGuardarTalComoSeLeen() {
        YearParamsService s = new YearParamsService(clean);
        for (YearParamBlock b : YearParamBlock.values()) {
            var before = s.rows(2027, b.name());
            assertFalse(before.isEmpty(), b.name());
            assertEquals(before, s.save(2027, b.name(), before), b.name());
        }
    }

    private static IrpfRetentionService irpf(JdbcTemplate jdbc) {
        return new IrpfRetentionService(jdbc, Mockito.mock(TenantContext.class));
    }

    private static void assertClose(String expected, BigDecimal actual) {
        assertTrue(actual.subtract(bd(expected)).abs().compareTo(bd("0.01")) <= 0,
                "esperado ~" + expected + " pero fue " + actual);
    }

    private static void assertRules(String pct, String cap, String rate, TaxYearParams.Applied130 a) {
        assertAmount(pct, a.rules().hardExpensePct());
        assertAmount(cap, a.rules().hardExpenseCap());
        assertAmount(rate, a.rules().rate());
    }

    private static BigDecimal num(JdbcTemplate jdbc, String sql) {
        return jdbc.queryForObject(sql, BigDecimal.class);
    }

    private static BigDecimal bd(String s) { return new BigDecimal(s); }

    private static void assertAmount(String expected, BigDecimal actual) {
        assertEquals(0, bd(expected).compareTo(actual), "esperado " + expected + " pero fue " + actual);
    }
}
