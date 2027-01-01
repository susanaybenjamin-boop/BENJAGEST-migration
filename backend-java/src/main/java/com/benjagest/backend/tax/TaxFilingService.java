package com.benjagest.backend.tax;

import com.benjagest.backend.accounting.FiscalYearGuardService;
import com.benjagest.backend.aeat.TaxRegimeResolver;
import com.benjagest.backend.auth.RequiresRole;
import com.benjagest.backend.modules.RequiresModule;
import com.benjagest.backend.tenant.TenantContext;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Month;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Declaraciones tributarias (tax filings) — una fila = una declaracion
 * de UNA empresa para UN modelo en UN periodo (ano/trimestre/mes).
 *
 * No materializamos las casillas como columnas: van en data JSON. Cuando
 * implementemos el generador del modelo 303 (sub-slice futuro) leera el
 * data, generara el XML/PDF y mutara el estado a PRESENTED.
 *
 * Endpoint de calendario fiscal: dado un ano, devuelve los vencimientos
 * teoricos por periodicidad (calculados, no materializados). Eso permite
 * que la UI muestre "pendientes" sin tener que crear filas DRAFT.
 */
@Service
public class TaxFilingService {

    private final JdbcTemplate jdbcTemplate;
    private final TenantContext tenantContext;
    /** LIQ-303: los asientos de los modelos. Antes este service no conocía la contabilidad. */
    private final TaxLedgerService taxLedger;
    private final TaxRegimeResolver taxRegimes;
    private final FiscalYearGuardService fiscalGuard;

    public TaxFilingService(JdbcTemplate jdbcTemplate, TenantContext tenantContext,
                              TaxLedgerService taxLedger, TaxRegimeResolver taxRegimes,
                              FiscalYearGuardService fiscalGuard) {
        this.jdbcTemplate = jdbcTemplate;
        this.tenantContext = tenantContext;
        this.taxLedger = taxLedger;
        this.taxRegimes = taxRegimes;
        this.fiscalGuard = fiscalGuard;
    }

    public List<TaxModelCatalog> listCatalog() {
        return jdbcTemplate.query("""
                SELECT code, name, description, periodicity, info_url, active
                  FROM tax_model_catalog
                 WHERE active = TRUE
                 ORDER BY code
                """, (rs, n) -> new TaxModelCatalog(
                        rs.getString("code"),
                        rs.getString("name"),
                        rs.getString("description"),
                        rs.getString("periodicity"),
                        rs.getString("info_url"),
                        rs.getBoolean("active")));
    }

    public List<FilingView> list(Integer year, String status, String modelCode) {
        return list(tenantContext.getCurrentCompanyId(), year, status, modelCode);
    }

    private List<FilingView> list(String companyId, Integer year, String status, String modelCode) {
        StringBuilder sql = new StringBuilder("""
                SELECT id, tax_model_code, period_year, period_quarter, period_month,
                       status, total_amount, deadline_at, presented_at, presented_by,
                       csv_aeat, notes, created_at, updated_at
                  FROM tax_filings
                 WHERE company_id = ?
                """);
        List<Object> args = new java.util.ArrayList<>();
        args.add(companyId);
        if (year != null) { sql.append(" AND period_year = ?"); args.add(year); }
        if (StringUtils.hasText(status)) { sql.append(" AND status = ?"); args.add(status); }
        if (StringUtils.hasText(modelCode)) { sql.append(" AND tax_model_code = ?"); args.add(modelCode); }
        sql.append(" ORDER BY period_year DESC, period_quarter DESC, period_month DESC, tax_model_code");
        return jdbcTemplate.query(sql.toString(), this::mapView, args.toArray());
    }

    @Transactional
    public FilingView create(UpsertRequest req) {
        validate(req);
        // Dedup: una declaración por empresa+modelo+periodo. Si ya existe (salvo
        // que esté anulada: entonces toca crear la correcta), la devolvemos en vez de crear un duplicado — evita
        // que "Nueva declaración" del mismo 303/130/… apile borradores repetidos.
        List<String> existing = jdbcTemplate.query("""
                SELECT id FROM tax_filings
                 WHERE company_id = ? AND tax_model_code = ? AND period_year = ?
                   AND ((period_quarter IS NULL AND ? IS NULL) OR period_quarter = ?)
                   AND ((period_month IS NULL AND ? IS NULL) OR period_month = ?)
                   AND status <> 'CANCELLED'
                 LIMIT 1
                """, (rs, n) -> rs.getString("id"),
                tenantContext.getCurrentCompanyId(), req.taxModelCode(), req.periodYear(),
                req.periodQuarter(), req.periodQuarter(),
                req.periodMonth(), req.periodMonth());
        if (!existing.isEmpty()) {
            return findById(existing.get(0));
        }
        String id = UUID.randomUUID().toString();
        LocalDate deadline = computeDeadline(req.taxModelCode(), req.periodYear(),
                req.periodQuarter(), req.periodMonth());
        jdbcTemplate.update("""
                INSERT INTO tax_filings (
                    id, company_id, tax_model_code, period_year, period_quarter,
                    period_month, status, data, total_amount, deadline_at, notes
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id, tenantContext.getCurrentCompanyId(),
                req.taxModelCode(), req.periodYear(),
                req.periodQuarter(), req.periodMonth(),
                StringUtils.hasText(req.status()) ? req.status() : "DRAFT",
                req.data(), req.totalAmount(),
                deadline, blankToNull(req.notes())
        );
        return findById(id);
    }

    @Transactional
    public FilingView update(String id, UpsertRequest req) {
        validate(req);
        // AUDIT-T2 (2026-07-09, RD 1007/2023): una declaración PRESENTED/PAID
        // es un hecho tributario consumado. No se reabren sus casillas ni su
        // estado retrocede a borrador (el camino legal es una complementaria/
        // sustitutiva = filing NUEVO). Solo se permite: adjuntar CSV/notas y
        // el paso PRESENTED -> PAID.
        java.util.List<java.util.Map<String, Object>> rows = jdbcTemplate.queryForList("""
                SELECT status, data, total_amount FROM tax_filings
                 WHERE id = ? AND company_id = ?
                """, id, tenantContext.getCurrentCompanyId());
        if (rows.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Declaracion no encontrada");
        }
        String curStatus = (String) rows.get(0).get("status");
        if ("PRESENTED".equals(curStatus) || "PAID".equals(curStatus)) {
            // Transiciones permitidas desde presentada: mismo estado (adjuntar
            // CSV/notas), PRESENTED->PAID, y ANULAR (CANCELLED) — la vía de
            // escape para un registro marcado por error. La anulación conserva
            // las casillas tal cual (traza); tras anular se puede crear/editar
            // el registro correcto.
            boolean statusOk = curStatus.equals(req.status())
                    || ("PRESENTED".equals(curStatus) && "PAID".equals(req.status()))
                    || "CANCELLED".equals(req.status());
            if (!statusOk) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "La declaración ya está presentada; su estado no puede volver atrás. "
                        + "Si se marcó por error, anúlala (Cancelada) y crea el registro "
                        + "correcto; si hay que corregir ante la AEAT, presenta una "
                        + "complementaria/sustitutiva.");
            }
            String curData = (String) rows.get(0).get("data");
            java.math.BigDecimal curTotal = (java.math.BigDecimal) rows.get(0).get("total_amount");
            boolean dataChanged = req.data() != null && !req.data().equals(curData);
            boolean totalChanged = req.totalAmount() != null && curTotal != null
                    && req.totalAmount().compareTo(curTotal) != 0;
            if (dataChanged || totalChanged) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "Las casillas de una declaración presentada no se modifican. "
                        + "Presenta una complementaria/sustitutiva.");
            }
            int n = jdbcTemplate.update("""
                    UPDATE tax_filings
                       SET status = ?, csv_aeat = ?, notes = ?
                     WHERE id = ? AND company_id = ?
                    """,
                    req.status(), blankToNull(req.csvAeat()), blankToNull(req.notes()),
                    id, tenantContext.getCurrentCompanyId());
            if (n == 0) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Declaracion no encontrada");
            }
            // LIQ-303 (2026-07-15): PRESENTED -> PAID contabiliza el pago.
            if ("PRESENTED".equals(curStatus) && "PAID".equals(req.status())) {
                taxLedger.onPaid(id, LocalDate.now());
            }
            return findById(id);
        }
        int n = jdbcTemplate.update("""
                UPDATE tax_filings
                   SET status = ?, data = ?, total_amount = ?,
                       csv_aeat = ?, notes = ?,
                       presented_at = CASE WHEN ? = 'PRESENTED' AND presented_at IS NULL
                                            THEN CURRENT_TIMESTAMP ELSE presented_at END
                 WHERE id = ? AND company_id = ?
                """,
                req.status(), req.data(), req.totalAmount(),
                blankToNull(req.csvAeat()), blankToNull(req.notes()),
                req.status(),
                id, tenantContext.getCurrentCompanyId());
        if (n == 0) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Declaracion no encontrada");
        }
        // LIQ-303 (2026-07-15) — Aquí faltaba TODO el puente entre lo fiscal y lo
        // contable: este service leía la contabilidad para calcular casillas pero
        // no le escribía nunca. Por eso la 477 de Benjamin no se vaciaba jamás.
        //   • Al PRESENTAR un 303 -> asiento de liquidación (477/472/4750).
        //   • Al PAGAR (aquí, si se salta el paso PRESENTED) -> asiento de pago.
        // Los dos son best-effort: ver TaxLedgerService.onPresented — que la
        // contabilidad falle NO puede impedir marcar la declaración, porque el
        // hecho fiscal ya ocurrió.
        if ("PRESENTED".equals(req.status())) {
            taxLedger.onPresented(id);
        } else if ("PAID".equals(req.status())) {
            taxLedger.onPresented(id);
            taxLedger.onPaid(id, LocalDate.now());
        }
        return findById(id);
    }

    @Transactional
    public void delete(String id) {
        int n = jdbcTemplate.update("""
                DELETE FROM tax_filings
                 WHERE id = ? AND company_id = ? AND status IN ('DRAFT', 'CANCELLED')
                """, id, tenantContext.getCurrentCompanyId());
        if (n == 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Solo se pueden borrar declaraciones en borrador o canceladas");
        }
    }

    /**
     * CAL-PAGO — Registra el pago de una declaración presentada con la fecha en
     * que salió el dinero. El ejercicio se comprueba ANTES de marcarla: si está
     * cerrado no se toca nada, en vez de quedar pagada sin su asiento.
     */
    @Transactional
    public PaymentResult pay(String id, LocalDate date) {
        FilingView f = findById(id);
        if (!"PRESENTED".equals(f.status())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Solo se puede registrar el pago de una declaración presentada.");
        }
        if (!TaxModelRules.isPayable(f.taxModelCode())
                || f.totalAmount() == null || f.totalAmount().signum() <= 0) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Esta declaración no sale a pagar: no hay pago que registrar.");
        }
        if (date == null || date.isAfter(LocalDate.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "La fecha del pago no puede estar vacía ni ser posterior a hoy.");
        }
        fiscalGuard.requireOpenForDate(date, "registrar el pago del modelo");
        jdbcTemplate.update("""
                UPDATE tax_filings SET status = 'PAID' WHERE id = ? AND company_id = ?
                """, id, tenantContext.getCurrentCompanyId());
        String entryId = taxLedger.onPaid(id, date);
        return new PaymentResult(id, "PAID", date, entryId != null);
    }

    /** Las casillas guardadas. La lista no las trae: un 347 puede ser muy grande. */
    public FilingData data(String id) {
        return jdbcTemplate.query("SELECT id, data FROM tax_filings WHERE id = ? AND company_id = ?",
                (rs, n) -> new FilingData(rs.getString("id"), rs.getString("data")),
                id, tenantContext.getCurrentCompanyId())
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Declaracion no encontrada"));
    }

    /**
     * Vencimientos del año. Salen todos los modelos; {@code applies} dice cuáles
     * tocan a esta empresa por su tipo y por lo que ha hecho ese año. Un modelo
     * que ya tiene declaración nunca se oculta, aunque por tipo no tocara.
     */
    public List<DueDate> calendar(int year) {
        return calendar(tenantContext.getCurrentCompanyId(), year);
    }

    /** El de una empresa concreta: los avisos de la asesoría recorren su cartera. */
    public List<DueDate> calendar(String companyId, int year) {
        TaxModelRules.Profile profile = profile(companyId, year);
        Activity act = activity(companyId, year);
        List<FilingView> filings = list(companyId, year, null, null);
        List<DueDate> out = new java.util.ArrayList<>();
        for (TaxModelCatalog m : listCatalog()) {
            boolean applies = TaxModelRules.applies(m.code(), profile);
            if ("202".equals(m.code())) {
                for (int month : new int[]{4, 10, 12}) out.add(due(m, year, null, month, applies, filings));
                continue;
            }
            String periodicity = m.periodicity();
            if (TaxModelRules.canBeMonthly(m.code())) {
                periodicity = profile.monthly() ? "MONTHLY" : "QUARTERLY";
            }
            switch (periodicity) {
                case "QUARTERLY" -> {
                    for (int q = 1; q <= 4; q++) {
                        out.add(due(m, year, q, null, applies && act.in(m.code(), q, null), filings));
                    }
                }
                case "MONTHLY" -> {
                    for (int mm = 1; mm <= 12; mm++) {
                        out.add(due(m, year, null, mm, applies && act.in(m.code(), null, mm), filings));
                    }
                }
                case "ANNUAL" -> out.add(due(m, year, null, null, applies, filings));
                case "BIANNUAL" -> {
                    out.add(due(m, year, 2, null, applies, filings));
                    out.add(due(m, year, 4, null, applies, filings));
                }
                default -> { /* AD_HOC: sin periodos fijos */ }
            }
            // Declaraciones con otro periodo (p.ej. trimestral en un cliente que
            // ahora es mensual): también tienen que verse.
            for (FilingView f : filings) {
                if (m.code().equals(f.taxModelCode()) && !"CANCELLED".equals(f.status())
                        && out.stream().noneMatch(d -> matches(d, f))) {
                    out.add(due(m, year, f.periodQuarter(), f.periodMonth(), true, filings));
                }
            }
        }
        return out;
    }

    private DueDate due(TaxModelCatalog m, int year, Integer quarter, Integer month,
                         boolean applies, List<FilingView> filings) {
        String status = filings.stream()
                .filter(f -> !"CANCELLED".equals(f.status()) && m.code().equals(f.taxModelCode())
                        && java.util.Objects.equals(quarter, f.periodQuarter())
                        && java.util.Objects.equals(month, f.periodMonth()))
                .map(FilingView::status).findFirst().orElse(null);
        return new DueDate(m.code(), m.name(), year, quarter, month,
                computeDeadline(m.code(), year, quarter, month), applies || status != null,
                TaxModelRules.isPayable(m.code()), status);
    }

    private static boolean matches(DueDate d, FilingView f) {
        return d.taxModelCode().equals(f.taxModelCode()) && d.periodYear() == f.periodYear()
                && java.util.Objects.equals(d.periodQuarter(), f.periodQuarter())
                && java.util.Objects.equals(d.periodMonth(), f.periodMonth());
    }

    /** Tipo de empresa y actividad del año, para saber qué modelos le tocan. */
    public TaxModelRules.Profile profile(int year) {
        return profile(tenantContext.getCurrentCompanyId(), year);
    }

    private TaxModelRules.Profile profile(String companyId, int year) {
        String period = jdbcTemplate.query(
                "SELECT fiscal_period FROM client_advisory_config WHERE company_id = ?",
                rs -> rs.next() ? rs.getString("fiscal_period") : null, companyId);
        Activity act = activity(companyId, year);
        return new TaxModelRules.Profile(taxRegimes.resolve(companyId),
                "MONTHLY".equalsIgnoreCase(period), !act.withheld().isEmpty(),
                !act.rent().isEmpty(), !act.intracom().isEmpty());
    }

    /** Meses (1-12) del año con algo que declarar en el 111, el 115 y el 349. */
    private record Activity(Set<Integer> withheld, Set<Integer> rent, Set<Integer> intracom) {

        /** 111, 115 y 349 solo se presentan los periodos en que hubo algo. */
        boolean in(String model, Integer quarter, Integer month) {
            Set<Integer> months = switch (model) {
                case "111" -> withheld;
                case "115" -> rent;
                case "349" -> intracom;
                default -> null;
            };
            return months == null || months.stream().anyMatch(m ->
                    month != null ? m.equals(month) : quarter == null || (m + 2) / 3 == quarter);
        }
    }

    private Activity activity(String companyId, int year) {
        // Una ficha de empleado sin contrato (la del dueño, para entrar con PIN) no
        // obliga a nada: cuentan las nóminas y los contratos en vigor en cada mes.
        Set<Integer> withheld = months("""
                SELECT DISTINCT period_month FROM payslips
                 WHERE company_id = ? AND period_year = ? AND status <> 'CANCELLED'
                """, companyId, year);
        jdbcTemplate.query("""
                SELECT c.start_date, c.end_date
                  FROM employment_contracts c JOIN employees e ON e.id = c.employee_id
                 WHERE c.company_id = ? AND c.status = 'ACTIVE' AND e.active = TRUE
                   AND c.start_date <= ? AND (c.end_date IS NULL OR c.end_date >= ?)
                """, rs -> {
                    LocalDate from = rs.getDate("start_date").toLocalDate();
                    java.sql.Date to = rs.getDate("end_date");
                    int first = from.getYear() < year ? 1 : from.getMonthValue();
                    int last = to == null || to.toLocalDate().getYear() > year
                            ? 12 : to.toLocalDate().getMonthValue();
                    for (int m = first; m <= last; m++) withheld.add(m);
                }, companyId, LocalDate.of(year, 12, 31), LocalDate.of(year, 1, 1));
        // Igual que el 111: la retención de una compra es su abono a la 4751. Si el
        // gasto es un alquiler (621), va al 115 y no al 111.
        String retained = """
                SELECT DISTINCT MONTH(je.entry_date) FROM journal_entries je
                  JOIN journal_entry_lines l ON l.journal_entry_id = je.id AND l.credit > 0
                  JOIN accounting_accounts a ON a.id = l.account_id AND a.code LIKE '4751%%'
                 WHERE je.company_id = ? AND YEAR(je.entry_date) = ?
                   AND je.status = 'POSTED' AND je.source_type = 'PURCHASE_INVOICE'
                   AND %s EXISTS (
                       SELECT 1 FROM journal_entry_lines r
                         JOIN accounting_accounts ra ON ra.id = r.account_id AND ra.code LIKE '621%%'
                        WHERE r.journal_entry_id = je.id AND r.debit > 0)
                """;
        withheld.addAll(months(retained.formatted("NOT"), companyId, year));
        Set<Integer> rent = months(retained.formatted(""), companyId, year);
        Set<Integer> intracom = months("""
                SELECT MONTH(invoice_date) FROM purchase_invoices WHERE company_id = ?
                   AND YEAR(invoice_date) = ? AND operation_type = 'INTRACOM'
                UNION
                SELECT MONTH(invoice_date) FROM sales_invoices WHERE company_id = ?
                   AND YEAR(invoice_date) = ? AND operation_type = 'INTRACOM'
                """, companyId, year, companyId, year);
        return new Activity(withheld, rent, intracom);
    }

    private Set<Integer> months(String sql, Object... args) {
        return new java.util.TreeSet<>(jdbcTemplate.queryForList(sql, Integer.class, args));
    }

    /**
     * Plazo de presentación del modelo, ya pasado a día hábil. Es PURO (no toca
     * estado ni BD).
     *
     * <p>{@code static} y visible en el paquete desde LIQ-130-BF: el backfill de
     * {@link TaxLedgerService} necesita esta MISMA fecha para datar el asiento de
     * pago de un trimestre viejo, y duplicar los plazos en dos sitios es pedir
     * que se separen.
     */
    static LocalDate computeDeadline(String modelCode, int year,
                                       Integer quarter, Integer month) {
        return modelCode == null ? null
                : TaxModelRules.nextBusinessDay(nominalDeadline(modelCode, year, quarter, month));
    }

    /** Contrastado con el calendario del contribuyente 2027 de la AEAT. */
    private static LocalDate nominalDeadline(String modelCode, int year,
                                              Integer quarter, Integer month) {
        switch (modelCode) {
            case "390": return LocalDate.of(year + 1, Month.JANUARY, 30);
            case "190", "180", "184": return LocalDate.of(year + 1, Month.JANUARY, 31);
            case "347": return java.time.YearMonth.of(year + 1, Month.FEBRUARY).atEndOfMonth();
            case "720": return LocalDate.of(year + 1, Month.MARCH, 31);
            case "100": return LocalDate.of(year + 1, Month.JUNE, 30);
            // 25 días naturales tras los 6 meses del cierre del ejercicio
            case "200": return LocalDate.of(year + 1, Month.JULY, 25);
            // Pagos fraccionados: del 1 al 20 del propio abril, octubre y diciembre
            case "202": return month == null ? null : LocalDate.of(year, month, 20);
            default: break;
        }
        boolean withholding = List.of("111", "115", "123").contains(modelCode);
        if (quarter != null) {
            return switch (quarter) {
                case 1 -> LocalDate.of(year, Month.APRIL, 20);
                case 2 -> LocalDate.of(year, Month.JULY, 20);
                case 3 -> LocalDate.of(year, Month.OCTOBER, 20);
                // Retenciones: el 4T acaba el 20 de enero, no el 30.
                case 4 -> LocalDate.of(year + 1, Month.JANUARY, withholding ? 20 : 30);
                default -> null;
            };
        }
        if (month != null) {
            java.time.YearMonth next = java.time.YearMonth.of(year, month).plusMonths(1);
            // 349: día 20, salvo diciembre (30 de enero) y julio (hasta septiembre).
            if ("349".equals(modelCode) && month != 12) {
                return (month == 7 ? next.plusMonths(1) : next).atDay(20);
            }
            return next.atDay(withholding ? 20 : Math.min(30, next.lengthOfMonth()));
        }
        return null;
    }

    private FilingView findById(String id) {
        return jdbcTemplate.query("""
                SELECT id, tax_model_code, period_year, period_quarter, period_month,
                       status, total_amount, deadline_at, presented_at, presented_by,
                       csv_aeat, notes, created_at, updated_at
                  FROM tax_filings
                 WHERE id = ? AND company_id = ?
                """, this::mapView, id, tenantContext.getCurrentCompanyId())
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Declaracion no encontrada"));
    }

    private void validate(UpsertRequest req) {
        if (!StringUtils.hasText(req.taxModelCode())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "taxModelCode requerido");
        }
        if (req.periodYear() == null || req.periodYear() < 2000 || req.periodYear() > 2100) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "periodYear invalido");
        }
        if (req.periodQuarter() != null && (req.periodQuarter() < 1 || req.periodQuarter() > 4)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "periodQuarter invalido");
        }
        if (req.periodMonth() != null && (req.periodMonth() < 1 || req.periodMonth() > 12)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "periodMonth invalido");
        }
    }

    private String blankToNull(String v) {
        return StringUtils.hasText(v) ? v.trim() : null;
    }

    private FilingView mapView(ResultSet rs, int rowNum) throws SQLException {
        Timestamp pres = rs.getTimestamp("presented_at");
        Timestamp ca = rs.getTimestamp("created_at");
        Timestamp ua = rs.getTimestamp("updated_at");
        java.sql.Date d = rs.getDate("deadline_at");
        // Se calcula al leer: las guardadas antes no pasaban el fin de semana al lunes.
        LocalDate deadline = computeDeadline(rs.getString("tax_model_code"), rs.getInt("period_year"),
                (Integer) rs.getObject("period_quarter"), (Integer) rs.getObject("period_month"));
        return new FilingView(
                rs.getString("id"),
                rs.getString("tax_model_code"),
                rs.getInt("period_year"),
                (Integer) rs.getObject("period_quarter"),
                (Integer) rs.getObject("period_month"),
                rs.getString("status"),
                rs.getBigDecimal("total_amount"),
                deadline != null ? deadline : d == null ? null : d.toLocalDate(),
                pres == null ? null : pres.toInstant(),
                rs.getString("presented_by"),
                rs.getString("csv_aeat"),
                rs.getString("notes"),
                ca == null ? null : ca.toInstant(),
                ua == null ? null : ua.toInstant()
        );
    }

    public record FilingView(
            String id, String taxModelCode, int periodYear,
            Integer periodQuarter, Integer periodMonth, String status,
            BigDecimal totalAmount, LocalDate deadlineAt,
            Instant presentedAt, String presentedBy, String csvAeat, String notes,
            Instant createdAt, Instant updatedAt
    ) {}

    public record UpsertRequest(
            String taxModelCode, Integer periodYear, Integer periodQuarter,
            Integer periodMonth, String status, String data,
            BigDecimal totalAmount, String csvAeat, String notes
    ) {}

    public record DueDate(
            String taxModelCode, String taxModelName, int periodYear,
            Integer periodQuarter, Integer periodMonth, LocalDate deadlineAt,
            boolean applies, boolean payable,
            /** Estado de su declaración, o null si no se ha empezado. */
            String filingStatus
    ) {}

    public record FilingData(String id, String data) {}

    public record PayRequest(LocalDate date) {}

    /** {@code entryCreated} false: pagada, pero sin asiento (la pantalla lo avisa). */
    public record PaymentResult(String id, String status, LocalDate paidAt, boolean entryCreated) {}

    public record ProfileView(String regime, boolean monthly) {}

    @RestController
    @RequestMapping("/api/tax")
    @RequiresModule("accounting")
    @RequiresRole({"OWNER", "ADMIN", "ACCOUNTANT", "EMPLOYEE"})
    public static class TaxController {
        private final TaxFilingService service;
        private final TaxLedgerService ledger;

        public TaxController(TaxFilingService service, TaxLedgerService ledger) {
            this.service = service;
            this.ledger = ledger;
        }

        @GetMapping("/models")
        public List<TaxModelCatalog> models() {
            return service.listCatalog();
        }

        /**
         * LIQ-BACKFILL — qué liquidaciones del 303 faltan por contabilizar.
         *
         * <p>Solo MIRA: no escribe nada. Decisión de Benjamin (2026-07-15): la
         * regularización de sus trimestres anteriores se hace con vista previa y
         * confirmación suya, NUNCA con una migración que se ejecute sola en la
         * release — son sus libros, y la BD está blindada (no se puede auditar
         * antes lo que se va a tocar).
         */
        @GetMapping("/ledger/pending-liquidations")
        public List<TaxLedgerService.PendingLiquidation> pendingLiquidations(
                @RequestParam("year") int year) {
            return ledger.previewPendingLiquidations(year);
        }

        /** LIQ-BACKFILL — crea las liquidaciones confirmadas (en orden cronológico). */
        @PostMapping("/ledger/backfill")
        public java.util.Map<String, Object> backfill(@RequestBody BackfillRequest req) {
            int n = ledger.applyBackfill(req == null ? List.of() : req.filingIds());
            return java.util.Map.of("created", n);
        }

        public record BackfillRequest(List<String> filingIds) {}

        @GetMapping("/filings")
        public List<FilingView> filings(
                @RequestParam(value = "year", required = false) Integer year,
                @RequestParam(value = "status", required = false) String status,
                @RequestParam(value = "modelCode", required = false) String modelCode) {
            return service.list(year, status, modelCode);
        }

        @PostMapping("/filings")
        public FilingView create(@RequestBody UpsertRequest req) {
            return service.create(req);
        }

        @PutMapping("/filings/{id}")
        public FilingView update(@PathVariable("id") String id,
                                  @RequestBody UpsertRequest req) {
            return service.update(id, req);
        }

        @GetMapping("/filings/{id}/data")
        public FilingData data(@PathVariable("id") String id) {
            return service.data(id);
        }

        @PostMapping("/filings/{id}/pay")
        public PaymentResult pay(@PathVariable("id") String id, @RequestBody PayRequest req) {
            return service.pay(id, req == null ? null : req.date());
        }

        @GetMapping("/profile")
        public ProfileView profile(@RequestParam("year") int year) {
            TaxModelRules.Profile p = service.profile(year);
            return new ProfileView(p.regime().name(), p.monthly());
        }

        @DeleteMapping("/filings/{id}")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void delete(@PathVariable("id") String id) {
            service.delete(id);
        }

        @GetMapping("/calendar")
        public List<DueDate> calendar(@RequestParam("year") int year) {
            return service.calendar(year);
        }
    }
}
