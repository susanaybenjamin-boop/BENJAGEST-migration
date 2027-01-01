package com.benjagest.ui.model;

/** Aviso de una declaración sin presentar: vencida o que vence pronto. */
public record TaxNoticeEntry(
        String companyName,
        String modelCode,
        int periodYear,
        Integer periodQuarter,
        Integer periodMonth,
        String dueDate,
        boolean overdue
) {
    /** Igual que en el calendario: 2026 T4, 2026 M03, 2026. */
    public String period() {
        return periodYear + (periodQuarter != null ? " T" + periodQuarter
                : periodMonth != null ? String.format(" M%02d", periodMonth) : "");
    }

    public String dueDateText() {
        return java.time.LocalDate.parse(dueDate)
                .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
    }
}
