package com.benjagest.backend.labor.ss;

import java.math.BigDecimal;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;

/**
 * Bases de cotización a la SS por GRUPO DE COTIZACIÓN y AÑO (V121).
 *
 * <p>Tabla global {@code ss_contribution_group_bases}, editable desde la UI sin
 * tocar código (patrón "no-code" igual que {@code reta_tramos}): el asesor clona
 * el año y ajusta las cifras. La base mínima depende del grupo (1..11); la
 * máxima es común. Grupos 8-11 usan base DIARIA.
 *
 * <p><b>Consumo:</b> el motor de nóminas YA usa esta tabla desde
 * {@code PayslipService.resolveGroupCaps()} (V123, 2026-06-16): acota la base al
 * [mín del grupo del contrato, máx común]. Refinamientos pendientes (paso 4):
 * desglose BCCC/BCCP, tiempo parcial (base horaria) y grupos 8-11 (base diaria).
 */
@Service
public class SsGroupBasesService {

    private final JdbcTemplate jdbc;

    public SsGroupBasesService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Grupos de un año. Si no existe la fila exacta, usa el último año &le; al
     *  pedido (mismo fallback que el resto de tablas PARAM-YEAR). */
    public List<GroupBase> listByYear(int year) {
        Integer resolved = jdbc.query(
                "SELECT year_number FROM ss_contribution_group_bases WHERE year_number <= ? "
                        + "ORDER BY year_number DESC LIMIT 1",
                rs -> rs.next() ? rs.getInt(1) : null, year);
        if (resolved == null) return List.of();
        return jdbc.query("""
                SELECT id, year_number, cotiz_group, label, base_min, base_max,
                       is_daily, pending_validation
                  FROM ss_contribution_group_bases
                 WHERE year_number = ?
                 ORDER BY cotiz_group
                """, MAPPER, resolved);
    }

    private static final RowMapper<GroupBase> MAPPER = (rs, n) -> new GroupBase(
            rs.getInt("year_number"), rs.getShort("cotiz_group"), rs.getString("label"),
            rs.getBigDecimal("base_min"), rs.getBigDecimal("base_max"),
            rs.getBoolean("is_daily"), rs.getBoolean("pending_validation"));

    public record GroupBase(
            int yearNumber, short cotizGroup, String label,
            BigDecimal baseMin, BigDecimal baseMax,
            boolean daily, boolean pendingValidation) {}
}
