package com.benjagest.backend.accounting;

import java.time.LocalDate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/**
 * ANIO-NUEVO (2027-01-01) — abre el ejercicio contable del año en curso.
 *
 * <p>Las migraciones V51/V63 sembraron solo 2026 y el alta de empresa solo el
 * año del alta. Nadie creaba el siguiente, y sin ejercicio las facturas se
 * guardan SIN asiento y sin avisar.
 *
 * <p>Solo crea lo que falta: nunca toca un ejercicio que ya exista, esté
 * abierto, bloqueado o cerrado.
 */
@Service
public class FiscalYearRolloverService {

    private static final Logger log = LoggerFactory.getLogger(FiscalYearRolloverService.class);

    private final JdbcTemplate jdbc;

    private final BackfillJournalService backfill;
    private final com.benjagest.backend.tenant.TenantContext tenantContext;

    public FiscalYearRolloverService(JdbcTemplate jdbc, BackfillJournalService backfill,
                                     com.benjagest.backend.tenant.TenantContext tenantContext) {
        this.jdbc = jdbc;
        this.backfill = backfill;
        this.tenantContext = tenantContext;
    }

    /** Al arrancar y en cada hora en punto: cubre el equipo encendido en Nochevieja. */
    @EventListener(ApplicationReadyEvent.class)
    @Scheduled(cron = "0 0 * * * *")
    public synchronized void ensureCurrentYear() {
        try {
            int year = LocalDate.now().getYear();
            // Solo las que lo estrenan: si alguien borró un asiento a propósito
            // más adelante en el año, no se le vuelve a crear.
            java.util.List<String> missing = jdbc.queryForList("""
                    SELECT c.id FROM companies c
                     WHERE NOT EXISTS (SELECT 1 FROM fiscal_years f
                                        WHERE f.company_id = c.id AND f.year_number = ?)
                    """, String.class, year);
            for (String companyId : missing) {
                ensureYear(companyId, year);
                backfillSince(companyId, LocalDate.of(year, 1, 1));
            }
            if (!missing.isEmpty()) {
                log.info("[ejercicio] {} abierto en {} empresas", year, missing.size());
            }
        } catch (Exception ex) {
            log.warn("[ejercicio] no se pudo abrir el ejercicio en curso: {}", ex.getMessage());
        }
    }

    /** Da su asiento a lo que se guardó sin él mientras faltaba el ejercicio. */
    private void backfillSince(String companyId, LocalDate from) {
        try {
            tenantContext.setCurrentCompanyId(companyId);
            BackfillJournalService.BackfillResult r = backfill.runSince(from);
            if (r.purchasesPosted() + r.salesPosted() > 0) {
                log.info("[ejercicio] {} asientos recuperados en la empresa {}",
                        r.purchasesPosted() + r.salesPosted(), companyId);
            }
        } catch (Exception ex) {
            log.warn("[ejercicio] asientos pendientes de {}: {}", companyId, ex.getMessage());
        } finally {
            tenantContext.setCurrentCompanyId(null);
        }
    }

    public void ensureYear(String companyId, int year) {
        jdbc.update("""
                INSERT INTO fiscal_years (id, company_id, year_number, start_date, end_date, status)
                SELECT UUID(), c.id, ?, ?, ?, 'OPEN'
                  FROM companies c
                 WHERE c.id = ?
                   AND NOT EXISTS (SELECT 1 FROM fiscal_years f
                                    WHERE f.company_id = c.id AND f.year_number = ?)
                """, year, LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31), companyId, year);
    }
}
