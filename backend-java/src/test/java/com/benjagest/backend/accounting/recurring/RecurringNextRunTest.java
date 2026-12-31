package com.benjagest.backend.accounting.recurring;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.benjagest.backend.accounting.recurring.RecurringTaskService.ManualRunMode;
import com.benjagest.backend.accounting.recurring.RecurringTaskService.RecurringTaskView;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** REC-ADELANTAR — próxima fecha tras lanzar un recurrente a mano. */
class RecurringNextRunTest {

    private static final LocalDate DEC_31 = LocalDate.of(2026, 12, 31);
    private static final LocalDate JAN_1 = LocalDate.of(2027, 1, 1);
    private static final LocalDate FEB_1 = LocalDate.of(2027, 2, 1);

    private static RecurringTaskView task(String frequency, LocalDate next) {
        return new RecurringTaskView("t", "c", "PURCHASE", "Cuota", null, frequency,
                1, null, 1, next, null, null, null, null, 0, 0, null, "{}",
                null, null, true, null, false, null, null);
    }

    @Test
    void adelantarSaltaLaProgramada() {
        assertEquals(FEB_1, RecurringTaskService.nextRunAfter(
                task("MONTHLY", JAN_1), DEC_31, "OK", ManualRunMode.ADVANCE));
        assertEquals(LocalDate.of(2027, 4, 1), RecurringTaskService.nextRunAfter(
                task("QUARTERLY", JAN_1), DEC_31, "OK", ManualRunMode.ADVANCE));
    }

    @Test
    void extraMantieneLaProgramadaEnCualquierFrecuencia() {
        for (String f : new String[] {"WEEKLY", "MONTHLY", "QUARTERLY", "YEARLY"}) {
            assertEquals(JAN_1, RecurringTaskService.nextRunAfter(
                    task(f, JAN_1), DEC_31, "OK", ManualRunMode.EXTRA), f);
        }
    }

    @Test
    void siNoSeGeneraNadaNoSePierdeLaProgramada() {
        for (String status : new String[] {"ERROR", "SKIPPED"}) {
            assertEquals(JAN_1, RecurringTaskService.nextRunAfter(
                    task("MONTHLY", JAN_1), DEC_31, status, ManualRunMode.ADVANCE), status);
        }
    }

    @Test
    void elCronSigueIgual() {
        assertEquals(FEB_1, RecurringTaskService.nextRunAfter(
                task("MONTHLY", JAN_1), JAN_1, "OK", null));
        assertEquals(JAN_1, RecurringTaskService.nextRunAfter(
                task("MONTHLY", JAN_1), JAN_1, "ERROR", null));
    }
}
