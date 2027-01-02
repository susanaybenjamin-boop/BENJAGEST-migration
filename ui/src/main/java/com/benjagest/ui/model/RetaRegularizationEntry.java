package com.benjagest.ui.model;

import java.math.BigDecimal;

/**
 * Revisión RETA (RETA-3) de un autónomo: con qué rendimiento anual se compara su
 * base y si está dentro del tramo.
 * basis: REAL | FORECAST | PREVIOUS_YEAR | EXPECTED | NONE.
 * status: OK | NO_INCOME | NO_BASE | UNDER (cotiza de menos) | OVER (de más).
 */
public record RetaRegularizationEntry(
        String profileId,
        String fullName,
        BigDecimal currentBase,
        BigDecimal netIncome,
        String basis,
        int basisYear,
        int basisMonths,
        BigDecimal profit,
        BigDecimal quotas,
        BigDecimal genericPct,
        String tramoLabel,
        BigDecimal baseMin,
        BigDecimal baseMax,
        String status
) {}
