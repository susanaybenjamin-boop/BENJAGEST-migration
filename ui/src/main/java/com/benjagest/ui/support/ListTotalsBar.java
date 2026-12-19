package com.benjagest.ui.support;

import static com.benjagest.ui.i18n.I18n.t;

import java.math.BigDecimal;
import javafx.geometry.Pos;
import javafx.scene.control.Label;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;

/**
 * LIST-TOTALES (2026-12-19) — barra "lo que tienes filtrado suma...": nº de
 * facturas, base, IVA, total y lo pendiente (de cobro o de pago). Va ENCIMA
 * del listado y se recalcula cada vez que cambia lo que se ve, para saber,
 * p.ej., cuánto se le ha facturado a un cliente en un mes sin ir a
 * Contabilidad. Lo usan Facturación y Compras y Gastos.
 */
public final class ListTotalsBar {

    private final FlowPane root = new FlowPane(18, 6);
    private final Label count = value();
    private final Label base = value();
    private final Label vat = value();
    private final Label total = value();
    private final Label pending = value();
    private final Label note = new Label();

    /**
     * @param countKey   clave i18n de la etiqueta del contador ("Facturas:", "Gastos:")
     * @param pendingKey clave i18n de lo pendiente ("Pendiente de cobro:"...)
     * @param noteKey    aclaración de qué se suma (o null)
     */
    public ListTotalsBar(String countKey, String pendingKey, String noteKey) {
        root.setAlignment(Pos.CENTER_LEFT);
        note.getStyleClass().add("settings-hint");
        root.getChildren().addAll(
                pair(t(countKey), count),
                pair(t("list.totals.base"), base),
                pair(t("list.totals.vat"), vat),
                pair(t("list.totals.total"), total),
                pair(t(pendingKey), pending));
        if (noteKey != null) {
            note.setText(t(noteKey));
            root.getChildren().add(note);
        }
        update(0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO);
    }

    public FlowPane node() {
        return root;
    }

    public void update(int n, BigDecimal baseSum, BigDecimal vatSum, BigDecimal totalSum,
                       BigDecimal pendingSum) {
        count.setText(String.valueOf(n));
        base.setText(money(baseSum));
        vat.setText(money(vatSum));
        total.setText(money(totalSum));
        pending.setText(money(pendingSum));
    }

    public static BigDecimal nz(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static String money(BigDecimal v) {
        return String.format(java.util.Locale.forLanguageTag("es-ES"), "%,.2f \u20ac", nz(v));
    }

    private static Label value() {
        Label l = new Label();
        l.getStyleClass().add("invoice-totals-value");
        return l;
    }

    private static HBox pair(String caption, Label valueLabel) {
        Label c = new Label(caption);
        c.getStyleClass().add("form-label");
        HBox h = new HBox(6, c, valueLabel);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }
}
