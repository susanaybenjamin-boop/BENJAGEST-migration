package com.benjagest.ui.model;

import java.math.BigDecimal;

/** Módulo Trabajos — un trabajo (work_log) leído desde /api/work-logs. */
public record WorkLogEntry(
        String id,
        String employeeId,
        String employeeName,
        String logDate,
        int minutesWorked,
        String customerId,
        String customerName,
        String description,
        boolean billable,
        String billingUnit,     // HOURS | DAYS | MONTHS | FIXED
        BigDecimal quantity,
        BigDecimal unitPrice,
        BigDecimal billableAmount,
        String status,          // DRAFT | APPROVED | BILLED
        String billedInvoiceLineId,
        String invoiceId,
        String invoiceNumber,   // vacío mientras la factura es borrador
        String invoiceStatus
) {
    /** Trabajo para enviar al backend: los datos de la factura solo se leen. */
    public WorkLogEntry(String id, String employeeId, String employeeName, String logDate,
                        int minutesWorked, String customerId, String customerName,
                        String description, boolean billable, String billingUnit,
                        BigDecimal quantity, BigDecimal unitPrice, BigDecimal billableAmount,
                        String status, String billedInvoiceLineId) {
        this(id, employeeId, employeeName, logDate, minutesWorked, customerId, customerName,
                description, billable, billingUnit, quantity, unitPrice, billableAmount,
                status, billedInvoiceLineId, null, null, null);
    }
}
