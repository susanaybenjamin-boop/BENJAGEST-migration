package com.benjagest.ui.screens;

import com.benjagest.ui.model.*;
import com.benjagest.ui.service.*;
import com.benjagest.ui.support.*;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.*;
import javafx.collections.*;
import javafx.concurrent.Task;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.control.cell.*;
import javafx.scene.layout.*;
import javafx.scene.text.*;
import javafx.stage.*;
import javafx.util.*;

/** Modulos AEAT (Fiscal). Reutilizable en modo standalone (mountStandalone) y
 *  embebido en la ficha de cliente (mountInto). Extraido del God Object en UIR-9. */
public class TaxScreen extends ScreenBase {

    private final AltaApiClient altaApiClient;
    // En enero se presenta el 4T y los resúmenes del año que acaba de terminar.
    private int year = LocalDate.now().minusMonths(1).getYear();
    private Runnable onReload = () -> {};
    /** Pestaña abierta: al recargar se vuelve a ella y no a la primera. */
    private int selectedTab = 0;
    private boolean showAllModels = false;
    private TableView<com.benjagest.ui.model.TaxFilingEntry> taxFilingsTable;

    public TaxScreen(AltaApiClient altaApiClient, Function<String, String> tt, Router router) {
        super(tt, router);
        this.altaApiClient = altaApiClient;
    }

    /** Abre en la pestaña Calendario en vez de en Declaraciones. */
    public void startOnCalendar() {
        selectedTab = 1;
    }

    /** Monta el modulo en el centro del shell (modo propio). */
    public void mountStandalone() {
        onReload = this::mountStandalone;
        load(b -> setCenterAnimated(scroll(taxView(b))),
             () -> setCenterAnimated(scroll(errorPanel(t("tax.load_failed")))));
    }

    /** Monta el modulo dentro de un holder (embebido en una ficha). */
    public Node mountInto(VBox holder) {
        onReload = () -> reloadInto(holder);
        reloadInto(holder);
        return holder;
    }

    private void reloadInto(VBox holder) {
        Label loading = new Label(t("panorama.loading"));
        loading.getStyleClass().add("settings-hint");
        loading.setPadding(new Insets(12));
        holder.getChildren().setAll(loading);
        load(b -> holder.getChildren().setAll(scroll(taxView(b))),
             () -> holder.getChildren().setAll(errorPanel(t("tax.load_failed"))));
    }

    private void load(Consumer<TaxBundle> ok, Runnable fail) {
        Task<TaxBundle> task = new Task<>() {
            @Override protected TaxBundle call() throws Exception {
                var filings = altaApiClient.listFilings(year, null, null);
                var rows = calendarRows(altaApiClient.calendar(year), filings);
                // Lo del año pasado que vence en este (390, 347, 200...) y sigue sin
                // hacer: sin esto desaparecería al cambiar de año.
                if (year == LocalDate.now().getYear()) {
                    for (CalRow r : calendarRows(altaApiClient.calendar(year - 1),
                            altaApiClient.listFilings(year - 1, null, null))) {
                        if (!r.done() && r.deadline() != null && r.deadline().getYear() == year) rows.add(r);
                    }
                }
                rows.sort(java.util.Comparator.comparing(CalRow::done)
                        .thenComparing(CalRow::deadline,
                                java.util.Comparator.nullsLast(java.util.Comparator.naturalOrder())));
                return new TaxBundle(altaApiClient.listTaxModels(), filings, rows,
                        altaApiClient.taxRegime(year));
            }
        };
        task.setOnSucceeded(ev -> ok.accept(task.getValue()));
        task.setOnFailed(ev -> fail.run());
        start(task, "tax-models-load");
    }

    private record TaxBundle(
            java.util.List<com.benjagest.ui.model.TaxModelEntry> catalog,
            java.util.List<com.benjagest.ui.model.TaxFilingEntry> filings,
            java.util.List<CalRow> calendar,
            String regime
    ) {}

    private VBox taxView(TaxBundle bundle) {
        VBox content = content();
        Label title = new Label(t("tax.title"));
        title.getStyleClass().add("module-detail-title");
        Label subtitle = new Label(t("tax.subtitle"));
        subtitle.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, subtitle);
        StackPane moduleIcon = iconBubble("fas-percentage", "module-title-icon");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Selector de año
        ComboBox<Integer> yearCombo = new ComboBox<>();
        int currentY = LocalDate.now().getYear();
        for (int y = currentY + 1; y >= currentY - 5; y--) yearCombo.getItems().add(y);
        yearCombo.getSelectionModel().select(Integer.valueOf(year));
        yearCombo.setOnAction(ev -> {
            year = yearCombo.getValue();
            onReload.run();
        });

        Button newBtn = new Button(t("tax.action.new"));
        newBtn.setGraphic(icon("fas-plus"));
        newBtn.setOnAction(ev -> showFilingEditor(null, bundle.catalog()));

        HBox header = new HBox(16, titleBox, moduleIcon, spacer,
                new Label(t("tax.year") + ":"), yearCombo, newBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        TabPane tabs = new TabPane();
        tabs.getStyleClass().add("settings-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        Tab filingsTab = new Tab(t("tax.tab.filings"), buildFilingsTab(bundle));
        filingsTab.setGraphic(icon("fas-file-alt"));
        Tab calendarTab = new Tab(t("tax.tab.calendar"), buildCalendarTab(bundle));
        calendarTab.setGraphic(icon("fas-calendar-alt"));
        // SIM — el simulador va junto al 303 y el 130 porque es la misma
        // conversacion: "esto es lo que vas a pagar" / "esto es lo que podrias
        // pagar". El modulo Fiscal no se le muestra al empresario, asi que la
        // herramienta queda en la asesoria por construccion.
        Tab simTab = new Tab(t("tax.tab.simulator"), buildSimulatorTab());
        simTab.setGraphic(icon("fas-balance-scale"));
        tabs.getTabs().addAll(filingsTab, calendarTab, simTab);
        tabs.getSelectionModel().select(selectedTab);
        tabs.getSelectionModel().selectedIndexProperty().addListener((o, a, b) -> selectedTab = b.intValue());
        VBox.setVgrow(tabs, Priority.ALWAYS);

        content.getChildren().addAll(header, tabs);
        return content;
    }

    // ====================================================================
    //  SIM — simulador comparativo contra la realidad
    // ====================================================================

    /** Una fila de la tabla de compras previstas. Editable en sitio. */
    public static final class SimRow {
        private final StringProperty concept = new SimpleStringProperty("");
        private final StringProperty base = new SimpleStringProperty("");
        private final StringProperty vat = new SimpleStringProperty("21");
        private final StringProperty vatDed = new SimpleStringProperty("100");
        private final BooleanProperty irpf = new SimpleBooleanProperty(true);

        SimRow(String c, String v, String vd, boolean irpfDed) {
            concept.set(c); vat.set(v); vatDed.set(vd); irpf.set(irpfDed);
        }

        public StringProperty conceptProperty() { return concept; }
        public StringProperty baseProperty() { return base; }
        public StringProperty vatProperty() { return vat; }
        public StringProperty vatDedProperty() { return vatDed; }
        public BooleanProperty irpfProperty() { return irpf; }
    }

    /**
     * Celda de texto que vuelca el valor al modelo cuando el editor pierde el
     * foco, ademas de con Enter.
     *
     * <p><b>El problema</b>, visto en vivo en el smoke: escribes 3.000 en una
     * linea y pulsas "Comparar" sin darle antes a Enter. JavaFX cancela la
     * edicion y el importe se pierde EN SILENCIO: la simulacion responde como
     * si esa compra no existiera. En una herramienta que aconseja sobre dinero,
     * una cifra equivocada sin aviso es peor que un error.
     *
     * <p><b>Dos intentos que NO valieron</b>, y por que, para que no se repitan:
     * <ol>
     *   <li>{@code commitEdit()} al perder el foco: no llega a ejecutarse,
     *       porque la tabla ya ha cancelado la edicion y {@code isEditing()} es
     *       false para cuando salta el evento.</li>
     *   <li>Escribir al modelo en CADA tecla: refresca la celda y devuelve el
     *       cursor al principio, asi que "3000" se tecleaba como "0003". Un
     *       arreglo peor que el fallo.</li>
     * </ol>
     *
     * <p>Lo que si funciona: escribir al modelo <b>una sola vez</b>, cuando el
     * campo pierde el foco, sin pasar por el mecanismo de confirmacion de la
     * tabla y sin tocar nada mientras se teclea.
     */
    private static javafx.util.Callback<TableColumn<SimRow, String>, TableCell<SimRow, String>>
            flushOnFocusLoss(java.util.function.BiConsumer<SimRow, String> writer) {
        return col -> new TextFieldTableCell<SimRow, String>(
                new javafx.util.converter.DefaultStringConverter()) {
            private boolean wired = false;

            @Override
            public void startEdit() {
                super.startEdit();
                if (!wired && getGraphic() instanceof TextField tf) {
                    // Se engancha UNA vez: el editor se reutiliza entre ediciones.
                    wired = true;
                    tf.focusedProperty().addListener((o, tenia, tiene) -> {
                        if (!tenia || tiene) return;
                        TableRow<SimRow> row = getTableRow();
                        if (row != null && row.getItem() != null) {
                            writer.accept(row.getItem(), tf.getText());
                        }
                    });
                }
            }
        };
    }

    private TableView<SimRow> simTable;
    private VBox simResultBox;
    private ComboBox<Integer> simQuarter;

    /**
     * Simulador comparativo. Peticion de Benjamin (2026-11-21): poder ensenarle
     * al cliente hasta cuanto puede gastar para bajar los pagos del trimestre
     * sin entrar en perdidas.
     *
     * <p>La tabla viene con tres lineas de ejemplo <b>con el importe en
     * blanco</b>: dan el formato y el tipo de IVA ya puesto (incluido el
     * vehiculo al 50%, que es el que mas se hace mal a mano) pero no inventan
     * cifras. Las filas sin importe se ignoran al simular.
     */
    private Node buildSimulatorTab() {
        Label hint = new Label(t("sim.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        simQuarter = new ComboBox<>();
        simQuarter.getItems().addAll(1, 2, 3, 4);
        simQuarter.getSelectionModel().select(Integer.valueOf(currentQuarter()));
        simQuarter.setPrefWidth(90);

        Button simulate = new Button(t("sim.action.simulate"));
        simulate.setGraphic(icon("fas-balance-scale"));
        simulate.getStyleClass().add("primary-button");
        simulate.setOnAction(ev -> runSimulation());

        Button addRow = new Button(t("sim.action.add_line"));
        addRow.setGraphic(icon("fas-plus"));
        addRow.setOnAction(ev -> simTable.getItems().add(new SimRow("", "21", "100", true)));

        Button removeRow = new Button(t("sim.action.remove_line"));
        removeRow.setOnAction(ev -> {
            SimRow sel = simTable.getSelectionModel().getSelectedItem();
            if (sel != null) simTable.getItems().remove(sel);
        });

        HBox controls = new HBox(8,
                new Label(t("sim.quarter") + ":"), simQuarter,
                simulate, addRow, removeRow);
        controls.setAlignment(Pos.CENTER_LEFT);

        simTable = new TableView<>();
        simTable.getStyleClass().add("data-table");
        simTable.setEditable(true);
        simTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        simTable.setPrefHeight(190);

        TableColumn<SimRow, String> cConcept = new TableColumn<>(t("sim.col.concept"));
        cConcept.setCellValueFactory(c -> c.getValue().conceptProperty());
        cConcept.setCellFactory(flushOnFocusLoss((r, v) -> r.conceptProperty().set(v)));
        cConcept.setOnEditCommit(e -> e.getRowValue().conceptProperty().set(e.getNewValue()));
        cConcept.setPrefWidth(240);

        TableColumn<SimRow, String> cBase = new TableColumn<>(t("sim.col.base"));
        cBase.setCellValueFactory(c -> c.getValue().baseProperty());
        cBase.setCellFactory(flushOnFocusLoss((r, v) -> r.baseProperty().set(v)));
        cBase.setOnEditCommit(e -> e.getRowValue().baseProperty().set(e.getNewValue()));
        cBase.setPrefWidth(120);

        TableColumn<SimRow, String> cVat = new TableColumn<>(t("sim.col.vat"));
        cVat.setCellValueFactory(c -> c.getValue().vatProperty());
        cVat.setCellFactory(flushOnFocusLoss((r, v) -> r.vatProperty().set(v)));
        cVat.setOnEditCommit(e -> e.getRowValue().vatProperty().set(e.getNewValue()));
        cVat.setPrefWidth(90);

        TableColumn<SimRow, String> cVatDed = new TableColumn<>(t("sim.col.vat_deductible"));
        cVatDed.setCellValueFactory(c -> c.getValue().vatDedProperty());
        cVatDed.setCellFactory(flushOnFocusLoss((r, v) -> r.vatDedProperty().set(v)));
        cVatDed.setOnEditCommit(e -> e.getRowValue().vatDedProperty().set(e.getNewValue()));
        cVatDed.setPrefWidth(120);

        TableColumn<SimRow, Boolean> cIrpf = new TableColumn<>(t("sim.col.irpf"));
        cIrpf.setCellValueFactory(c -> c.getValue().irpfProperty());
        cIrpf.setCellFactory(CheckBoxTableCell.forTableColumn(cIrpf));
        cIrpf.setEditable(true);
        cIrpf.setPrefWidth(110);

        simTable.getColumns().addAll(List.of(cConcept, cBase, cVat, cVatDed, cIrpf));
        // Lineas de ejemplo SIN importe: formato y tipo de IVA ya puestos, pero
        // ninguna cifra inventada. El vehiculo trae el 50% porque es el caso
        // que mas se equivoca a mano.
        simTable.setItems(FXCollections.observableArrayList(
                new SimRow(t("sim.example.computer"), "21", "100", true),
                new SimRow(t("sim.example.furniture"), "21", "100", true),
                new SimRow(t("sim.example.vehicle"), "21", "50", false)));

        simResultBox = new VBox(12);
        simResultBox.getChildren().add(placeholderLabel(t("sim.placeholder")));

        VBox box = new VBox(12, hint, controls, simTable, new Separator(), simResultBox);
        box.setPadding(new Insets(8));
        return box;
    }

    private Label placeholderLabel(String text) {
        Label l = new Label(text);
        l.getStyleClass().add("settings-hint");
        l.setWrapText(true);
        return l;
    }

    private static int currentQuarter() {
        return (LocalDate.now().getMonthValue() - 1) / 3 + 1;
    }

    private void runSimulation() {
        List<AltaApiClient.SimLinePayload> lines = new ArrayList<>();
        for (SimRow r : simTable.getItems()) {
            java.math.BigDecimal base = parseAmount(r.baseProperty().get());
            if (base == null || base.signum() <= 0) continue;  // filas de ejemplo vacias
            lines.add(new AltaApiClient.SimLinePayload(
                    r.conceptProperty().get(), base,
                    orZero(parseAmount(r.vatProperty().get())),
                    orZero(parseAmount(r.vatDedProperty().get())),
                    r.irpfProperty().get()));
        }
        int q = simQuarter.getValue() == null ? currentQuarter() : simQuarter.getValue();
        simResultBox.getChildren().setAll(placeholderLabel(t("sim.running")));
        Task<com.benjagest.ui.model.TaxSimulationResult> task = new Task<>() {
            @Override
            protected com.benjagest.ui.model.TaxSimulationResult call() throws Exception {
                return altaApiClient.simulateTaxes(year, q, lines);
            }
        };
        task.setOnSucceeded(ev -> renderSimulation(task.getValue()));
        task.setOnFailed(ev -> {
            simResultBox.getChildren().setAll(placeholderLabel(t("sim.failed")));
            showError(t("sim.failed"),
                    task.getException() == null ? "" : task.getException().getMessage());
        });
        start(task, "tax-simulation");
    }

    /** Acepta "3.000,50" y "3000.50": el asesor escribe como le sale. */
    private static java.math.BigDecimal parseAmount(String raw) {
        if (raw == null || raw.isBlank()) return null;
        String v = raw.trim().replace(" ", "").replace("%", "").replace("€", "");
        if (v.contains(",")) v = v.replace(".", "").replace(",", ".");
        try {
            return new java.math.BigDecimal(v);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static java.math.BigDecimal orZero(java.math.BigDecimal v) {
        return v == null ? java.math.BigDecimal.ZERO : v;
    }

    private void renderSimulation(com.benjagest.ui.model.TaxSimulationResult r) {
        if (r == null) return;
        List<Node> out = new ArrayList<>();

        for (String w : r.warnings()) {
            Label warn = new Label(t(w));
            warn.setWrapText(true);
            warn.setStyle("-fx-text-fill: #b8860b;");
            out.add(warn);
        }

        FlowPane cards = new FlowPane(14, 14);
        cards.getChildren().addAll(
                UiBuilders.kpiCard(t("sim.card.real"), money(r.real().totalToPay()),
                        t("sim.card.breakdown")
                                .replace("{303}", money(r.real().model303()))
                                .replace("{130}", money(r.real().model130())),
                        "#6e6e6e"),
                UiBuilders.kpiCard(t("sim.card.simulated"), money(r.simulated().totalToPay()),
                        t("sim.card.breakdown")
                                .replace("{303}", money(r.simulated().model303()))
                                .replace("{130}", money(r.simulated().model130())),
                        r.saving().signum() > 0 ? "#2e7d32" : "#6e6e6e"),
                UiBuilders.kpiCard(t("sim.card.spend"), money(r.extraSpend()), null, "#1565c0"),
                UiBuilders.kpiCard(t("sim.card.saving"), money(r.saving()), null, "#2e7d32"),
                // La tarjeta que impide que esto empuje a gastar por gastar.
                UiBuilders.kpiCard(t("sim.card.net_cost"), money(r.netCost()),
                        t("sim.card.net_cost.detail"), "#c62828"));
        out.add(cards);

        if (r.expensesReduceIrpf()) {
            Label ceiling = new Label(t("sim.ceiling")
                    .replace("{max}", money(r.ceilingBase()))
                    .replace("{saving}", money(r.ceilingSaving())));
            ceiling.setWrapText(true);
            ceiling.setStyle("-fx-text-fill: #b8860b;");
            out.add(ceiling);
        }
        simResultBox.getChildren().setAll(out);
    }

    private Node buildFilingsTab(TaxBundle bundle) {
        taxFilingsTable = new TableView<>();
        taxFilingsTable.getStyleClass().add("data-table");
        taxFilingsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        taxFilingsTable.setPlaceholder(new Label(t("tax.filings.placeholder.empty")));

        TableColumn<com.benjagest.ui.model.TaxFilingEntry, String> colModel =
                new TableColumn<>(t("tax.filings.col.model"));
        colModel.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().taxModelCode()));
        colModel.setPrefWidth(70);
        TableColumn<com.benjagest.ui.model.TaxFilingEntry, String> colPeriod =
                new TableColumn<>(t("tax.filings.col.period"));
        colPeriod.setCellValueFactory(c -> new SimpleStringProperty(formatPeriod(c.getValue())));
        colPeriod.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.TaxFilingEntry, String> colStatus =
                new TableColumn<>(t("tax.filings.col.status"));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(t("tax.status." + c.getValue().status())));
        colStatus.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.TaxFilingEntry, String> colAmount =
                new TableColumn<>(t("tax.filings.col.amount"));
        colAmount.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().totalAmount() == null ? "" : c.getValue().totalAmount().toPlainString() + " €"));
        colAmount.setPrefWidth(110);
        colAmount.setComparator(NUMERIC_STRING_COMPARATOR);
        TableColumn<com.benjagest.ui.model.TaxFilingEntry, String> colDeadline =
                new TableColumn<>(t("tax.filings.col.deadline"));
        colDeadline.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().deadlineAt()));
        colDeadline.setPrefWidth(110);
        colDeadline.setComparator(ISO_DATE_COMPARATOR);
        TableColumn<com.benjagest.ui.model.TaxFilingEntry, String> colCsv =
                new TableColumn<>(t("tax.filings.col.csv"));
        colCsv.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().csvAeat()));
        taxFilingsTable.getColumns().addAll(java.util.List.of(colModel, colPeriod, colStatus, colAmount, colDeadline, colCsv));
        taxFilingsTable.setItems(FXCollections.observableArrayList(bundle.filings()));
        taxFilingsTable.setOnMouseClicked(ev -> {
            if (ev.getClickCount() == 2) {
                var sel = taxFilingsTable.getSelectionModel().getSelectedItem();
                if (sel != null) openFiling(sel, bundle.catalog());
            }
        });

        Button editBtn = new Button(t("tax.filings.action.edit"));
        editBtn.setGraphic(icon("fas-edit"));
        editBtn.setDisable(true);
        editBtn.setOnAction(ev -> {
            var sel = taxFilingsTable.getSelectionModel().getSelectedItem();
            if (sel != null) openFiling(sel, bundle.catalog());
        });

        Button deleteBtn = new Button(t("tax.filings.action.delete"));
        deleteBtn.setGraphic(icon("fas-trash"));
        deleteBtn.setDisable(true);
        deleteBtn.setOnAction(ev -> {
            var sel = taxFilingsTable.getSelectionModel().getSelectedItem();
            if (sel != null) deleteFiling(sel);
        });

        taxFilingsTable.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> {
            editBtn.setDisable(nv == null);
            deleteBtn.setDisable(nv == null
                    || !("DRAFT".equals(nv.status()) || "CANCELLED".equals(nv.status())));
        });

        // LIQ-UI (2026-07-15) — Regularizar los trimestres que no tienen asiento.
        // Hasta hoy el módulo fiscal no escribía NUNCA en la contabilidad, así que
        // los 303 ya presentados se quedaron sin su asiento de liquidación y la
        // 477 no se vaciaba nunca (bug que encontró Benjamin mirando la cuenta).
        // Los nuevos ya lo generan solos; esto es para ponerse al día.
        Button regularizeBtn = new Button(t("tax.liq.action.regularize"));
        regularizeBtn.setGraphic(icon("fas-scale-balanced"));
        regularizeBtn.setOnAction(ev -> showRegularizeDialog(bundle));

        HBox actions = new HBox(8, editBtn, deleteBtn, regularizeBtn);
        actions.getStyleClass().add("settings-actions");

        // Slice 3V: las acciones van ENCIMA del listado, no debajo — si no, con
        // muchas declaraciones hay que hacer scroll para llegar a los botones.
        VBox body = new VBox(12, taxFilingsTable);
        VBox.setVgrow(taxFilingsTable, Priority.ALWAYS);
        return screenScroll(new VBox(8, actions, body));
    }

    /**
     * LIQ-UI — Vista previa + confirmación de la regularización.
     *
     * <p>Decisión de Benjamin (2026-07-15): esto NO se hace con un script que se
     * ejecute solo al actualizar. Son sus libros; los ve antes y decide. Por eso
     * el diálogo enseña, por cada trimestre, los saldos reales y el asiento que
     * nacería, y no toca nada hasta que pulsa Regularizar.
     */
    private void showRegularizeDialog(TaxBundle bundle) {
        int year = bundle.filings().stream()
                .map(com.benjagest.ui.model.TaxFilingEntry::periodYear)
                .max(Integer::compareTo).orElse(java.time.LocalDate.now().getYear());

        Task<java.util.List<com.benjagest.ui.model.PendingLiquidationEntry>> load = new Task<>() {
            @Override protected java.util.List<com.benjagest.ui.model.PendingLiquidationEntry> call()
                    throws Exception {
                return altaApiClient.pendingLiquidations(year);
            }
        };
        load.setOnSucceeded(ev -> {
            var pending = load.getValue();
            if (pending == null || pending.isEmpty()) {
                showInfo(t("tax.liq.title"), t("tax.liq.none").replace("{y}", String.valueOf(year)));
                return;
            }
            renderRegularizeDialog(year, pending);
        });
        load.setOnFailed(ev -> showError(t("tax.liq.fail.title"),
                load.getException() == null ? "" : load.getException().getMessage()));
        start(load, "tax-liq-preview");
    }

    private void renderRegularizeDialog(int year,
            java.util.List<com.benjagest.ui.model.PendingLiquidationEntry> pending) {
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setTitle(t("tax.liq.title"));
        dlg.setHeaderText(t("tax.liq.header").replace("{y}", String.valueOf(year)));
        // 980: LIQ-130-BF añadió Modelo/Asiento/Fecha y con 820 se cortaban.
        dlg.getDialogPane().setPrefSize(980, 460);
        dlg.setResizable(true);

        Label note = new Label(t("tax.liq.note"));
        note.setWrapText(true);
        note.setStyle("-fx-background-color: #e7f1ff; -fx-padding: 8 12; "
                + "-fx-background-radius: 4; -fx-text-fill: #084298;");

        TableView<com.benjagest.ui.model.PendingLiquidationEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setItems(FXCollections.observableArrayList(pending));
        table.setPrefHeight(260);

        TableColumn<com.benjagest.ui.model.PendingLiquidationEntry, String> cPer =
                new TableColumn<>(t("tax.liq.col.period"));
        cPer.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().periodLabel()));
        cPer.setPrefWidth(80);
        // LIQ-130-BF: qué modelo y qué asiento. Sin esto, un trimestre con
        // liquidación Y pago salían como dos filas idénticas e indistinguibles.
        TableColumn<com.benjagest.ui.model.PendingLiquidationEntry, String> cMod =
                new TableColumn<>(t("tax.liq.col.model"));
        cMod.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().modelCode()));
        cMod.setPrefWidth(70);
        TableColumn<com.benjagest.ui.model.PendingLiquidationEntry, String> cKind =
                new TableColumn<>(t("tax.liq.col.kind"));
        cKind.setCellValueFactory(c -> new SimpleStringProperty(
                t("tax.liq.kind." + c.getValue().kind())));
        cKind.setPrefWidth(110);
        // En un pago no hay saldos de IVA que enseñar: "—" antes que un 0,00
        // que se leería como "el IVA de ese trimestre fue cero".
        TableColumn<com.benjagest.ui.model.PendingLiquidationEntry, String> c477 =
                new TableColumn<>(t("tax.liq.col.repercutido"));
        c477.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().saldo477() == null ? "—" : money(c.getValue().saldo477())));
        c477.setPrefWidth(105);
        TableColumn<com.benjagest.ui.model.PendingLiquidationEntry, String> c472 =
                new TableColumn<>(t("tax.liq.col.soportado"));
        c472.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().saldo472() == null ? "—" : money(c.getValue().saldo472())));
        c472.setPrefWidth(105);
        TableColumn<com.benjagest.ui.model.PendingLiquidationEntry, String> cFec =
                new TableColumn<>(t("tax.liq.col.date"));
        cFec.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().fechaAsiento() == null ? "" : c.getValue().fechaAsiento().toString()));
        cFec.setPrefWidth(95);
        TableColumn<com.benjagest.ui.model.PendingLiquidationEntry, String> cRes =
                new TableColumn<>(t("tax.liq.col.result"));
        cRes.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().resultado())));
        cRes.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.PendingLiquidationEntry, String> cAcc =
                new TableColumn<>(t("tax.liq.col.account"));
        cAcc.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().cuentaHacienda()));
        cAcc.setPrefWidth(70);
        TableColumn<com.benjagest.ui.model.PendingLiquidationEntry, String> cState =
                new TableColumn<>(t("tax.liq.col.state"));
        cState.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().puedeAplicarse() ? t("tax.liq.state.ok")
                        : (c.getValue().motivo() == null ? t("tax.liq.state.ko") : c.getValue().motivo())));
        table.getColumns().addAll(java.util.List.of(
                cPer, cMod, cKind, c477, c472, cRes, cAcc, cFec, cState));

        long aplicables = pending.stream()
                .filter(com.benjagest.ui.model.PendingLiquidationEntry::puedeAplicarse).count();
        Label resumen = new Label(t("tax.liq.summary")
                .replace("{n}", String.valueOf(aplicables))
                .replace("{t}", String.valueOf(pending.size())));
        resumen.getStyleClass().add("settings-hint");

        VBox box = new VBox(10, note, table, resumen);
        box.setPadding(new Insets(12));
        dlg.getDialogPane().setContent(box);
        ButtonType okBt = new ButtonType(t("tax.liq.action.regularize"), ButtonBar.ButtonData.OK_DONE);
        dlg.getDialogPane().getButtonTypes().addAll(okBt, ButtonType.CANCEL);
        dlg.getDialogPane().lookupButton(okBt).setDisable(aplicables == 0);

        dlg.showAndWait().ifPresent(bt -> {
            if (bt != okBt) return;
            java.util.List<String> ids = pending.stream()
                    .filter(com.benjagest.ui.model.PendingLiquidationEntry::puedeAplicarse)
                    .map(com.benjagest.ui.model.PendingLiquidationEntry::filingId)
                    .collect(java.util.stream.Collectors.toList());
            if (ids.isEmpty()) return;
            Task<Integer> apply = new Task<>() {
                @Override protected Integer call() throws Exception {
                    return altaApiClient.backfillLiquidations(ids);
                }
            };
            apply.setOnSucceeded(ev -> {
                showInfo(t("tax.liq.title"),
                        t("tax.liq.done").replace("{n}", String.valueOf(apply.getValue())));
                // El Diario y el cuadro de mando tienen que verlo sin refrescar a mano.
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                onReload.run();
            });
            apply.setOnFailed(ev -> showError(t("tax.liq.fail.title"),
                    apply.getException() == null ? "" : apply.getException().getMessage()));
            start(apply, "tax-liq-backfill");
        });
    }


    // ====================================================================
    //  CAL-PAGO — calendario de modelos con acciones
    // ====================================================================

    private enum CalAction { PREPARE, CONTINUE, PAY, VIEW }

    /** Un vencimiento con su declaración, si la tiene. */
    record CalRow(com.benjagest.ui.model.TaxDueDateEntry due,
                  com.benjagest.ui.model.TaxFilingEntry filing, LocalDate deadline) {

        CalAction action() {
            if (filing == null) return CalAction.PREPARE;
            return switch (filing.status()) {
                case "PAID" -> CalAction.VIEW;
                case "PRESENTED" -> due.payable() && filing.totalAmount() != null
                        && filing.totalAmount().signum() > 0 ? CalAction.PAY : CalAction.VIEW;
                default -> CalAction.CONTINUE;
            };
        }

        boolean done() { return action() == CalAction.VIEW; }

        /** No se ofrece preparar un periodo al que le queda más de un mes para acabar. */
        boolean available(LocalDate today) {
            if (filing != null) return true;
            LocalDate end = due.periodMonth() != null
                    ? YearMonth.of(due.periodYear(), due.periodMonth()).atEndOfMonth()
                    : YearMonth.of(due.periodYear(),
                            due.periodQuarter() != null ? due.periodQuarter() * 3 : 12).atEndOfMonth();
            return !end.isAfter(today.plusDays(31));
        }
    }

    static java.util.List<CalRow> calendarRows(
            java.util.List<com.benjagest.ui.model.TaxDueDateEntry> calendar,
            java.util.List<com.benjagest.ui.model.TaxFilingEntry> filings) {
        var out = new java.util.ArrayList<CalRow>();
        for (var due : calendar) {
            var filing = filings.stream()
                    .filter(f -> !"CANCELLED".equals(f.status())
                            && due.taxModelCode().equals(f.taxModelCode())
                            && f.periodYear() == due.periodYear()
                            && java.util.Objects.equals(f.periodQuarter(), due.periodQuarter())
                            && java.util.Objects.equals(f.periodMonth(), due.periodMonth()))
                    .findFirst().orElse(null);
            out.add(new CalRow(due, filing, due.deadlineAt() == null || due.deadlineAt().isBlank()
                    ? null : LocalDate.parse(due.deadlineAt())));
        }
        return out;
    }

    private Node buildCalendarTab(TaxBundle bundle) {
        Label profile = new Label(t("tax.calendar.profile." + bundle.regime()));
        profile.setWrapText(true);
        profile.getStyleClass().add("settings-section-title");
        Label hint = new Label(t("tax.calendar.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        TableView<CalRow> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("tax.calendar.placeholder.empty")));

        LocalDate today = LocalDate.now();
        var dateFmt = java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy");
        TableColumn<CalRow, LocalDate> colDeadline = new TableColumn<>(t("tax.calendar.col.deadline"));
        colDeadline.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().deadline()));
        colDeadline.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(LocalDate d, boolean empty) {
                super.updateItem(d, empty);
                setText(empty || d == null ? null : dateFmt.format(d));
            }
        });
        TableColumn<CalRow, CalRow> colDays = new TableColumn<>(t("tax.calendar.col.days"));
        colDays.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue()));
        colDays.setSortable(false);
        colDays.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(CalRow r, boolean empty) {
                super.updateItem(r, empty);
                setStyle("");
                if (empty || r == null || r.done() || r.deadline() == null) { setText(null); return; }
                long days = java.time.temporal.ChronoUnit.DAYS.between(today, r.deadline());
                setText(daysText(days));
                if (days < 0) setStyle("-fx-text-fill: #b00020; -fx-font-weight: bold;");
                else if (days <= 7) setStyle("-fx-font-weight: bold;");
            }
        });
        TableColumn<CalRow, String> colModel = new TableColumn<>(t("tax.calendar.col.model"));
        colModel.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().due().taxModelCode()));
        TableColumn<CalRow, String> colName = new TableColumn<>(t("tax.calendar.col.name"));
        colName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().due().taxModelName()));
        TableColumn<CalRow, String> colPeriod = new TableColumn<>(t("tax.calendar.col.period"));
        colPeriod.setCellValueFactory(c -> new SimpleStringProperty(formatPeriod(c.getValue().due().periodYear(),
                c.getValue().due().periodQuarter(), c.getValue().due().periodMonth())));
        TableColumn<CalRow, String> colState = new TableColumn<>(t("tax.calendar.col.state"));
        colState.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().filing() == null
                ? t("tax.calendar.state.pending") : t("tax.status." + c.getValue().filing().status())));
        TableColumn<CalRow, CalRow> colAction = new TableColumn<>(t("tax.calendar.col.action"));
        colAction.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue()));
        colAction.setSortable(false);
        colAction.setCellFactory(c -> new TableCell<>() {
            @Override protected void updateItem(CalRow r, boolean empty) {
                super.updateItem(r, empty);
                if (empty || r == null || !r.available(today)) { setGraphic(null); return; }
                Button b = new Button(t("tax.calendar.action." + r.action()));
                b.setMinWidth(Region.USE_PREF_SIZE);
                b.setStyle("-fx-padding: 3 12 3 12;");
                if (r.action() != CalAction.VIEW) b.getStyleClass().add("button-primary");
                b.setOnAction(e -> runCalendarAction(r, bundle.catalog()));
                setGraphic(b);
            }
        });
        colDeadline.setPrefWidth(95); colDays.setPrefWidth(150); colModel.setPrefWidth(65);
        colName.setPrefWidth(290); colPeriod.setPrefWidth(85); colState.setPrefWidth(95);
        colAction.setPrefWidth(150); colAction.setMinWidth(140);
        table.getColumns().addAll(java.util.List.of(
                colDeadline, colDays, colModel, colName, colPeriod, colState, colAction));
        table.setRowFactory(tv -> {
            TableRow<CalRow> row = new TableRow<>();
            row.setOnMouseClicked(ev -> {
                if (ev.getClickCount() == 2 && !row.isEmpty() && row.getItem().available(today)) {
                    runCalendarAction(row.getItem(), bundle.catalog());
                }
            });
            return row;
        });

        CheckBox all = new CheckBox(t("tax.calendar.show_all"));
        all.setSelected(showAllModels);
        Runnable fill = () -> table.setItems(FXCollections.observableArrayList(bundle.calendar().stream()
                .filter(r -> showAllModels || r.due().applies()).toList()));
        all.selectedProperty().addListener((o, a, b) -> { showAllModels = b; fill.run(); });
        fill.run();

        VBox.setVgrow(table, Priority.ALWAYS);
        return screenScroll(new VBox(8, profile, hint, all, table));
    }

    private String daysText(long days) {
        if (days == 0) return t("tax.calendar.days.today");
        String key = days > 0 ? "left" : "late";
        return t("tax.calendar.days." + key + (Math.abs(days) == 1 ? "_one" : ""))
                .replace("{n}", String.valueOf(Math.abs(days)));
    }

    private void runCalendarAction(CalRow r, java.util.List<com.benjagest.ui.model.TaxModelEntry> catalog) {
        switch (r.action()) {
            case PREPARE -> createAndOpen(r.due().taxModelCode(), r.due().periodYear(),
                    r.due().periodQuarter(), r.due().periodMonth(), catalog);
            case PAY -> showPayDialog(r.filing());
            default -> openFiling(r.filing(), catalog);
        }
    }

    private void createAndOpen(String model, int y, Integer quarter, Integer month,
                               java.util.List<com.benjagest.ui.model.TaxModelEntry> catalog) {
        Task<com.benjagest.ui.model.TaxFilingEntry> task = new Task<>() {
            @Override protected com.benjagest.ui.model.TaxFilingEntry call() throws Exception {
                return altaApiClient.createFiling(model, y, quarter, month, "DRAFT", "{}", null, null, null);
            }
        };
        task.setOnSucceeded(ev -> {
            onReload.run(); // ya existe como borrador, aunque luego se cancele la ventana
            openFiling(task.getValue(), catalog);
        });
        task.setOnFailed(ev -> showError(t("tax.new.fail.title"), t("tax.new.fail.body")));
        start(task, "tax-filing-create");
    }

    /**
     * Abre la declaración con sus casillas guardadas. Un borrador de los modelos que
     * se calculan solos se rellena otra vez desde los libros, como siempre; el resto
     * (presentadas, revisadas y modelos sin cálculo) tiene que enseñar lo guardado.
     */
    private void openFiling(com.benjagest.ui.model.TaxFilingEntry f,
                            java.util.List<com.benjagest.ui.model.TaxModelEntry> catalog) {
        boolean calculated = java.util.Set.of("303", "130", "347", "349", "390", "190", "111")
                .contains(f.taxModelCode());
        if ("DRAFT".equals(f.status()) && calculated) {
            showFilingEditor(f, catalog);
            return;
        }
        Task<String> task = new Task<>() {
            @Override protected String call() throws Exception { return altaApiClient.filingData(f.id()); }
        };
        task.setOnSucceeded(ev -> showFilingEditor(new com.benjagest.ui.model.TaxFilingEntry(
                f.id(), f.taxModelCode(), f.periodYear(), f.periodQuarter(), f.periodMonth(), f.status(),
                f.totalAmount(), f.deadlineAt(), f.presentedAt(), f.csvAeat(), f.notes(), task.getValue()),
                catalog));
        task.setOnFailed(ev -> showError(t("tax.load_failed"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "tax-filing-open");
    }

    private void showPayDialog(com.benjagest.ui.model.TaxFilingEntry f) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t("tax.pay.title"));
        ButtonType ok = new ButtonType(t("tax.calendar.action.PAY"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ok, ButtonType.CANCEL);

        DatePicker date = new DatePicker(LocalDate.now());
        EditableCells.installFlexibleConverter(date);
        Label amount = label(money(f.totalAmount()), "settings-section-title");
        Label hint = new Label(t("tax.pay.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");
        GridPane grid = new GridPane();
        grid.setHgap(10); grid.setVgap(10); grid.setPadding(new Insets(12));
        grid.add(new Label(t("tax.pay.model")), 0, 0);
        grid.add(new Label(f.taxModelCode() + " · " + formatPeriod(f)), 1, 0);
        grid.add(new Label(t("tax.pay.amount")), 0, 1); grid.add(amount, 1, 1);
        grid.add(new Label(t("tax.pay.date")), 0, 2); grid.add(date, 1, 2);
        grid.add(hint, 0, 3, 2, 1);
        grid.setPrefWidth(460);
        // Ventana pequeña: sin el scroll de los editores, que la estira.
        com.benjagest.ui.layout.ResponsiveLayout.installDialog(dialog, grid, false);
        dialog.getDialogPane().setMinHeight(Region.USE_PREF_SIZE);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != ok) return;
            // Una fecha tecleada sin pulsar Intro no llega al valor del selector.
            LocalDate paid;
            try { paid = date.getConverter().fromString(date.getEditor().getText()); }
            catch (Exception ex) { paid = null; }
            if (paid == null || paid.isAfter(LocalDate.now())) {
                showError(t("tax.pay.title"), t("tax.pay.bad_date"));
                return;
            }
            final LocalDate when = paid;
            Task<Boolean> task = new Task<>() {
                @Override protected Boolean call() throws Exception {
                    return altaApiClient.payFiling(f.id(), when);
                }
            };
            task.setOnSucceeded(ev -> {
                RefreshBus.emit(RefreshBus.TOPIC_AEAT_MODELS, RefreshBus.TOPIC_JOURNAL);
                onReload.run();
                showInfo(t("tax.pay.done"), t(task.getValue() ? "tax.pay.with_entry" : "tax.pay.without_entry")
                        .replace("{d}", java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy").format(when)));
            });
            task.setOnFailed(ev -> showError(t("tax.pay.fail"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "tax-filing-pay");
        });
    }

    private String formatPeriod(com.benjagest.ui.model.TaxFilingEntry f) {
        return formatPeriod(f.periodYear(), f.periodQuarter(), f.periodMonth());
    }

    private String formatPeriod(int year, Integer quarter, Integer month) {
        if (quarter != null) return year + " T" + quarter;
        if (month != null) return year + " M" + String.format("%02d", month);
        return String.valueOf(year);
    }

    private void deleteFiling(com.benjagest.ui.model.TaxFilingEntry entry) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                t("tax.filings.delete.body") + " " + entry.taxModelCode() + " " + formatPeriod(entry),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(t("tax.filings.delete.title"));
        confirm.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            Task<Void> task = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    altaApiClient.deleteFiling(entry.id());
                    return null;
                }
            };
            task.setOnSucceeded(ev -> onReload.run());
            task.setOnFailed(ev -> showError(t("tax.filings.delete.fail.title"),
                    t("tax.filings.delete.fail.body")));
            start(task, "tax-filing-delete");
        });
    }

    /**
     * Editor de declaracion. Si el modelo es 303 o 130 se abren los
     * editores especificos (con sus casillas). Para el resto, un editor
     * generico con JSON crudo en TextArea.
     */
    private void showFilingEditor(com.benjagest.ui.model.TaxFilingEntry existing,
                                   java.util.List<com.benjagest.ui.model.TaxModelEntry> catalog) {
        String modelCode = existing == null ? null : existing.taxModelCode();
        if (existing == null) {
            // Para nueva declaracion, primero el usuario elige modelo y periodo.
            showNewFilingDialog(catalog);
            return;
        }
        if ("303".equals(modelCode)) {
            show303Editor(existing);
        } else if ("130".equals(modelCode)) {
            show130Editor(existing);
        } else if ("347".equals(modelCode)) {
            show347Editor(existing);
        } else if ("349".equals(modelCode)) {
            show349Editor(existing);
        } else if ("390".equals(modelCode)) {
            show390Editor(existing);
        } else if ("190".equals(modelCode)) {
            show190Editor(existing);
        } else if ("111".equals(modelCode)) {
            show111Editor(existing);
        } else {
            showGenericFilingEditor(existing, catalog);
        }
    }

    private void showNewFilingDialog(java.util.List<com.benjagest.ui.model.TaxModelEntry> catalog) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t("tax.new.title"));
        ButtonType nextBt = new ButtonType(t("tax.new.next"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(nextBt, ButtonType.CANCEL);

        ComboBox<com.benjagest.ui.model.TaxModelEntry> modelCombo = new ComboBox<>();
        modelCombo.getItems().addAll(catalog);
        modelCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(com.benjagest.ui.model.TaxModelEntry m) {
                return m == null ? "" : (m.code() + " · " + m.name());
            }
            @Override public com.benjagest.ui.model.TaxModelEntry fromString(String s) { return null; }
        });
        if (!catalog.isEmpty()) modelCombo.getSelectionModel().selectFirst();

        ComboBox<Integer> yearCombo = new ComboBox<>();
        int currentY = LocalDate.now().getYear();
        for (int y = currentY + 1; y >= currentY - 5; y--) yearCombo.getItems().add(y);
        yearCombo.getSelectionModel().select(Integer.valueOf(year));

        ComboBox<String> periodCombo = new ComboBox<>();
        periodCombo.getItems().addAll("T1", "T2", "T3", "T4", "M01", "M02", "M03", "M04", "M05", "M06",
                "M07", "M08", "M09", "M10", "M11", "M12", "ANUAL");
        periodCombo.getSelectionModel().select("T1");

        GridPane grid = new GridPane();
        grid.setHgap(10); grid.setVgap(8); grid.setPadding(new Insets(10));
        grid.add(new Label(t("tax.new.model")), 0, 0); grid.add(modelCombo, 1, 0);
        grid.add(new Label(t("tax.new.year")), 0, 1); grid.add(yearCombo, 1, 1);
        grid.add(new Label(t("tax.new.period")), 0, 2); grid.add(periodCombo, 1, 2);
        installDialog(dialog, grid);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != nextBt) return;
            var model = modelCombo.getValue();
            if (model == null) return;
            Integer quarter = null, month = null;
            String pv = periodCombo.getValue();
            if (pv != null && pv.startsWith("T")) quarter = Integer.parseInt(pv.substring(1));
            else if (pv != null && pv.startsWith("M")) month = Integer.parseInt(pv.substring(1));
            createAndOpen(model.code(), yearCombo.getValue(), quarter, month, catalog);
        });
    }

    /** Editor genérico: JSON crudo en TextArea + estado + total + CSV + notas. */
    private void showGenericFilingEditor(com.benjagest.ui.model.TaxFilingEntry existing,
                                          java.util.List<com.benjagest.ui.model.TaxModelEntry> catalog) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t("tax.editor.generic.title") + " — " + existing.taxModelCode() + " " + formatPeriod(existing));
        ButtonType saveBt = new ButtonType(t("tax.editor.save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        ComboBox<String> statusCombo = new ComboBox<>();
        statusCombo.getItems().addAll("DRAFT", "READY", "PRESENTED", "PAID", "REJECTED", "CANCELLED");
        localizeEnumCombo(statusCombo, "tax_status");
        statusCombo.getSelectionModel().select(existing.status());
        TextField amountField = new TextField(existing.totalAmount() == null
                ? "" : existing.totalAmount().toPlainString());
        TextField csvField = new TextField(existing.csvAeat());
        TextArea dataArea = new TextArea(existing.dataJson() == null || existing.dataJson().isBlank()
                ? "{}" : existing.dataJson());
        dataArea.setPrefRowCount(6);
        TextArea notesArea = new TextArea(existing.notes());
        notesArea.setPrefRowCount(2);

        GridPane grid = new GridPane();
        grid.setHgap(10); grid.setVgap(8); grid.setPadding(new Insets(10));
        grid.add(new Label(t("tax.editor.status")), 0, 0); grid.add(statusCombo, 1, 0);
        grid.add(new Label(t("tax.editor.total")), 0, 1); grid.add(amountField, 1, 1);
        grid.add(new Label(t("tax.editor.csv")), 0, 2); grid.add(csvField, 1, 2);
        grid.add(new Label(t("tax.editor.data")), 0, 3); grid.add(dataArea, 1, 3);
        grid.add(new Label(t("tax.editor.notes")), 0, 4); grid.add(notesArea, 1, 4);
        installDialog(dialog, grid);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            saveFiling(existing, statusCombo.getValue(), dataArea.getText(),
                    parseDec(amountField.getText()), csvField.getText(), notesArea.getText(), catalog);
        });
    }

    /** Editor 303 — IVA autoliquidación trimestral. Casillas básicas. */
    private void show303Editor(com.benjagest.ui.model.TaxFilingEntry existing) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Modelo 303 — " + formatPeriod(existing));
        ButtonType saveBt = new ButtonType(t("tax.editor.save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        java.util.Map<String, String> parsed = parseDataMap(existing.dataJson());

        // --- Devengado: régimen general por tipo ---
        TextField b21 = new TextField(parsed.getOrDefault("base_21", ""));
        TextField c21 = new TextField(parsed.getOrDefault("cuota_21", ""));
        TextField b10 = new TextField(parsed.getOrDefault("base_10", ""));
        TextField c10 = new TextField(parsed.getOrDefault("cuota_10", ""));
        TextField b4 = new TextField(parsed.getOrDefault("base_4", ""));
        TextField c4 = new TextField(parsed.getOrDefault("cuota_4", ""));
        // F1-303UI: tipos distintos de 4/10/21 (5 %, 2 %, 7,5 %…). Sin casilla
        // oficial propia; informativas para cuadrar el editor con la
        // contabilidad. Su cuota suma al total devengado (27), como el backend.
        TextField bOt = new TextField(parsed.getOrDefault("base_otros_tipos", ""));
        TextField cOt = new TextField(parsed.getOrDefault("cuota_otros_tipos", ""));
        // --- Devengado: otras operaciones ---
        TextField b10i = new TextField(parsed.getOrDefault("base_intra", ""));   // 10
        TextField c11i = new TextField(parsed.getOrDefault("cuota_intra", ""));  // 11
        TextField b12s = new TextField(parsed.getOrDefault("base_isp", ""));     // 12
        TextField c13s = new TextField(parsed.getOrDefault("cuota_isp", ""));    // 13
        TextField b14m = new TextField(parsed.getOrDefault("mod_base", ""));     // 14
        TextField c15m = new TextField(parsed.getOrDefault("mod_cuota", ""));    // 15
        TextField b16r = new TextField(parsed.getOrDefault("base_recargo", "")); // recargo
        TextField c17r = new TextField(parsed.getOrDefault("cuota_recargo", ""));
        // --- Deducible ---
        TextField bs = new TextField(parsed.getOrDefault("base_soportado", ""));  // 28
        TextField cs = new TextField(parsed.getOrDefault("cuota_soportada", "")); // 29
        TextField b30 = new TextField(parsed.getOrDefault("base_inv", ""));       // 30 bienes inversión
        TextField c31 = new TextField(parsed.getOrDefault("cuota_inv", ""));      // 31
        TextField b32 = new TextField(parsed.getOrDefault("base_intra_ded", "")); // 32 intracom deducible
        TextField c33 = new TextField(parsed.getOrDefault("cuota_intra_ded", "")); // 33
        TextField b36 = new TextField(parsed.getOrDefault("base_import", ""));    // 36 importaciones
        TextField c37 = new TextField(parsed.getOrDefault("cuota_import", ""));   // 37
        TextField b40 = new TextField(parsed.getOrDefault("base_rectif_ded", "")); // 40 rectif. deducciones
        TextField c41 = new TextField(parsed.getOrDefault("cuota_rectif_ded", "")); // 41
        // IVA-COMP: cuotas a compensar de periodos anteriores (casilla 110).
        TextField comp110 = new TextField(parsed.getOrDefault("compensar_anteriores", ""));

        ComboBox<String> statusCombo = new ComboBox<>();
        statusCombo.getItems().addAll("DRAFT", "READY", "PRESENTED", "PAID", "REJECTED", "CANCELLED");
        applyFilingStatusLabels(statusCombo);
        statusCombo.getSelectionModel().select(existing.status());
        TextField csvField = new TextField(existing.csvAeat());

        GridPane grid = new GridPane();
        grid.setHgap(10); grid.setVgap(6); grid.setPadding(new Insets(12));
        int[] row = {0};
        java.util.function.BiConsumer<String, javafx.scene.Node> section = (txt, sep) -> {
            if (sep != null) grid.add(sep, 0, row[0]++, 4, 1);
            grid.add(label(txt, "settings-section-title"), 0, row[0]++, 4, 1);
        };
        java.util.function.BiConsumer<String, TextField> baseCol = (lbl, f) -> {
            grid.add(new Label(lbl), 0, row[0]); grid.add(f, 1, row[0]);
        };
        java.util.function.BiConsumer<String, TextField> cuotaCol = (lbl, f) -> {
            grid.add(new Label(lbl), 2, row[0]); grid.add(f, 3, row[0]++);
        };

        section.accept("IVA devengado — régimen general", null);
        baseCol.accept("Base 21 % (01)", b21); cuotaCol.accept("Cuota 21 % (03)", c21);
        baseCol.accept("Base 10 % (04)", b10); cuotaCol.accept("Cuota 10 % (06)", c10);
        baseCol.accept("Base 4 % (07)", b4);   cuotaCol.accept("Cuota 4 % (09)", c4);
        baseCol.accept(t("aeat303.base_otros"), bOt); cuotaCol.accept(t("aeat303.cuota_otros"), cOt);

        section.accept("IVA devengado — otras operaciones", new Separator());
        baseCol.accept("Adq. intracom. base (10)", b10i); cuotaCol.accept("Cuota (11)", c11i);
        baseCol.accept("Inv. sujeto pasivo base (12)", b12s); cuotaCol.accept("Cuota (13)", c13s);
        baseCol.accept("Modif. bases (14)", b14m); cuotaCol.accept("Modif. cuotas (15)", c15m);
        baseCol.accept("Recargo equiv. base (16)", b16r); cuotaCol.accept("Recargo cuota (18)", c17r);

        section.accept("IVA deducible", new Separator());
        baseCol.accept("Op. interiores base (28)", bs); cuotaCol.accept("Cuota (29)", cs);
        baseCol.accept("Bienes inversión base (30)", b30); cuotaCol.accept("Cuota (31)", c31);
        baseCol.accept("Importaciones base (32)", b36); cuotaCol.accept("Cuota (33)", c37);
        baseCol.accept("Adq. intracom. base (36)", b32); cuotaCol.accept("Cuota (37)", c33);
        baseCol.accept("Rectif. deducciones base (40)", b40); cuotaCol.accept("Cuota (41)", c41);

        section.accept("Compensación y resultado", new Separator());
        grid.add(new Label("Cuotas a compensar anteriores (110)"), 0, row[0]); grid.add(comp110, 1, row[0]);
        Button baselineBtn = new Button("Saldo inicial…");
        baselineBtn.setGraphic(icon("fas-sliders-h"));
        baselineBtn.setOnAction(e -> showVatCompensationBaselineDialog(existing.periodYear()));
        grid.add(baselineBtn, 2, row[0]++, 2, 1);

        Label resultLabel = new Label();
        resultLabel.getStyleClass().add("settings-section-title");
        resultLabel.setWrapText(true);
        grid.add(resultLabel, 0, row[0]++, 4, 1);

        // Todas las cuotas devengadas (casilla 27) y deducibles (45).
        java.util.List<TextField> devengado = java.util.List.of(c21, c10, c4, cOt, c11i, c13s, c15m, c17r);
        java.util.List<TextField> deducible = java.util.List.of(cs, c31, c33, c37, c41);
        Runnable recompute = () -> {
            java.math.BigDecimal cuota27 = java.math.BigDecimal.ZERO;
            for (TextField f : devengado) { var d = parseDec(f.getText()); if (d != null) cuota27 = cuota27.add(d); }
            java.math.BigDecimal cuota45 = java.math.BigDecimal.ZERO;
            for (TextField f : deducible) { var d = parseDec(f.getText()); if (d != null) cuota45 = cuota45.add(d); }
            java.math.BigDecimal regimen = cuota27.subtract(cuota45).setScale(2, java.math.RoundingMode.HALF_UP);
            java.math.BigDecimal previa = parseDec(comp110.getText());
            if (previa == null || previa.signum() < 0) previa = java.math.BigDecimal.ZERO;
            java.math.BigDecimal aplicada = regimen.signum() > 0 ? previa.min(regimen) : java.math.BigDecimal.ZERO;
            java.math.BigDecimal result = regimen.subtract(aplicada).setScale(2, java.math.RoundingMode.HALF_UP);
            java.math.BigDecimal remanente = regimen.signum() < 0 ? previa.add(regimen.abs()) : previa.subtract(aplicada);
            resultLabel.setText(
                    "Total devengado (27): " + cuota27.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()
                    + " €   ·   Total a deducir (45): " + cuota45.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + " €\n"
                    + "Resultado régimen (46): " + regimen.toPlainString()
                    + " €   ·   A compensar aplicado (78): " + aplicada.toPlainString() + " €\n"
                    + "Resultado (casilla 71): " + result.toPlainString()
                    + " €   ·   Remanente futuro (87): " + remanente.toPlainString() + " €");
        };
        java.util.List<TextField> allCuotas = new java.util.ArrayList<>();
        allCuotas.addAll(devengado); allCuotas.addAll(deducible); allCuotas.add(comp110);
        for (TextField f : allCuotas) f.textProperty().addListener((o, ov, nv) -> recompute.run());
        recompute.run();

        // Recalcular desde la contabilidad. Auto-rellena régimen general por
        // tipo, soportado interior y la modificación (14/15) de rectificativas.
        // Las demás casillas (intracom, inversión, importaciones…) se teclean:
        // clasificarlas requiere marcar el tipo de operación en la factura.
        java.util.function.Consumer<com.benjagest.ui.model.Aeat303Data> apply303 = d -> {
            b4.setText(d.base4); b10.setText(d.base10); b21.setText(d.base21);
            c4.setText(mulStr(d.base4, "0.04"));
            c10.setText(mulStr(d.base10, "0.10"));
            c21.setText(mulStr(d.base21, "0.21"));
            // Otros tipos: la cuota viene calculada del backend (no hay un
            // único % que aplicar a la base agregada).
            bOt.setText(d.baseOtros); cOt.setText(d.cuotaOtros);
            bs.setText(d.baseSoportada); cs.setText(d.cuotaSoportada);
            b14m.setText(d.modBase); c15m.setText(d.modCuota);
            // OPTYPE-2: casillas ruteadas desde la clasificación fiscal de compras.
            b30.setText(d.baseInv); c31.setText(d.cuotaInv);            // 30/31 inversión
            b36.setText(d.baseImport); c37.setText(d.cuotaImport);      // 32/33 importaciones
            b32.setText(d.baseIntraDed); c33.setText(d.cuotaIntraDed);  // 36/37 intracom deducible
            b10i.setText(d.baseIntra); c11i.setText(d.cuotaIntra);      // 10/11 intracom devengado
            b12s.setText(d.baseIsp); c13s.setText(d.cuotaIsp);          // 12/13 ISP devengado
            comp110.setText(d.compensacionPrevia);
            recompute.run();
        };
        Runnable recalc303 = () -> {
            Integer q = existing.periodQuarter();
            if (q == null) return;
            Task<com.benjagest.ui.model.Aeat303Data> tk = new Task<>() {
                @Override protected com.benjagest.ui.model.Aeat303Data call() throws Exception {
                    return altaApiClient.preview303(existing.periodYear(), q);
                }
            };
            tk.setOnSucceeded(ev -> apply303.accept(tk.getValue()));
            tk.setOnFailed(ev -> showError(t("tax.editor.fail.title"), t("tax.editor.fail.body")));
            start(tk, "aeat303-recalc");
        };
        Button recalc303Btn = new Button(t("aeat347.recalc"));
        recalc303Btn.setGraphic(icon("fas-sync"));
        recalc303Btn.setOnAction(e -> recalc303.run());
        boolean sinBases = isBlankOrZero(b21.getText()) && isBlankOrZero(b10.getText())
                && isBlankOrZero(b4.getText()) && isBlankOrZero(bOt.getText())
                && isBlankOrZero(bs.getText()) && isBlankOrZero(cs.getText());
        if (sinBases) recalc303.run();

        grid.add(recalc303Btn, 0, row[0]++, 4, 1);
        grid.add(new Label(t("tax.editor.status")), 0, row[0]); grid.add(statusCombo, 1, row[0]);
        grid.add(new Label(t("tax.editor.csv")), 2, row[0]); grid.add(csvField, 3, row[0]++);

        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(520);
        installDialog(dialog, scroll);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            java.util.Map<String, String> data = new java.util.LinkedHashMap<>();
            // Devengado régimen general + otras operaciones.
            data.put("base_21", b21.getText().trim());  data.put("cuota_21", c21.getText().trim());
            data.put("base_10", b10.getText().trim());   data.put("cuota_10", c10.getText().trim());
            data.put("base_4", b4.getText().trim());     data.put("cuota_4", c4.getText().trim());
            data.put("base_otros_tipos", bOt.getText().trim()); data.put("cuota_otros_tipos", cOt.getText().trim());
            data.put("base_intra", b10i.getText().trim()); data.put("cuota_intra", c11i.getText().trim());
            data.put("base_isp", b12s.getText().trim());   data.put("cuota_isp", c13s.getText().trim());
            data.put("mod_base", b14m.getText().trim());   data.put("mod_cuota", c15m.getText().trim());
            data.put("base_recargo", b16r.getText().trim()); data.put("cuota_recargo", c17r.getText().trim());
            // Deducible.
            data.put("base_soportado", bs.getText().trim()); data.put("cuota_soportada", cs.getText().trim());
            data.put("base_inv", b30.getText().trim());   data.put("cuota_inv", c31.getText().trim());
            data.put("base_intra_ded", b32.getText().trim()); data.put("cuota_intra_ded", c33.getText().trim());
            data.put("base_import", b36.getText().trim()); data.put("cuota_import", c37.getText().trim());
            data.put("base_rectif_ded", b40.getText().trim()); data.put("cuota_rectif_ded", c41.getText().trim());
            data.put("compensar_anteriores", comp110.getText().trim());
            // Totales calculados: devengado (27), deducible (45) y resultado del
            // régimen (46) — los guardamos para que la compensación del trimestre
            // siguiente arrastre el remanente correcto.
            java.math.BigDecimal cuota27 = sum(c21.getText(), c10.getText(), c4.getText(),
                    cOt.getText(), c11i.getText(), c13s.getText(), c15m.getText(), c17r.getText());
            java.math.BigDecimal cuota45 = sum(cs.getText(), c31.getText(), c33.getText(),
                    c37.getText(), c41.getText());
            java.math.BigDecimal regimen = cuota27.subtract(cuota45).setScale(2, java.math.RoundingMode.HALF_UP);
            data.put("27_total_devengado", cuota27.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            data.put("45_total_deducible", cuota45.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString());
            data.put("46_resultado_regimen", regimen.toPlainString());
            java.math.BigDecimal previa = parseDec(comp110.getText());
            if (previa == null || previa.signum() < 0) previa = java.math.BigDecimal.ZERO;
            java.math.BigDecimal aplicada = regimen.signum() > 0 ? previa.min(regimen) : java.math.BigDecimal.ZERO;
            java.math.BigDecimal total = regimen.subtract(aplicada).setScale(2, java.math.RoundingMode.HALF_UP);
            saveFiling(existing, statusCombo.getValue(), encodeDataMap(data), total,
                    csvField.getText(), existing.notes(), java.util.List.of());
        });
    }

    /**
     * LIQ-111-UI — Editor del modelo 111 (retenciones IRPF trimestrales).
     *
     * <p>Las casillas se calculan desde las NÓMINAS del trimestre (I. Trabajo,
     * 01/02/03) y las facturas de profesionales con retención (II. Actividades,
     * 07/08/09). El asesor puede recalcular y ajustar antes de presentar. Al
     * marcar el modelo PAGADO, el backend ({@code TaxLedgerService.onPaid})
     * genera el asiento {@code 4751 → 572} que vacía la retención acumulada.
     */
    private void show111Editor(com.benjagest.ui.model.TaxFilingEntry existing) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Modelo 111 — " + formatPeriod(existing));
        ButtonType saveBt = new ButtonType(t("tax.editor.save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        java.util.Map<String, String> parsed = parseDataMap(existing.dataJson());
        // I. Rendimientos del trabajo (01/02/03).
        TextField trabPerc = new TextField(parsed.getOrDefault("trabajoPerceptores", ""));
        TextField trabBase = new TextField(parsed.getOrDefault("trabajoBase", ""));
        TextField trabRet = new TextField(parsed.getOrDefault("trabajoRetencion", ""));
        // II. Rendimientos de actividades económicas (07/08/09).
        TextField actPerc = new TextField(parsed.getOrDefault("actividadesPerceptores", ""));
        TextField actBase = new TextField(parsed.getOrDefault("actividadesBase", ""));
        TextField actRet = new TextField(parsed.getOrDefault("actividadesRetencion", ""));

        Label totalLabel = new Label();
        totalLabel.getStyleClass().add("settings-section-title");
        Runnable recompute = () -> {
            java.math.BigDecimal r = dec347(trabRet.getText()).add(dec347(actRet.getText()))
                    .setScale(2, java.math.RoundingMode.HALF_UP);
            totalLabel.setText(t("aeat111.total") + " " + r.toPlainString() + " €");
        };
        trabRet.textProperty().addListener((o, ov, nv) -> recompute.run());
        actRet.textProperty().addListener((o, ov, nv) -> recompute.run());

        ComboBox<String> statusCombo = new ComboBox<>();
        statusCombo.getItems().addAll("DRAFT", "READY", "PRESENTED", "PAID", "REJECTED", "CANCELLED");
        applyFilingStatusLabels(statusCombo);
        statusCombo.getSelectionModel().select(existing.status());
        TextField csvField = new TextField(existing.csvAeat());

        java.util.function.Consumer<com.benjagest.ui.model.Aeat111Data> apply111 = d -> {
            trabPerc.setText(d.trabajoPerceptores); trabBase.setText(d.trabajoBase);
            trabRet.setText(d.trabajoRetencion);
            actPerc.setText(d.actividadesPerceptores); actBase.setText(d.actividadesBase);
            actRet.setText(d.actividadesRetencion);
            recompute.run();
        };
        Runnable recalc111 = () -> {
            Integer q = existing.periodQuarter();
            if (q == null) return;
            Task<com.benjagest.ui.model.Aeat111Data> tk = new Task<>() {
                @Override protected com.benjagest.ui.model.Aeat111Data call() throws Exception {
                    return altaApiClient.preview111(existing.periodYear(), q);
                }
            };
            tk.setOnSucceeded(ev -> apply111.accept(tk.getValue()));
            tk.setOnFailed(ev -> showError(t("tax.editor.fail.title"), t("tax.editor.fail.body")));
            start(tk, "aeat111-recalc");
        };
        Button recalcBtn = new Button(t("aeat111.recalc"));
        recalcBtn.setGraphic(icon("fas-sync"));
        recalcBtn.setOnAction(e -> recalc111.run());

        GridPane grid = new GridPane();
        grid.setHgap(10); grid.setVgap(8); grid.setPadding(new Insets(10));
        int r = 0;
        grid.add(label(t("aeat111.section.trabajo"), "settings-section-title"), 0, r++, 3, 1);
        grid.add(new Label(t("aeat111.perceptores")), 0, r); grid.add(trabPerc, 1, r++);
        grid.add(new Label(t("aeat111.percepciones")), 0, r); grid.add(trabBase, 1, r++);
        grid.add(new Label(t("aeat111.retenciones")), 0, r); grid.add(trabRet, 1, r++);
        grid.add(label(t("aeat111.section.actividades"), "settings-section-title"), 0, r++, 3, 1);
        grid.add(new Label(t("aeat111.perceptores")), 0, r); grid.add(actPerc, 1, r++);
        grid.add(new Label(t("aeat111.percepciones")), 0, r); grid.add(actBase, 1, r++);
        grid.add(new Label(t("aeat111.retenciones")), 0, r); grid.add(actRet, 1, r++);

        recompute.run();
        // Prefill automático si el modelo aún no tiene datos.
        boolean vacio = isBlankOrZero(trabRet.getText()) && isBlankOrZero(actRet.getText())
                && isBlankOrZero(trabBase.getText());
        if (vacio) recalc111.run();

        Label hint = new Label(t("aeat111.hint"));
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");
        HBox foot = new HBox(8, new Label(t("tax.editor.status")), statusCombo,
                new Label(t("tax.editor.csv")), csvField);
        foot.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, hint, recalcBtn, grid, totalLabel, new Separator(), foot);
        box.setPrefWidth(560);
        installDialog(dialog, box);
        dialog.setResizable(true);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            java.math.BigDecimal total = dec347(trabRet.getText()).add(dec347(actRet.getText()))
                    .setScale(2, java.math.RoundingMode.HALF_UP);
            java.util.Map<String, String> data = new java.util.LinkedHashMap<>();
            data.put("trabajoPerceptores", trabPerc.getText().trim());
            data.put("trabajoBase", trabBase.getText().trim());
            data.put("trabajoRetencion", trabRet.getText().trim());
            data.put("actividadesPerceptores", actPerc.getText().trim());
            data.put("actividadesBase", actBase.getText().trim());
            data.put("actividadesRetencion", actRet.getText().trim());
            data.put("totalRetenciones", total.toPlainString());
            data.put("resultado", total.toPlainString());
            saveFiling(existing, statusCombo.getValue(), encodeDataMap(data), total,
                    csvField.getText(), existing.notes(), java.util.List.of());
        });
    }

    /**
     * IVA-COMP — diálogo del saldo INICIAL de cuotas de IVA a compensar
     * (casilla 110 de partida). La asesoría lo teclea una vez al migrar;
     * de ahí en adelante el 303 lo arrastra solo. Al guardar, refresca el
     * editor para que el prefill recoja el saldo nuevo.
     */
    private void showVatCompensationBaselineDialog(int defaultYear) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Saldo inicial de IVA a compensar");
        ButtonType saveBt = new ButtonType(t("tax.editor.save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        TextField balance = new TextField();
        TextField yearF = new TextField(String.valueOf(defaultYear));
        ComboBox<String> quarter = new ComboBox<>();
        quarter.getItems().addAll("1", "2", "3", "4");
        quarter.getSelectionModel().selectFirst();

        Task<String[]> load = new Task<>() {
            @Override protected String[] call() throws Exception {
                return altaApiClient.getVatCompensationBaseline();
            }
        };
        load.setOnSucceeded(ev -> {
            String[] b = load.getValue();
            if (b != null) {
                balance.setText(b[0]); yearF.setText(b[1]);
                quarter.getSelectionModel().select(b[2] == null ? "1" : b[2].replace(".0", ""));
            }
        });
        start(load, "vat-baseline-load");

        Label hint = new Label("El IVA a compensar pendiente de trimestres anteriores a usar "
                + "BENJAGEST, y desde qué trimestre empieza el arrastre. Se teclea una vez.");
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");
        GridPane g = new GridPane();
        g.setHgap(10); g.setVgap(8); g.setPadding(new Insets(12));
        g.add(hint, 0, 0, 2, 1);
        g.add(new Label("Saldo a compensar (€)"), 0, 1); g.add(balance, 1, 1);
        g.add(new Label("Desde el año"), 0, 2); g.add(yearF, 1, 2);
        g.add(new Label("Desde el trimestre"), 0, 3); g.add(quarter, 1, 3);
        installDialog(dialog, g);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            int y; try { y = Integer.parseInt(yearF.getText().trim()); }
            catch (Exception ex) { showError("Saldo inicial", "Año inválido."); return; }
            int q = Integer.parseInt(quarter.getValue());
            Task<Void> save = new Task<>() {
                @Override protected Void call() throws Exception {
                    altaApiClient.setVatCompensationBaseline(balance.getText().trim(), y, q);
                    return null;
                }
            };
            save.setOnFailed(ev -> showError("Saldo inicial",
                    save.getException() == null ? "" : save.getException().getMessage()));
            start(save, "vat-baseline-save");
        });
    }

    /**
     * MOD-130-FIX (2026-07-08) — cálculo del modelo 130 en el cliente,
     * espejo de {@code AeatExtraModelsService.compute130}. Los porcentajes y
     * el tope vienen del backend (Parámetros por año), no van escritos aquí. Validado contra las declaraciones reales de
     * Benjamin (1T 827,04 / 2T 522,84).
     */
    private record Model130Local(java.math.BigDecimal gastosDificil,
                                  java.math.BigDecimal rendimientoNeto,
                                  java.math.BigDecimal cuota,
                                  java.math.BigDecimal pago) {}

    private Model130Local computeModel130(java.math.BigDecimal ingresos, java.math.BigDecimal gastos,
                                          java.math.BigDecimal retenciones, java.math.BigDecimal pagosPrevios,
                                          java.math.BigDecimal hardPct, java.math.BigDecimal hardCap,
                                          java.math.BigDecimal rate) {
        java.math.BigDecimal hundred = java.math.BigDecimal.valueOf(100);
        java.math.RoundingMode HU = java.math.RoundingMode.HALF_UP;
        java.math.BigDecimal ing = ingresos == null ? java.math.BigDecimal.ZERO : ingresos;
        java.math.BigDecimal gas = gastos == null ? java.math.BigDecimal.ZERO : gastos;
        java.math.BigDecimal ret = retenciones == null ? java.math.BigDecimal.ZERO : retenciones;
        java.math.BigDecimal prev = pagosPrevios == null ? java.math.BigDecimal.ZERO : pagosPrevios;
        java.math.BigDecimal rendimientoPrevio = ing.subtract(gas);
        java.math.BigDecimal gastosDificil = java.math.BigDecimal.ZERO;
        if (rendimientoPrevio.signum() > 0) {
            gastosDificil = rendimientoPrevio.multiply(hardPct).divide(hundred, 2, HU).min(hardCap);
        }
        java.math.BigDecimal rendimientoNeto = rendimientoPrevio.subtract(gastosDificil);
        java.math.BigDecimal cuota = rendimientoNeto.signum() > 0
                ? rendimientoNeto.multiply(rate).divide(hundred, 2, HU)
                : java.math.BigDecimal.ZERO.setScale(2);
        java.math.BigDecimal pago = cuota.subtract(ret).subtract(prev).setScale(2, HU);
        if (pago.signum() < 0) pago = java.math.BigDecimal.ZERO.setScale(2);
        return new Model130Local(gastosDificil, rendimientoNeto, cuota, pago);
    }

    /** Editor 130 — IRPF pago fraccionado estimación directa. */
    private void show130Editor(com.benjagest.ui.model.TaxFilingEntry existing) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Modelo 130 — " + formatPeriod(existing));
        ButtonType saveBt = new ButtonType(t("tax.editor.save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        java.util.Map<String, String> parsed = parseDataMap(existing.dataJson());

        TextField ingresos = new TextField(parsed.getOrDefault("ingresos", ""));
        TextField gastos = new TextField(parsed.getOrDefault("gastos", ""));
        TextField retencionesPrev = new TextField(parsed.getOrDefault("retenciones", ""));
        // El backend guarda "pagosPrevios" y este editor "pagos_previos".
        TextField pagosPrev = new TextField(parsed.getOrDefault("pagos_previos",
                parsed.getOrDefault("pagosPrevios", "")));
        TextField tipo = new TextField(parsed.getOrDefault("tipo", ""));
        Label why = new Label();
        why.setWrapText(true);
        why.getStyleClass().add("settings-hint");

        ComboBox<String> statusCombo = new ComboBox<>();
        statusCombo.getItems().addAll("DRAFT", "READY", "PRESENTED", "PAID", "REJECTED", "CANCELLED");
        applyFilingStatusLabels(statusCombo);
        statusCombo.getSelectionModel().select(existing.status());
        TextField csvField = new TextField(existing.csvAeat());

        Label hardLabel = new Label();
        hardLabel.setWrapText(true);
        hardLabel.setMinHeight(Region.USE_PREF_SIZE);
        Label hardValue = new Label();
        Label resultLabel = new Label(t("yearparams.m130.loading"));
        resultLabel.getStyleClass().add("settings-section-title");

        // PAR — reglas del trimestre. Un modelo ya guardado conserva las suyas.
        final java.math.BigDecimal[] hard = {
                parseDecSafe(parsed.get("hardExpensePct")), parseDecSafe(parsed.get("hardExpenseCap"))};
        boolean closed = "PRESENTED".equals(existing.status()) || "PAID".equals(existing.status());

        java.util.function.Supplier<Model130Local> compute = () -> computeModel130(
                parseDec(ingresos.getText()), parseDec(gastos.getText()),
                parseDec(retencionesPrev.getText()), parseDec(pagosPrev.getText()),
                hard[0], hard[1], parseDecSafe(tipo.getText()));
        Runnable recompute = () -> {
            boolean ready = hard[0] != null && hard[1] != null && parseDecSafe(tipo.getText()) != null;
            dialog.getDialogPane().lookupButton(saveBt).setDisable(!ready);
            if (!ready) return;
            Model130Local c = compute.get();
            hardLabel.setText(t("yearparams.m130.hard")
                    .replace("{p}", hard[0].stripTrailingZeros().toPlainString()).replace("{c}", money(hard[1])));
            hardValue.setText(money(c.gastosDificil));
            resultLabel.setText(t("yearparams.m130.net") + ": " + money(c.rendimientoNeto) + "   ·   "
                    + t("yearparams.m130.quota") + ": " + money(c.cuota) + "\n"
                    + t("yearparams.m130.pay") + ": " + money(c.pago));
        };
        for (TextField f : new TextField[]{ingresos, gastos, retencionesPrev, pagosPrev, tipo}) {
            f.textProperty().addListener((o, ov, nv) -> recompute.run());
        }
        recompute.run();

        // MOD-PREFILL: las reglas se piden siempre; los importes solo se rellenan
        // en un modelo nuevo o al pulsar Recalcular.
        java.util.function.Consumer<Boolean> load = amounts -> {
            Integer q = existing.periodQuarter();
            if (q == null) return;
            Task<com.benjagest.ui.model.Aeat130Data> tk = new Task<>() {
                @Override protected com.benjagest.ui.model.Aeat130Data call() throws Exception {
                    return altaApiClient.preview130(existing.periodYear(), q);
                }
            };
            tk.setOnSucceeded(ev -> {
                var d = tk.getValue();
                if (amounts) {
                    ingresos.setText(d.ingresos); gastos.setText(d.gastos);
                    retencionesPrev.setText(d.retenciones); pagosPrev.setText(d.pagosPrevios);
                }
                if (amounts || !closed || hard[0] == null || hard[1] == null) {
                    hard[0] = parseDec(d.hardPct);
                    hard[1] = parseDec(d.hardCap);
                }
                if (amounts || tipo.getText().isBlank()) tipo.setText(d.tipo);
                why.setText(model130Why(d));
                recompute.run();
            });
            tk.setOnFailed(ev -> showError(t("tax.editor.fail.title"), t("tax.editor.fail.body")));
            start(tk, "aeat130-recalc");
        };
        Button recalc130Btn = new Button(t("aeat347.recalc"));
        recalc130Btn.setGraphic(icon("fas-sync"));
        recalc130Btn.setOnAction(e -> load.accept(true));
        load.accept(parsed.isEmpty());

        GridPane grid = new GridPane();
        grid.setHgap(10); grid.setVgap(8); grid.setPadding(new Insets(12));
        var labels = new javafx.scene.layout.ColumnConstraints();
        labels.setMinWidth(230);
        var fields = new javafx.scene.layout.ColumnConstraints();
        fields.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().addAll(labels, fields);
        int row = 0;
        grid.add(recalc130Btn, 0, row++, 2, 1);
        grid.add(new Label(t("yearparams.m130.income")), 0, row); grid.add(ingresos, 1, row++);
        grid.add(new Label(t("yearparams.m130.expenses")), 0, row); grid.add(gastos, 1, row++);
        grid.add(hardLabel, 0, row); grid.add(hardValue, 1, row++);
        grid.add(new Label(t("yearparams.m130.withheld")), 0, row); grid.add(retencionesPrev, 1, row++);
        grid.add(new Label(t("yearparams.m130.previous")), 0, row); grid.add(pagosPrev, 1, row++);
        grid.add(new Label(t("yearparams.m130.rate")), 0, row); grid.add(tipo, 1, row++);
        grid.add(why, 1, row++);
        grid.add(new Separator(), 0, row++, 2, 1);
        grid.add(resultLabel, 0, row++, 2, 1);
        grid.add(new Separator(), 0, row++, 2, 1);
        grid.add(new Label(t("tax.editor.status")), 0, row); grid.add(statusCombo, 1, row++);
        grid.add(new Label(t("tax.editor.csv")), 0, row); grid.add(csvField, 1, row);
        dialog.getDialogPane().setPrefSize(640, 600);
        installDialog(dialog, grid);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            java.util.Map<String, String> data = new java.util.LinkedHashMap<>();
            data.put("ingresos", ingresos.getText().trim());
            data.put("gastos", gastos.getText().trim());
            data.put("retenciones", retencionesPrev.getText().trim());
            data.put("pagos_previos", pagosPrev.getText().trim());
            data.put("hardExpensePct", hard[0].toPlainString());
            data.put("hardExpenseCap", hard[1].toPlainString());
            data.put("tipo", parseDecSafe(tipo.getText()).toPlainString());
            saveFiling(existing, statusCombo.getValue(), encodeDataMap(data), compute.get().pago,
                    csvField.getText(), existing.notes(), java.util.List.of());
        });
    }

    /** Por qué le toca ese tipo; vacío los años en que no hay tipo reducido. */
    private String model130Why(com.benjagest.ui.model.Aeat130Data d) {
        java.math.BigDecimal limit = parseDec(d.limite);
        if (d.tipoMantenido) return t("yearparams.m130.why.saved");
        if (limit == null || limit.signum() <= 0) return "";
        boolean reduced = parseDec(d.cifra).compareTo(limit) < 0;
        return t(reduced ? "yearparams.m130.why.reduced" : "yearparams.m130.why.general")
                .replace("{y}", d.anioCifra).replace("{t}", money(parseDec(d.cifra)))
                .replace("{l}", money(limit))
                .replace("{p}", parseDec(d.tipo).stripTrailingZeros().toPlainString());
    }

    /**
     * AEAT-ED-1 — Editor específico del modelo 347 (operaciones con terceros).
     * Tabla editable de terceros (clave A compras / B ventas, NIF, nombre, T1-T4,
     * total calculado) + recalcular desde facturas + guardar. Fiel a CONTENDO.
     */
    private void show347Editor(com.benjagest.ui.model.TaxFilingEntry existing) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Modelo 347 — " + formatPeriod(existing));
        ButtonType saveBt = new ButtonType(t("tax.editor.save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        javafx.collections.ObservableList<com.benjagest.ui.model.Aeat347Row> rows =
                FXCollections.observableArrayList(altaApiClient.parse347(existing.dataJson()));

        TableView<com.benjagest.ui.model.Aeat347Row> table = new TableView<>(rows);
        table.setEditable(true);
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("aeat347.placeholder")));
        table.setPrefHeight(320);

        Label totalsLabel = new Label();
        totalsLabel.getStyleClass().add("settings-section-title");
        Runnable recompute = () -> {
            java.math.BigDecimal a = java.math.BigDecimal.ZERO, b = java.math.BigDecimal.ZERO;
            for (var r : rows) {
                java.math.BigDecimal tot = row347Total(r);
                if ("A".equalsIgnoreCase(r.clave)) a = a.add(tot); else b = b.add(tot);
            }
            totalsLabel.setText(t("aeat347.totals")
                    .replace("{a}", a.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())
                    .replace("{b}", b.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())
                    .replace("{n}", String.valueOf(rows.size())));
        };

        // Clave A/B (combo en celda).
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cClave = new TableColumn<>(t("aeat347.col.key"));
        cClave.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().clave));
        cClave.setCellFactory(javafx.scene.control.cell.ChoiceBoxTableCell.forTableColumn("A", "B"));
        cClave.setOnEditCommit(e -> { e.getRowValue().clave = e.getNewValue(); recompute.run(); });
        cClave.setPrefWidth(70);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cNif = new TableColumn<>(t("aeat347.col.nif"));
        cNif.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().nif));
        cNif.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        cNif.setOnEditCommit(e -> e.getRowValue().nif = e.getNewValue());
        cNif.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cName = new TableColumn<>(t("aeat347.col.name"));
        cName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name));
        cName.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        cName.setOnEditCommit(e -> e.getRowValue().name = e.getNewValue());
        cName.setPrefWidth(200);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cT1 = quarterCol347(t("aeat347.col.t1"), 1, recompute);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cT2 = quarterCol347(t("aeat347.col.t2"), 2, recompute);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cT3 = quarterCol347(t("aeat347.col.t3"), 3, recompute);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cT4 = quarterCol347(t("aeat347.col.t4"), 4, recompute);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cTot = new TableColumn<>(t("aeat347.col.total"));
        cTot.setCellValueFactory(c -> new SimpleStringProperty(
                row347Total(c.getValue()).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()));
        cTot.setEditable(false);
        cTot.setPrefWidth(100);
        table.getColumns().addAll(java.util.List.of(cClave, cNif, cName, cT1, cT2, cT3, cT4, cTot));

        Button addBtn = new Button(t("aeat347.add"));
        addBtn.setOnAction(e -> { rows.add(new com.benjagest.ui.model.Aeat347Row()); recompute.run(); });
        Button delBtn = new Button(t("aeat347.remove"));
        delBtn.setOnAction(e -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel != null) { rows.remove(sel); recompute.run(); }
        });
        Button recalcBtn = new Button(t("aeat347.recalc"));
        recalcBtn.setGraphic(icon("fas-sync"));
        recalcBtn.setOnAction(e -> {
            Task<java.util.List<com.benjagest.ui.model.Aeat347Row>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.Aeat347Row> call() throws Exception {
                    return altaApiClient.preview347(existing.periodYear());
                }
            };
            tk.setOnSucceeded(ev -> { rows.setAll(tk.getValue()); recompute.run(); });
            tk.setOnFailed(ev -> showError(t("tax.editor.fail.title"), t("tax.editor.fail.body")));
            start(tk, "aeat347-recalc");
        });
        // MOD-PREFILL: auto-rellenar al abrir si el filing está vacío.
        if (existing.dataJson() == null || existing.dataJson().isBlank()) recalcBtn.fire();

        ComboBox<String> statusCombo = new ComboBox<>();
        statusCombo.getItems().addAll("DRAFT", "READY", "PRESENTED", "PAID", "REJECTED", "CANCELLED");
        applyFilingStatusLabels(statusCombo);
        statusCombo.getSelectionModel().select(existing.status());
        TextField csvField = new TextField(existing.csvAeat());

        recompute.run();
        Label hint = new Label(t("aeat347.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");
        HBox tools = new HBox(8, recalcBtn, addBtn, delBtn);
        tools.setAlignment(Pos.CENTER_LEFT);
        HBox foot = new HBox(8, new Label(t("tax.editor.status")), statusCombo,
                new Label(t("tax.editor.csv")), csvField);
        foot.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, hint, tools, totalsLabel, table, new Separator(), foot);
        VBox.setVgrow(table, Priority.ALWAYS);
        box.setPrefWidth(760);
        installDialog(dialog, box);
        dialog.setResizable(true);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            java.math.BigDecimal totA = java.math.BigDecimal.ZERO, totB = java.math.BigDecimal.ZERO;
            StringBuilder rowsJson = new StringBuilder("[");
            for (int i = 0; i < rows.size(); i++) {
                var r = rows.get(i);
                java.math.BigDecimal tot = row347Total(r);
                if ("A".equalsIgnoreCase(r.clave)) totA = totA.add(tot); else totB = totB.add(tot);
                if (i > 0) rowsJson.append(",");
                rowsJson.append("{\"operationType\":\"").append("A".equalsIgnoreCase(r.clave) ? "A" : "B")
                        .append("\",\"nif\":\"").append(jsonEsc(r.nif))
                        .append("\",\"name\":\"").append(jsonEsc(r.name))
                        .append("\",\"q1\":").append(dec347(r.q1))
                        .append(",\"q2\":").append(dec347(r.q2))
                        .append(",\"q3\":").append(dec347(r.q3))
                        .append(",\"q4\":").append(dec347(r.q4))
                        .append(",\"yearTotal\":").append(tot.toPlainString())
                        .append("}");
            }
            rowsJson.append("]");
            String json = "{\"year\":" + existing.periodYear()
                    + ",\"rowsCount\":" + rows.size()
                    + ",\"totalAdquisiciones\":" + totA.toPlainString()
                    + ",\"totalEntregas\":" + totB.toPlainString()
                    + ",\"rows\":" + rowsJson + "}";
            saveFiling(existing, statusCombo.getValue(), json, totA.add(totB),
                    csvField.getText(), existing.notes(), java.util.List.of());
        });
    }

    /**
     * OPTYPE-3 — Editor del modelo 349 (recapitulativa intracom). Reutiliza la
     * fila del 347 (misma forma) y sus helpers; la clave es A (adquisiciones) /
     * E (entregas), y prefilla desde las facturas clasificadas como INTRACOM.
     */
    private void show349Editor(com.benjagest.ui.model.TaxFilingEntry existing) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Modelo 349 — " + formatPeriod(existing));
        ButtonType saveBt = new ButtonType(t("tax.editor.save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        javafx.collections.ObservableList<com.benjagest.ui.model.Aeat347Row> rows =
                FXCollections.observableArrayList(altaApiClient.parse349(existing.dataJson()));

        TableView<com.benjagest.ui.model.Aeat347Row> table = new TableView<>(rows);
        table.setEditable(true);
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("aeat349.placeholder")));
        table.setPrefHeight(320);

        Label totalsLabel = new Label();
        totalsLabel.getStyleClass().add("settings-section-title");
        Runnable recompute = () -> {
            java.math.BigDecimal a = java.math.BigDecimal.ZERO, e = java.math.BigDecimal.ZERO;
            for (var r : rows) {
                java.math.BigDecimal tot = row347Total(r);
                if ("A".equalsIgnoreCase(r.clave)) a = a.add(tot); else e = e.add(tot);
            }
            totalsLabel.setText(t("aeat349.totals")
                    .replace("{a}", a.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())
                    .replace("{b}", e.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())
                    .replace("{n}", String.valueOf(rows.size())));
        };

        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cClave = new TableColumn<>(t("aeat347.col.key"));
        cClave.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().clave));
        cClave.setCellFactory(javafx.scene.control.cell.ChoiceBoxTableCell.forTableColumn("A", "E"));
        cClave.setOnEditCommit(e -> { e.getRowValue().clave = e.getNewValue(); recompute.run(); });
        cClave.setPrefWidth(70);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cNif = new TableColumn<>(t("aeat347.col.nif"));
        cNif.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().nif));
        cNif.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        cNif.setOnEditCommit(e -> e.getRowValue().nif = e.getNewValue());
        cNif.setPrefWidth(120);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cName = new TableColumn<>(t("aeat347.col.name"));
        cName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name));
        cName.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        cName.setOnEditCommit(e -> e.getRowValue().name = e.getNewValue());
        cName.setPrefWidth(200);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cT1 = quarterCol347(t("aeat347.col.t1"), 1, recompute);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cT2 = quarterCol347(t("aeat347.col.t2"), 2, recompute);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cT3 = quarterCol347(t("aeat347.col.t3"), 3, recompute);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cT4 = quarterCol347(t("aeat347.col.t4"), 4, recompute);
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> cTot = new TableColumn<>(t("aeat347.col.total"));
        cTot.setCellValueFactory(c -> new SimpleStringProperty(
                row347Total(c.getValue()).setScale(2, java.math.RoundingMode.HALF_UP).toPlainString()));
        cTot.setEditable(false);
        cTot.setPrefWidth(100);
        table.getColumns().addAll(java.util.List.of(cClave, cNif, cName, cT1, cT2, cT3, cT4, cTot));

        Button addBtn = new Button(t("aeat347.add"));
        addBtn.setOnAction(e -> {
            var nueva = new com.benjagest.ui.model.Aeat347Row();
            nueva.clave = "A";
            rows.add(nueva); recompute.run();
        });
        Button delBtn = new Button(t("aeat347.remove"));
        delBtn.setOnAction(e -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel != null) { rows.remove(sel); recompute.run(); }
        });
        Button recalcBtn = new Button(t("aeat347.recalc"));
        recalcBtn.setGraphic(icon("fas-sync"));
        recalcBtn.setOnAction(e -> {
            Task<java.util.List<com.benjagest.ui.model.Aeat347Row>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.Aeat347Row> call() throws Exception {
                    Integer q = existing.periodQuarter(), m = existing.periodMonth();
                    return altaApiClient.preview349(existing.periodYear(),
                            m != null ? m : q != null ? q * 3 - 2 : 1,
                            m != null ? m : q != null ? q * 3 : 12);
                }
            };
            tk.setOnSucceeded(ev -> { rows.setAll(tk.getValue()); recompute.run(); });
            tk.setOnFailed(ev -> showError(t("tax.editor.fail.title"), t("tax.editor.fail.body")));
            start(tk, "aeat349-recalc");
        });
        if (existing.dataJson() == null || existing.dataJson().isBlank()) recalcBtn.fire();

        ComboBox<String> statusCombo = new ComboBox<>();
        statusCombo.getItems().addAll("DRAFT", "READY", "PRESENTED", "PAID", "REJECTED", "CANCELLED");
        applyFilingStatusLabels(statusCombo);
        statusCombo.getSelectionModel().select(existing.status());
        TextField csvField = new TextField(existing.csvAeat());

        recompute.run();
        Label hint = new Label(t("aeat349.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");
        HBox tools = new HBox(8, recalcBtn, addBtn, delBtn);
        tools.setAlignment(Pos.CENTER_LEFT);
        HBox foot = new HBox(8, new Label(t("tax.editor.status")), statusCombo,
                new Label(t("tax.editor.csv")), csvField);
        foot.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, hint, tools, totalsLabel, table, new Separator(), foot);
        VBox.setVgrow(table, Priority.ALWAYS);
        box.setPrefWidth(760);
        installDialog(dialog, box);
        dialog.setResizable(true);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            java.math.BigDecimal totA = java.math.BigDecimal.ZERO, totE = java.math.BigDecimal.ZERO;
            StringBuilder rowsJson = new StringBuilder("[");
            for (int i = 0; i < rows.size(); i++) {
                var r = rows.get(i);
                java.math.BigDecimal tot = row347Total(r);
                if ("A".equalsIgnoreCase(r.clave)) totA = totA.add(tot); else totE = totE.add(tot);
                if (i > 0) rowsJson.append(",");
                rowsJson.append("{\"clave\":\"").append("A".equalsIgnoreCase(r.clave) ? "A" : "E")
                        .append("\",\"nif\":\"").append(jsonEsc(r.nif))
                        .append("\",\"name\":\"").append(jsonEsc(r.name))
                        .append("\",\"q1\":").append(dec347(r.q1))
                        .append(",\"q2\":").append(dec347(r.q2))
                        .append(",\"q3\":").append(dec347(r.q3))
                        .append(",\"q4\":").append(dec347(r.q4))
                        .append(",\"yearTotal\":").append(tot.toPlainString())
                        .append("}");
            }
            rowsJson.append("]");
            String json = "{\"year\":" + existing.periodYear()
                    + ",\"rowsCount\":" + rows.size()
                    + ",\"totalAdquisiciones\":" + totA.toPlainString()
                    + ",\"totalEntregas\":" + totE.toPlainString()
                    + ",\"rows\":" + rowsJson + "}";
            saveFiling(existing, statusCombo.getValue(), json, totA.add(totE),
                    csvField.getText(), existing.notes(), java.util.List.of());
        });
    }

    /** Columna editable de un trimestre del 347 (escribe en el POJO + recalcula). */
    private TableColumn<com.benjagest.ui.model.Aeat347Row, String> quarterCol347(
            String header, int q, Runnable recompute) {
        TableColumn<com.benjagest.ui.model.Aeat347Row, String> col = new TableColumn<>(header);
        col.setCellValueFactory(c -> new SimpleStringProperty(switch (q) {
            case 1 -> c.getValue().q1; case 2 -> c.getValue().q2;
            case 3 -> c.getValue().q3; default -> c.getValue().q4; }));
        col.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        col.setOnEditCommit(e -> {
            String v = e.getNewValue() == null ? "0" : e.getNewValue().trim();
            switch (q) {
                case 1 -> e.getRowValue().q1 = v; case 2 -> e.getRowValue().q2 = v;
                case 3 -> e.getRowValue().q3 = v; default -> e.getRowValue().q4 = v;
            }
            recompute.run();
            e.getTableView().refresh(); // actualiza la columna Total
        });
        col.setPrefWidth(75);
        return col;
    }

    private java.math.BigDecimal row347Total(com.benjagest.ui.model.Aeat347Row r) {
        return dec347(r.q1).add(dec347(r.q2)).add(dec347(r.q3)).add(dec347(r.q4));
    }

    private java.math.BigDecimal dec347(String s) {
        java.math.BigDecimal d = parseDec(s);
        return d == null ? java.math.BigDecimal.ZERO : d;
    }

    private String jsonEsc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }

    /** Etiquetas traducidas para un combo de estado de declaración (DRAFT→Borrador…). */
    private void applyFilingStatusLabels(ComboBox<String> combo) {
        combo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String s) { return s == null ? "" : t("tax.filing_status." + s); }
            @Override public String fromString(String s) { return s; }
        });
    }

    /**
     * AEAT-ED-2 — Editor específico y editable del modelo 390 (resumen anual IVA).
     * Bases IVA devengado/deducible al 4/10/21 (editables) → cuotas (base×tipo),
     * totales, resultado, volumen y resultado final calculados. Fiel a CONTENDO.
     */
    private void show390Editor(com.benjagest.ui.model.TaxFilingEntry existing) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Modelo 390 — " + formatPeriod(existing));
        ButtonType saveBt = new ButtonType(t("tax.editor.save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        com.benjagest.ui.model.Aeat390Data d = altaApiClient.parse390(existing.dataJson());

        TextField bd4 = new TextField(d.baseDev4), bd10 = new TextField(d.baseDev10), bd21 = new TextField(d.baseDev21);
        TextField bs4 = new TextField(d.baseDed4), bs10 = new TextField(d.baseDed10), bs21 = new TextField(d.baseDed21);
        TextField exentas = new TextField(d.exentas), intracom = new TextField(d.intracom);
        TextField compensaciones = new TextField(d.compensaciones);

        Label cuotaDev = new Label(), cuotaDed = new Label(), resultado = new Label(),
                volumen = new Label(), resultadoFinal = new Label();
        resultado.getStyleClass().add("settings-section-title");
        resultadoFinal.getStyleClass().add("settings-section-title");

        Runnable recompute = () -> {
            java.math.BigDecimal cd = pct390(bd4, 4).add(pct390(bd10, 10)).add(pct390(bd21, 21));
            java.math.BigDecimal cs = pct390(bs4, 4).add(pct390(bs10, 10)).add(pct390(bs21, 21));
            java.math.BigDecimal res = cd.subtract(cs);
            java.math.BigDecimal vol = dec347(bd4.getText()).add(dec347(bd10.getText())).add(dec347(bd21.getText()))
                    .add(dec347(exentas.getText())).add(dec347(intracom.getText()));
            java.math.BigDecimal resFinal = res.subtract(dec347(compensaciones.getText()));
            cuotaDev.setText(eur390(cd));
            cuotaDed.setText(eur390(cs));
            resultado.setText(t("aeat390.result") + " " + eur390(res));
            volumen.setText(t("aeat390.volume") + " " + eur390(vol));
            resultadoFinal.setText(t("aeat390.result_final") + " " + eur390(resFinal));
        };
        for (TextField f : new TextField[]{bd4, bd10, bd21, bs4, bs10, bs21, exentas, intracom, compensaciones}) {
            f.textProperty().addListener((o, ov, nv) -> recompute.run());
        }

        ComboBox<String> statusCombo = new ComboBox<>();
        statusCombo.getItems().addAll("DRAFT", "READY", "PRESENTED", "PAID", "REJECTED", "CANCELLED");
        applyFilingStatusLabels(statusCombo);
        statusCombo.getSelectionModel().select(existing.status());
        TextField csvField = new TextField(existing.csvAeat());

        Button recalcBtn = new Button(t("aeat347.recalc"));
        recalcBtn.setGraphic(icon("fas-sync"));
        recalcBtn.setOnAction(e -> {
            Task<com.benjagest.ui.model.Aeat390Data> tk = new Task<>() {
                @Override protected com.benjagest.ui.model.Aeat390Data call() throws Exception {
                    return altaApiClient.preview390(existing.periodYear());
                }
            };
            tk.setOnSucceeded(ev -> {
                var nd = tk.getValue();
                bd4.setText(nd.baseDev4); bd10.setText(nd.baseDev10); bd21.setText(nd.baseDev21);
                bs4.setText(nd.baseDed4); bs10.setText(nd.baseDed10); bs21.setText(nd.baseDed21);
                recompute.run();
            });
            tk.setOnFailed(ev -> showError(t("tax.editor.fail.title"), t("tax.editor.fail.body")));
            start(tk, "aeat390-recalc");
        });
        // MOD-PREFILL: auto-rellenar al abrir si el filing está vacío.
        if (existing.dataJson() == null || existing.dataJson().isBlank()) recalcBtn.fire();

        GridPane g = new GridPane();
        g.setHgap(12); g.setVgap(8); g.setPadding(new Insets(12));
        int r = 0;
        g.add(label(t("aeat390.devengado"), "settings-section-title"), 0, r++, 3, 1);
        g.add(new Label("4%"), 0, r); g.add(bd4, 1, r++);
        g.add(new Label("10%"), 0, r); g.add(bd10, 1, r++);
        g.add(new Label("21%"), 0, r); g.add(bd21, 1, r++);
        g.add(new Label(t("aeat390.cuota_dev")), 0, r); g.add(cuotaDev, 1, r++);
        g.add(label(t("aeat390.deducible"), "settings-section-title"), 0, r++, 3, 1);
        g.add(new Label("4%"), 0, r); g.add(bs4, 1, r++);
        g.add(new Label("10%"), 0, r); g.add(bs10, 1, r++);
        g.add(new Label("21%"), 0, r); g.add(bs21, 1, r++);
        g.add(new Label(t("aeat390.cuota_ded")), 0, r); g.add(cuotaDed, 1, r++);
        g.add(label(t("aeat390.other"), "settings-section-title"), 0, r++, 3, 1);
        g.add(new Label(t("aeat390.exentas")), 0, r); g.add(exentas, 1, r++);
        g.add(new Label(t("aeat390.intracom")), 0, r); g.add(intracom, 1, r++);
        g.add(new Label(t("aeat390.compensaciones")), 0, r); g.add(compensaciones, 1, r++);
        g.add(new Separator(), 0, r++, 3, 1);
        g.add(volumen, 0, r++, 3, 1);
        g.add(resultado, 0, r++, 3, 1);
        g.add(resultadoFinal, 0, r++, 3, 1);
        g.add(new Separator(), 0, r++, 3, 1);
        g.add(new Label(t("tax.editor.status")), 0, r); g.add(statusCombo, 1, r++);
        g.add(new Label(t("tax.editor.csv")), 0, r); g.add(csvField, 1, r++);

        Label hint = new Label(t("aeat390.hint"));
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");
        HBox tools = new HBox(8, recalcBtn);
        VBox box = new VBox(10, hint, tools, g);
        box.setPrefWidth(560);
        recompute.run();
        installDialog(dialog, scroll(box));
        dialog.setResizable(true);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            java.math.BigDecimal cd = pct390(bd4, 4).add(pct390(bd10, 10)).add(pct390(bd21, 21));
            java.math.BigDecimal cs = pct390(bs4, 4).add(pct390(bs10, 10)).add(pct390(bs21, 21));
            java.math.BigDecimal res = cd.subtract(cs);
            java.math.BigDecimal vol = dec347(bd4.getText()).add(dec347(bd10.getText())).add(dec347(bd21.getText()))
                    .add(dec347(exentas.getText())).add(dec347(intracom.getText()));
            java.math.BigDecimal resFinal = res.subtract(dec347(compensaciones.getText()));
            String json = "{\"year\":" + existing.periodYear()
                    + ",\"baseDev4\":" + dec347(bd4.getText()).toPlainString()
                    + ",\"baseDev10\":" + dec347(bd10.getText()).toPlainString()
                    + ",\"baseDev21\":" + dec347(bd21.getText()).toPlainString()
                    + ",\"baseDed4\":" + dec347(bs4.getText()).toPlainString()
                    + ",\"baseDed10\":" + dec347(bs10.getText()).toPlainString()
                    + ",\"baseDed21\":" + dec347(bs21.getText()).toPlainString()
                    + ",\"exentas\":" + dec347(exentas.getText()).toPlainString()
                    + ",\"intracom\":" + dec347(intracom.getText()).toPlainString()
                    + ",\"compensaciones\":" + dec347(compensaciones.getText()).toPlainString()
                    + ",\"cuotaDevengada\":" + cd.toPlainString()
                    + ",\"cuotaDeducible\":" + cs.toPlainString()
                    + ",\"resultado\":" + res.toPlainString()
                    + ",\"volumen\":" + vol.toPlainString()
                    + ",\"resultadoFinal\":" + resFinal.toPlainString() + "}";
            saveFiling(existing, statusCombo.getValue(), json,
                    resFinal.setScale(2, java.math.RoundingMode.HALF_UP),
                    csvField.getText(), existing.notes(), java.util.List.of());
        });
    }

    /**
     * AEAT-ED-3 — Editor específico y editable del modelo 190 (retenciones IRPF).
     * Tabla editable de perceptores (clave A trabajo / G profesionales, NIF, nombre,
     * retribuciones, retención) + totales + recalcular desde facturas/nóminas.
     */
    private void show190Editor(com.benjagest.ui.model.TaxFilingEntry existing) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle("Modelo 190 — " + formatPeriod(existing));
        ButtonType saveBt = new ButtonType(t("tax.editor.save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        javafx.collections.ObservableList<com.benjagest.ui.model.Aeat190Row> rows =
                FXCollections.observableArrayList(altaApiClient.parse190(existing.dataJson()));

        TableView<com.benjagest.ui.model.Aeat190Row> table = new TableView<>(rows);
        table.setEditable(true);
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("aeat190.placeholder")));
        table.setPrefHeight(320);

        Label totalsLabel = new Label();
        totalsLabel.getStyleClass().add("settings-section-title");
        Runnable recompute = () -> {
            java.math.BigDecimal b = java.math.BigDecimal.ZERO, ret = java.math.BigDecimal.ZERO;
            for (var r : rows) { b = b.add(dec347(r.base)); ret = ret.add(dec347(r.retencion)); }
            totalsLabel.setText(t("aeat190.totals")
                    .replace("{base}", b.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())
                    .replace("{ret}", ret.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString())
                    .replace("{n}", String.valueOf(rows.size())));
        };

        TableColumn<com.benjagest.ui.model.Aeat190Row, String> cClave = new TableColumn<>(t("aeat190.col.key"));
        cClave.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().clave));
        cClave.setCellFactory(javafx.scene.control.cell.ChoiceBoxTableCell.forTableColumn("A", "G"));
        cClave.setOnEditCommit(e -> e.getRowValue().clave = e.getNewValue());
        cClave.setPrefWidth(70);
        TableColumn<com.benjagest.ui.model.Aeat190Row, String> cNif = new TableColumn<>(t("aeat190.col.nif"));
        cNif.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().nif));
        cNif.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        cNif.setOnEditCommit(e -> e.getRowValue().nif = e.getNewValue());
        cNif.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.Aeat190Row, String> cName = new TableColumn<>(t("aeat190.col.name"));
        cName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name));
        cName.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        cName.setOnEditCommit(e -> e.getRowValue().name = e.getNewValue());
        cName.setPrefWidth(200);
        TableColumn<com.benjagest.ui.model.Aeat190Row, String> cBase = new TableColumn<>(t("aeat190.col.base"));
        cBase.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().base));
        cBase.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        cBase.setOnEditCommit(e -> { e.getRowValue().base = e.getNewValue() == null ? "0" : e.getNewValue().trim(); recompute.run(); });
        cBase.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.Aeat190Row, String> cRet = new TableColumn<>(t("aeat190.col.ret"));
        cRet.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().retencion));
        cRet.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        cRet.setOnEditCommit(e -> { e.getRowValue().retencion = e.getNewValue() == null ? "0" : e.getNewValue().trim(); recompute.run(); });
        cRet.setPrefWidth(110);
        table.getColumns().addAll(java.util.List.of(cClave, cNif, cName, cBase, cRet));

        Button addBtn = new Button(t("aeat347.add"));
        addBtn.setOnAction(e -> { rows.add(new com.benjagest.ui.model.Aeat190Row()); recompute.run(); });
        Button delBtn = new Button(t("aeat347.remove"));
        delBtn.setOnAction(e -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel != null) { rows.remove(sel); recompute.run(); }
        });
        Button recalcBtn = new Button(t("aeat190.recalc"));
        recalcBtn.setGraphic(icon("fas-sync"));
        recalcBtn.setOnAction(e -> {
            Task<java.util.List<com.benjagest.ui.model.Aeat190Row>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.Aeat190Row> call() throws Exception {
                    return altaApiClient.preview190(existing.periodYear());
                }
            };
            tk.setOnSucceeded(ev -> { rows.setAll(tk.getValue()); recompute.run(); });
            tk.setOnFailed(ev -> showError(t("tax.editor.fail.title"), t("tax.editor.fail.body")));
            start(tk, "aeat190-recalc");
        });
        // MOD-PREFILL: auto-rellenar al abrir si el filing está vacío.
        if (existing.dataJson() == null || existing.dataJson().isBlank()) recalcBtn.fire();

        ComboBox<String> statusCombo = new ComboBox<>();
        statusCombo.getItems().addAll("DRAFT", "READY", "PRESENTED", "PAID", "REJECTED", "CANCELLED");
        applyFilingStatusLabels(statusCombo);
        statusCombo.getSelectionModel().select(existing.status());
        TextField csvField = new TextField(existing.csvAeat());

        recompute.run();
        Label hint = new Label(t("aeat190.hint"));
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");
        HBox tools = new HBox(8, recalcBtn, addBtn, delBtn);
        tools.setAlignment(Pos.CENTER_LEFT);
        HBox foot = new HBox(8, new Label(t("tax.editor.status")), statusCombo,
                new Label(t("tax.editor.csv")), csvField);
        foot.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, hint, tools, totalsLabel, table, new Separator(), foot);
        VBox.setVgrow(table, Priority.ALWAYS);
        box.setPrefWidth(720);
        installDialog(dialog, box);
        dialog.setResizable(true);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            java.math.BigDecimal totBase = java.math.BigDecimal.ZERO, totRet = java.math.BigDecimal.ZERO;
            StringBuilder rowsJson = new StringBuilder("[");
            for (int i = 0; i < rows.size(); i++) {
                var r = rows.get(i);
                totBase = totBase.add(dec347(r.base));
                totRet = totRet.add(dec347(r.retencion));
                if (i > 0) rowsJson.append(",");
                rowsJson.append("{\"nif\":\"").append(jsonEsc(r.nif))
                        .append("\",\"name\":\"").append(jsonEsc(r.name))
                        .append("\",\"subclave\":\"").append("G".equalsIgnoreCase(r.clave) ? "G" : "A")
                        .append("\",\"clave\":\"").append("G".equalsIgnoreCase(r.clave) ? "G" : "A")
                        .append("\",\"base\":").append(dec347(r.base).toPlainString())
                        .append(",\"retencion\":").append(dec347(r.retencion).toPlainString())
                        .append("}");
            }
            rowsJson.append("]");
            String json = "{\"year\":" + existing.periodYear()
                    + ",\"perceptoresCount\":" + rows.size()
                    + ",\"totalBase\":" + totBase.toPlainString()
                    + ",\"totalRetenciones\":" + totRet.toPlainString()
                    + ",\"rows\":" + rowsJson + "}";
            saveFiling(existing, statusCombo.getValue(), json,
                    totRet.setScale(2, java.math.RoundingMode.HALF_UP),
                    csvField.getText(), existing.notes(), java.util.List.of());
        });
    }

    /** Cuota IVA = base × tipo% (para el 390). */
    private java.math.BigDecimal pct390(TextField baseField, int tipo) {
        return dec347(baseField.getText())
                .multiply(new java.math.BigDecimal(tipo)).divide(new java.math.BigDecimal(100));
    }

    private String eur390(java.math.BigDecimal v) {
        return v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + " €";
    }

    /** Los mismos que TaxModelRules.isPayable en el servidor. */
    private static final java.util.Set<String> PAYABLE_MODELS = java.util.Set.of(
            "303", "130", "131", "111", "115", "123", "200", "202", "100");

    private void saveFiling(com.benjagest.ui.model.TaxFilingEntry existing, String status,
                             String dataJson, java.math.BigDecimal total, String csv, String notes,
                             java.util.List<com.benjagest.ui.model.TaxModelEntry> catalog) {
        // CASILLAS-CONGELADAS (2026-07-18) — Una declaración ya PRESENTED/PAID tiene
        // las casillas CONGELADAS por ley (RD 1007/2023): el backend rechaza cualquier
        // cambio en 'data'/'total'. Pero los editores, al guardar, RECONSTRUYEN el JSON
        // de casillas desde los campos, y ese re-encode difiere en formato/redondeo del
        // guardado (el 303 recalcula 27/45/46 con HALF_UP). El backend comparaba el JSON
        // como TEXTO y lo tomaba por "casillas modificadas" → CONFLICT → la UI mostraba
        // "revisa los datos". Por eso el 303 no pasaba de PRESENTADO a PAGADO (el 130
        // coincidía por suerte). Si ya está congelada, mandamos SOLO el cambio de estado
        // (+ csv/notas): sin data/total no se dispara el guard y la transición pasa.
        boolean frozen = "PRESENTED".equals(existing.status()) || "PAID".equals(existing.status());
        final String dataToSend = frozen ? null : dataJson;
        final java.math.BigDecimal totalToSend = frozen ? null : total;
        // CAL-PAGO — Marcar "Pagado" desde aquí también pide la fecha: se guarda como
        // presentada y el pago lo registra su ventana. Si no, el asiento saldría con
        // la fecha de hoy.
        java.math.BigDecimal toPay = frozen ? existing.totalAmount() : total;
        final boolean askPayment = "PAID".equals(status) && !"PAID".equals(existing.status())
                && PAYABLE_MODELS.contains(existing.taxModelCode())
                && toPay != null && toPay.signum() > 0;
        final String statusToSend = askPayment ? "PRESENTED" : status;
        Task<com.benjagest.ui.model.TaxFilingEntry> task = new Task<>() {
            @Override
            protected com.benjagest.ui.model.TaxFilingEntry call() throws Exception {
                return altaApiClient.updateFiling(existing.id(), existing.taxModelCode(),
                        existing.periodYear(), existing.periodQuarter(), existing.periodMonth(),
                        statusToSend, dataToSend, totalToSend,
                        blankToNullOrSelf(csv),
                        blankToNullOrSelf(notes));
            }
        };
        task.setOnSucceeded(ev -> {
            // Presentar o pagar crea asientos: el Diario tiene que verlos.
            RefreshBus.emit(RefreshBus.TOPIC_AEAT_MODELS, RefreshBus.TOPIC_JOURNAL);
            onReload.run();
            if (askPayment) showPayDialog(task.getValue());
        });
        task.setOnFailed(ev -> showError(t("tax.editor.fail.title"), t("tax.editor.fail.body")));
        start(task, "tax-filing-save");
    }

    private java.math.BigDecimal parseDec(String s) {
        if (s == null || s.isBlank()) return null;
        try { return new java.math.BigDecimal(s.trim().replace(",", ".")); }
        catch (NumberFormatException ex) { return null; }
    }

    /** Vacío, no numérico, o numéricamente cero. */
    private boolean isBlankOrZero(String s) {
        java.math.BigDecimal d = parseDec(s);
        return d == null || d.signum() == 0;
    }

    private java.math.BigDecimal sum(String... values) {
        java.math.BigDecimal acc = java.math.BigDecimal.ZERO;
        for (String v : values) {
            java.math.BigDecimal d = parseDec(v);
            if (d != null) acc = acc.add(d);
        }
        return acc;
    }

    /** base × tipo, redondeado a 2 decimales (cuota de IVA). "0" si la base no parsea. */
    private String mulStr(String base, String rate) {
        java.math.BigDecimal b = parseDec(base);
        if (b == null) return "0";
        return b.multiply(new java.math.BigDecimal(rate))
                .setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
    }

    /**
     * Mini-parser: convierte el JSON crudo de `data` en un Map<String,String>
     * para poblar las casillas del editor. No es un parser real — asume
     * un objeto plano con claves y valores string-o-number.
     */
    private java.util.Map<String, String> parseDataMap(String json) {
        java.util.Map<String, String> out = new java.util.LinkedHashMap<>();
        if (json == null || json.isBlank()) return out;
        var p = java.util.regex.Pattern.compile("\"([^\"]+)\"\\s*:\\s*(?:\"([^\"]*)\"|(-?\\d+(?:\\.\\d+)?))");
        var m = p.matcher(json);
        while (m.find()) {
            String key = m.group(1);
            String val = m.group(2) != null ? m.group(2) : m.group(3);
            out.put(key, val);
        }
        return out;
    }

    private String encodeDataMap(java.util.Map<String, String> data) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (var e : data.entrySet()) {
            if (!first) sb.append(",");
            sb.append("\"").append(e.getKey()).append("\":\"")
                    .append(e.getValue() == null ? "" : e.getValue().replace("\"", "\\\""))
                    .append("\"");
            first = false;
        }
        sb.append("}");
        return sb.toString();
    }

    // ================================================================
    //  L3-4 — Tab CALENDARIO LABORAL (festivos nacionales + autonómicos)
    // ================================================================

    /**
     * Construye la pestaña Calendario laboral del módulo Labor. Layout:
     * <ul>
     *   <li>Botón "Crear calendario 2026" arriba (bootstrap rápido).</li>
     *   <li>Tabla de calendarios existentes (años, CCAA, activo).</li>
     *   <li>Tabla de festivos del calendario seleccionado abajo.</li>
     *   <li>Botones añadir/eliminar festivo, eliminar calendario.</li>
     * </ul>
     */
}
