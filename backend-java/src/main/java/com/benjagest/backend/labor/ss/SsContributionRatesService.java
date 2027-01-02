package com.benjagest.backend.labor.ss;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

/**
 * Tipos de cotización a la Seguridad Social POR AÑO (bloque PARAM-YEAR).
 *
 * <p>Tabla global {@code ss_contribution_rates}. El cálculo de nóminas lee
 * los tipos del año correspondiente (con fallback al último año disponible
 * &le; al pedido), de modo que cuando cambien los tipos solo hay que añadir
 * la fila del nuevo año desde la pantalla — sin tocar código.
 */
@Service
public class SsContributionRatesService {

    private final JdbcTemplate jdbc;

    public SsContributionRatesService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Tipos vigentes para un año. Si no existe la fila exacta, usa la del
     *  último año disponible &le; al pedido. Si NO hay ninguno (tabla vacía),
     *  lanza 422 — no se calcula con tipos a fuego (N3). V108 siembra 2026. */
    public Rates ratesForYear(int year) {
        List<Rates> rows = jdbc.query("""
                SELECT year, ee_common, ee_unemployment, ee_training, ee_mei,
                       er_common, er_unemployment, er_fogasa, er_training, er_mei,
                       default_at_ep, base_max_monthly, base_min_monthly, legal_reference
                  FROM ss_contribution_rates
                 WHERE year <= ?
                 ORDER BY year DESC LIMIT 1
                """, MAPPER, year);
        if (!rows.isEmpty()) return rows.get(0);
        // N3 — Sin fallback silencioso a 2026. V108 siembra 2026; si la tabla está
        // vacía es un error de configuración y NO se calcula con tipos a fuego que
        // podrían no ser los legales del año. Se falla de forma ruidosa.
        throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                "No hay tipos de cotización a la Seguridad Social configurados para "
                + year + " ni años anteriores. Ponlos en Parámetros por año → Cotización.");
    }

    /**
     * Tipos de DESEMPLEO del esquema TEMPORAL para el año (columnas V143).
     * Devuelve {@code [ee, er]} (trabajador, empresa). Fallback DEFENSIVO a los
     * valores legales 2026 (1,60 / 6,70) si no hay fila — nunca rompe el cálculo.
     */
    public BigDecimal[] unemploymentTemporalRates(int year) {
        List<BigDecimal[]> rows = jdbc.query("""
                SELECT ee_unemployment_temporal, er_unemployment_temporal
                  FROM ss_contribution_rates
                 WHERE year <= ?
                 ORDER BY year DESC LIMIT 1
                """, (rs, n) -> new BigDecimal[]{
                        rs.getBigDecimal("ee_unemployment_temporal"),
                        rs.getBigDecimal("er_unemployment_temporal")},
                year);
        if (rows.isEmpty() || rows.get(0)[0] == null || rows.get(0)[1] == null) {
            return new BigDecimal[]{new BigDecimal("1.60"), new BigDecimal("6.70")};
        }
        return rows.get(0);
    }

    /**
     * Cuota FIJA mensual de los contratos de FORMACIÓN EN ALTERNANCIA (V145).
     * Devuelve {@code [employee, employer]} en €/mes. A diferencia del resto de
     * tipos, NO hay fallback silencioso: si el año no está configurado se lanza
     * 422 — un formativo NO se calcula con porcentajes (sería incorrecto). V145
     * siembra 2026.
     */
    public BigDecimal[] formativoAlternanciaMonthlyQuotas(int year) {
        List<BigDecimal[]> rows = jdbc.query("""
                SELECT employee_monthly, employer_monthly
                  FROM formacion_alternancia_quotas
                 WHERE year <= ?
                 ORDER BY year DESC LIMIT 1
                """, (rs, n) -> new BigDecimal[]{
                        rs.getBigDecimal("employee_monthly"),
                        rs.getBigDecimal("employer_monthly")},
                year);
        if (rows.isEmpty() || rows.get(0)[0] == null || rows.get(0)[1] == null) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "No hay cuota fija de formación en alternancia configurada para " + year
                    + ". Ponla en Parámetros por año → Formación en alternancia.");
        }
        return rows.get(0);
    }

    /** PAR — Tramo de la cuota de solidaridad; {@code fromPct} = % sobre la base máxima. */
    public record SolidarityBand(BigDecimal fromPct, BigDecimal employerRate, BigDecimal employeeRate) {}

    /** Tramos vigentes; vacío antes de 2025, cuando la cuota no existía. */
    public List<SolidarityBand> solidarityBands(int year) {
        return jdbc.query("""
                SELECT from_pct, employer_rate, employee_rate FROM ss_solidarity_rates
                 WHERE year = (SELECT MAX(year) FROM ss_solidarity_rates WHERE year <= ?)
                 ORDER BY from_pct
                """, (rs, n) -> new SolidarityBand(rs.getBigDecimal("from_pct"),
                        rs.getBigDecimal("employer_rate"), rs.getBigDecimal("employee_rate")), year);
    }

    private static final org.springframework.jdbc.core.RowMapper<Rates> MAPPER = (rs, n) -> new Rates(
            rs.getInt("year"),
            rs.getBigDecimal("ee_common"), rs.getBigDecimal("ee_unemployment"),
            rs.getBigDecimal("ee_training"), rs.getBigDecimal("ee_mei"),
            rs.getBigDecimal("er_common"), rs.getBigDecimal("er_unemployment"),
            rs.getBigDecimal("er_fogasa"), rs.getBigDecimal("er_training"), rs.getBigDecimal("er_mei"),
            rs.getBigDecimal("default_at_ep"), rs.getBigDecimal("base_max_monthly"),
            rs.getBigDecimal("base_min_monthly"), rs.getString("legal_reference"));

    public record Rates(
            int year,
            BigDecimal eeCommon, BigDecimal eeUnemployment, BigDecimal eeTraining, BigDecimal eeMei,
            BigDecimal erCommon, BigDecimal erUnemployment, BigDecimal erFogasa,
            BigDecimal erTraining, BigDecimal erMei, BigDecimal defaultAtEp,
            BigDecimal baseMaxMonthly, BigDecimal baseMinMonthly,
            String legalReference
    ) {}
}
