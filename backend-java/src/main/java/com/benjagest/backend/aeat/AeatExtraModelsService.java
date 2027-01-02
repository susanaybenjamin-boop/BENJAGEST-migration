package com.benjagest.backend.aeat;

import com.benjagest.backend.auth.CurrentUserService;
import com.benjagest.backend.params.TaxYearParams;
import com.benjagest.backend.tenant.TenantContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Generadores de los modelos AEAT extra (347, 390, 190).
 *
 * <p>Cada método {@code generate347/390/190} calcula los datos sobre las
 * facturas/asientos del año y los persiste en {@code tax_filings} con
 * status DRAFT. El asesor luego revisa y cambia a READY → PRESENTED.
 *
 * <p>Los formatos AEAT oficiales (líneas posicionales para subir a
 * AEAT) los emite {@link AeatModelFormatter} como sub-slice — aquí solo
 * generamos el JSON estructurado con las casillas calculadas, que es lo
 * que la UI muestra y la prepresentación valida.
 *
 * <h2>Modelo 347 — Operaciones con terceros</h2>
 * Recolecta todas las facturas emitidas y recibidas del año. Agrupa por
 * NIF de cliente/proveedor. Si la suma anual con un NIF supera
 * <b>3.005,06€</b> (umbral legal histórico), se incluye desglosado por
 * trimestres.
 *
 * <h2>Modelo 390 — Resumen anual IVA</h2>
 * Agrega los 303 del año por casilla. Casillas principales: bases por
 * tipo (4/10/21%) y por tipo de operación (B2B, B2C, intracom),
 * IVA repercutido total, IVA soportado deducible, resultado.
 *
 * <h2>Modelo 190 — Resumen anual retenciones IRPF</h2>
 * Suma de retenciones practicadas en el año (cuenta 4751), agrupadas por
 * perceptor (empleados → clave A, profesionales → clave G).
 */
@Service
public class AeatExtraModelsService {

    private final JdbcTemplate jdbcTemplate;
    private final TenantContext tenantContext;
    private final ObjectMapper objectMapper;
    private final CurrentUserService currentUserService;
    /** PAR — umbral del 347 y reglas del 130, por año y editables. */
    private final TaxYearParams yearParams;

    public AeatExtraModelsService(JdbcTemplate jdbcTemplate, TenantContext tenantContext,
                                    ObjectMapper objectMapper,
                                    CurrentUserService currentUserService) {
        this.jdbcTemplate = jdbcTemplate;
        this.tenantContext = tenantContext;
        this.objectMapper = objectMapper;
        this.currentUserService = currentUserService;
        this.yearParams = new TaxYearParams(jdbcTemplate);
    }

    // ====================================================================
    //  Modelo 347
    // ====================================================================

    @Transactional
    public Model347View generate347(int year, boolean persist) {
        String companyId = tenantContext.getCurrentCompanyId();
        Map<String, NifTotals> bySupplier = new LinkedHashMap<>();
        Map<String, NifTotals> byCustomer = new LinkedHashMap<>();

        // Adquisiciones (purchase_invoices).
        List<Object[]> purchaseRows = jdbcTemplate.query("""
                SELECT supplier_nif, supplier_name, invoice_date, total_amount
                  FROM purchase_invoices
                 WHERE company_id = ?
                   AND YEAR(invoice_date) = ?
                   AND status = 'POSTED'
                """, (rs, n) -> new Object[]{
                        rs.getString("supplier_nif"),
                        rs.getString("supplier_name"),
                        rs.getDate("invoice_date").toLocalDate(),
                        rs.getBigDecimal("total_amount")},
                companyId, year);
        for (Object[] r : purchaseRows) {
            String nif = (String) r[0];
            String name = (String) r[1];
            // Incluimos también proveedores SIN NIF (la asesoría lo rellena en el editor);
            // se agrupan por nombre. Solo se descartan filas sin NIF y sin nombre.
            if ((nif == null || nif.isBlank()) && (name == null || name.isBlank())) continue;
            boolean hasNif = nif != null && !nif.isBlank();
            String key = hasNif ? "NIF:" + nif.toUpperCase().trim()
                    : "NAME:" + (name == null ? "" : name.toUpperCase().trim());
            bySupplier.computeIfAbsent(key,
                    k -> new NifTotals(name, hasNif ? nif.toUpperCase().trim() : ""))
                    .add((LocalDate) r[2], (BigDecimal) r[3]);
        }

        // Entregas (sales_invoices). No tiene customer_nif directo en V2,
        // pero sí customer_legal_name. Para el 347 vamos por customer_id
        // si hay customers; si no, solo por legal_name (el asesor lo
        // revisará — esto es el behavior 80%).
        List<Object[]> salesRows = jdbcTemplate.query("""
                SELECT c.legal_name AS customer_legal_name,
                       COALESCE(c.tax_identifier, '') AS customer_nif,
                       s.invoice_date, s.total AS total_amount
                  FROM sales_invoices s
                  JOIN customers c ON c.id = s.customer_id
                 WHERE s.company_id = ?
                   AND YEAR(s.invoice_date) = ?
                   AND s.status = 'VALIDATED'
                """, (rs, n) -> new Object[]{
                        rs.getString("customer_legal_name"),
                        rs.getString("customer_nif"),
                        rs.getDate("invoice_date").toLocalDate(),
                        rs.getBigDecimal("total_amount")},
                companyId, year);
        for (Object[] r : salesRows) {
            String name = (String) r[0];
            String nif = (String) r[1];
            if (name == null || name.isBlank()) continue;
            // Clave por NIF si existe; si no, por nombre (el asesor corrige el NIF en el editor).
            boolean hasNif = nif != null && !nif.isBlank();
            String key = hasNif ? "NIF:" + nif.toUpperCase().trim() : "NAME:" + name.toUpperCase().trim();
            byCustomer.computeIfAbsent(key, k -> new NifTotals(name, hasNif ? nif.toUpperCase().trim() : ""))
                    .add((LocalDate) r[2], (BigDecimal) r[3]);
        }

        // Filtrar por el umbral del año (3.005,06 EUR desde hace años).
        BigDecimal threshold = yearParams.threshold347(year);
        List<Model347Row> rows = new ArrayList<>();
        for (Map.Entry<String, NifTotals> e : bySupplier.entrySet()) {
            if (e.getValue().total.compareTo(threshold) > 0) {
                NifTotals t = e.getValue();
                rows.add(new Model347Row("A", t.nif, t.name,
                        t.q1, t.q2, t.q3, t.q4, t.total));
            }
        }
        for (Map.Entry<String, NifTotals> e : byCustomer.entrySet()) {
            if (e.getValue().total.compareTo(threshold) > 0) {
                NifTotals t = e.getValue();
                rows.add(new Model347Row("B", t.nif, t.name,
                        t.q1, t.q2, t.q3, t.q4, t.total));
            }
        }

        BigDecimal totalAdquisiciones = bySupplier.values().stream()
                .filter(t -> t.total.compareTo(threshold) > 0)
                .map(t -> t.total).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalEntregas = byCustomer.values().stream()
                .filter(t -> t.total.compareTo(threshold) > 0)
                .map(t -> t.total).reduce(BigDecimal.ZERO, BigDecimal::add);

        Model347View view = new Model347View(year, rows.size(),
                totalAdquisiciones, totalEntregas, rows);
        if (persist) persistFiling("347", year, null, view, view.totalEntregas().add(view.totalAdquisiciones()));
        return view;
    }

    // ====================================================================
    //  Modelo 349 — declaración recapitulativa de operaciones intracom
    //  (OPTYPE-3). Agrega por NIF del operador UE las adquisiciones (compras
    //  con operation_type='INTRACOM', clave A) y las entregas (ventas
    //  clasificadas como INTRACOM, clave E). Sin umbral: todo se declara. Se
    //  declara la BASE imponible, no el total con IVA.
    // ====================================================================

    @Transactional
    public Model349View generate349(int year, boolean persist) {
        return generate349(year, 1, 12, persist);
    }

    /** El 349 se presenta por trimestres o meses: solo cuentan los de su periodo. */
    @Transactional
    public Model349View generate349(int year, int fromMonth, int toMonth, boolean persist) {
        String companyId = tenantContext.getCurrentCompanyId();
        Map<String, NifTotals> bySupplier = new LinkedHashMap<>();
        Map<String, NifTotals> byCustomer = new LinkedHashMap<>();

        // Adquisiciones intracomunitarias (clave A) — compras INTRACOM.
        List<Object[]> compras = jdbcTemplate.query("""
                SELECT supplier_nif, supplier_name, invoice_date, base_amount
                  FROM purchase_invoices
                 WHERE company_id = ? AND operation_type = 'INTRACOM'
                   AND YEAR(invoice_date) = ? AND MONTH(invoice_date) BETWEEN ? AND ?
                   AND status = 'POSTED'
                """, (rs, n) -> new Object[]{
                        rs.getString("supplier_nif"), rs.getString("supplier_name"),
                        rs.getDate("invoice_date").toLocalDate(), rs.getBigDecimal("base_amount")},
                companyId, year, fromMonth, toMonth);
        for (Object[] r : compras) {
            String nif = (String) r[0], name = (String) r[1];
            if ((nif == null || nif.isBlank()) && (name == null || name.isBlank())) continue;
            boolean hasNif = nif != null && !nif.isBlank();
            String key = hasNif ? "NIF:" + nif.toUpperCase().trim()
                    : "NAME:" + (name == null ? "" : name.toUpperCase().trim());
            bySupplier.computeIfAbsent(key, k -> new NifTotals(name, hasNif ? nif.toUpperCase().trim() : ""))
                    .add((LocalDate) r[2], (BigDecimal) r[3]);
        }

        // Entregas intracomunitarias (clave E) — ventas INTRACOM.
        List<Object[]> ventas = jdbcTemplate.query("""
                SELECT c.legal_name AS name, COALESCE(c.tax_identifier,'') AS nif,
                       s.invoice_date, s.subtotal AS base
                  FROM sales_invoices s
                  JOIN customers c ON c.id = s.customer_id
                 WHERE s.company_id = ? AND s.operation_type = 'INTRACOM'
                   AND s.status = 'VALIDATED' AND YEAR(s.invoice_date) = ?
                   AND MONTH(s.invoice_date) BETWEEN ? AND ?
                """, (rs, n) -> new Object[]{
                        rs.getString("name"), rs.getString("nif"),
                        rs.getDate("invoice_date").toLocalDate(), rs.getBigDecimal("base")},
                companyId, year, fromMonth, toMonth);
        for (Object[] r : ventas) {
            String name = (String) r[0], nif = (String) r[1];
            if (name == null || name.isBlank()) continue;
            boolean hasNif = nif != null && !nif.isBlank();
            String key = hasNif ? "NIF:" + nif.toUpperCase().trim() : "NAME:" + name.toUpperCase().trim();
            byCustomer.computeIfAbsent(key, k -> new NifTotals(name, hasNif ? nif.toUpperCase().trim() : ""))
                    .add((LocalDate) r[2], (BigDecimal) r[3]);
        }

        List<Model349Row> rows = new ArrayList<>();
        for (NifTotals t : bySupplier.values()) {
            rows.add(new Model349Row("A", t.nif, t.name, t.q1, t.q2, t.q3, t.q4, t.total));
        }
        for (NifTotals t : byCustomer.values()) {
            rows.add(new Model349Row("E", t.nif, t.name, t.q1, t.q2, t.q3, t.q4, t.total));
        }
        BigDecimal totalAdq = bySupplier.values().stream()
                .map(t -> t.total).reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalEnt = byCustomer.values().stream()
                .map(t -> t.total).reduce(BigDecimal.ZERO, BigDecimal::add);

        Model349View view = new Model349View(year, rows.size(), totalAdq, totalEnt, rows);
        if (persist) persistFiling("349", year, null, view, totalAdq.add(totalEnt));
        return view;
    }

    // ====================================================================
    //  Modelo 390
    // ====================================================================

    @Transactional
    public Model390View generate390(int year, boolean persist) {
        String companyId = tenantContext.getCurrentCompanyId();

        // IVA repercutido del año desde los asientos POSTED (misma fuente que
        // el 303, sin filtro de trimestre).
        VatBreakdown rep = jdbcTemplate.queryForObject(SALES_VAT_BY_RATE_SQL,
                AeatExtraModelsService::mapRepercutido, companyId, year);
        // Bases soportadas por tipo (para las casillas 22/24/28) desde asientos.
        VatBreakdown sopBases = jdbcTemplate.queryForObject(PURCHASE_VAT_BY_RATE_SQL,
                AeatExtraModelsService::mapSoportado, companyId, year);

        // AUDIT-2 (2026-07-09): la CUOTA deducible del 390 se calcula como en
        // el 303 — prorrateada por vat_deductible_percent y ruteada por tipo de
        // operación — para que el resumen anual cuadre con la suma de los
        // cuatro trimestres. Antes deducía el 472 íntegro de los asientos: una
        // factura con IVA deducible al 50% deducía el 100% en el 390.
        List<PurchaseRow> comprasAnno = jdbcTemplate.query("""
                SELECT operation_type, investment_good,
                       COALESCE(SUM(base_amount),0)                            AS base,
                       COALESCE(SUM(vat_amount),0)                             AS cuota,
                       COALESCE(SUM(vat_amount * vat_deductible_percent / 100),0) AS ded
                  FROM purchase_invoices
                 WHERE company_id = ? AND status = 'POSTED'
                   AND YEAR(invoice_date) = ?
                 GROUP BY operation_type, investment_good
                """, (rs, n) -> new PurchaseRow(
                        rs.getString("operation_type"), rs.getBoolean("investment_good"),
                        rs.getBigDecimal("base"), rs.getBigDecimal("cuota"), rs.getBigDecimal("ded")),
                companyId, year);
        BigDecimal[] manualAnno = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN a.code LIKE '6%'   THEN l.debit END),0),
                       COALESCE(SUM(CASE WHEN a.code LIKE '472%' THEN l.debit END),0)
                  FROM journal_entry_lines l
                  JOIN journal_entries e ON e.id = l.journal_entry_id
                  JOIN accounting_accounts a ON a.id = l.account_id
                 WHERE e.company_id = ? AND e.status = 'POSTED' AND l.vat_rate IS NOT NULL
                   AND YEAR(e.entry_date) = ?
                   -- AUDIT resto (2026-07-09): un asiento puede pertenecer a una
                   -- factura sin llevar source_id (migrados/regenerados). La
                   -- factura guarda el vínculo inverso journal_entry_id — sin
                   -- esta 2ª condición su IVA deducía DOS veces (factura + "manual").
                   AND NOT EXISTS (SELECT 1 FROM purchase_invoices p
                       WHERE p.id = e.source_id OR p.journal_entry_id = e.id)
                """, (rs, n) -> new BigDecimal[]{nz(rs.getBigDecimal(1)), nz(rs.getBigDecimal(2))},
                companyId, year);
        List<PurchaseRow> filasAnno = new ArrayList<>(comprasAnno);
        if (manualAnno[0].signum() != 0 || manualAnno[1].signum() != 0) {
            filasAnno.add(new PurchaseRow("INTERIOR", false, manualAnno[0], manualAnno[1], manualAnno[1]));
        }
        Map<String, BigDecimal> dedAnno = routePurchases303(filasAnno);
        BigDecimal totalDeducibleAnno = nz(dedAnno.get("_total_deducible"));
        // Devengado por autorrepercusión (intracom/ISP) anual — igual que el 303.
        BigDecimal devengadoAutorrepAnno = nz(dedAnno.get("_devengado_autorrep"));
        VatBreakdown sop = new VatBreakdown(sopBases.base04(), sopBases.base10(),
                sopBases.base21(), sopBases.baseOtros(), BigDecimal.ZERO,
                totalDeducibleAnno);

        BigDecimal resultadoLiquidacion = computeResultadoIva(
                rep.totalIva.add(devengadoAutorrepAnno), totalDeducibleAnno);

        Map<String, Object> casillas = new LinkedHashMap<>();
        casillas.put("01_base04", rep.base04);
        casillas.put("02_base10", rep.base10);
        casillas.put("03_base21", rep.base21);
        casillas.put("base_otros_tipos", rep.baseOtros);
        casillas.put("cuota_otros_tipos", rep.cuotaOtros);
        casillas.put("06_iva_repercutido_total", rep.totalIva);
        casillas.put("22_base_soportada_04", sop.base04);
        casillas.put("24_base_soportada_10", sop.base10);
        casillas.put("28_base_soportada_21", sop.base21);
        casillas.put("33_iva_soportado_total", sop.totalIva);
        casillas.put("64_resultado_anual", resultadoLiquidacion);

        Model390View view = new Model390View(year, rep, sop, resultadoLiquidacion, casillas);
        if (persist) persistFiling("390", year, null, view, resultadoLiquidacion);
        return view;
    }

    // ====================================================================
    //  Modelo 190
    // ====================================================================

    /**
     * Retención de cada factura de profesional: el abono a la 4751 de su asiento
     * POSTED. Los alquileres (gasto en la 621) no entran: van al 115 y al 180. La
     * comparten el 111 y el 190 para que los cuatro trimestres cuadren con el año.
     */
    private static final String PROFESSIONAL_WITHHOLDINGS = """
            SELECT je.source_id AS pid, SUM(l.credit) AS retencion
              FROM journal_entries je
              JOIN journal_entry_lines l ON l.journal_entry_id = je.id
              JOIN accounting_accounts a ON a.id = l.account_id AND a.code LIKE '4751%'
             WHERE je.company_id = ? AND je.status = 'POSTED'
               AND je.source_type = 'PURCHASE_INVOICE'
               AND NOT EXISTS (
                   SELECT 1 FROM journal_entry_lines r
                     JOIN accounting_accounts ra ON ra.id = r.account_id AND ra.code LIKE '621%'
                    WHERE r.journal_entry_id = je.id AND r.debit > 0)
             GROUP BY je.source_id
            HAVING SUM(l.credit) > 0
            """;

    /**
     * Un perceptor por fila: clave A los trabajadores (sus nóminas del año menos las
     * anuladas, tengan retención o no: la percepción se declara igual) y clave G los
     * profesionales (solo sus facturas con retención). Mismas fuentes que el 111.
     */
    @Transactional
    public Model190View generate190(int year, boolean persist) {
        String companyId = tenantContext.getCurrentCompanyId();
        org.springframework.jdbc.core.RowMapper<Model190Row> mapper = (rs, n) -> new Model190Row(
                rs.getString("nif"), rs.getString("name"), rs.getString("clave"),
                rs.getBigDecimal("base"), rs.getBigDecimal("retencion"));
        // Sin NIF también salen: se ve el hueco y se rellena en el editor.
        List<Model190Row> rows = new ArrayList<>(jdbcTemplate.query("""
                SELECT COALESCE(MAX(UPPER(TRIM(e.tax_identifier))), '') AS nif,
                       MAX(e.full_name) AS name, 'A' AS clave,
                       SUM(p.gross_amount) AS base, SUM(p.irpf_amount) AS retencion
                  FROM payslips p
                  JOIN employees e ON e.id = p.employee_id
                 WHERE p.company_id = ? AND p.period_year = ? AND p.status <> 'CANCELLED'
                 GROUP BY COALESCE(NULLIF(UPPER(TRIM(e.tax_identifier)), ''), e.id)
                 ORDER BY name
                """, mapper, companyId, year));
        rows.addAll(jdbcTemplate.query("""
                SELECT COALESCE(MAX(UPPER(TRIM(p.supplier_nif))), '') AS nif,
                       COALESCE(MAX(p.supplier_name), '') AS name, 'G' AS clave,
                       SUM(p.base_amount) AS base, SUM(ret.retencion) AS retencion
                  FROM purchase_invoices p
                  JOIN (
                """ + PROFESSIONAL_WITHHOLDINGS + """
                       ) ret ON ret.pid = p.id
                 WHERE p.company_id = ? AND YEAR(p.invoice_date) = ?
                 GROUP BY COALESCE(NULLIF(UPPER(TRIM(p.supplier_nif)), ''), p.supplier_name, p.id)
                 ORDER BY name
                """, mapper, companyId, companyId, year));
        BigDecimal totalBase = rows.stream().map(Model190Row::base)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalRetenciones = rows.stream().map(Model190Row::retencion)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Model190View view = new Model190View(year, rows.size(),
                totalBase, totalRetenciones, rows);
        if (persist) persistFiling("190", year, null, view, totalRetenciones);
        return view;
    }

    // ====================================================================
    //  Modelo 111 — Retenciones IRPF (trabajo + actividades económicas)
    // ====================================================================

    /**
     * LIQ-111-CALC — Calcula las casillas del Modelo 111 de un trimestre.
     *
     * <p><b>I. Rendimientos del trabajo</b> (casillas 01/02/03) desde las
     * NÓMINAS del trimestre ({@code payslips}, todas menos las anuladas):
     * <ul>
     *   <li>01 nº de perceptores = empleados distintos con nómina en el periodo.</li>
     *   <li>02 importe de las percepciones = Σ bruto.</li>
     *   <li>03 importe de las retenciones = Σ IRPF retenido.</li>
     * </ul>
     * Es la fuente correcta: el 111 declara lo retenido a los trabajadores, y el
     * bruto/IRPF viven en la propia nómina, exista o no su asiento y esté validado
     * o no. Se cuentan todas las nóminas del trimestre menos las CANCELLED.
     *
     * <p><b>II. Rendimientos de actividades económicas</b> (07/08/09) desde las
     * FACTURAS RECIBIDAS con retención (profesionales, clave G): base y retención
     * (Σ abono a la 4751 de sus asientos POSTED del trimestre). Benjamin hoy no
     * factura con retención, pero el modelo lo contempla — igual que A3 lee
     * "Nóminas" + "Facturas Recibidas".
     *
     * <p>Casilla 28 = 03 + 09; casilla 30 (resultado a ingresar) = 28 (no
     * modelamos complementarias, casilla 29 = 0). {@code total_amount} del filing
     * = casilla 30, que es lo que el asiento de pago vaciará de la 4751.
     */
    @Transactional
    public Model111View generate111(int year, int quarter, boolean persist) {
        String companyId = tenantContext.getCurrentCompanyId();
        if (quarter < 1 || quarter > 4) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El modelo 111 es trimestral: el trimestre debe ser 1..4");
        }
        int fromMonth = (quarter - 1) * 3 + 1;
        int toMonth = quarter * 3;

        // I. Trabajo — desde las nóminas del trimestre (todas menos las anuladas).
        Map<String, Object> trabajo = jdbcTemplate.queryForMap("""
                SELECT COUNT(DISTINCT employee_id) AS perceptores,
                       COALESCE(SUM(gross_amount), 0) AS base,
                       COALESCE(SUM(irpf_amount), 0)  AS retencion
                  FROM payslips
                 WHERE company_id = ?
                   AND period_year = ?
                   AND period_month BETWEEN ? AND ?
                   AND status <> 'CANCELLED'
                """, companyId, year, fromMonth, toMonth);
        int trabajoPerceptores = ((Number) trabajo.get("perceptores")).intValue();
        BigDecimal trabajoBase = toBigDecimal(trabajo.get("base"));
        BigDecimal trabajoRetencion = toBigDecimal(trabajo.get("retencion"));

        // II. Actividades económicas — facturas recibidas con retención en el
        // trimestre. Retención = Σ abono a la 4751 de sus asientos POSTED.
        Map<String, Object> actividades = jdbcTemplate.queryForMap("""
                SELECT COUNT(*) AS perceptores,
                       COALESCE(SUM(p.base_amount), 0) AS base,
                       COALESCE(SUM(ret.retencion), 0) AS retencion
                  FROM purchase_invoices p
                  JOIN (
                """ + PROFESSIONAL_WITHHOLDINGS + """
                       ) ret ON ret.pid = p.id
                 WHERE p.company_id = ?
                   AND YEAR(p.invoice_date) = ?
                   AND QUARTER(p.invoice_date) = ?
                """, companyId, companyId, year, quarter);
        int actPerceptores = ((Number) actividades.get("perceptores")).intValue();
        BigDecimal actBase = toBigDecimal(actividades.get("base"));
        BigDecimal actRetencion = toBigDecimal(actividades.get("retencion"));

        BigDecimal total = trabajoRetencion.add(actRetencion); // casilla 28 = 30

        Model111View view = new Model111View(year, quarter,
                trabajoPerceptores, trabajoBase, trabajoRetencion,
                actPerceptores, actBase, actRetencion,
                total, total);
        if (persist) persistFiling("111", year, quarter, view, total);
        return view;
    }

    /** SUM(DECIMAL) puede volver como BigDecimal, o como Long/Integer cuando el
     *  COALESCE cae en el literal 0. Coerción robusta a BigDecimal para no
     *  arriesgar un ClassCastException según cómo tipe MariaDB la columna. */
    private static BigDecimal toBigDecimal(Object o) {
        if (o == null) return BigDecimal.ZERO;
        if (o instanceof BigDecimal b) return b;
        return new BigDecimal(o.toString());
    }

    // ====================================================================
    //  IVA desde la contabilidad (asientos POSTED), por tipo (vat_rate)
    // ====================================================================

    /** Bases de IVA REPERCUTIDO por tipo = haber de las líneas 7xx etiquetadas.
     *  Termina en YEAR(...)=? ; quien lo use añade el filtro de periodo.
     *  AUDIT-3 (2026-07-09): si el asiento viene de una factura de venta, esta
     *  debe seguir VALIDATED — una venta anulada (VOIDED/CANCELLED) cuyo
     *  asiento quedara POSTED no puede seguir repercutiendo IVA. Los asientos
     *  manuales (sin factura detrás) siguen contando. */
    /**
     * FISC-1 (2026-11-29) — IVA REPERCUTIDO del trimestre tomado de las
     * <b>FACTURAS de venta</b>, no del {@code vat_rate} de las líneas del
     * asiento.
     *
     * <p><b>Por qué se cambió.</b> El 303 derivaba la cuota del campo
     * {@code vat_rate} de cada línea 7xx del asiento. Ese campo puede quedar
     * vacío, y cuando lo está <b>el IVA de esa venta desaparece del modelo sin
     * que nada avise</b>. Pasó en producción: en el 4T de 2026, de nueve
     * facturas validadas e idénticas, ocho tenían el campo a NULL. El 303
     * calculaba 220,50 € de cuota devengada en lugar de 1.937,25 € — se
     * perdían <b>1.716,75 €</b> (8.175 € de base al 21 %). Lo mismo en el 3T,
     * con 9.307 € de base. El cuadro de mando de Contabilidad daba la cifra
     * correcta porque lee la cuenta 477 directamente, y de ahí el descuadre que
     * Benjamin detectó en el simulador.
     *
     * <p>La factura es la fuente fiable: {@code vat_percent} y {@code line_vat}
     * son obligatorios en cada línea y son los que salen impresos en el PDF que
     * tiene el cliente. La cuota se SUMA, no se deriva de la base: así el
     * modelo declara exactamente lo que dice la factura, sin diferencias de
     * redondeo línea a línea.
     *
     * <p>Se excluyen rectificativas y abonos, que van a las casillas 14/15 como
     * antes.
     */
    private static final String SALES_VAT_FROM_INVOICES_SQL = """
            SELECT
              COALESCE(SUM(CASE WHEN ABS(sil.vat_percent - 4) < 1
                            THEN sil.line_subtotal ELSE 0 END), 0) AS base04,
              COALESCE(SUM(CASE WHEN ABS(sil.vat_percent - 10) < 1
                            THEN sil.line_subtotal ELSE 0 END), 0) AS base10,
              COALESCE(SUM(CASE WHEN ABS(sil.vat_percent - 21) < 1
                            THEN sil.line_subtotal ELSE 0 END), 0) AS base21,
              COALESCE(SUM(CASE WHEN ABS(sil.vat_percent - 4) >= 1
                                 AND ABS(sil.vat_percent - 10) >= 1
                                 AND ABS(sil.vat_percent - 21) >= 1
                            THEN sil.line_subtotal ELSE 0 END), 0) AS base_otros,
              COALESCE(SUM(CASE WHEN ABS(sil.vat_percent - 4) >= 1
                                 AND ABS(sil.vat_percent - 10) >= 1
                                 AND ABS(sil.vat_percent - 21) >= 1
                            THEN sil.line_vat ELSE 0 END), 0) AS cuota_otros,
              COALESCE(SUM(sil.line_vat), 0) AS cuota_total
              FROM sales_invoice_lines sil
              JOIN sales_invoices si ON si.id = sil.invoice_id
             WHERE si.company_id = ? AND si.status = 'VALIDATED'
               AND NOT (si.invoice_type = 'RECTIFYING' OR si.subtotal < 0)
               AND YEAR(si.invoice_date) = ?
               AND MONTH(si.invoice_date) BETWEEN ? AND ?""";

    /**
     * FISC-1 — ventas contabilizadas a mano, SIN factura detrás. Son pocas pero
     * existen (en producción, 580 € en 2026) y antes sí entraban en el modelo,
     * así que leer solo las facturas las habría perdido. Base del haber de 7xx
     * y cuota del haber de 477, sin depender tampoco de {@code vat_rate}.
     */
    private static final String SALES_VAT_MANUAL_SQL = """
            SELECT
              COALESCE(SUM(CASE WHEN a.code LIKE '7%' AND a.code NOT LIKE '477%'
                            THEN l.credit - l.debit ELSE 0 END), 0) AS base,
              COALESCE(SUM(CASE WHEN a.code LIKE '477%'
                            THEN l.credit - l.debit ELSE 0 END), 0) AS cuota
              FROM journal_entry_lines l
              JOIN journal_entries e ON e.id = l.journal_entry_id
              JOIN accounting_accounts a ON a.id = l.account_id
             WHERE e.company_id = ? AND e.status = 'POSTED'
               AND (a.code LIKE '7%' OR a.code LIKE '477%')
               AND NOT EXISTS (SELECT 1 FROM sales_invoices sv WHERE sv.id = e.source_id)
               AND e.source_type <> 'SALES_INVOICE'
               AND e.source_type NOT LIKE 'YEAR_CLOSE%'
               -- El asiento tiene que ser UNA VENTA de verdad: con una linea de
               -- ingresos en el haber. Sin esta condicion se colaba el asiento
               -- del PAGO del propio 303, que carga la 477 para liquidarla; su
               -- importe entraba en negativo y ANULABA el IVA repercutido del
               -- trimestre. Se vio en produccion: T1 a T3 daban 0,00 de cuota
               -- devengada porque esos modelos ya estaban pagados, y el 4T no
               -- porque aun no lo estaba. Lo apunto Benjamin: "ten en cuenta
               -- que se hacen los pagos de los modelos, quizas por eso te sale
               -- a cero".
               AND EXISTS (SELECT 1 FROM journal_entry_lines lv
                             JOIN accounting_accounts av ON av.id = lv.account_id
                            WHERE lv.journal_entry_id = e.id
                              AND av.code LIKE '7%' AND av.code NOT LIKE '477%'
                              AND lv.credit > 0)
               AND YEAR(e.entry_date) = ?
               AND MONTH(e.entry_date) BETWEEN ? AND ?""";

    private static final String SALES_VAT_BY_RATE_SQL = """
            SELECT
              COALESCE(SUM(CASE WHEN ABS(l.vat_rate - 4) < 1 THEN l.credit ELSE 0 END), 0) AS base04,
              COALESCE(SUM(CASE WHEN ABS(l.vat_rate - 10) < 1 THEN l.credit ELSE 0 END), 0) AS base10,
              COALESCE(SUM(CASE WHEN ABS(l.vat_rate - 21) < 1 THEN l.credit ELSE 0 END), 0) AS base21,
              COALESCE(SUM(CASE WHEN ABS(l.vat_rate - 4) >= 1 AND ABS(l.vat_rate - 10) >= 1
                                 AND ABS(l.vat_rate - 21) >= 1 AND l.vat_rate > 0
                            THEN l.credit ELSE 0 END), 0) AS base_otros,
              COALESCE(SUM(CASE WHEN ABS(l.vat_rate - 4) >= 1 AND ABS(l.vat_rate - 10) >= 1
                                 AND ABS(l.vat_rate - 21) >= 1 AND l.vat_rate > 0
                            THEN l.credit * l.vat_rate / 100 ELSE 0 END), 0) AS cuota_otros
              FROM journal_entry_lines l
              JOIN journal_entries e ON e.id = l.journal_entry_id
              JOIN accounting_accounts a ON a.id = l.account_id
             WHERE e.company_id = ? AND e.status = 'POSTED'
               AND l.vat_rate IS NOT NULL AND a.code LIKE '7%'
               AND NOT EXISTS (SELECT 1 FROM sales_invoices sv
                   WHERE sv.id = e.source_id AND sv.status <> 'VALIDATED')
               AND YEAR(e.entry_date) = ?""";

    /** Bases de IVA SOPORTADO por tipo (debe 6xx) + cuota total (debe 472). */
    private static final String PURCHASE_VAT_BY_RATE_SQL = """
            SELECT
              COALESCE(SUM(CASE WHEN ABS(l.vat_rate - 4) < 1 AND a.code LIKE '6%' THEN l.debit ELSE 0 END), 0) AS base04,
              COALESCE(SUM(CASE WHEN ABS(l.vat_rate - 10) < 1 AND a.code LIKE '6%' THEN l.debit ELSE 0 END), 0) AS base10,
              COALESCE(SUM(CASE WHEN ABS(l.vat_rate - 21) < 1 AND a.code LIKE '6%' THEN l.debit ELSE 0 END), 0) AS base21,
              COALESCE(SUM(CASE WHEN ABS(l.vat_rate - 4) >= 1 AND ABS(l.vat_rate - 10) >= 1
                                 AND ABS(l.vat_rate - 21) >= 1 AND l.vat_rate > 0
                                 AND a.code LIKE '6%' THEN l.debit ELSE 0 END), 0) AS base_otros,
              COALESCE(SUM(CASE WHEN a.code LIKE '472%' THEN l.debit ELSE 0 END), 0) AS iva_total
              FROM journal_entry_lines l
              JOIN journal_entries e ON e.id = l.journal_entry_id
              JOIN accounting_accounts a ON a.id = l.account_id
             WHERE e.company_id = ? AND e.status = 'POSTED'
               AND l.vat_rate IS NOT NULL
               AND YEAR(e.entry_date) = ?
               -- OPTYPE: el IVA soportado NO deducible (vat_deductible_percent=0)
               -- no entra en el 303 (gastos con IVA no deducible).
               AND NOT EXISTS (SELECT 1 FROM purchase_invoices p
                   WHERE p.id = e.source_id AND p.vat_deductible_percent = 0)""";

    private static BigDecimal nz(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    /**
     * FISC-1 — repercutido leído de las facturas. A diferencia de
     * {@link #mapRepercutido}, la cuota <b>no se deriva</b> de las bases: se usa
     * la que la propia factura calculó ({@code line_vat}), que es la que figura
     * en el PDF del cliente.
     */
    private static VatBreakdown mapRepercutidoFacturas(java.sql.ResultSet rs, int n)
            throws java.sql.SQLException {
        return new VatBreakdown(
                nz(rs.getBigDecimal("base04")), nz(rs.getBigDecimal("base10")),
                nz(rs.getBigDecimal("base21")), nz(rs.getBigDecimal("base_otros")),
                nz(rs.getBigDecimal("cuota_otros")),
                nz(rs.getBigDecimal("cuota_total")).setScale(2, RoundingMode.HALF_UP));
    }

    /**
     * FISC-1 — suma al desglose de las facturas las ventas contabilizadas a
     * mano. Su base va al cajón de "otros tipos" porque un asiento manual no
     * dice a qué tipo tributa; su cuota (la 477 del asiento) sí suma al total
     * devengado, que es lo que importa para el resultado del modelo.
     *
     * <p>PURO a propósito, para poder probarlo sin base de datos.
     */
    static VatBreakdown sumarVentasManuales(VatBreakdown facturas,
                                            BigDecimal baseManual, BigDecimal cuotaManual) {
        BigDecimal base = nz(baseManual);
        BigDecimal cuota = nz(cuotaManual);
        if (base.signum() == 0 && cuota.signum() == 0) return facturas;
        return new VatBreakdown(
                facturas.base04(), facturas.base10(), facturas.base21(),
                facturas.baseOtros().add(base),
                facturas.cuotaOtros().add(cuota),
                facturas.totalIva().add(cuota).setScale(2, RoundingMode.HALF_UP));
    }

    /** Repercutido: bases por tipo desde 7xx; la cuota se deriva (base × tipo). */
    private static VatBreakdown mapRepercutido(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return deriveRepercutido(nz(rs.getBigDecimal("base04")),
                nz(rs.getBigDecimal("base10")), nz(rs.getBigDecimal("base21")),
                nz(rs.getBigDecimal("base_otros")), nz(rs.getBigDecimal("cuota_otros")));
    }

    /**
     * PURO — cuota de IVA repercutido derivada de las bases por tipo
     * (4/10/21%). Separado del ResultSet para poder testear la aritmetica.
     */
    public static VatBreakdown deriveRepercutido(BigDecimal base04, BigDecimal base10, BigDecimal base21) {
        return deriveRepercutido(base04, base10, base21, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    /**
     * AUDIT resto (2026-07-09) — variante con "otros tipos": las bases a
     * tipos ≠4/10/21 (el 5% de alimentos 2022-2024, 2%, 7,5%…) antes caían
     * FUERA de los buckets y su cuota desaparecía del total devengado
     * (infra-declaración silenciosa). La cuota de esos tipos viene ya
     * calculada línea a línea (base × tipo real) y se suma al total.
     */
    public static VatBreakdown deriveRepercutido(BigDecimal base04, BigDecimal base10,
                                                  BigDecimal base21, BigDecimal baseOtros,
                                                  BigDecimal cuotaOtros) {
        BigDecimal b4 = nz(base04), b10 = nz(base10), b21 = nz(base21);
        BigDecimal bOtros = nz(baseOtros), cOtros = nz(cuotaOtros).setScale(2, RoundingMode.HALF_UP);
        BigDecimal iva = b4.multiply(new BigDecimal("0.04"))
                .add(b10.multiply(new BigDecimal("0.10")))
                .add(b21.multiply(new BigDecimal("0.21")))
                .add(cOtros)
                .setScale(2, RoundingMode.HALF_UP);
        return new VatBreakdown(b4, b10, b21, bOtros, cOtros, iva);
    }

    /** PURO — resultado del 303/390 = IVA repercutido - IVA soportado. */
    public static BigDecimal computeResultadoIva(BigDecimal ivaRepercutido, BigDecimal ivaSoportado) {
        return nz(ivaRepercutido).subtract(nz(ivaSoportado)).setScale(2, RoundingMode.HALF_UP);
    }

    // ====================================================================
    //  OPTYPE-2 — routing del IVA soportado a las casillas del 303 según el
    //  tipo de operación de cada factura de compra (interior / intracom /
    //  importación / inversión del sujeto pasivo) y su deducibilidad.
    // ====================================================================

    /** Una compra agregada por (tipo de operación, bien de inversión). `cuota`
     *  es el IVA total de la factura; `cuotaDeducible` = IVA × %deducible. */
    public record PurchaseRow(String operationType, boolean investmentGood,
                              BigDecimal base, BigDecimal cuota, BigDecimal cuotaDeducible) {}

    /**
     * PURO — reparte las compras en las casillas del 303. Devuelve el mapa de
     * casillas (claves compatibles con el editor de la UI) más el total a
     * deducir (casilla 45) y la cuota devengada por autorrepercusión (11+13).
     *
     * <p>Reglas (modelo 303 oficial):
     * <ul>
     *   <li>INTERIOR corriente → deducible 28/29.</li>
     *   <li>INTERIOR bien de inversión → deducible 30/31.</li>
     *   <li>IMPORT (importaciones, IVA del DUA) → deducible 32/33.</li>
     *   <li>INTRACOM → devengado autorrepercusión 10/11 (IVA íntegro) +
     *       deducible 36/37 (IVA deducible). Se neutraliza si es 100% deducible.</li>
     *   <li>ISP (inversión del sujeto pasivo, nacional) → devengado 12/13 +
     *       deducible en interiores 28/29.</li>
     * </ul>
     * Los bienes de inversión importados (34/35) e intracom (38/39) se pliegan
     * en su casilla corriente (32/36) — casos raros y sin campo propio en la UI;
     * el total a deducir es igualmente correcto.
     */
    public static Map<String, BigDecimal> routePurchases303(List<PurchaseRow> rows) {
        BigDecimal b28 = ZERO, c29 = ZERO, b30 = ZERO, c31 = ZERO, b32 = ZERO, c33 = ZERO,
                   b36 = ZERO, c37 = ZERO, b10 = ZERO, c11 = ZERO, b12 = ZERO, c13 = ZERO;
        for (PurchaseRow r : rows) {
            String op = r.operationType() == null ? "INTERIOR" : r.operationType().trim().toUpperCase();
            BigDecimal base = nz(r.base()), cuota = nz(r.cuota()), ded = nz(r.cuotaDeducible());
            switch (op) {
                case "INTRACOM" -> {
                    b10 = b10.add(base); c11 = c11.add(cuota);   // devengado (íntegro)
                    b36 = b36.add(base); c37 = c37.add(ded);     // deducible 36/37
                }
                case "IMPORT" -> {
                    b32 = b32.add(base); c33 = c33.add(ded);     // deducible 32/33
                }
                case "ISP" -> {
                    b12 = b12.add(base); c13 = c13.add(cuota);   // devengado (íntegro)
                    b28 = b28.add(base); c29 = c29.add(ded);     // deducible interiores
                }
                default -> {                                     // INTERIOR
                    if (r.investmentGood()) { b30 = b30.add(base); c31 = c31.add(ded); }
                    else { b28 = b28.add(base); c29 = c29.add(ded); }
                }
            }
        }
        BigDecimal totalDeducible = c29.add(c31).add(c33).add(c37).setScale(2, RoundingMode.HALF_UP);
        BigDecimal devengadoAutorrep = c11.add(c13).setScale(2, RoundingMode.HALF_UP);
        Map<String, BigDecimal> m = new LinkedHashMap<>();
        m.put("base_soportado", s2(b28));   m.put("cuota_soportada", s2(c29));   // 28/29
        m.put("base_inv", s2(b30));         m.put("cuota_inv", s2(c31));         // 30/31
        m.put("base_import", s2(b32));      m.put("cuota_import", s2(c33));      // 32/33
        m.put("base_intra_ded", s2(b36));   m.put("cuota_intra_ded", s2(c37));   // 36/37
        m.put("base_intra", s2(b10));       m.put("cuota_intra", s2(c11));       // 10/11
        m.put("base_isp", s2(b12));         m.put("cuota_isp", s2(c13));         // 12/13
        m.put("_total_deducible", totalDeducible);           // casilla 45
        m.put("_devengado_autorrep", devengadoAutorrep);     // 11+13 → suma a la 27
        return m;
    }

    private static final BigDecimal ZERO = BigDecimal.ZERO;
    private static BigDecimal s2(BigDecimal v) { return nz(v).setScale(2, RoundingMode.HALF_UP); }

    /**
     * PURO (IVA-COMP) — aplica las cuotas de IVA a compensar de periodos
     * anteriores (casilla 110) sobre el resultado del régimen general del
     * trimestre (casilla 46/64). Reproduce el modelo 303:
     *
     * <pre>
     *   resultado régimen >= 0 (a ingresar):
     *       aplicada (78)  = min(compensación previa, resultado régimen)
     *       resultado (71) = resultado régimen - aplicada
     *       remanente (87) = compensación previa - aplicada
     *   resultado régimen < 0 (a compensar):
     *       aplicada (78)  = 0
     *       resultado (71) = resultado régimen  (negativo, se declara a compensar)
     *       remanente (87) = compensación previa + |resultado régimen|
     * </pre>
     *
     * Validado con declaraciones REALES de Benjamin: 1T 2026 (régimen
     * 968,05 + previa 254,91 → resultado 713,14) y 1T 2025 (régimen
     * 114,62 + previa 1.207,25 → resultado 0,00, remanente 1.092,63).
     */
    public static Compensacion303 aplicarCompensacion(BigDecimal resultadoRegimen,
                                                       BigDecimal compensacionPrevia) {
        BigDecimal previa = nz(compensacionPrevia).max(BigDecimal.ZERO).setScale(2, RoundingMode.HALF_UP);
        BigDecimal reg = nz(resultadoRegimen).setScale(2, RoundingMode.HALF_UP);
        if (reg.signum() >= 0) {
            BigDecimal aplicada = previa.min(reg);
            return new Compensacion303(previa, aplicada, reg.subtract(aplicada), previa.subtract(aplicada));
        }
        return new Compensacion303(previa, BigDecimal.ZERO, reg, previa.add(reg.negate()));
    }

    public record Compensacion303(
            BigDecimal compensacionPrevia, // casilla 110
            BigDecimal aplicada,           // casilla 78
            BigDecimal resultado,          // casilla 71 (final)
            BigDecimal remanente           // casilla 87 (para el trimestre siguiente)
    ) {}

    /** Soportado: bases por tipo desde 6xx; cuota total real desde 472
     *  (la cuota de "otros tipos" ya viene dentro del total 472). */
    private static VatBreakdown mapSoportado(java.sql.ResultSet rs, int n) throws java.sql.SQLException {
        return new VatBreakdown(nz(rs.getBigDecimal("base04")), nz(rs.getBigDecimal("base10")),
                nz(rs.getBigDecimal("base21")), nz(rs.getBigDecimal("base_otros")),
                BigDecimal.ZERO, nz(rs.getBigDecimal("iva_total")));
    }

    // ====================================================================
    //  Modelo 303 (IVA trimestral) — prefill desde facturas del trimestre
    // ====================================================================

    @Transactional
    public Model303View generate303(int year, int quarter, boolean persist) {
        String companyId = tenantContext.getCurrentCompanyId();
        int mFrom = (quarter - 1) * 3 + 1;
        int mTo = quarter * 3;

        // IVA REPERCUTIDO del régimen general (casillas 01-09) desde los
        // asientos POSTED del trimestre, EXCLUYENDO las rectificativas (van
        // aparte en la casilla 14/15, modificación de bases y cuotas — como
        // en el 303 oficial, no se netean en el régimen general).
        // Excluye del régimen general las rectificativas y los abonos (van a
        // la casilla 14/15). Un abono importado como HISTORICAL no conserva el
        // tipo RECTIFYING, así que lo detectamos también por subtotal < 0.
        // FISC-1: de las FACTURAS (vat_percent / line_vat), que es donde el dato
        // es fiable. Ver SALES_VAT_FROM_INVOICES_SQL para el porqué.
        VatBreakdown repFacturas = jdbcTemplate.queryForObject(
                SALES_VAT_FROM_INVOICES_SQL,
                AeatExtraModelsService::mapRepercutidoFacturas,
                companyId, year, mFrom, mTo);
        // Y las ventas metidas como asiento a mano, que no tienen factura.
        BigDecimal[] manualVenta = jdbcTemplate.queryForObject(SALES_VAT_MANUAL_SQL,
                (rs, n) -> new BigDecimal[]{nz(rs.getBigDecimal("base")), nz(rs.getBigDecimal("cuota"))},
                companyId, year, mFrom, mTo);
        VatBreakdown rep = sumarVentasManuales(repFacturas, manualVenta[0], manualVenta[1]);

        // Modificación de bases y cuotas (casillas 14/15): rectificativas y
        // abonos del trimestre (base y cuota, con su signo). Cubre tanto las
        // rectificativas nativas (RECTIFYING) como los abonos importados
        // (subtotal negativo, que la migración no marca como RECTIFYING).
        BigDecimal[] mod = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(subtotal),0), COALESCE(SUM(vat_total),0)
                  FROM sales_invoices
                 WHERE company_id = ? AND status = 'VALIDATED'
                   AND (invoice_type = 'RECTIFYING' OR subtotal < 0)
                   AND YEAR(invoice_date) = ? AND MONTH(invoice_date) BETWEEN ? AND ?
                """, (rs, n) -> new BigDecimal[]{nz(rs.getBigDecimal(1)), nz(rs.getBigDecimal(2))},
                companyId, year, mFrom, mTo);
        BigDecimal modBase = mod[0], modCuota = mod[1];

        // IVA SOPORTADO — OPTYPE-2: se lee de las FACTURAS de compra del
        // trimestre y se reparte por casilla según su tipo de operación
        // (interior/intracom/importación/ISP) y su % deducible. Así el IVA NO
        // deducible (pct 0) no resta, y el parcial resta a prorrata.
        List<PurchaseRow> compras = jdbcTemplate.query("""
                SELECT operation_type, investment_good,
                       COALESCE(SUM(base_amount),0)                            AS base,
                       COALESCE(SUM(vat_amount),0)                             AS cuota,
                       COALESCE(SUM(vat_amount * vat_deductible_percent / 100),0) AS ded
                  FROM purchase_invoices
                 WHERE company_id = ? AND status = 'POSTED'
                   AND YEAR(invoice_date) = ? AND MONTH(invoice_date) BETWEEN ? AND ?
                 GROUP BY operation_type, investment_good
                """, (rs, n) -> new PurchaseRow(
                        rs.getString("operation_type"), rs.getBoolean("investment_good"),
                        rs.getBigDecimal("base"), rs.getBigDecimal("cuota"), rs.getBigDecimal("ded")),
                companyId, year, mFrom, mTo);
        // Robustez: asientos 472 introducidos a MANO (sin factura de compra
        // detrás) también deben deducir — se tratan como interior 100 %.
        BigDecimal[] manual = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(CASE WHEN a.code LIKE '6%'   THEN l.debit END),0),
                       COALESCE(SUM(CASE WHEN a.code LIKE '472%' THEN l.debit END),0)
                  FROM journal_entry_lines l
                  JOIN journal_entries e ON e.id = l.journal_entry_id
                  JOIN accounting_accounts a ON a.id = l.account_id
                 WHERE e.company_id = ? AND e.status = 'POSTED' AND l.vat_rate IS NOT NULL
                   AND YEAR(e.entry_date) = ? AND MONTH(e.entry_date) BETWEEN ? AND ?
                   -- AUDIT resto (2026-07-09): un asiento puede pertenecer a una
                   -- factura sin llevar source_id (migrados/regenerados). La
                   -- factura guarda el vínculo inverso journal_entry_id — sin
                   -- esta 2ª condición su IVA deducía DOS veces (factura + "manual").
                   AND NOT EXISTS (SELECT 1 FROM purchase_invoices p
                       WHERE p.id = e.source_id OR p.journal_entry_id = e.id)
                """, (rs, n) -> new BigDecimal[]{nz(rs.getBigDecimal(1)), nz(rs.getBigDecimal(2))},
                companyId, year, mFrom, mTo);
        List<PurchaseRow> filas = new java.util.ArrayList<>(compras);
        if (manual[0].signum() != 0 || manual[1].signum() != 0) {
            filas.add(new PurchaseRow("INTERIOR", false, manual[0], manual[1], manual[1]));
        }
        Map<String, BigDecimal> ded = routePurchases303(filas);

        BigDecimal baseSoportada = nz(ded.get("base_soportado"));
        VatBreakdown sop = new VatBreakdown(ZERO, ZERO, baseSoportada, nz(ded.get("cuota_soportada")));
        // Total a deducir (casilla 45) = 29 + 31 + 33 + 37 (ya ruteado).
        BigDecimal totalDeducible = nz(ded.get("_total_deducible"));
        // Total cuota devengada (casilla 27) = régimen general + modificación +
        // autorrepercusión de intracom/ISP (casillas 11 + 13).
        BigDecimal totalDevengado = rep.totalIva.add(modCuota)
                .add(nz(ded.get("_devengado_autorrep"))).setScale(2, RoundingMode.HALF_UP);
        // Resultado del régimen general (casilla 46/64) = 27 - 45.
        BigDecimal resultadoRegimen = totalDevengado.subtract(totalDeducible);
        // IVA-COMP: cuotas a compensar de periodos anteriores (casilla 110).
        BigDecimal compensacionPrevia = resolveCompensacionPrevia(companyId, year, quarter);
        Compensacion303 comp = aplicarCompensacion(resultadoRegimen, compensacionPrevia);

        Map<String, Object> casillas = new LinkedHashMap<>();
        // Devengado — régimen general (bases por tipo) + modificación (14/15).
        casillas.put("base_4", rep.base04);
        casillas.put("base_10", rep.base10);
        casillas.put("base_21", rep.base21);
        // AUDIT resto: tipos ≠4/10/21 (5%, 2%…). Su cuota ya está en el
        // total devengado; estas casillas informativas evitan que "falten"
        // bases al cuadrar el editor con la contabilidad.
        casillas.put("base_otros_tipos", rep.baseOtros);
        casillas.put("cuota_otros_tipos", rep.cuotaOtros);
        casillas.put("14_mod_base", modBase);
        casillas.put("15_mod_cuota", modCuota);
        casillas.put("06_iva_repercutido_total", rep.totalIva);
        casillas.put("27_total_devengado", totalDevengado);
        // Deducible — ruteado por tipo de operación (OPTYPE-2).
        casillas.put("base_soportado", baseSoportada);                       // 28
        casillas.put("cuota_soportada", nz(ded.get("cuota_soportada")));     // 29
        casillas.put("base_inv", nz(ded.get("base_inv")));                   // 30
        casillas.put("cuota_inv", nz(ded.get("cuota_inv")));                 // 31
        casillas.put("base_import", nz(ded.get("base_import")));             // 32
        casillas.put("cuota_import", nz(ded.get("cuota_import")));           // 33
        casillas.put("base_intra_ded", nz(ded.get("base_intra_ded")));       // 36
        casillas.put("cuota_intra_ded", nz(ded.get("cuota_intra_ded")));     // 37
        casillas.put("45_total_deducible", totalDeducible);
        // Devengado por autorrepercusión — intracom (10/11) e ISP (12/13).
        casillas.put("base_intra", nz(ded.get("base_intra")));               // 10
        casillas.put("cuota_intra", nz(ded.get("cuota_intra")));             // 11
        casillas.put("base_isp", nz(ded.get("base_isp")));                   // 12
        casillas.put("cuota_isp", nz(ded.get("cuota_isp")));                 // 13
        // Resultado + compensación.
        casillas.put("46_resultado_regimen", resultadoRegimen);
        casillas.put("110_compensar_anteriores", comp.compensacionPrevia());
        casillas.put("78_compensacion_aplicada", comp.aplicada());
        casillas.put("71_resultado", comp.resultado());
        casillas.put("87_remanente_compensar", comp.remanente());

        Model303View view = new Model303View(year, quarter, rep, sop,
                baseSoportada, resultadoRegimen, comp.compensacionPrevia(),
                comp.aplicada(), comp.resultado(), comp.remanente(), casillas);
        if (persist) persistFiling("303", year, quarter, view, comp.resultado());
        return view;
    }

    /**
     * IVA-COMP — cuotas de IVA a compensar disponibles AL INICIO del
     * trimestre (year, quarter) = casilla 110.
     *
     * <p>Se arrastra desde la DECLARACIÓN ANTERIOR presentada, no
     * recalculando la contabilidad: la casilla 110 de un trimestre es el
     * remanente (casilla 87) del 303 anterior. Es lo correcto porque lo
     * que se compensa es lo que se DECLARÓ (el asesor puede haber tecleado
     * el 303 a mano si la contabilidad no está completa), y evita el bug
     * en el que un régimen recalculado a 0 nunca consumía el saldo.
     *
     * <p>Si no hay 303 anterior, se usa el saldo inicial
     * (vat_compensation_baseline) cuando su corte cubre el trimestre.
     */
    private BigDecimal resolveCompensacionPrevia(String companyId, int year, int quarter) {
        // 1) Remanente (casilla 87) del 303 inmediatamente anterior.
        // AUDIT-6 (2026-07-09): solo un 303 PRESENTADO deja saldo a compensar;
        // el remanente de un borrador que luego se corrige no puede alimentar
        // la casilla 110 del trimestre siguiente.
        List<String> prior = jdbcTemplate.query("""
                SELECT data FROM tax_filings
                 WHERE company_id = ? AND tax_model_code = '303'
                   AND period_quarter IS NOT NULL
                   AND status IN ('PRESENTED', 'PAID')
                   AND (period_year < ? OR (period_year = ? AND period_quarter < ?))
                 ORDER BY period_year DESC, period_quarter DESC
                 LIMIT 1
                """, (rs, n) -> rs.getString("data"), companyId, year, year, quarter);
        if (!prior.isEmpty() && prior.get(0) != null) {
            BigDecimal rem = extractRemanente303(prior.get(0));
            if (rem != null) return rem;
        }
        // 2) Saldo inicial de partida, si su corte cubre este trimestre.
        List<BigDecimal[]> base = jdbcTemplate.query("""
                SELECT opening_balance, as_of_year, as_of_quarter
                  FROM vat_compensation_baseline WHERE company_id = ?
                """, (rs, n) -> new BigDecimal[]{
                        rs.getBigDecimal("opening_balance"),
                        BigDecimal.valueOf(rs.getInt("as_of_year")),
                        BigDecimal.valueOf(rs.getInt("as_of_quarter"))}, companyId);
        if (!base.isEmpty()) {
            int by = base.get(0)[1].intValue(), bq = base.get(0)[2].intValue();
            if (by < year || (by == year && bq <= quarter)) {
                return nz(base.get(0)[0]);
            }
        }
        return BigDecimal.ZERO;
    }

    /**
     * Remanente a compensar (casilla 87) que dejó una declaración 303
     * guardada. Prefiere el valor almacenado; si no está (declaración
     * tecleada por la UI, que guarda las cuotas), lo deriva del régimen
     * (repercutido − soportado) y la compensación previa que declaró.
     * Robusto a las dos formas del JSON (vista del backend y mapa de la UI).
     */
    static BigDecimal extractRemanente303(String json) {
        BigDecimal direct = jsonNum(json, "remanenteCompensar", "87_remanente_compensar");
        if (direct != null) return direct;
        BigDecimal previa = nz(jsonNum(json, "110_compensar_anteriores", "compensar_anteriores"));
        // Resultado del régimen (casilla 46): preferir el guardado, que ya
        // incluye modificación de bases/cuotas y demás casillas. Si no está
        // (declaraciones antiguas), derivarlo del repercutido − soportado.
        BigDecimal regimen = jsonNum(json, "46_resultado_regimen", "resultadoRegimen", "resultado_regimen");
        if (regimen == null) {
            BigDecimal repercutido = jsonNum(json, "27_total_devengado", "06_iva_repercutido_total");
            if (repercutido == null) {
                repercutido = nz(jsonNum(json, "cuota_21")).add(nz(jsonNum(json, "cuota_10")))
                        .add(nz(jsonNum(json, "cuota_4")));
            }
            BigDecimal soportado = nz(jsonNum(json, "cuota_soportada"));
            regimen = repercutido.subtract(soportado);
        }
        return aplicarCompensacion(regimen, previa).remanente();
    }

    /** Primer valor numérico de las claves dadas en un JSON (con o sin comillas). */
    private static BigDecimal jsonNum(String json, String... keys) {
        if (json == null) return null;
        for (String k : keys) {
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("\"" + java.util.regex.Pattern.quote(k) + "\"\\s*:\\s*\"?(-?[0-9]+(?:[.,][0-9]+)?)\"?")
                    .matcher(json);
            if (m.find()) {
                try { return new BigDecimal(m.group(1).replace(",", ".")); }
                catch (NumberFormatException ignored) { /* siguiente clave */ }
            }
        }
        return null;
    }

    // ====================================================================
    //  Modelo 130 (IRPF pago fraccionado, estimación directa) — acumulado
    //  del año hasta el trimestre. Pagos previos = suma de los 130
    //  anteriores del año (si no hay, 0 y el asesor lo edita a mano).
    // ====================================================================

    @Transactional
    public Model130View generate130(int year, int quarter, boolean persist) {
        String companyId = tenantContext.getCurrentCompanyId();
        // IRPF-DED (2026-07-09): la deducibilidad IRPF la lleva la CUENTA. Antes
        // de sumar, sincronizamos expense_deductible de cada factura desde su
        // cuenta 6xx (subcuenta de vehículo = no deducible; genérica = deducible).
        // Así, cambie el asesor la cuenta como la cambie (regla de proveedor,
        // reclasificación del asiento, rescate a la genérica), el 130 lo refleja.
        syncExpenseDeductibilityFromAccounts(companyId);
        int mTo = quarter * 3; // acumulado: de enero al fin del trimestre

        BigDecimal ingresos = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(subtotal), 0) FROM sales_invoices
                 WHERE company_id = ? AND YEAR(invoice_date) = ?
                   AND MONTH(invoice_date) <= ? AND status = 'VALIDATED'
                """, BigDecimal.class, companyId, year, mTo);
        // FISC-2 (2026-11-29): ventas contabilizadas a mano, sin factura. Si se
        // suman los gastos sin factura (abajo) y estas no, el rendimiento sale
        // sesgado a la baja y el cliente pagaria de menos.
        ingresos = nz(ingresos).add(jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(l.credit - l.debit), 0)
                  FROM journal_entry_lines l
                  JOIN journal_entries e ON e.id = l.journal_entry_id
                  JOIN accounting_accounts a ON a.id = l.account_id
                 WHERE e.company_id = ? AND e.status = 'POSTED'
                   AND a.code LIKE '7%' AND a.code NOT LIKE '477%'
                   AND e.source_type <> 'SALES_INVOICE'
                   AND e.source_type NOT LIKE 'YEAR_CLOSE%'
                   AND NOT EXISTS (SELECT 1 FROM sales_invoices sv WHERE sv.id = e.source_id)
                   AND YEAR(e.entry_date) = ? AND MONTH(e.entry_date) <= ?
                """, BigDecimal.class, companyId, year, mTo)).setScale(2, RoundingMode.HALF_UP);
        // OPTYPE + DEDUC (2026-07-09): el gasto del 130 de cada factura es
        //   (base + IVA NO deducible) × % deducible IRPF
        // donde el % IRPF es el explícito de la factura (irpf_deductible_percent)
        // o, si es NULL, hereda de la cuenta vía expense_deductible (0/100 —
        // modelo IRPF-DED). El IVA no deducible es MAYOR GASTO (criterio
        // PGC/ICAC y FAQ AEAT del libro registro) — resto de auditoría cerrado.
        // AUDIT-1 (2026-07-09): status='POSTED' — un gasto en borrador o
        // anulado (VOID) no puede deducir en el 130 (mismo criterio que el 303).
        BigDecimal gastos = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(
                        (base_amount
                         + COALESCE(vat_amount, 0)
                           * (100 - COALESCE(vat_deductible_percent, 100)) / 100)
                        * COALESCE(irpf_deductible_percent, expense_deductible * 100) / 100
                       ), 0)
                  FROM purchase_invoices
                 WHERE company_id = ? AND YEAR(invoice_date) = ?
                   AND MONTH(invoice_date) <= ?
                   AND status = 'POSTED'
                """, BigDecimal.class, companyId, year, mTo);
        // FISC-2 (2026-11-29) — gastos contabilizados SIN factura de compra
        // detras. El caso de siempre son las NOMINAS: sueldos (640) y la
        // Seguridad Social a cargo de la empresa (642) se contabilizan con un
        // asiento, no con una factura, y son gasto deducible en IRPF de pleno
        // derecho. Al leer solo purchase_invoices, el 130 no los veia y el
        // rendimiento salia inflado: en produccion se perdian unos 2.341 EUR de
        // 2026, que son ~445 EUR de mas a pagar en el 4T.
        //
        // Manda la CUENTA (irpf_deductible_default), igual que para las
        // facturas (modelo IRPF-DED): una subcuenta de vehiculo no deduce
        // aunque se contabilice a mano.
        //
        // La doble condicion del NOT EXISTS es la misma que usa el 303 para los
        // 472 manuales: un asiento puede pertenecer a una factura por source_id
        // o por el vinculo inverso journal_entry_id, y sin las dos el gasto se
        // contaria DOS veces.
        gastos = nz(gastos).add(jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(l.debit - l.credit), 0)
                  FROM journal_entry_lines l
                  JOIN journal_entries e ON e.id = l.journal_entry_id
                  JOIN accounting_accounts a ON a.id = l.account_id
                 WHERE e.company_id = ? AND e.status = 'POSTED'
                   AND a.code LIKE '6%' AND a.irpf_deductible_default = TRUE
                   AND COALESCE(e.source_type, '') NOT LIKE 'YEAR_CLOSE%'
                   AND NOT EXISTS (SELECT 1 FROM purchase_invoices p
                       WHERE p.id = e.source_id OR p.journal_entry_id = e.id)
                   AND YEAR(e.entry_date) = ? AND MONTH(e.entry_date) <= ?
                """, BigDecimal.class, companyId, year, mTo));
        gastos = gastos.setScale(2, RoundingMode.HALF_UP);
        // Retenciones IRPF que los clientes practicaron al autónomo en sus
        // facturas emitidas (acumulado del año).
        BigDecimal retenciones = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(retention_total), 0) FROM sales_invoices
                 WHERE company_id = ? AND YEAR(invoice_date) = ?
                   AND MONTH(invoice_date) <= ? AND status = 'VALIDATED'
                """, BigDecimal.class, companyId, year, mTo);
        // Pagos fraccionados previos = resultado de los 130 de trimestres
        // anteriores del mismo año YA PRESENTADOS. AUDIT-5 (2026-07-09): un
        // borrador no presentado no es un pago; descontarlo infla el descuento
        // (casilla 15 = pagos fraccionados INGRESADOS).
        BigDecimal pagosPrevios = jdbcTemplate.queryForObject("""
                SELECT COALESCE(SUM(total_amount), 0) FROM tax_filings
                 WHERE company_id = ? AND tax_model_code = '130'
                   AND period_year = ? AND period_quarter < ?
                   AND status IN ('PRESENTED', 'PAID')
                """, BigDecimal.class, companyId, year, quarter);

        TaxYearParams.Applied130 applied = yearParams.model130(companyId, year, quarter);
        // El tipo elegido en un trimestre ya presentado vale para todo el año.
        BigDecimal kept = quarter > 1 ? presented130Rate(companyId, year, quarter) : null;
        if (kept != null) applied = applied.withRate(kept);
        Model130Calc calc = compute130(ingresos, gastos, retenciones, pagosPrevios, applied.rules());

        Model130View view = new Model130View(year, quarter,
                ingresos, gastos,
                calc.gastosDificilJustificacion(), calc.rendimientoNeto(), calc.cuota(),
                retenciones, pagosPrevios, calc.pago(),
                applied.rules().hardExpensePct(), applied.rules().hardExpenseCap(),
                applied.rules().rate(), applied.generalRate(), applied.reducedRate(),
                applied.turnoverLimit(), applied.turnoverYear(), applied.turnover(), kept != null);
        if (persist) persistFiling("130", year, quarter, view, calc.pago());
        return view;
    }

    /** Tipo guardado en el último 130 presentado antes de {@code quarter}; null si no consta. */
    private BigDecimal presented130Rate(String companyId, int year, int quarter) {
        for (String json : jdbcTemplate.queryForList("""
                SELECT data FROM tax_filings
                 WHERE company_id = ? AND tax_model_code = '130'
                   AND period_year = ? AND period_quarter < ?
                   AND status IN ('PRESENTED', 'PAID') AND data IS NOT NULL
                 ORDER BY period_quarter DESC
                """, String.class, companyId, year, quarter)) {
            BigDecimal rate = jsonNum(json, "tipo");
            if (rate != null && rate.signum() > 0) return rate;
        }
        return null;
    }

    /**
     * IRPF-DED (2026-07-09) — sincroniza {@code expense_deductible} de cada
     * factura de compra desde el flag {@code irpf_deductible_default} de su
     * cuenta de gasto 6xx. La cuenta es la fuente de verdad de la
     * deducibilidad IRPF: subcuenta de vehículo (62x1) = no deducible;
     * cuenta genérica = deducible. Se ejecuta antes de sumar los gastos del
     * 130 para que refleje la clasificación de cuentas vigente.
     *
     * <p>Solo toca facturas con asiento (la línea de gasto 6xx del Debe); las
     * que no tengan asiento conservan su valor. Si una factura tuviera varias
     * líneas 6xx (raro), toma una de ellas — el caso normal es una sola.
     */
    private void syncExpenseDeductibilityFromAccounts(String companyId) {
        jdbcTemplate.update("""
                UPDATE purchase_invoices p
                  JOIN journal_entries je ON je.source_type = 'PURCHASE_INVOICE'
                                          AND je.source_id = p.id
                  JOIN journal_entry_lines l ON l.journal_entry_id = je.id
                  JOIN accounting_accounts a ON a.id = l.account_id
                   SET p.expense_deductible = a.irpf_deductible_default
                 WHERE p.company_id = ?
                   AND a.code LIKE '6%'
                   AND l.debit > 0
                """, companyId);
    }

    /**
     * Calculo PURO del modelo 130 (IRPF pago fraccionado, estimacion
     * directa simplificada). Separado del acceso a BD para poder testear
     * con datos reales. Reproduce el modelo oficial:
     *
     * <pre>
     *   rendimiento previo   = ingresos - gastos
     *   gastos dificil just. = % del año sobre el rendimiento previo POSITIVO, con tope
     *   rendimiento neto     = rendimiento previo - gastos dificil just.
     *   cuota                = tipo del año sobre el rendimiento neto POSITIVO
     *   pago                 = cuota - retenciones - pagos fraccionados previos
     *   resultado            = max(pago, 0)   (un trimestre negativo se
     *                          declara 0; lo negativo se arrastra por la
     *                          casilla 15 en trimestres siguientes)
     * </pre>
     *
     * Los importes de entrada son ACUMULADOS del año hasta el trimestre;
     * el tope es anual y se aplica sobre el acumulado. Las reglas salen de
     * {@link TaxYearParams#model130}: cambian por año y, en 2026, por trimestre.
     */
    public static Model130Calc compute130(BigDecimal ingresos, BigDecimal gastos,
                                          BigDecimal retenciones, BigDecimal pagosPrevios,
                                          TaxYearParams.Rules130 rules) {
        BigDecimal hundred = BigDecimal.valueOf(100);
        BigDecimal ing = nz(ingresos);
        BigDecimal gas = nz(gastos);
        BigDecimal ret = nz(retenciones);
        BigDecimal prev = nz(pagosPrevios);

        BigDecimal rendimientoPrevio = ing.subtract(gas);
        BigDecimal gastosDificil = BigDecimal.ZERO;
        if (rendimientoPrevio.signum() > 0) {
            gastosDificil = rendimientoPrevio.multiply(rules.hardExpensePct())
                    .divide(hundred, 2, RoundingMode.HALF_UP).min(rules.hardExpenseCap());
        }
        BigDecimal rendimientoNeto = rendimientoPrevio.subtract(gastosDificil);
        BigDecimal cuota = rendimientoNeto.signum() > 0
                ? rendimientoNeto.multiply(rules.rate()).divide(hundred, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;
        BigDecimal pago = cuota.subtract(ret).subtract(prev).setScale(2, RoundingMode.HALF_UP);
        if (pago.signum() < 0) pago = BigDecimal.ZERO;
        return new Model130Calc(rendimientoPrevio, gastosDificil, rendimientoNeto, cuota, pago);
    }

    public record Model130Calc(
            BigDecimal rendimientoPrevio,
            BigDecimal gastosDificilJustificacion,
            BigDecimal rendimientoNeto,
            BigDecimal cuota,
            BigDecimal pago
    ) {}

    // ====================================================================
    //  Persistencia en tax_filings
    // ====================================================================

    private void persistFiling(String modelCode, int year, Integer quarter,
                                 Object data, BigDecimal totalAmount) {
        try {
            String json = objectMapper.writeValueAsString(data);
            String userId = safeUserId();
            String companyId = tenantContext.getCurrentCompanyId();

            // Idempotencia: si ya existe DRAFT, actualizamos; si está
            // PRESENTED, error.
            List<String> existing = jdbcTemplate.query("""
                    SELECT id, status FROM tax_filings
                     WHERE company_id = ? AND tax_model_code = ?
                       AND period_year = ?
                       AND (period_quarter IS NULL AND ? IS NULL
                            OR period_quarter = ?)
                       AND period_month IS NULL
                     LIMIT 1
                    """, (rs, n) -> rs.getString("id") + "|" + rs.getString("status"),
                    companyId, modelCode, year, quarter, quarter);
            if (!existing.isEmpty()) {
                String[] parts = existing.get(0).split("\\|");
                String existingId = parts[0];
                String status = parts[1];
                if ("PRESENTED".equals(status) || "PAID".equals(status)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "Ya hay una declaración " + modelCode + "/" + year
                                    + " presentada. No se puede regenerar.");
                }
                // AUDIT-9 (2026-07-09): READY = revisada a mano por el asesor.
                // Regenerar la machacaría en silencio; que vuelva a DRAFT antes.
                if ("READY".equals(status)) {
                    throw new ResponseStatusException(HttpStatus.CONFLICT,
                            "La declaración " + modelCode + "/" + year
                                    + " está marcada como lista (READY). Pásala a borrador "
                                    + "antes de regenerarla para no perder los ajustes.");
                }
                jdbcTemplate.update("""
                        UPDATE tax_filings SET data = ?, total_amount = ?,
                               updated_at = CURRENT_TIMESTAMP
                         WHERE id = ?
                        """, json, totalAmount, existingId);
                return;
            }
            jdbcTemplate.update("""
                    INSERT INTO tax_filings (
                        id, company_id, tax_model_code, period_year, period_quarter,
                        period_month, status, data, total_amount
                    ) VALUES (?, ?, ?, ?, ?, NULL, 'DRAFT', ?, ?)
                    """,
                    UUID.randomUUID().toString(), companyId, modelCode, year, quarter,
                    json, totalAmount);
        } catch (ResponseStatusException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Error persistiendo modelo " + modelCode + ": " + ex.getMessage());
        }
    }

    // ====================================================================
    //  Helpers
    // ====================================================================

    private String safeUserId() {
        try { return currentUserService.require().userId(); }
        catch (Exception ex) { return null; }
    }

    // ====================================================================
    //  DTOs internos
    // ====================================================================

    private static class NifTotals {
        String name;
        String nif;
        BigDecimal q1 = BigDecimal.ZERO, q2 = BigDecimal.ZERO,
                   q3 = BigDecimal.ZERO, q4 = BigDecimal.ZERO,
                   total = BigDecimal.ZERO;
        NifTotals(String n) { this(n, ""); }
        NifTotals(String n, String nif) { this.name = n; this.nif = nif == null ? "" : nif; }
        void add(LocalDate date, BigDecimal amt) {
            if (amt == null) return;
            int q = (date.getMonthValue() - 1) / 3 + 1;
            switch (q) {
                case 1 -> q1 = q1.add(amt);
                case 2 -> q2 = q2.add(amt);
                case 3 -> q3 = q3.add(amt);
                case 4 -> q4 = q4.add(amt);
            }
            total = total.add(amt);
        }
    }

    public record VatBreakdown(BigDecimal base04, BigDecimal base10,
                                  BigDecimal base21,
                                  /** AUDIT resto (2026-07-09): bases a tipos ≠4/10/21 (5%, 2%, 7,5%…). */
                                  BigDecimal baseOtros,
                                  /** Cuota derivada de esos otros tipos (base × tipo real de la línea). */
                                  BigDecimal cuotaOtros,
                                  BigDecimal totalIva) {
        /** Compat: la mayoría de caminos no tienen "otros tipos". */
        public VatBreakdown(BigDecimal base04, BigDecimal base10,
                              BigDecimal base21, BigDecimal totalIva) {
            this(base04, base10, base21, BigDecimal.ZERO, BigDecimal.ZERO, totalIva);
        }
    }

    // ====================================================================
    //  DTOs públicos
    // ====================================================================

    public record Model347Row(
            String operationType, String nif, String name,
            BigDecimal q1, BigDecimal q2, BigDecimal q3, BigDecimal q4,
            BigDecimal yearTotal
    ) {}

    public record Model347View(
            int year, int rowsCount,
            BigDecimal totalAdquisiciones, BigDecimal totalEntregas,
            List<Model347Row> rows
    ) {}

    /** OPTYPE-3 — una línea del modelo 349 (recapitulativa de intracom).
     *  clave A = adquisiciones, E = entregas intracomunitarias. */
    public record Model349Row(
            String clave, String nif, String name,
            BigDecimal q1, BigDecimal q2, BigDecimal q3, BigDecimal q4,
            BigDecimal yearTotal
    ) {}

    public record Model349View(
            int year, int rowsCount,
            BigDecimal totalAdquisiciones, BigDecimal totalEntregas,
            List<Model349Row> rows
    ) {}

    public record Model390View(
            int year,
            VatBreakdown repercutido, VatBreakdown soportado,
            BigDecimal resultadoLiquidacion,
            Map<String, Object> casillas
    ) {}

    public record Model190Row(
            String nif, String name, String subclave,
            BigDecimal base, BigDecimal retencion
    ) {}

    public record Model190View(
            int year, int perceptoresCount,
            BigDecimal totalBase, BigDecimal totalRetenciones,
            List<Model190Row> rows
    ) {}

    /**
     * Modelo 111 (trimestral). Casillas: I. Trabajo (01/02/03) y II. Actividades
     * económicas (07/08/09); casilla 28 = total retenciones; casilla 30 =
     * resultado a ingresar. El resto de bloques del 111 (premios, forestales,
     * imagen) no se modelan: no aplican al caso de una asesoría/pyme normal.
     */
    public record Model111View(
            int year, int quarter,
            int trabajoPerceptores, BigDecimal trabajoBase, BigDecimal trabajoRetencion,
            int actividadesPerceptores, BigDecimal actividadesBase, BigDecimal actividadesRetencion,
            BigDecimal totalRetenciones, BigDecimal resultado
    ) {}

    public record Model303View(
            int year, int quarter,
            VatBreakdown repercutido, VatBreakdown soportado,
            BigDecimal baseSoportada,
            // IVA-COMP: resultado del régimen (46) + compensación (110/78) +
            // resultado final (71) + remanente para el siguiente trimestre (87).
            BigDecimal resultadoRegimen,
            BigDecimal compensacionPrevia, BigDecimal compensacionAplicada,
            BigDecimal resultado, BigDecimal remanenteCompensar,
            Map<String, Object> casillas
    ) {}

    public record Model130View(
            int year, int quarter,
            BigDecimal ingresos, BigDecimal gastos,
            // MOD-130-FIX (2026-07-08): campos derivados del calculo — el 5%
            // de gastos de dificil justificacion, el rendimiento neto y la
            // cuota, para casar con las casillas del modelo 130 de la AEAT.
            BigDecimal gastosDificilJustificacion,
            BigDecimal rendimientoNeto, BigDecimal cuota,
            BigDecimal retenciones, BigDecimal pagosPrevios,
            BigDecimal pago,
            // PAR: reglas aplicadas y por qué (cifra de negocios de referencia).
            BigDecimal hardExpensePct, BigDecimal hardExpenseCap,
            BigDecimal tipo, BigDecimal tipoGeneral, BigDecimal tipoReducido,
            BigDecimal limiteCifraNegocios, int anioCifraNegocios, BigDecimal cifraNegocios,
            boolean tipoMantenido
    ) {}
}
