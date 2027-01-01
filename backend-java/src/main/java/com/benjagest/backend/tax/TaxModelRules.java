package com.benjagest.backend.tax;

import com.benjagest.backend.aeat.TaxRegimeResolver.Regime;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.util.Set;

/** MODELOS-TIPO — qué modelos presenta cada tipo de empresa. Sin estado ni BD. */
public final class TaxModelRules {

    private TaxModelRules() {}

    /** Lo que se sabe de la empresa en el año que se consulta. */
    public record Profile(Regime regime, boolean monthly, boolean withholdings,
                          boolean rentWithholdings, boolean intracom) {}

    /** ¿Presenta este modelo una empresa así? */
    public static boolean applies(String model, Profile p) {
        return switch (model) {
            case "303", "390", "347" -> true;
            case "130" -> p.regime() == Regime.ESTIMACION_DIRECTA;
            case "131" -> p.regime() == Regime.MODULOS;
            case "100" -> p.regime() == Regime.ESTIMACION_DIRECTA || p.regime() == Regime.MODULOS;
            case "200", "202" -> p.regime() == Regime.SOCIEDAD;
            case "184" -> p.regime() == Regime.ATRIBUCION;
            case "111", "190" -> p.withholdings();
            case "115", "180" -> p.rentWithholdings();
            case "349" -> p.intracom();
            default -> false; // 123, 322, 411, 720: dependen de datos que no tenemos
        };
    }

    /** Modelos que pasan a ser mensuales cuando la ficha dice periodicidad mensual. */
    public static boolean canBeMonthly(String model) {
        return Set.of("303", "111", "115", "123", "349").contains(model);
    }

    /** Modelos en los que se ingresa dinero; el resto son informativos. */
    public static boolean isPayable(String model) {
        return Set.of("303", "130", "131", "111", "115", "123", "200", "202", "100").contains(model);
    }

    private static final Set<MonthDay> NATIONAL_HOLIDAYS = Set.of(
            MonthDay.of(1, 1), MonthDay.of(1, 6), MonthDay.of(5, 1), MonthDay.of(8, 15),
            MonthDay.of(10, 12), MonthDay.of(11, 1), MonthDay.of(12, 6), MonthDay.of(12, 8),
            MonthDay.of(12, 25));

    /**
     * Un plazo que cae en sábado, domingo o fiesta nacional de fecha fija pasa al
     * siguiente día hábil. Comprobado con el calendario 2027 de la AEAT: el 303 del
     * 4T de 2026 vence el 1 de febrero y el de septiembre de 2027, el 2 de noviembre.
     */
    public static LocalDate nextBusinessDay(LocalDate d) {
        if (d == null) return null;
        LocalDate r = d;
        while (r.getDayOfWeek() == DayOfWeek.SATURDAY || r.getDayOfWeek() == DayOfWeek.SUNDAY
                || NATIONAL_HOLIDAYS.contains(MonthDay.from(r))) {
            r = r.plusDays(1);
        }
        return r;
    }
}
