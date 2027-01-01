package com.benjagest.backend.fiscal;

import com.benjagest.backend.auth.RequiresRole;
import com.benjagest.backend.tax.TaxFilingService;
import com.benjagest.backend.tax.TaxFilingService.DueDate;
import com.benjagest.backend.tenant.TenantContext;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * CAL-FISCAL / AVISOS-TIPO — Declaraciones por presentar de una empresa o de la
 * cartera de la asesoría: próximas y vencidas.
 *
 * <p>Salen del calendario de Modelos AEAT ({@link TaxFilingService#calendar}), para
 * que el aviso y la pantalla digan siempre los mismos modelos y plazos. Las filas
 * genéricas de {@code tax_calendar_events} (V101) ya no se usan: eran iguales para
 * todas las empresas. De esa tabla solo se respeta lo que alguien marcó a mano como
 * presentado.
 */
@Service
public class TaxCalendarService {

    /** Con cuántos días de antelación se avisa. */
    public static final int NOTICE_DAYS = 30;

    private final JdbcTemplate jdbc;
    private final TenantContext tenant;
    private final TaxFilingService filings;

    public TaxCalendarService(JdbcTemplate jdbc, TenantContext tenant, TaxFilingService filings) {
        this.jdbc = jdbc;
        this.tenant = tenant;
        this.filings = filings;
    }

    public record Notice(String companyId, String companyName, String modelCode, int periodYear,
                         Integer periodQuarter, Integer periodMonth, LocalDate dueDate, boolean overdue) {}

    /** La empresa actual, o también sus clientes si {@code portfolio}. */
    public List<Notice> notices(boolean portfolio) {
        String self = tenant.getCurrentCompanyId();
        List<Notice> out = new ArrayList<>(forCompany(self, LocalDate.now(), NOTICE_DAYS));
        if (portfolio) {
            for (String id : clientIds(self)) out.addAll(forCompany(id, LocalDate.now(), NOTICE_DAYS));
        }
        out.sort(Comparator.comparing(Notice::dueDate).thenComparing(Notice::modelCode));
        return out;
    }

    public List<String> clientIds(String advisoryId) {
        return jdbc.queryForList("SELECT id FROM companies WHERE parent_company_id = ?",
                String.class, advisoryId);
    }

    /**
     * Lo que le falta por presentar a una empresa: lo que vence de aquí a
     * {@code days} días y lo vencido este año. De lo vencido sin empezar no se
     * avisa si el plazo es anterior al alta de la empresa: lo presentó otro.
     */
    public List<Notice> forCompany(String companyId, LocalDate today, int days) {
        var company = jdbc.query("SELECT legal_name, created_at FROM companies WHERE id = ?",
                (rs, n) -> new Object[]{rs.getString(1), rs.getTimestamp(2).toLocalDateTime().toLocalDate()},
                companyId);
        if (company.isEmpty()) return List.of();
        String name = (String) company.get(0)[0];
        LocalDate since = (LocalDate) company.get(0)[1];
        Set<String> marked = new HashSet<>(jdbc.queryForList("""
                SELECT CONCAT(model_code, '|', period_label) FROM tax_calendar_events
                 WHERE company_id = ? AND status <> 'PENDING'
                """, String.class, companyId));
        LocalDate limit = today.plusDays(days);
        List<Notice> out = new ArrayList<>();
        for (int year = today.getYear() - 1; year <= today.getYear(); year++) {
            for (DueDate d : filings.calendar(companyId, year)) {
                LocalDate due = d.deadlineAt();
                if (!d.applies() || due == null || due.isAfter(limit)
                        || "PRESENTED".equals(d.filingStatus()) || "PAID".equals(d.filingStatus())
                        || marked.contains(d.taxModelCode() + "|" + legacyLabel(d))) continue;
                boolean overdue = due.isBefore(today);
                if (overdue && d.filingStatus() == null
                        && (due.getYear() != today.getYear() || due.isBefore(since))) continue;
                out.add(new Notice(companyId, name, d.taxModelCode(), d.periodYear(),
                        d.periodQuarter(), d.periodMonth(), due, overdue));
            }
        }
        return out;
    }

    /** Periodo tal como lo escribía V101: Q4-2026, ANNUAL-2026. */
    private static String legacyLabel(DueDate d) {
        return (d.periodQuarter() != null ? "Q" + d.periodQuarter()
                : d.periodMonth() != null ? "M" + d.periodMonth() : "ANNUAL") + "-" + d.periodYear();
    }

    @RestController
    @RequestMapping("/api/fiscal/tax-calendar")
    @RequiresRole({"OWNER", "ADMIN", "ACCOUNTANT", "EMPLOYEE"})
    public static class Controller {
        private final TaxCalendarService service;

        public Controller(TaxCalendarService service) { this.service = service; }

        @GetMapping("/notices")
        public List<Notice> notices(
                @RequestParam(value = "portfolio", required = false, defaultValue = "false") boolean portfolio) {
            return service.notices(portfolio);
        }
    }
}
