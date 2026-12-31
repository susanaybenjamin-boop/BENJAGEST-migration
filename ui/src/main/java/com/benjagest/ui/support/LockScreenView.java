package com.benjagest.ui.support;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.util.Duration;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * LOCK-VISTA — Aspecto común de las dos caras del bloqueo: la pantalla del PIN
 * y la cortina que tapa los datos cuando BENJAGEST se bloquea estando detrás de
 * otro programa (antes, un azul vacío que parecía un fallo).
 *
 * <p>Solo degradados y texto, SIN imágenes: el logo a pantalla completa se
 * retiró el 2026-06-27 porque provocaba un crash nativo de D3D en Windows.
 */
public final class LockScreenView {

    /** Luces suaves sobre azul profundo. */
    public static final String BACKGROUND_STYLE = "-fx-background-color:"
            + " linear-gradient(to bottom right, #0b1a33, #10356b 55%, #0d5c7a),"
            + " radial-gradient(center 15% 10%, radius 65%, rgba(96,165,250,0.40), rgba(96,165,250,0)),"
            + " radial-gradient(center 90% 95%, radius 60%, rgba(45,212,191,0.32), rgba(45,212,191,0));";

    private LockScreenView() {}

    /** Reloj grande con la fecha debajo. Se para solo al salir de la escena. */
    public static VBox clock(Supplier<Locale> locale) {
        Label time = new Label();
        time.setStyle("-fx-text-fill: white; -fx-font-size: 104px;"
                + " -fx-font-family: 'Segoe UI Light', 'Segoe UI';");
        Label date = new Label();
        date.setStyle("-fx-text-fill: #dbeafe; -fx-font-size: 20px;");
        VBox box = new VBox(0, time, date);
        box.setAlignment(Pos.CENTER);
        box.setMaxHeight(Region.USE_PREF_SIZE);

        Runnable tick = () -> {
            time.setText(LocalTime.now().format(DateTimeFormatter.ofPattern("HH:mm")));
            String d = LocalDate.now().format(
                    DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale.get()));
            date.setText(d.substring(0, 1).toUpperCase(locale.get()) + d.substring(1));
        };
        Timeline timeline = new Timeline(new KeyFrame(Duration.seconds(1), ev -> tick.run()));
        timeline.setCycleCount(Animation.INDEFINITE);
        box.sceneProperty().addListener((o, before, now) -> {
            if (now == null) {
                timeline.stop();
            } else {
                tick.run();
                timeline.play();
            }
        });
        return box;
    }

    /** Cortina que cubre la ventana principal mientras nadie la está usando. */
    public static StackPane curtain(Function<String, String> t, Supplier<Locale> locale) {
        Node lock = Icons.icon("fas-lock");
        // Por propiedades y no con setStyle: machacaría la fuente del icono.
        if (lock instanceof FontIcon fi) {
            fi.setIconColor(Color.WHITE);
            fi.setIconSize(18);
        }
        Label title = new Label(t.apply("lock.title"));
        title.setStyle("-fx-text-fill: white; -fx-font-size: 18px; -fx-font-weight: 700;");
        HBox badge = new HBox(12, lock, title);
        badge.setAlignment(Pos.CENTER);
        badge.setMaxWidth(Region.USE_PREF_SIZE);
        badge.setPadding(new Insets(12, 26, 12, 26));
        badge.setStyle("-fx-background-color: rgba(255,255,255,0.14); -fx-background-radius: 30;"
                + " -fx-border-color: rgba(255,255,255,0.25); -fx-border-radius: 30;");
        Label hint = new Label(t.apply("lock.curtain.hint"));
        hint.setStyle("-fx-text-fill: #dbeafe; -fx-font-size: 15px;");

        VBox center = new VBox(18, clock(locale), badge, hint);
        center.setAlignment(Pos.CENTER);
        VBox.setMargin(badge, new Insets(26, 0, 0, 0));
        StackPane curtain = new StackPane(center);
        curtain.setStyle(BACKGROUND_STYLE);
        return curtain;
    }
}
