package com.benjagest.backend.reta;

import com.benjagest.backend.auth.RequiresRole;
import com.benjagest.backend.modules.RequiresModule;
import com.benjagest.backend.tenant.TenantContext;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Year;
import java.util.List;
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
 * RETA — Regimen Especial de Trabajadores Autonomos.
 *
 * Modelo nuevo desde 2023 (RD-Ley 13/2022): cotizacion por rendimientos
 * netos reales. Hay 15 tramos. La cuota se determina por el tramo que
 * cae el rendimiento neto previsto. La base se elige dentro del
 * intervalo del tramo.
 *
 * Aqui implementamos:
 *
 *   - CRUD de perfiles RETA.
 *   - Registro de cambios de base (hasta 6 al ano).
 *   - Helper `suggestTramo` que dado un rendimiento neto devuelve el
 *     tramo y la cuota minima 2026. Tabla embebida — cambia cada ano,
 *     se actualiza con la PGE.
 */
@Service
public class RetaService {

    private final JdbcTemplate jdbcTemplate;
    private final TenantContext tenantContext;

    public RetaService(JdbcTemplate jdbcTemplate, TenantContext tenantContext) {
        this.jdbcTemplate = jdbcTemplate;
        this.tenantContext = tenantContext;
    }

    public List<ProfileView> list(boolean includeInactive) {
        return jdbcTemplate.query("""
                SELECT id, owner_id, employee_id, full_name, tax_identifier,
                       social_security_number, reta_start_date, reta_end_date,
                       pluriactividad, tarifa_plana, tarifa_plana_until,
                       activity_code, activity_description, iae_epigraph,
                       expected_net_income, current_base, current_quota,
                       notes, active, created_at, updated_at
                  FROM reta_profiles
                 WHERE company_id = ?
                   AND (? = TRUE OR active = TRUE)
                 ORDER BY active DESC, full_name
                """, this::mapProfile,
                tenantContext.getCurrentCompanyId(), includeInactive);
    }

    @Transactional
    public ProfileView create(UpsertProfile req) {
        validate(req);
        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO reta_profiles (
                    id, company_id, owner_id, employee_id, full_name,
                    tax_identifier, social_security_number,
                    reta_start_date, reta_end_date,
                    pluriactividad, tarifa_plana, tarifa_plana_until,
                    activity_code, activity_description, iae_epigraph,
                    expected_net_income, current_base, current_quota,
                    notes, active
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id, tenantContext.getCurrentCompanyId(),
                blank(req.ownerId()), blank(req.employeeId()), req.fullName(),
                blank(req.taxIdentifier()), blank(req.socialSecurityNumber()),
                req.retaStartDate(), req.retaEndDate(),
                req.pluriactividad() != null && req.pluriactividad(),
                req.tarifaPlana() != null && req.tarifaPlana(),
                req.tarifaPlanaUntil(),
                blank(req.activityCode()), blank(req.activityDescription()),
                blank(req.iaeEpigraph()),
                req.expectedNetIncome(), req.currentBase(), req.currentQuota(),
                blank(req.notes()),
                req.active() == null || req.active()
        );
        return findById(id);
    }

    @Transactional
    public ProfileView update(String id, UpsertProfile req) {
        validate(req);
        int n = jdbcTemplate.update("""
                UPDATE reta_profiles
                   SET full_name = ?, tax_identifier = ?, social_security_number = ?,
                       reta_start_date = ?, reta_end_date = ?,
                       pluriactividad = ?, tarifa_plana = ?, tarifa_plana_until = ?,
                       activity_code = ?, activity_description = ?, iae_epigraph = ?,
                       expected_net_income = ?, current_base = ?, current_quota = ?,
                       notes = ?, active = ?
                 WHERE id = ? AND company_id = ?
                """,
                req.fullName(), blank(req.taxIdentifier()), blank(req.socialSecurityNumber()),
                req.retaStartDate(), req.retaEndDate(),
                req.pluriactividad() != null && req.pluriactividad(),
                req.tarifaPlana() != null && req.tarifaPlana(),
                req.tarifaPlanaUntil(),
                blank(req.activityCode()), blank(req.activityDescription()),
                blank(req.iaeEpigraph()),
                req.expectedNetIncome(), req.currentBase(), req.currentQuota(),
                blank(req.notes()),
                req.active() == null || req.active(),
                id, tenantContext.getCurrentCompanyId());
        if (n == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Perfil no encontrado");
        return findById(id);
    }

    @Transactional
    public void delete(String id) {
        int n = jdbcTemplate.update("""
                UPDATE reta_profiles SET active = FALSE,
                       reta_end_date = COALESCE(reta_end_date, CURRENT_DATE())
                 WHERE id = ? AND company_id = ?
                """, id, tenantContext.getCurrentCompanyId());
        if (n == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Perfil no encontrado");
    }

    private ProfileView findById(String id) {
        return jdbcTemplate.query("""
                SELECT id, owner_id, employee_id, full_name, tax_identifier,
                       social_security_number, reta_start_date, reta_end_date,
                       pluriactividad, tarifa_plana, tarifa_plana_until,
                       activity_code, activity_description, iae_epigraph,
                       expected_net_income, current_base, current_quota,
                       notes, active, created_at, updated_at
                  FROM reta_profiles
                 WHERE id = ? AND company_id = ?
                """, this::mapProfile, id, tenantContext.getCurrentCompanyId())
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Perfil no encontrado"));
    }

    // -------- cambios de base --------

    public List<BaseChangeView> listChanges(String profileId, int year) {
        return jdbcTemplate.query("""
                SELECT id, profile_id, effective_date, change_reason,
                       new_base, new_quota, expected_net_income,
                       submitted_to_ss, submitted_at, notes, created_at
                  FROM reta_base_changes
                 WHERE company_id = ? AND profile_id = ?
                   AND YEAR(effective_date) = ?
                 ORDER BY effective_date DESC
                """,
                (rs, n) -> mapChange(rs),
                tenantContext.getCurrentCompanyId(), profileId, year);
    }

    @Transactional
    public BaseChangeView createChange(String profileId, UpsertChange req) {
        if (req.newBase() == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "newBase requerido");
        }
        // Hasta 6 cambios al ano (limite legal)
        int year = req.effectiveDate() == null ? Year.now().getValue() : req.effectiveDate().getYear();
        Integer count = jdbcTemplate.queryForObject("""
                SELECT COUNT(*) FROM reta_base_changes
                 WHERE company_id = ? AND profile_id = ? AND YEAR(effective_date) = ?
                """, Integer.class,
                tenantContext.getCurrentCompanyId(), profileId, year);
        if (count != null && count >= 6) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Limite de 6 cambios de base anuales alcanzado para " + year);
        }

        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO reta_base_changes (
                    id, company_id, profile_id, effective_date,
                    change_reason, new_base, new_quota, expected_net_income,
                    submitted_to_ss, notes
                ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                """,
                id, tenantContext.getCurrentCompanyId(), profileId,
                req.effectiveDate(), blank(req.changeReason()),
                req.newBase(), req.newQuota(), req.expectedNetIncome(),
                req.submittedToSs() != null && req.submittedToSs(),
                blank(req.notes()));

        // Tambien actualizamos el perfil con la nueva base/cuota actual
        jdbcTemplate.update("""
                UPDATE reta_profiles
                   SET current_base = ?, current_quota = COALESCE(?, current_quota),
                       expected_net_income = COALESCE(?, expected_net_income)
                 WHERE id = ? AND company_id = ?
                """,
                req.newBase(), req.newQuota(), req.expectedNetIncome(),
                profileId, tenantContext.getCurrentCompanyId());

        return jdbcTemplate.query("""
                SELECT id, profile_id, effective_date, change_reason,
                       new_base, new_quota, expected_net_income,
                       submitted_to_ss, submitted_at, notes, created_at
                  FROM reta_base_changes WHERE id = ? AND company_id = ?
                """, (rs, n) -> mapChange(rs), id, tenantContext.getCurrentCompanyId())
                .stream().findFirst()
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Cambio no encontrado"));
    }

    /**
     * Devuelve el tramo RETA recomendado para el año en curso dado un
     * rendimiento neto anual. Lee la tabla {@code reta_tramos} de BD
     * (RETA-0: ya NO está hardcodeada; se edita por año desde la UI).
     */
    public TramoSuggestion suggestTramo(BigDecimal annualNetIncome) {
        return suggestTramo(Year.now().getValue(), annualNetIncome);
    }

    /** Como {@link #suggestTramo(BigDecimal)} pero para un año concreto. */
    public TramoSuggestion suggestTramo(int year, BigDecimal annualNetIncome) {
        if (annualNetIncome == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "annualNetIncome requerido");
        }
        BigDecimal monthly = annualNetIncome.divide(BigDecimal.valueOf(12), 2, RoundingMode.HALF_UP);
        // ANIO-NUEVO: mientras no se carguen los tramos del año, valen los
        // últimos publicados, igual que con las bases y tipos de nómina.
        Integer source = listTramoYears().stream().filter(y -> y <= year).findFirst().orElse(year);
        List<TramoRow> tramos = getTramos(source);
        if (tramos.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "No hay tramos RETA configurados para " + year
                            + ". Define o clona los tramos del año en la UI.");
        }
        // Cae en el primer tramo cuyo límite superior (rendimiento mensual) cubre
        // el monthly; si lo supera todos, el último tramo.
        TramoRow chosen = tramos.get(tramos.size() - 1);
        for (TramoRow tr : tramos) {
            if (monthly.compareTo(tr.incomeMaxMonthly()) <= 0) { chosen = tr; break; }
        }
        return new TramoSuggestion(
                chosen.label(), chosen.baseMin(), chosen.baseMax(), chosen.quotaMin(),
                annualNetIncome, monthly);
    }

    // ====================================================================
    //  RETA-0 — Tramos por año (tabla reta_tramos, editable desde la UI)
    // ====================================================================

    /** Años con tramos definidos (desc). */
    public List<Integer> listTramoYears() {
        return jdbcTemplate.queryForList(
                "SELECT DISTINCT year_number FROM reta_tramos ORDER BY year_number DESC",
                Integer.class);
    }

    /** Tramos de un año, ordenados por {@code ord} (rendimiento creciente). */
    public List<TramoRow> getTramos(int year) {
        return jdbcTemplate.query("""
                SELECT id, year_number, ord, label, income_max_monthly,
                       base_min, base_max, quota_min
                  FROM reta_tramos
                 WHERE year_number = ?
                 ORDER BY ord
                """, (rs, n) -> new TramoRow(
                        rs.getString("id"), rs.getInt("year_number"), rs.getInt("ord"),
                        rs.getString("label"), rs.getBigDecimal("income_max_monthly"),
                        rs.getBigDecimal("base_min"), rs.getBigDecimal("base_max"),
                        rs.getBigDecimal("quota_min")),
                year);
    }

    public record TramoRow(
            String id, int year, int ord, String label,
            BigDecimal incomeMaxMonthly, BigDecimal baseMin,
            BigDecimal baseMax, BigDecimal quotaMin
    ) {}

    // ====================================================================
    //  RETA-2 — Auto-asegurar perfil del autónomo (owner con régimen RETA)
    // ====================================================================

    /**
     * Crea (si faltan) perfiles RETA para los titulares de la empresa que
     * cotizan en RETA (company_owners.ss_regime IN RETA/AUTONOMO_SOCIETARIO).
     * Idempotente. No toca sociedades sin autónomo. Devuelve cuántos creó.
     */
    /** Asegura perfiles de titulares RETA de la empresa actual (tenant). */
    public int ensureOwnerProfilesForCurrent() {
        return ensureOwnerProfiles(tenantContext.getCurrentCompanyId());
    }

    /**
     * Catálogos para los combos del editor: valores DISTINTOS ya usados en los
     * perfiles RETA (código actividad, epígrafe IAE, descripción). El editor los
     * ofrece en un combo editable (elegir uno existente o teclear uno nuevo).
     */
    public java.util.Map<String, List<String>> catalogs() {
        String companyId = tenantContext.getCurrentCompanyId();
        return java.util.Map.of(
                "activityCodes", distinct("activity_code", companyId),
                "iaeEpigraphs", distinct("iae_epigraph", companyId),
                "activityDescriptions", distinct("activity_description", companyId));
    }

    /**
     * Catálogo OFICIAL de actividades por tipo (CNAE | IAE) — tabla
     * activity_catalog (sembrada desde INE/AEAT). Global (no por empresa).
     */
    public List<java.util.Map<String, String>> activityCatalog(String type) {
        String t = "IAE".equalsIgnoreCase(type) ? "IAE" : "CNAE";
        return jdbcTemplate.query(
                "SELECT code, description FROM activity_catalog "
                + "WHERE catalog_type = ? AND active = TRUE ORDER BY code",
                (rs, n) -> {
                    java.util.Map<String, String> m = new java.util.LinkedHashMap<>();
                    m.put("code", rs.getString("code"));
                    m.put("description", rs.getString("description"));
                    return m;
                }, t);
    }

    private List<String> distinct(String column, String companyId) {
        // Nombre de columna controlado (whitelist), no entra input de usuario.
        // Filtrado por company_id (aislamiento multi-tenant).
        return jdbcTemplate.queryForList(
                "SELECT DISTINCT " + column + " FROM reta_profiles "
                + "WHERE company_id = ? AND " + column + " IS NOT NULL AND " + column + " <> '' "
                + "ORDER BY " + column, String.class, companyId);
    }

    @org.springframework.transaction.annotation.Transactional
    public int ensureOwnerProfiles(String companyId) {
        List<java.util.Map<String, Object>> owners = jdbcTemplate.queryForList("""
                SELECT o.id, o.full_name, o.tax_identifier
                  FROM company_owners o
                 WHERE o.company_id = ? AND o.active = TRUE
                   AND o.ss_regime IN ('RETA', 'AUTONOMO_SOCIETARIO')
                   AND NOT EXISTS (
                       SELECT 1 FROM reta_profiles p
                        WHERE p.company_id = o.company_id AND p.owner_id = o.id)
                """, companyId);
        int created = 0;
        for (var o : owners) {
            jdbcTemplate.update("""
                    INSERT INTO reta_profiles (id, company_id, owner_id, full_name,
                        tax_identifier, active)
                    VALUES (?, ?, ?, ?, ?, TRUE)
                    """,
                    UUID.randomUUID().toString(), companyId, (String) o.get("id"),
                    (String) o.get("full_name"), (String) o.get("tax_identifier"));
            created++;
        }
        // RETA-4 (2026-06-15): si la empresa es AUTONOMO (forma jurídica) y no
        // tiene NINGÚN perfil RETA activo, crear uno desde la propia empresa
        // (la empresa ES el autónomo). Así vinculado o no SIEMPRE hay perfil.
        created += ensureSelfEmployedProfile(companyId);
        return created;
    }

    /** Si la empresa es AUTONOMO y no tiene perfil RETA, crea uno con su identidad. */
    private int ensureSelfEmployedProfile(String companyId) {
        String legalForm = jdbcTemplate.query(
                "SELECT legal_form FROM companies WHERE id = ?",
                rs -> rs.next() ? rs.getString("legal_form") : null, companyId);
        if (!"AUTONOMO".equalsIgnoreCase(legalForm)) return 0;
        Integer existing = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM reta_profiles WHERE company_id = ? AND active = TRUE",
                Integer.class, companyId);
        if (existing != null && existing > 0) return 0;
        var comp = jdbcTemplate.query(
                "SELECT COALESCE(trade_name, legal_name) AS name, tax_identifier FROM companies WHERE id = ?",
                rs -> rs.next()
                        ? new String[]{rs.getString("name"), rs.getString("tax_identifier")}
                        : null,
                companyId);
        if (comp == null) return 0;
        jdbcTemplate.update("""
                INSERT INTO reta_profiles (id, company_id, owner_id, employee_id, full_name,
                    tax_identifier, active)
                VALUES (?, ?, NULL, NULL, ?, ?, TRUE)
                """,
                UUID.randomUUID().toString(), companyId,
                comp[0] == null ? "Autónomo" : comp[0], comp[1]);
        return 1;
    }

    // ====================================================================
    //  RETA-3 — Alerta de regularización (base vs tramo por rendimiento REAL)
    // ====================================================================

    /**
     * Revisión RETA de la EMPRESA ACTUAL (tenant): todos sus autónomos activos,
     * con el rendimiento usado, su tramo y si la base está dentro. Decisión
     * Benjamin 2026-06-15: es POR-CLIENTE — en "Mi gestión" evalúa la propia
     * asesoría; dentro de la ficha de un cliente, ese cliente. Cómo se calcula el
     * rendimiento: {@link RetaReview}.
     */
    public List<RegularizationAlert> scanRegularization(int year) {
        return scanRegularization(year, LocalDate.now());
    }

    List<RegularizationAlert> scanRegularization(int year, LocalDate today) {
        String companyId = tenantContext.getCurrentCompanyId();
        try { ensureOwnerProfiles(companyId); } catch (Exception ignored) { /* best-effort */ }
        List<java.util.Map<String, Object>> profiles = jdbcTemplate.queryForList("""
                SELECT id, full_name, tax_identifier, reta_start_date, current_base, current_quota,
                       expected_net_income
                  FROM reta_profiles
                 WHERE company_id = ? AND active = TRUE
                 ORDER BY full_name
                """, companyId);
        RetaReview review = new RetaReview(jdbcTemplate);
        List<RegularizationAlert> out = new java.util.ArrayList<>();
        for (var p : profiles) {
            RetaReview.Income income = review.income(companyId, p,
                    review.companyIsTheSelfEmployed(companyId, p, profiles.size()), year, today);
            BigDecimal base = review.baseOf(p, year, today);
            TramoSuggestion tr = income.annual() == null ? null : suggestTramo(year, income.annual());
            String status;
            if (tr == null) {
                status = "NO_INCOME";
            } else if (base == null || base.signum() == 0) {
                status = "NO_BASE";
            } else if (base.compareTo(tr.baseMinima()) < 0) {
                status = "UNDER"; // cotiza por debajo → regularización a pagar
            } else if (base.compareTo(tr.baseMaxima()) > 0) {
                status = "OVER";  // cotiza por encima → paga de más
            } else {
                status = "OK";
            }
            out.add(new RegularizationAlert((String) p.get("id"), (String) p.get("full_name"),
                    base, income.annual(), income.basis().name(), income.year(), income.months(),
                    income.profit(), income.quotas(), income.genericPct(),
                    tr == null ? null : tr.tramoLabel(),
                    tr == null ? null : tr.baseMinima(), tr == null ? null : tr.baseMaxima(), status));
        }
        return out;
    }

    /**
     * Tramo para un beneficio anual sin ajustar: le suma las cuotas pagadas y le
     * resta los gastos genéricos del año antes de buscarlo.
     */
    public TramoSuggestion suggestFromProfit(int year, BigDecimal profit, BigDecimal quotas, boolean corporate) {
        if (profit == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "annualNetIncome requerido");
        }
        return suggestTramo(year, RetaReview.computable(profit, quotas == null ? BigDecimal.ZERO : quotas,
                new com.benjagest.backend.params.TaxYearParams(jdbcTemplate).retaGenericPct(year, corporate)));
    }

    public record RegularizationAlert(
            String profileId, String fullName,
            BigDecimal currentBase, BigDecimal netIncome,
            String basis,          // REAL | FORECAST | PREVIOUS_YEAR | EXPECTED | NONE
            int basisYear, int basisMonths,
            BigDecimal profit, BigDecimal quotas, BigDecimal genericPct,
            String tramoLabel, BigDecimal baseMin, BigDecimal baseMax,
            String status // OK | NO_INCOME | NO_BASE | UNDER | OVER
    ) {}

    private String blank(String v) { return v == null || v.isBlank() ? null : v.trim(); }

    private void validate(UpsertProfile req) {
        if (!StringUtils.hasText(req.fullName())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "fullName requerido");
        }
        if (req.ownerId() != null && req.employeeId() != null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Un perfil RETA solo puede enlazar con owner O empleado, no ambos");
        }
    }

    private ProfileView mapProfile(ResultSet rs, int rowNum) throws SQLException {
        return new ProfileView(
                rs.getString("id"),
                rs.getString("owner_id"),
                rs.getString("employee_id"),
                rs.getString("full_name"),
                rs.getString("tax_identifier"),
                rs.getString("social_security_number"),
                toLocalDate(rs.getDate("reta_start_date")),
                toLocalDate(rs.getDate("reta_end_date")),
                rs.getBoolean("pluriactividad"),
                rs.getBoolean("tarifa_plana"),
                toLocalDate(rs.getDate("tarifa_plana_until")),
                rs.getString("activity_code"),
                rs.getString("activity_description"),
                rs.getString("iae_epigraph"),
                rs.getBigDecimal("expected_net_income"),
                rs.getBigDecimal("current_base"),
                rs.getBigDecimal("current_quota"),
                rs.getString("notes"),
                rs.getBoolean("active"),
                toInstant(rs.getTimestamp("created_at")),
                toInstant(rs.getTimestamp("updated_at"))
        );
    }

    private BaseChangeView mapChange(ResultSet rs) throws SQLException {
        return new BaseChangeView(
                rs.getString("id"),
                rs.getString("profile_id"),
                toLocalDate(rs.getDate("effective_date")),
                rs.getString("change_reason"),
                rs.getBigDecimal("new_base"),
                rs.getBigDecimal("new_quota"),
                rs.getBigDecimal("expected_net_income"),
                rs.getBoolean("submitted_to_ss"),
                toInstant(rs.getTimestamp("submitted_at")),
                rs.getString("notes"),
                toInstant(rs.getTimestamp("created_at"))
        );
    }

    private LocalDate toLocalDate(java.sql.Date d) { return d == null ? null : d.toLocalDate(); }
    private Instant toInstant(java.sql.Timestamp t) { return t == null ? null : t.toInstant(); }

    public record ProfileView(
            String id, String ownerId, String employeeId, String fullName,
            String taxIdentifier, String socialSecurityNumber,
            LocalDate retaStartDate, LocalDate retaEndDate,
            boolean pluriactividad, boolean tarifaPlana, LocalDate tarifaPlanaUntil,
            String activityCode, String activityDescription, String iaeEpigraph,
            BigDecimal expectedNetIncome, BigDecimal currentBase, BigDecimal currentQuota,
            String notes, boolean active, Instant createdAt, Instant updatedAt
    ) {}

    public record UpsertProfile(
            String ownerId, String employeeId, String fullName,
            String taxIdentifier, String socialSecurityNumber,
            LocalDate retaStartDate, LocalDate retaEndDate,
            Boolean pluriactividad, Boolean tarifaPlana, LocalDate tarifaPlanaUntil,
            String activityCode, String activityDescription, String iaeEpigraph,
            BigDecimal expectedNetIncome, BigDecimal currentBase, BigDecimal currentQuota,
            String notes, Boolean active
    ) {}

    public record BaseChangeView(
            String id, String profileId, LocalDate effectiveDate,
            String changeReason, BigDecimal newBase, BigDecimal newQuota,
            BigDecimal expectedNetIncome, boolean submittedToSs,
            Instant submittedAt, String notes, Instant createdAt
    ) {}

    public record UpsertChange(
            LocalDate effectiveDate, String changeReason,
            BigDecimal newBase, BigDecimal newQuota, BigDecimal expectedNetIncome,
            Boolean submittedToSs, String notes
    ) {}

    public record TramoSuggestion(
            String tramoLabel, BigDecimal baseMinima, BigDecimal baseMaxima,
            BigDecimal cuotaMinima, BigDecimal annualNetIncome, BigDecimal monthlyIncome
    ) {}

    @RestController
    @RequestMapping("/api/reta")
    @RequiresModule("self-employed")
    @RequiresRole({"OWNER", "ADMIN", "ACCOUNTANT", "EMPLOYEE"})
    public static class RetaController {
        private final RetaService service;

        public RetaController(RetaService service) { this.service = service; }

        @GetMapping("/profiles")
        public List<ProfileView> list(@RequestParam(value = "includeInactive", defaultValue = "false") boolean inc) {
            return service.list(inc);
        }

        @PostMapping("/profiles")
        public ProfileView create(@RequestBody UpsertProfile req) { return service.create(req); }

        @PutMapping("/profiles/{id}")
        public ProfileView update(@PathVariable("id") String id, @RequestBody UpsertProfile req) {
            return service.update(id, req);
        }

        @DeleteMapping("/profiles/{id}")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void delete(@PathVariable("id") String id) { service.delete(id); }

        @GetMapping("/profiles/{id}/changes")
        public List<BaseChangeView> listChanges(@PathVariable("id") String id,
                                                 @RequestParam(value = "year", required = false) Integer year) {
            return service.listChanges(id, year == null ? Year.now().getValue() : year);
        }

        @PostMapping("/profiles/{id}/changes")
        public BaseChangeView createChange(@PathVariable("id") String id,
                                            @RequestBody UpsertChange req) {
            return service.createChange(id, req);
        }

        @GetMapping("/tramos/suggest")
        public TramoSuggestion suggest(@RequestParam("annualNetIncome") BigDecimal annual,
                                        @RequestParam(value = "year", required = false) Integer year,
                                        @RequestParam(value = "quotas", required = false) BigDecimal quotas,
                                        @RequestParam(value = "corporate", required = false) Boolean corporate) {
            // Con "corporate" el importe es el beneficio sin ajustar; sin él, ya es el computable.
            if (corporate != null) {
                return service.suggestFromProfit(year == null ? Year.now().getValue() : year,
                        annual, quotas, corporate);
            }
            return year == null ? service.suggestTramo(annual)
                                 : service.suggestTramo(year, annual);
        }

        // RETA-2 — crear perfiles de titulares RETA que falten en la empresa
        // actual (idempotente). El scan también lo hace en toda la cartera.
        @PostMapping("/ensure-profiles")
        public java.util.Map<String, Integer> ensureProfiles() {
            return java.util.Map.of("created", service.ensureOwnerProfilesForCurrent());
        }

        // Catálogos para los combos del editor (valores ya usados + custom libre).
        @GetMapping("/catalogs")
        public java.util.Map<String, List<String>> catalogs() {
            return service.catalogs();
        }

        // Catálogo OFICIAL de actividades (CNAE | IAE) sembrado desde INE/AEAT.
        @GetMapping("/activity-catalog")
        public List<java.util.Map<String, String>> activityCatalog(
                @RequestParam("type") String type) {
            return service.activityCatalog(type);
        }

        // RETA-3 — revisión de la base de los autónomos de la empresa actual.
        @PostMapping("/regularization/scan")
        public List<RegularizationAlert> scanRegularization(
                @RequestParam(value = "year", required = false) Integer year) {
            return service.scanRegularization(year == null ? Year.now().getValue() : year);
        }
    }
}
