package com.benjagest.ui.support;

import com.benjagest.ui.model.AccountingModels.RecurringTask;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.function.Function;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.layout.Region;

/**
 * REC-ADELANTAR — Pregunta previa a "Ejecutar ahora" de un recurrente.
 *
 * <p>Si la próxima ejecución aún no ha llegado, lanzarla hoy puede significar
 * dos cosas: adelantarla (y que no se repita en su fecha) o generar una de más.
 * Solo el usuario lo sabe, así que se le pregunta. Si ya tocaba, basta con la
 * confirmación de siempre.
 */
public final class RecurringRunPrompt {

    public static final String MODE_ADVANCE = "ADVANCE";
    public static final String MODE_EXTRA = "EXTRA";

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    private RecurringRunPrompt() {}

    /** Respuesta del usuario; {@code mode} es null si la tarea ya tocaba. */
    public record Choice(String mode) {}

    /** Vacío si el usuario cancela. */
    public static Optional<Choice> ask(RecurringTask task, LocalDate today,
                                       Function<String, String> t) {
        boolean early = task.nextRunDate() != null && task.nextRunDate().isAfter(today);
        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setHeaderText(t.apply("recurring.action.run_now"));
        ButtonType cancel = new ButtonType(t.apply("common.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);

        if (!early) {
            alert.setContentText(t.apply("recurring.confirm.run_now") + "\n\n" + task.name());
            alert.getButtonTypes().setAll(ButtonType.OK, cancel);
            return alert.showAndWait().filter(b -> b == ButtonType.OK).map(b -> new Choice(null));
        }

        String next = task.nextRunDate().format(DATE);
        ButtonType advance = new ButtonType(
                t.apply("recurring.run_mode.advance"), ButtonBar.ButtonData.YES);
        ButtonType extra = new ButtonType(
                t.apply("recurring.run_mode.extra"), ButtonBar.ButtonData.NO);
        alert.setContentText(task.name() + "\n\n"
                + t.apply("recurring.run_mode.question").replace("{date}", next));
        alert.getButtonTypes().setAll(advance, extra, cancel);
        alert.setResizable(true);
        alert.getDialogPane().setPrefWidth(600);
        alert.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);
        return alert.showAndWait()
                .filter(b -> b == advance || b == extra)
                .map(b -> new Choice(b == advance ? MODE_ADVANCE : MODE_EXTRA));
    }
}
