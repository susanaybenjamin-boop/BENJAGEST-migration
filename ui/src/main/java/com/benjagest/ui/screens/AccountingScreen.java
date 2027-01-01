package com.benjagest.ui.screens;

import com.benjagest.ui.model.AccountingModels;
import com.benjagest.ui.model.AccountingModels.AccountSummary;
import com.benjagest.ui.model.AccountingModels.DiaryEntry;
import com.benjagest.ui.model.AccountingModels.JournalEntryDetail;
import com.benjagest.ui.model.AccountingModels.JournalLine;
import com.benjagest.ui.model.AccountingModels.LearningRule;
import com.benjagest.ui.model.AccountingModels.RecurringTask;
import com.benjagest.ui.model.FiscalYearCloseEntry;
import com.benjagest.ui.model.RegularizationPreviewEntry;
import com.benjagest.ui.service.AccountingApiClient;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Function;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Alert.AlertType;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Separator;
import javafx.scene.control.Tab;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.ComboBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * Pantalla del módulo Contabilidad para asesoría.
 *
 * <p>Tabs:
 * <ul>
 *   <li><b>Por validar</b> — asientos {@code auto_proposed=TRUE AND status='DRAFT'}.
 *       Muestra el chip de confianza, abre el editor para revisar/corregir
 *       y permite validar (POSTED) o reescribir cuentas.</li>
 *   <li><b>Diario</b> — Libro Diario por rango de fechas con filtros de
 *       status y sourceType. Doble-click abre el asiento.</li>
 *   <li><b>Asientos manuales</b> — botón para crear un asiento desde cero
 *       y editor con tabla de líneas + balance en vivo.</li>
 *   <li><b>Reglas aprendidas</b> — listado de reglas con su confianza,
 *       activar/desactivar/borrar.</li>
 *   <li><b>Recurrentes</b> — tareas recurrentes con run-now y desactivar.</li>
 * </ul>
 *
 * <p>Diseñada como clase autocontenida — {@link BenjagestUiApplication}
 * solo necesita un método {@code showAccounting(StackPane)} que crea una
 * instancia y la pega en el viewport. Todas las llamadas API son async
 * en un hilo de fondo; cada {@code Task} actualiza el JavaFX thread via
 * {@code Platform.runLater}.
 */
public class AccountingScreen {

    private final AccountingApiClient api;
    private final Function<String, String> tt;
    /**
     * PAGO-2 — Navegación del shell. Esta pantalla no se extrajo con
     * {@code ScreenBase}/{@code Router}, así que se le inyecta aparte para que
     * los KPIs del cuadro de mando puedan llevar a su detalle. Si es null (uso
     * en pruebas), las tarjetas simplemente no navegan.
     */
    private com.benjagest.ui.support.Router router;

    public AccountingScreen(AccountingApiClient api) {
        this(api, key -> key);
    }

    public AccountingScreen(AccountingApiClient api, Function<String, String> translator) {
        this.api = api;
        this.tt = translator;
    }

    /** PAGO-2 — Inyecta la navegación del shell (opcional). */
    public AccountingScreen withRouter(com.benjagest.ui.support.Router router) {
        this.router = router;
        return this;
    }

    /** Devuelve el nodo raíz para encajar en el viewport. */
    public Node buildView() {
        TabPane tabs = new TabPane();
        this.accountingTabs = tabs;
        // DUP-SCAN (Benjamin 2026-07-10): al entrar en Contabilidad, barrido
        // de gastos duplicados YA validados (red por si alguno se coló antes
        // del chequeo al validar). Aviso con opción de eliminar el que no
        // esté en una declaración presentada.
        scanForDuplicateExpenses();
        // Las tablas de esta pantalla no añadían la clase "data-table", así que
        // sus cabeceras heredaban el texto claro del tema sobre fondo claro →
        // ilegibles (bug Benjamin 2026-06-23). Marcando el contenedor con
        // "data-table", los selectores descendentes `.data-table .column-header…`
        // del app.css estilan TODAS las tablas de todos los tabs de una vez
        // (cabecera azul oscuro + texto blanco), como el resto de la app. No
        // afecta a las pestañas: esas reglas solo tocan internos de TableView.
        tabs.getStyleClass().add("data-table");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        // Slice 3O — Eliminado el tab "Recurrentes" de Contabilidad.
        // Las plantillas recurrentes viven en su sitio natural:
        //   - Ventas recurrentes → sub-tab de Facturación
        //   - Gastos recurrentes (con factura o sin) → sub-tab de
        //     Compras y Gastos
        // El asesor accede ahí, no desde Contabilidad. Mantener ambas
        // entradas duplicaba la funcionalidad y confundía.
        pendingTab = new Tab(tt.apply("accounting.tab.pending"), buildPendingTab());
        tabs.getTabs().addAll(
                pendingTab,
                new Tab(tt.apply("accounting.tab.diary"), buildDiaryTab()),
                new Tab(tt.apply("accounting.tab.manual"), buildManualTab()),
                // REPORTS-UI — informes contables (backend ya existía; faltaba UI).
                new Tab(tt.apply("accounting.tab.ledger"), buildLedgerTab()),
                new Tab(tt.apply("accounting.tab.trial_balance"), buildTrialBalanceTab()),
                new Tab(tt.apply("accounting.tab.balance_sheet"), buildBalanceSheetTab()),
                new Tab(tt.apply("accounting.tab.pyg"), buildPygTab()),
                // FIN-1 — cuadro de mando financiero del cliente.
                new Tab(tt.apply("accounting.tab.dashboard"), buildFinancialsTab()),
                new Tab(tt.apply("accounting.tab.ecpn"), buildEcpnTab()),
                new Tab(tt.apply("accounting.tab.rules"), buildRulesTab()),
                // ACC-TEMPLATES — plantillas de asiento manual recurrente
                // (backend ya existía; faltaba la UI de gestión + aplicar).
                new Tab(tt.apply("accounting.tab.templates"), buildTemplatesTab()),
                new Tab(tt.apply("accounting.tab.year_close"), buildYearCloseTab()),
                new Tab(tt.apply("accounting.tab.exchange"), buildExportImportTab())
        );
        VBox.setVgrow(tabs, Priority.ALWAYS);
        VBox root = new VBox(tabs);
        root.setPadding(new Insets(8));
        VBox.setVgrow(tabs, Priority.ALWAYS);

        // Auto-refresh de Por validar, Diario y Cuadro de mando cuando alguien
        // emita JOURNAL (validar asiento, aceptar, batch, reclasificar,
        // borrar gasto/venta, aplicar plantilla…). Así el aviso del cuadro de
        // mando ("X por validar") desaparece solo al validar, sin que el
        // usuario tenga que pulsar Refrescar. Auto-baja al desmontar.
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                () -> { loadPending(); loadDiary(); reloadFinancialsIfReady(); }, root);
        // También refrescar reglas y recurrentes con sus topics.
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_RULES,
                this::loadRules, root);
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_RECURRING,
                this::loadRecurring, root);
        return root;
    }

    // ====================================================================
    //  Tab: Por validar
    // ====================================================================

    private TableView<DiaryEntry> pendingTable;
    private TabPane accountingTabs;
    /** DIA-IMP - filtro por importe del Diario. */
    private TextField diaryAmount;
    private Tab pendingTab;

    /** Selecciona la pestaña "Por validar" y recarga su contenido. */
    private void goToPendingTab() {
        if (accountingTabs != null && pendingTab != null) {
            accountingTabs.getSelectionModel().select(pendingTab);
            loadPending();
        }
    }

    private Node buildPendingTab() {
        pendingTable = createDiaryTable(true);
        // Multiselección: el asesor marca varios DRAFT y los valida en lote.
        pendingTable.getSelectionModel().setSelectionMode(
                javafx.scene.control.SelectionMode.MULTIPLE);

        Button refresh = new Button(tt.apply("accounting.action.refresh"));
        refresh.setOnAction(e -> loadPending());

        Button validate = new Button(tt.apply("accounting.action.validate"));
        validate.setOnAction(e -> {
            DiaryEntry sel = pendingTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            openEntryEditor(sel.id());
        });

        // Multivalidación: cuando hay más de un seleccionado, valida
        // todos los DRAFT seleccionados en una sola llamada al backend.
        Button validateBatch = new Button(tt.apply("accounting.action.validate_batch"));
        validateBatch.setOnAction(e -> validateSelectedBatch());

        Button accept = new Button(tt.apply("accounting.action.accept"));
        accept.setOnAction(e -> {
            DiaryEntry sel = pendingTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            async(() -> {
                api.acceptEntry(sel.id(), List.of());
                api.postEntry(sel.id());
                return null;
            }, ok -> com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL),
               err -> {
                   // DUP-VALIDAR: el backend detectó un posible gasto duplicado
                   // (mismo proveedor + nº/fecha + base + total). El usuario
                   // decide: eliminar el duplicado o validar igualmente.
                   if (!handleDuplicateExpense(err, sel.id())) {
                       showError(tt.apply("accounting.error.accept"), err);
                   }
               });
        });

        // DUP-DESCARTAR (2026-07-18, pedido Benjamin) — Botón "Descartar" en Por
        // validar: cuando confirmas que un borrador es duplicado (o no lo quieres),
        // lo anulas (VOIDED) directamente, sin depender del aviso emergente que
        // desaparecía al cerrarlo. Sale de "Por validar" y refresca solo. Nota: si
        // es una factura de COMPRA duplicada, la factura se elimina en Compras (o
        // con el aviso "Eliminar"); esto descarta el ASIENTO borrador.
        Button discard = new Button(tt.apply("accounting.action.discard"));
        discard.setOnAction(e -> {
            DiaryEntry sel = pendingTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            Alert confirm = new Alert(AlertType.CONFIRMATION,
                    tt.apply("accounting.confirm.discard"),
                    ButtonType.YES, ButtonType.NO);
            confirm.setHeaderText(tt.apply("accounting.action.discard"));
            confirm.showAndWait().ifPresent(bt -> {
                if (bt != ButtonType.YES) return;
                async(() -> {
                    api.voidEntry(sel.id(), tt.apply("accounting.discard.reason"));
                    return null;
                }, ok -> com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL),
                   err -> showError(tt.apply("accounting.action.discard"), err));
            });
        });

        // Botón "Regenerar asientos faltantes" — recorre facturas guardadas
        // sin asiento y las pasa por el service auto-generador. Útil cuando
        // el cliente tenía facturas anteriores al PGC o sin fiscal_year.
        Button backfill = new Button(tt.apply("accounting.action.backfill"));
        backfill.setOnAction(e -> {
            // Confirmación previa para que el asesor entienda qué hace.
            Alert confirm = new Alert(AlertType.CONFIRMATION,
                    tt.apply("accounting.confirm.backfill"),
                    ButtonType.YES, ButtonType.NO);
            confirm.setHeaderText(tt.apply("accounting.action.backfill"));
            confirm.showAndWait().ifPresent(bt -> {
                if (bt != ButtonType.YES) return;
                backfill.setDisable(true);
                async(() -> api.runBackfill(),
                        result -> {
                            backfill.setDisable(false);
                            Alert info = new Alert(AlertType.INFORMATION,
                                    tt.apply("accounting.backfill.result")
                                            .replace("{p}", String.valueOf(result.purchasesPosted()))
                                            .replace("{s}", String.valueOf(result.salesPosted()))
                                            .replace("{t}", String.valueOf(result.totalPosted())));
                            info.setHeaderText(tt.apply("accounting.backfill.done"));
                            info.showAndWait();
                            com.benjagest.ui.support.RefreshBus.emit(
                                    com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                                    com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                                    com.benjagest.ui.support.RefreshBus.TOPIC_SALES);
                        },
                        err -> {
                            backfill.setDisable(false);
                            showError(tt.apply("accounting.error.backfill"), err);
                        });
            });
        });

        // Botón "Reclasificar asientos" — recorre asientos DRAFT y vuelve a
        // calcular su cuenta 6xx/7xx aplicando histórico+classifier (port
        // de revisarCuentasAsientos de CONTENDO). Solo toca cuentas
        // genéricas (600/700) — si el asesor ya editó la cuenta a algo
        // específico se respeta.
        Button reclassify = new Button(tt.apply("accounting.action.reclassify"));
        reclassify.setOnAction(e -> {
            reclassify.setDisable(true);
            async(() -> api.reclassifyDrafts(),
                    result -> {
                        reclassify.setDisable(false);
                        Alert info = new Alert(AlertType.INFORMATION,
                                tt.apply("accounting.reclassify.result")
                                        .replace("{n}", String.valueOf(result.linesUpdated()))
                                        .replace("{t}", String.valueOf(result.entriesScanned())));
                        info.setHeaderText(tt.apply("accounting.reclassify.done"));
                        info.showAndWait();
                        com.benjagest.ui.support.RefreshBus.emit(
                                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                    },
                    err -> {
                        reclassify.setDisable(false);
                        showError(tt.apply("accounting.error.reclassify"), err);
                    });
        });

        Label hint = new Label(tt.apply("accounting.pending.hint"));
        hint.setStyle("-fx-text-fill: #6e6e6e;");

        // 6 botones: el HBox los encogía cortando el texto. actionFlow (FlowPane)
        // los envuelve manteniendo el texto entero (se pierde el espaciador que
        // empujaba reclasificar/backfill a la derecha; el envoltorio lo compensa).
        javafx.scene.layout.FlowPane actions = com.benjagest.ui.support.UiBuilders.actionFlow(
                refresh, validate, accept, validateBatch, discard, reclassify, backfill);

        // validate y accept solo cuando hay 1; validateBatch cuando hay >=1
        // DRAFT seleccionado.
        pendingTable.getSelectionModel().getSelectedItems().addListener(
                (javafx.collections.ListChangeListener<DiaryEntry>) ch -> {
            var sel = pendingTable.getSelectionModel().getSelectedItems();
            boolean exactlyOne = sel.size() == 1;
            validate.setDisable(!exactlyOne);
            accept.setDisable(!exactlyOne);
            boolean anyDraft = sel.stream().anyMatch(
                    en -> en != null && "DRAFT".equalsIgnoreCase(en.status()));
            validateBatch.setDisable(!anyDraft);
            // Descartar: exactamente 1 y en DRAFT (un POSTED se anula por otra vía).
            boolean oneDraft = exactlyOne && sel.get(0) != null
                    && "DRAFT".equalsIgnoreCase(sel.get(0).status());
            discard.setDisable(!oneDraft);
        });
        validate.setDisable(true);
        accept.setDisable(true);
        validateBatch.setDisable(true);
        discard.setDisable(true);

        VBox box = new VBox(8, hint, actions, pendingTable);
        VBox.setVgrow(pendingTable, Priority.ALWAYS);
        box.setPadding(new Insets(8));
        loadPending();
        return box;
    }

    /**
     * Valida en lote los asientos DRAFT seleccionados en la tabla.
     * Diálogo de confirmación con count → endpoint batch del backend →
     * resumen y refresh. Pieza clave del flujo asesor "auto-propuesta
     * → revisar lote → validar todos los buenos a la vez".
     */
    private void validateSelectedBatch() {
        var sel = pendingTable.getSelectionModel().getSelectedItems();
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (var e : sel) {
            if (e != null && "DRAFT".equalsIgnoreCase(e.status())) ids.add(e.id());
        }
        if (ids.isEmpty()) return;
        Alert confirm = new Alert(AlertType.CONFIRMATION,
                tt.apply("accounting.confirm.validate_batch")
                        .replace("{n}", String.valueOf(ids.size())),
                ButtonType.YES, ButtonType.NO);
        confirm.setHeaderText(tt.apply("accounting.action.validate_batch"));
        confirm.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.YES) return;
            async(() -> api.postBatchEntries(ids), result -> {
                Alert info = new Alert(AlertType.INFORMATION,
                        tt.apply("accounting.validate_batch.result")
                                .replace("{p}", String.valueOf(result.posted()))
                                .replace("{s}", String.valueOf(result.skipped()))
                                .replace("{e}", String.valueOf(result.errors())));
                info.setHeaderText(tt.apply("accounting.action.validate_batch"));
                info.showAndWait();
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
            }, err -> showError(tt.apply("accounting.error.validate_batch"), err));
        });
    }

    private void loadPending() {
        async(() -> api.diary(null, null, "DRAFT", null, 200), rows -> {
            List<DiaryEntry> auto = new ArrayList<>();
            for (DiaryEntry e : rows) {
                if (e.autoProposed()) auto.add(e);
            }
            pendingTable.setItems(FXCollections.observableArrayList(auto));
        }, err -> logSilent("pending", err));
    }

    // ====================================================================
    //  Tab: Diario
    // ====================================================================

    private TableView<DiaryEntry> diaryTable;
    private DatePicker fromPicker;
    private DatePicker toPicker;
    private ComboBox<String> statusFilter;
    private ComboBox<String> sourceFilter;

    /** Caché del listado completo del Diario para filtrar client-side por texto. */
    private final javafx.collections.ObservableList<DiaryEntry> diaryAll =
            FXCollections.observableArrayList();
    private TextField diarySearch;

    private Node buildDiaryTab() {
        diaryTable = createDiaryTable(false);

        fromPicker = new DatePicker(LocalDate.now().withDayOfYear(1));
        // El Libro Diario se ve por EJERCICIO completo: hasta el 31/12 del año,
        // no hasta "hoy". Si no, los asientos con fecha futura dentro del año (p.
        // ej. el DEVENGO de la nómina del mes, datado a fin de mes) no aparecían
        // aunque estuvieran validados. Bug reportado por Benjamin 2026-06-17.
        toPicker = new DatePicker(LocalDate.now().withMonth(12).withDayOfMonth(31));
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(fromPicker);
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(toPicker);
        statusFilter = new ComboBox<>(FXCollections.observableArrayList(
                "", "DRAFT", "POSTED", "VOIDED"));
        statusFilter.setValue("POSTED");
        installStatusCellFactory(statusFilter);
        // Slice 3U — el filtro Origen se simplifica conceptualmente:
        // "Venta" engloba SALES_INVOICE + SALES_PDF_IMPORT (todas las
        // ventas centralizadas — vengan de factura validada o de PDF
        // importado por el asesor). "Compra" engloba PURCHASE_INVOICE
        // (los recurrentes contables RECURRING_ACCOUNTING se filtran
        // aparte para distinguirlos del flujo normal).
        // Slice 3X — Filtro Origen UNIFICADO: las recurrentes ahora
        // se guardan con source_type SALES_INVOICE/PURCHASE_INVOICE
        // (en vez del antiguo RECURRING_ACCOUNTING) y marcan "(recurrente)"
        // en el concepto. Así el asesor solo tiene 2 estados para
        // facturas: Venta y Gasto. La opción RECURRING_TASK queda
        // para distinguir asientos creados explícitamente como
        // plantillas JOURNAL_ENTRY (sin metadata fiscal).
        // Lista COMPLETA de orígenes (todos los source_type que el backend
        // puede escribir en journal_entries y que tienen clave i18n). Si se
        // añade un source_type nuevo, añadirlo también aquí (y su clave ES+EN).
        sourceFilter = new ComboBox<>(FXCollections.observableArrayList(
                "", "MANUAL", "MANUAL_REVERSAL",
                "SALES_INVOICE", "SALES_PDF_IMPORT", "PURCHASE_INVOICE",
                "BANK_MOVEMENT", "DUE_DATE_PAYMENT",
                "PAYSLIP_ACCRUAL", "PAYSLIP_PAYMENT",
                "PAYSLIP_EXTRA_PROVISION", "PAYSLIP_EXTRA_PAYMENT",
                "SS_PAYMENT",
                "LOAN_INSTALLMENT",
                "ASSET_ACQUISITION", "ASSET_DEPRECIATION", "ASSET_DISPOSAL",
                "YEAR_CLOSE_REGULARIZATION", "YEAR_CLOSE_CLOSING", "YEAR_CLOSE_OPENING",
                "TAX_LIQUIDATION", "TAX_PAYMENT",
                "RECURRING_TASK", "RECURRING_ACCOUNTING", "HISTORICAL_IMPORT",
                "COMPENSATION", "COMPENSATION_REVERSAL"));
        installSourceCellFactory(sourceFilter);

        // Búsqueda libre — filtra por texto que aparezca en concepto, nº
        // de asiento o (cuando se cargue el detalle) cuenta/tercero.
        diarySearch = new TextField();
        diarySearch.setPromptText(tt.apply("accounting.filter.search_prompt"));
        diarySearch.setPrefColumnCount(20);
        diarySearch.textProperty().addListener((o, a, b) -> applyDiarySearch());

        // DIA-IMP (2026-09-05, peticion Benjamin) - filtro por IMPORTE. Caso real:
        // ve una cifra en Sumas y saldos o en el Balance y quiere saber de que
        // asiento sale; por texto no hay manera si no recuerda el concepto.
        // Acepta "1.724,25", "1724.25" o "1724" (solo la parte entera).
        diaryAmount = new TextField();
        diaryAmount.setPromptText(tt.apply("accounting.filter.amount_prompt"));
        diaryAmount.setPrefColumnCount(9);
        diaryAmount.textProperty().addListener((o, a, b) -> applyDiarySearch());

        Button reload = new Button(tt.apply("accounting.action.refresh"));
        reload.setOnAction(e -> loadDiary());

        HBox filters = new HBox(8,
                new Label(tt.apply("accounting.filter.from")), fromPicker,
                new Label(tt.apply("accounting.filter.to")), toPicker,
                new Label(tt.apply("accounting.filter.status")), statusFilter,
                new Label(tt.apply("accounting.filter.source")), sourceFilter,
                new Label(tt.apply("accounting.filter.search")), diarySearch,
                new Label(tt.apply("accounting.filter.amount")), diaryAmount,
                reload);
        filters.setAlignment(Pos.CENTER_LEFT);

        // ASI-2 (2026-07-15) — "Anular" en el Diario. El backend ya sabía
        // hacerlo (voidEntry: VOID del original + contraasiento) y el cliente
        // AccountingApiClient.voidEntry existía, pero NO tenía ningún caller:
        // era código muerto. Sin este botón un asiento POSTED equivocado (p.ej.
        // un manual duplicado) era imposible de corregir desde la app. Bug
        // reportado por Benjamin 2026-07-15.
        //
        // Se llama "Anular" y no "Eliminar" a propósito: un asiento validado NO
        // se borra nunca (RD 1007/2023 + criterio contable). Se anula con un
        // asiento de signo opuesto y ambos quedan visibles en el Diario.
        Button voidBtn = new Button(tt.apply("accounting.action.void"));
        voidBtn.setOnAction(e -> voidSelectedDiaryEntry());
        voidBtn.setDisable(true);

        // ASI-4 — corregir SOLO la cuenta sin tener que anular y reescribir el
        // asiento entero a mano. Caso de Benjamin: venta en la 700 que era 705.
        Button reclassBtn = new Button(tt.apply("accounting.action.reclassify_account"));
        reclassBtn.setOnAction(e -> reclassifySelectedDiaryEntry());
        reclassBtn.setDisable(true);

        Label voidHint = new Label(tt.apply("accounting.diary.void_hint"));
        voidHint.setStyle("-fx-text-fill: #6e6e6e;");
        voidHint.setWrapText(true);

        // Ambas acciones: UN asiento POSTED. Un DRAFT no se anula (se edita o se
        // borra) y un VOIDED ya lo está.
        diaryTable.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            boolean posted = b != null && "POSTED".equalsIgnoreCase(b.status());
            voidBtn.setDisable(!posted);
            reclassBtn.setDisable(!posted);
        });

        HBox actions = new HBox(8, voidBtn, reclassBtn, voidHint);
        actions.setAlignment(Pos.CENTER_LEFT);

        diaryTable.setRowFactory(tv -> {
            javafx.scene.control.TableRow<DiaryEntry> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && row.getItem() != null) {
                    openEntryEditor(row.getItem().id());
                }
            });
            return row;
        });

        // Slice 3V — acciones ENCIMA del listado, nunca debajo.
        VBox box = new VBox(8, filters, actions, diaryTable);
        VBox.setVgrow(diaryTable, Priority.ALWAYS);
        box.setPadding(new Insets(8));

        // Auto-refresh: el Diario se repinta solo cuando alguien valida,
        // anula o reclasifica un asiento (aquí o desde otra pantalla).
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                this::loadDiary, diaryTable);

        loadDiary();
        return box;
    }

    /**
     * ASI-2 — Anula el asiento POSTED seleccionado con un contraasiento.
     *
     * <p>El motivo es obligatorio: acaba en el concepto del contraasiento
     * ("Anulación asiento 12 — duplicado") y es lo único que le explica a un
     * inspector, o a Benjamin dentro de seis meses, por qué existe ese par de
     * asientos. El backend lo acepta vacío; aquí no.
     */
    private void voidSelectedDiaryEntry() {
        DiaryEntry sel = diaryTable.getSelectionModel().getSelectedItem();
        if (sel == null || !"POSTED".equalsIgnoreCase(sel.status())) return;

        TextInputDialog dlg = new TextInputDialog();
        dlg.setTitle(tt.apply("accounting.action.void"));
        dlg.setHeaderText(tt.apply("accounting.void.header")
                .replace("{n}", String.valueOf(sel.entryNumber()))
                .replace("{c}", sel.concept() == null ? "" : sel.concept()));
        dlg.setContentText(tt.apply("accounting.void.reason"));
        dlg.getDialogPane().setPrefWidth(560);

        // Sin motivo no se puede aceptar.
        Node okBtn = dlg.getDialogPane().lookupButton(ButtonType.OK);
        okBtn.setDisable(true);
        dlg.getEditor().textProperty().addListener((o, a, b) ->
                okBtn.setDisable(b == null || b.isBlank()));

        dlg.showAndWait().ifPresent(reason -> {
            if (reason == null || reason.isBlank()) return;
            async(() -> { api.voidEntry(sel.id(), reason.trim()); return null; },
                    ok -> {
                        showInfo(tt.apply("accounting.action.void"),
                                tt.apply("accounting.void.done"));
                        com.benjagest.ui.support.RefreshBus.emit(
                                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                    },
                    err -> showError(tt.apply("accounting.error.void"), err));
        });
    }

    /**
     * ASI-4 — Reclasifica la cuenta de una línea de un asiento validado.
     *
     * <p>Carga el detalle (necesitamos las líneas) y el catálogo de cuentas en
     * paralelo, y pinta un diálogo: elige línea → elige cuenta nueva → motivo →
     * opcionalmente "recordar para este cliente". El backend anula el original
     * y crea el correcto; aquí no se decide nada de eso.
     */
    private void reclassifySelectedDiaryEntry() {
        DiaryEntry sel = diaryTable.getSelectionModel().getSelectedItem();
        if (sel == null || !"POSTED".equalsIgnoreCase(sel.status())) return;

        async(() -> api.getEntry(sel.id()), detail -> {
            if (detail == null || detail.lines() == null || detail.lines().isEmpty()) {
                showError(tt.apply("accounting.error.reclassify_account"),
                        tt.apply("accounting.reclassify.no_lines"));
                return;
            }
            async(() -> api.listAccounts(null),
                    accounts -> showReclassifyDialog(detail, accounts),
                    err -> showError(tt.apply("accounting.error.reclassify_account"), err));
        }, err -> showError(tt.apply("accounting.error.reclassify_account"), err));
    }

    private void showReclassifyDialog(JournalEntryDetail detail, List<AccountSummary> accounts) {
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setTitle(tt.apply("accounting.action.reclassify_account"));
        dlg.setHeaderText(tt.apply("accounting.reclassify.header")
                .replace("{n}", String.valueOf(detail.entryNumber())));
        dlg.getDialogPane().setPrefSize(660, 380);
        dlg.setResizable(true);

        ComboBox<JournalLine> lineBox = new ComboBox<>(
                FXCollections.observableArrayList(detail.lines()));
        lineBox.setPrefWidth(600);
        javafx.util.StringConverter<JournalLine> lineFmt = new javafx.util.StringConverter<>() {
            @Override public String toString(JournalLine l) {
                if (l == null) return "";
                String importe = (l.debit() != null && l.debit().signum() > 0)
                        ? tt.apply("accounting.col.debit") + " " + l.debit()
                        : tt.apply("accounting.col.credit") + " " + l.credit();
                return l.accountCode() + " " + l.accountName() + "  —  " + importe;
            }
            @Override public JournalLine fromString(String s) { return null; }
        };
        lineBox.setConverter(lineFmt);
        lineBox.getSelectionModel().selectFirst();

        ComboBox<AccountSummary> accountBox = new ComboBox<>(
                FXCollections.observableArrayList(accounts));
        accountBox.setPrefWidth(600);
        javafx.util.StringConverter<AccountSummary> accFmt = new javafx.util.StringConverter<>() {
            @Override public String toString(AccountSummary a) {
                return a == null ? "" : a.code() + " " + a.name();
            }
            @Override public AccountSummary fromString(String s) { return null; }
        };
        accountBox.setConverter(accFmt);

        TextField reason = new TextField();
        reason.setPromptText(tt.apply("accounting.void.reason"));

        CheckBox saveRule = new CheckBox(tt.apply("accounting.reclassify.save_rule"));
        Label saveRuleHint = new Label(tt.apply("accounting.reclassify.save_rule_hint"));
        saveRuleHint.setStyle("-fx-text-fill: #6e6e6e;");
        saveRuleHint.setWrapText(true);

        Label note = new Label(tt.apply("accounting.reclassify.note"));
        note.setWrapText(true);
        note.setStyle("-fx-background-color: #e7f1ff; -fx-padding: 6 10; "
                + "-fx-background-radius: 4; -fx-text-fill: #084298;");

        VBox box = new VBox(8, note,
                new Label(tt.apply("accounting.reclassify.line")), lineBox,
                new Label(tt.apply("accounting.reclassify.new_account")), accountBox,
                new Label(tt.apply("accounting.void.reason")), reason,
                saveRule, saveRuleHint);
        box.setPadding(new Insets(10));
        dlg.getDialogPane().setContent(box);
        dlg.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);

        // Sin línea, sin cuenta destino o sin motivo no se puede aceptar.
        Node okBtn = dlg.getDialogPane().lookupButton(ButtonType.OK);
        Runnable validate = () -> okBtn.setDisable(
                lineBox.getValue() == null
                || accountBox.getValue() == null
                || reason.getText() == null || reason.getText().isBlank());
        validate.run();
        lineBox.valueProperty().addListener((o, a, b) -> validate.run());
        accountBox.valueProperty().addListener((o, a, b) -> validate.run());
        reason.textProperty().addListener((o, a, b) -> validate.run());

        dlg.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            JournalLine line = lineBox.getValue();
            AccountSummary acc = accountBox.getValue();
            if (line == null || acc == null) return;
            async(() -> {
                api.reclassifyAccount(detail.id(), line.id(), acc.id(),
                        reason.getText().trim(), saveRule.isSelected());
                return null;
            }, ok -> {
                showInfo(tt.apply("accounting.action.reclassify_account"),
                        tt.apply("accounting.reclassify.account_done")
                                .replace("{a}", acc.code() + " " + acc.name()));
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
            }, err -> showError(tt.apply("accounting.error.reclassify_account"), err));
        });
    }

    private void loadDiary() {
        LocalDate from = fromPicker.getValue();
        LocalDate to = toPicker.getValue();
        String status = empty(statusFilter.getValue()) ? null : statusFilter.getValue();
        // Slice 3U — Expandir filtros virtuales:
        // - "SALES_INVOICE" busca también SALES_PDF_IMPORT.
        //   (Las facturas importadas por PDF son ventas reales del
        //   cliente, solo cambia el origen del documento.)
        String source;
        if (empty(sourceFilter.getValue())) {
            source = null;
        } else if ("SALES_INVOICE".equals(sourceFilter.getValue())) {
            source = "SALES_INVOICE,SALES_PDF_IMPORT";
        } else {
            source = sourceFilter.getValue();
        }
        async(() -> api.diary(from, to, status, source, 500),
                rows -> {
                    diaryAll.setAll(rows);
                    applyDiarySearch();
                },
                err -> logSilent("load", err));
    }

    /** Filtro client-side por texto en concepto/nº/source. */
    private void applyDiarySearch() {
        String q = diarySearch == null || diarySearch.getText() == null
                ? "" : diarySearch.getText().trim().toLowerCase();
        BigDecimal amount = parseAmountFilter(
                diaryAmount == null ? null : diaryAmount.getText());
        if (q.isEmpty() && amount == null) {
            diaryTable.setItems(FXCollections.observableArrayList(diaryAll));
            return;
        }
        javafx.collections.ObservableList<DiaryEntry> filtered =
                FXCollections.observableArrayList();
        for (DiaryEntry e : diaryAll) {
            if (!q.isEmpty()) {
                String concept = e.concept() == null ? "" : e.concept().toLowerCase();
                String num = String.valueOf(e.entryNumber());
                String src = e.sourceType() == null ? "" : e.sourceType().toLowerCase();
                String srcLabel = translateSourceType(e.sourceType()).toLowerCase();
                if (!(concept.contains(q) || num.contains(q)
                        || src.contains(q) || srcLabel.contains(q))) {
                    continue;
                }
            }
            if (amount != null && !matchesAmount(e, amount)) continue;
            filtered.add(e);
        }
        diaryTable.setItems(filtered);
    }

    /**
     * DIA-IMP - Interpreta lo tecleado en el filtro de importe. Acepta el
     * formato espanol ("1.724,25"), el ingles ("1724.25") y solo la parte
     * entera ("1724"). Devuelve null si no hay nada usable, que es lo que
     * apaga el filtro (asi, mientras se teclea "1.7", la tabla no se vacia).
     */
    private BigDecimal parseAmountFilter(String raw) {
        if (raw == null) return null;
        String t = raw.trim();
        if (t.isEmpty()) return null;
        // Con coma, es separador decimal espanol y el punto son miles.
        if (t.indexOf(',') >= 0) t = t.replace(".", "").replace(',', '.');
        t = t.replace(" ", "").replace("\u20ac", "");
        try {
            return new BigDecimal(t).abs();
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * DIA-IMP - Si el asiento mueve ese importe. Se compara contra el total del
     * debe y del haber (iguales en un asiento cuadrado). Tecleando solo la
     * parte entera vale cualquier centimo de ese euro: "1724" encuentra
     * 1.724,25 sin acordarse de los decimales.
     */
    private boolean matchesAmount(DiaryEntry e, BigDecimal amount) {
        boolean soloEntero = amount.scale() <= 0;
        for (BigDecimal v : new BigDecimal[]{e.totalDebit(), e.totalCredit()}) {
            if (v == null) continue;
            BigDecimal abs = v.abs();
            if (soloEntero) {
                if (abs.setScale(0, java.math.RoundingMode.FLOOR)
                        .compareTo(amount.setScale(0, java.math.RoundingMode.FLOOR)) == 0) {
                    return true;
                }
            } else if (abs.subtract(amount).abs().compareTo(new BigDecimal("0.005")) < 0) {
                return true;
            }
        }
        return false;
    }

    /** Traduce un source_type al idioma activo (ej. PURCHASE_INVOICE → "Compra"). */
    private String translateSourceType(String code) {
        if (code == null || code.isBlank()) return "";
        return tt.apply("accounting.source_type." + code);
    }

    /** Aplica un cellFactory al combo de estado para mostrar texto traducido. */
    private void installStatusCellFactory(ComboBox<String> combo) {
        combo.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); return; }
                setText(item.isEmpty()
                        ? tt.apply("accounting.filter.any")
                        : tt.apply("accounting.status." + item));
            }
        });
        combo.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); return; }
                setText(item.isEmpty()
                        ? tt.apply("accounting.filter.any")
                        : tt.apply("accounting.status." + item));
            }
        });
    }

    /** Aplica un cellFactory al combo de origen para mostrar texto traducido. */
    private void installSourceCellFactory(ComboBox<String> combo) {
        combo.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); return; }
                setText(item.isEmpty()
                        ? tt.apply("accounting.filter.any")
                        : translateSourceType(item));
            }
        });
        combo.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); return; }
                setText(item.isEmpty()
                        ? tt.apply("accounting.filter.any")
                        : translateSourceType(item));
            }
        });
    }

    // ====================================================================
    //  Tab: Asientos manuales
    // ====================================================================

    private Node buildManualTab() {
        Label hint = new Label(tt.apply("accounting.manual.hint"));
        hint.setStyle("-fx-text-fill: #6e6e6e;");
        Button create = new Button(tt.apply("accounting.action.new_entry"));
        create.setOnAction(e -> openEntryEditor(null));
        VBox box = new VBox(12, hint, create);
        box.setPadding(new Insets(16));
        return box;
    }

    // ====================================================================
    //  Tab: Reglas aprendidas
    // ====================================================================

    private TableView<LearningRule> rulesTable;

    private Node buildRulesTab() {
        rulesTable = new TableView<>();
        rulesTable.getColumns().addAll(List.of(
                col(tt.apply("accounting.col.rule_kind"), r -> tt.apply("accounting.rule_kind." + r.ruleKind()), 180),
                col(tt.apply("accounting.col.nif"), r -> first(r.matchSupplierNif(), r.matchCustomerNif()), 120),
                col(tt.apply("accounting.col.keyword"), LearningRule::matchKeyword, 160),
                col(tt.apply("accounting.col.target_account"), LearningRule::targetAccountCode, 110),
                col(tt.apply("accounting.col.confidence"), r -> r.confidence() == null ? "" : r.confidence() + "%", 90),
                col(tt.apply("accounting.col.applied"), r -> String.valueOf(r.timesApplied()), 70),
                col(tt.apply("accounting.col.overridden"), r -> String.valueOf(r.timesOverridden()), 70),
                col(tt.apply("accounting.col.active"), r -> r.active() ? "✓" : "✗", 60)
        ));

        Button refresh = new Button(tt.apply("accounting.action.refresh"));
        refresh.setOnAction(e -> loadRules());
        Button toggle = new Button(tt.apply("accounting.action.toggle"));
        toggle.setOnAction(e -> {
            LearningRule sel = rulesTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            async(() -> { api.setRuleActive(sel.id(), !sel.active()); return null; },
                    v -> loadRules(),
                    err -> showError(tt.apply("accounting.error.toggle"), err));
        });
        Button delete = new Button(tt.apply("accounting.action.delete"));
        delete.setOnAction(e -> {
            LearningRule sel = rulesTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            Alert confirm = new Alert(AlertType.CONFIRMATION,
                    tt.apply("accounting.confirm.delete_rule"),
                    ButtonType.YES, ButtonType.NO);
            confirm.showAndWait().ifPresent(bt -> {
                if (bt == ButtonType.YES) {
                    async(() -> { api.deleteRule(sel.id()); return null; },
                            v -> loadRules(),
                            err -> showError(tt.apply("accounting.error.delete"), err));
                }
            });
        });

        HBox actions = new HBox(8, refresh, toggle, delete);
        Label hint = new Label(tt.apply("accounting.rules.hint"));
        hint.setStyle("-fx-text-fill: #6e6e6e;");

        // Panel "Plan de tercero": longitud + modo. Aplica al PRÓXIMO
        // tercero creado — los existentes NO se renumeran.
        Node terceroPanel = buildTerceroConfigPanel();

        VBox box = new VBox(10, terceroPanel, new Separator(),
                hint, actions, rulesTable);
        VBox.setVgrow(rulesTable, Priority.ALWAYS);
        box.setPadding(new Insets(8));
        loadRules();
        return box;
    }

    /**
     * Panel de configuración para la sub-cuenta de tercero:
     * <ul>
     *   <li>Longitud total del código (6–12, default 7).</li>
     *   <li>Modo de generación del sufijo:
     *       SEQUENTIAL (1, 2, 3…) o BY_NIF (dígitos del NIF/CIF).</li>
     * </ul>
     * Guarda inmediatamente al cambiar (no necesita botón "Guardar").
     */
    private Node buildTerceroConfigPanel() {
        Label title = new Label(tt.apply("accounting.tercero.title"));
        title.setStyle("-fx-font-weight: bold; -fx-font-size: 13px;");

        // Combo longitud 6..12.
        ComboBox<Integer> lengthCombo = new ComboBox<>();
        for (int i = 6; i <= 12; i++) lengthCombo.getItems().add(i);
        lengthCombo.setPrefWidth(80);

        // Radio modo.
        ToggleGroup modeGroup = new ToggleGroup();
        RadioButton seqRadio = new RadioButton(tt.apply("accounting.tercero.mode.sequential"));
        RadioButton nifRadio = new RadioButton(tt.apply("accounting.tercero.mode.by_nif"));
        seqRadio.setToggleGroup(modeGroup);
        nifRadio.setToggleGroup(modeGroup);
        seqRadio.setUserData("SEQUENTIAL");
        nifRadio.setUserData("BY_NIF");
        seqRadio.setSelected(true);

        Label preview = new Label("");
        preview.setStyle("-fx-text-fill: #6e6e6e; -fx-font-family: 'Consolas','monospace';");

        Runnable updatePreview = () -> {
            Integer len = lengthCombo.getValue();
            String mode = ((RadioButton) modeGroup.getSelectedToggle()).getUserData().toString();
            if (len == null) return;
            int suffix = Math.max(1, len - 4);
            String example = "BY_NIF".equals(mode)
                    ? "4000" + ("12345678".length() >= suffix
                            ? "12345678".substring(0, Math.min(8, suffix))
                            : String.format("%" + suffix + "s", "12345678").replace(' ', '0'))
                    : "4000" + String.format("%0" + suffix + "d", 1);
            preview.setText(tt.apply("accounting.tercero.preview").replace("{x}", example));
        };

        // Cargar config actual.
        async(() -> api.getTerceroConfig(),
                cfg -> {
                    lengthCombo.setValue(cfg.length() >= 6 && cfg.length() <= 12 ? cfg.length() : 7);
                    if ("BY_NIF".equalsIgnoreCase(cfg.mode())) {
                        nifRadio.setSelected(true);
                    } else {
                        seqRadio.setSelected(true);
                    }
                    updatePreview.run();
                },
                err -> {
                    lengthCombo.setValue(7);
                    updatePreview.run();
                });

        // Guardar al cambiar (debounced via simple flag para no spamear).
        Runnable save = () -> {
            Integer len = lengthCombo.getValue();
            if (len == null) return;
            String mode = ((RadioButton) modeGroup.getSelectedToggle()).getUserData().toString();
            updatePreview.run();
            async(() -> api.updateTerceroConfig(len, mode),
                    ok -> {/* silencioso — el cambio ya quedó visible */},
                    err -> showError(tt.apply("accounting.tercero.error_save"), err));
        };
        lengthCombo.valueProperty().addListener((o, a, b) -> save.run());
        modeGroup.selectedToggleProperty().addListener((o, a, b) -> save.run());

        HBox lengthRow = new HBox(8,
                new Label(tt.apply("accounting.tercero.length")), lengthCombo);
        lengthRow.setAlignment(Pos.CENTER_LEFT);
        HBox modeRow = new HBox(8,
                new Label(tt.apply("accounting.tercero.mode")), seqRadio, nifRadio);
        modeRow.setAlignment(Pos.CENTER_LEFT);

        Label warn = new Label(tt.apply("accounting.tercero.warn"));
        warn.setStyle("-fx-text-fill: #6e6e6e; -fx-font-style: italic;");
        warn.setWrapText(true);

        VBox box = new VBox(6, title, lengthRow, modeRow, preview, warn);
        box.setPadding(new Insets(4, 0, 4, 0));
        return box;
    }

    private void loadRules() {
        async(() -> api.listRules(null, null),
                rows -> rulesTable.setItems(FXCollections.observableArrayList(rows)),
                err -> logSilent("load", err));
    }

    // ====================================================================
    //  Tab: Plantillas de asiento (ACC-TEMPLATES)
    // ====================================================================

    private TableView<AccountingModels.EntryTemplate> templatesTable;
    private CheckBox templatesShowArchived;

    /** Categorías de plantilla (coinciden con las del backend). */
    private static final List<String> TEMPLATE_CATEGORIES =
            List.of("PAYROLL", "TAX", "PROVISION", "PERIODIFICATION", "OTHER");
    private static final List<String> LINE_SIDES = List.of("DEBIT", "CREDIT");
    private static final List<String> LINE_KINDS = List.of("FIXED", "VARIABLE", "FORMULA");

    private Node buildTemplatesTab() {
        templatesTable = new TableView<>();
        templatesTable.setPlaceholder(new Label(tt.apply("accounting.templates.empty")));
        templatesTable.getColumns().addAll(List.of(
                col(tt.apply("accounting.col.code"), AccountingModels.EntryTemplate::code, 90),
                col(tt.apply("accounting.col.name"), AccountingModels.EntryTemplate::name, 200),
                col(tt.apply("accounting.col.category"),
                        t -> tt.apply("accounting.tpl_cat." + t.category()), 130),
                col(tt.apply("accounting.col.lines"), t -> String.valueOf(t.lines().size()), 60),
                col(tt.apply("accounting.col.applied"), t -> String.valueOf(t.timesUsed()), 70),
                col(tt.apply("accounting.col.active"), t -> t.active() ? "✓" : "✗", 60)
        ));
        templatesTable.setRowFactory(tv -> {
            javafx.scene.control.TableRow<AccountingModels.EntryTemplate> r = new javafx.scene.control.TableRow<>();
            r.setOnMouseClicked(ev -> {
                if (ev.getClickCount() == 2 && !r.isEmpty()) openTemplateEditor(r.getItem());
            });
            return r;
        });

        Button create = new Button(tt.apply("accounting.action.new_template"));
        create.setOnAction(e -> openTemplateEditor(null));
        Button edit = new Button(tt.apply("accounting.action.edit"));
        edit.setOnAction(e -> {
            AccountingModels.EntryTemplate sel = templatesTable.getSelectionModel().getSelectedItem();
            if (sel != null) openTemplateEditor(sel);
        });
        Button apply = new Button(tt.apply("accounting.action.apply_template"));
        apply.setOnAction(e -> {
            AccountingModels.EntryTemplate sel = templatesTable.getSelectionModel().getSelectedItem();
            if (sel != null) openTemplateApply(sel);
        });
        Button archive = new Button(tt.apply("accounting.action.archive"));
        archive.setOnAction(e -> {
            AccountingModels.EntryTemplate sel = templatesTable.getSelectionModel().getSelectedItem();
            if (sel == null || !sel.active()) return;
            Alert confirm = new Alert(AlertType.CONFIRMATION,
                    tt.apply("accounting.confirm.archive_template"),
                    ButtonType.YES, ButtonType.NO);
            confirm.showAndWait().ifPresent(bt -> {
                if (bt == ButtonType.YES) {
                    async(() -> { api.archiveTemplate(sel.id()); return null; },
                            v -> loadTemplates(),
                            err -> showError(tt.apply("accounting.error.archive"), err));
                }
            });
        });
        Button refresh = new Button(tt.apply("accounting.action.refresh"));
        refresh.setOnAction(e -> loadTemplates());

        templatesShowArchived = new CheckBox(tt.apply("accounting.templates.show_archived"));
        templatesShowArchived.selectedProperty().addListener((o, a, b) -> loadTemplates());

        Label hint = new Label(tt.apply("accounting.templates.hint"));
        hint.setStyle("-fx-text-fill: #6e6e6e;");
        hint.setWrapText(true);

        javafx.scene.layout.FlowPane actions = com.benjagest.ui.support.UiBuilders.actionFlow(
                create, edit, apply, archive, refresh,
                new Separator(javafx.geometry.Orientation.VERTICAL), templatesShowArchived);

        VBox box = new VBox(10, hint, actions, templatesTable);
        VBox.setVgrow(templatesTable, Priority.ALWAYS);
        box.setPadding(new Insets(8));
        loadTemplates();
        return box;
    }

    private void loadTemplates() {
        Boolean activeOnly = (templatesShowArchived != null && templatesShowArchived.isSelected())
                ? null : Boolean.TRUE;
        async(() -> api.listTemplates(null, activeOnly),
                rows -> templatesTable.setItems(FXCollections.observableArrayList(rows)),
                err -> logSilent("load-templates", err));
    }

    /** Holder mutable editable de una línea de plantilla (UI). */
    private static class TplLineRow {
        final SimpleStringProperty accountCode, description, side, kind, amount, variable;
        TplLineRow(String ac, String desc, String side, String kind, String amount, String variable) {
            this.accountCode = new SimpleStringProperty(ac == null ? "" : ac);
            this.description = new SimpleStringProperty(desc == null ? "" : desc);
            this.side = new SimpleStringProperty(side == null ? "DEBIT" : side);
            this.kind = new SimpleStringProperty(kind == null ? "FIXED" : kind);
            this.amount = new SimpleStringProperty(amount == null ? "" : amount);
            this.variable = new SimpleStringProperty(variable == null ? "" : variable);
        }
    }

    /**
     * Celda de cuenta para la tabla de líneas de plantilla: ComboBox editable
     * con el Plan General de cuentas (código + nombre), filtrado al teclear, y
     * que persiste solo el CÓDIGO en la línea. Si el asesor teclea un código de
     * tercero (4000xxx/4300xxx) que aún no existe, el backend lo crea al aplicar
     * la plantilla. Misma UX que el editor de asientos manuales.
     */
    private static class TplAccountCell extends javafx.scene.control.TableCell<TplLineRow, String> {
        private final ComboBox<String> combo;
        private final ObservableList<String> allOptions;
        private final List<AccountSummary> accounts;
        private boolean updatingFromFilter = false;

        TplAccountCell(List<AccountSummary> accounts) {
            this.accounts = accounts;
            this.combo = new ComboBox<>();
            this.allOptions = FXCollections.observableArrayList();
            for (AccountSummary a : accounts) allOptions.add(a.code() + "  " + a.name());
            combo.setItems(FXCollections.observableArrayList(allOptions));
            combo.setEditable(true);
            combo.setVisibleRowCount(12);
            combo.setMaxWidth(Double.MAX_VALUE);

            combo.getEditor().textProperty().addListener((obs, oldV, newV) -> {
                if (updatingFromFilter) return;
                String typed = newV == null ? "" : newV.trim();
                if (typed.contains("  ")) return;
                String prefix = typed.toLowerCase();
                ObservableList<String> filtered = FXCollections.observableArrayList();
                for (String opt : allOptions) {
                    if (prefix.isEmpty() || opt.toLowerCase().startsWith(prefix)) filtered.add(opt);
                }
                updatingFromFilter = true;
                try {
                    combo.setItems(filtered);
                    if (!prefix.isEmpty() && !filtered.isEmpty() && !combo.isShowing()) combo.show();
                } finally {
                    updatingFromFilter = false;
                }
            });

            combo.setOnAction(ev -> persist());
            combo.focusedProperty().addListener((obs, had, has) -> { if (had && !has) persist(); });
            combo.getEditor().focusedProperty().addListener((obs, had, has) -> { if (had && !has) persist(); });
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        private void persist() {
            String v = combo.getEditor().getText();
            if (v == null) return;
            String code = v.contains("  ") ? v.substring(0, v.indexOf("  ")).trim() : v.trim();
            if (getTableRow() != null && getTableRow().getItem() != null) {
                TplLineRow row = getTableRow().getItem();
                row.accountCode.set(code);
                if (row.description.get() == null || row.description.get().isBlank()) {
                    for (AccountSummary a : accounts) {
                        if (code.equals(a.code())) { row.description.set(a.name()); break; }
                    }
                }
            }
            setText(code);
        }

        @Override
        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            if (empty) { setGraphic(null); return; }
            String shown = item == null ? "" : item;
            if (item != null && !item.isBlank()) {
                for (AccountSummary a : accounts) {
                    if (item.equals(a.code())) { shown = a.code() + "  " + a.name(); break; }
                }
            }
            updatingFromFilter = true;
            try {
                combo.getEditor().setText(shown);
                combo.setItems(FXCollections.observableArrayList(allOptions));
            } finally {
                updatingFromFilter = false;
            }
            setGraphic(combo);
        }
    }

    /** Editor de plantilla (alta si {@code existing == null}, edición si no). */
    private void openTemplateEditor(AccountingModels.EntryTemplate existing) {
        // Cargar el Plan General de cuentas antes de construir el editor
        // (igual que el editor de asientos manuales) para ofrecer el
        // selector de cuentas + alta de tercero al teclear un 4000/4300.
        async(() -> api.listAccounts(null),
                accounts -> buildTemplateEditor(existing, accounts),
                err -> showError(tt.apply("accounting.error.template_save"), err));
    }

    private void buildTemplateEditor(AccountingModels.EntryTemplate existing,
                                       List<AccountSummary> accounts) {
        boolean isNew = existing == null;
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setResizable(true);
        dlg.setTitle(isNew ? tt.apply("accounting.action.new_template")
                : tt.apply("accounting.action.edit"));
        ButtonType saveBt = new ButtonType(tt.apply("accounting.action.save"), ButtonBar.ButtonData.OK_DONE);
        dlg.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        TextField codeField = new TextField(isNew ? "" : existing.code());
        codeField.setDisable(!isNew); // el código no se cambia en edición (backend no lo toca)
        TextField nameField = new TextField(isNew ? "" : existing.name());
        ComboBox<String> categoryCombo = new ComboBox<>(FXCollections.observableArrayList(TEMPLATE_CATEGORIES));
        categoryCombo.setValue(isNew ? "OTHER" : existing.category());
        categoryCombo.setButtonCell(tplCategoryCell());
        categoryCombo.setCellFactory(lv -> tplCategoryCell());
        TextField conceptField = new TextField(isNew ? "" : nz(existing.defaultConcept()));
        TextField descField = new TextField(isNew ? "" : nz(existing.description()));

        GridPane head = new GridPane();
        head.setHgap(8); head.setVgap(6);
        head.addRow(0, new Label(tt.apply("accounting.col.code")), codeField);
        head.addRow(1, new Label(tt.apply("accounting.col.name")), nameField);
        head.addRow(2, new Label(tt.apply("accounting.col.category")), categoryCombo);
        head.addRow(3, new Label(tt.apply("accounting.tpl.default_concept")), conceptField);
        head.addRow(4, new Label(tt.apply("accounting.tpl.description")), descField);
        for (Node n : List.of(nameField, categoryCombo, conceptField, descField)) {
            GridPane.setHgrow(n, Priority.ALWAYS);
            if (n instanceof Region r) r.setMaxWidth(Double.MAX_VALUE);
        }

        // Tabla editable de líneas.
        ObservableList<TplLineRow> lineRows = FXCollections.observableArrayList();
        if (!isNew) {
            for (AccountingModels.EntryTemplateLine l : existing.lines()) {
                String amount = "FIXED".equals(l.amountKind()) && l.fixedAmount() != null
                        ? l.fixedAmount().toPlainString() : "";
                String variable = "VARIABLE".equals(l.amountKind()) ? nz(l.variableName())
                        : "FORMULA".equals(l.amountKind()) ? nz(l.formula()) : "";
                lineRows.add(new TplLineRow(l.accountCode(), l.description(),
                        l.side(), l.amountKind(), amount, variable));
            }
        }
        if (lineRows.isEmpty()) {
            lineRows.add(new TplLineRow("", "", "DEBIT", "FIXED", "", ""));
            lineRows.add(new TplLineRow("", "", "CREDIT", "FIXED", "", ""));
        }

        TableView<TplLineRow> linesTable = new TableView<>(lineRows);
        linesTable.setEditable(true);
        linesTable.setPrefHeight(240);
        // Las columnas se reparten el ancho de la tabla (no se desbordan ni
        // se cortan fuera del diálogo).
        linesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);

        // Cuenta: selector del Plan General de cuentas (autocompletar por
        // código/nombre) + alta de tercero al teclear un 4000/4300.
        TableColumn<TplLineRow, String> accCol = new TableColumn<>(tt.apply("accounting.col.account"));
        accCol.setPrefWidth(180);
        accCol.setCellValueFactory(cd -> cd.getValue().accountCode);
        accCol.setCellFactory(c -> new TplAccountCell(accounts));

        linesTable.getColumns().addAll(List.of(
                accCol,
                editCol(tt.apply("accounting.col.concept"), r -> r.description, 150),
                comboColLoc(tt.apply("accounting.col.side"), r -> r.side, LINE_SIDES, "accounting.side.", 90),
                comboColLoc(tt.apply("accounting.col.kind"), r -> r.kind, LINE_KINDS, "accounting.kind.", 100),
                editCol(tt.apply("accounting.col.fixed_amount"), r -> r.amount, 110),
                editCol(tt.apply("accounting.col.variable"), r -> r.variable, 130)
        ));

        Button addLine = new Button(tt.apply("accounting.action.add_line"));
        addLine.setOnAction(e -> lineRows.add(new TplLineRow("", "", "DEBIT", "FIXED", "", "")));
        Button removeLine = new Button(tt.apply("accounting.action.remove_line"));
        removeLine.setOnAction(e -> {
            TplLineRow sel = linesTable.getSelectionModel().getSelectedItem();
            if (sel != null) lineRows.remove(sel);
        });
        Label balanceLbl = new Label();
        balanceLbl.setStyle("-fx-text-fill: #6e6e6e;");
        Runnable recalc = () -> balanceLbl.setText(fixedBalanceHint(lineRows));
        lineRows.addListener((javafx.collections.ListChangeListener<TplLineRow>) c -> recalc.run());
        for (TplLineRow r : lineRows) {
            r.amount.addListener((o, a, b) -> recalc.run());
            r.side.addListener((o, a, b) -> recalc.run());
            r.kind.addListener((o, a, b) -> recalc.run());
        }
        recalc.run();

        Label tplHint = new Label(tt.apply("accounting.tpl.lines_hint"));
        tplHint.setStyle("-fx-text-fill: #6e6e6e; -fx-font-style: italic;");
        tplHint.setWrapText(true);

        HBox lineActions = new HBox(8, addLine, removeLine, new Region(), balanceLbl);
        HBox.setHgrow(lineActions.getChildren().get(2), Priority.ALWAYS);
        lineActions.setAlignment(Pos.CENTER_LEFT);

        VBox content = new VBox(10, head, new Separator(),
                new Label(tt.apply("accounting.tpl.lines")), tplHint, linesTable, lineActions);
        content.setPadding(new Insets(4));
        VBox.setVgrow(linesTable, Priority.ALWAYS);
        ScrollPane sp = new ScrollPane(content);
        sp.setFitToWidth(true);
        dlg.getDialogPane().setContent(sp);
        dlg.getDialogPane().setPrefSize(880, 660);
        dlg.getDialogPane().setMinWidth(720);

        // Validación antes de cerrar con "Guardar".
        Button saveButton = (Button) dlg.getDialogPane().lookupButton(saveBt);
        saveButton.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            String err = validateTemplate(codeField.getText(), nameField.getText(), lineRows);
            if (err != null) {
                ev.consume();
                showError(tt.apply("accounting.error.template_invalid"), err);
            }
        });

        dlg.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            AccountingModels.EntryTemplate payload = new AccountingModels.EntryTemplate(
                    isNew ? null : existing.id(),
                    codeField.getText().trim(), nameField.getText().trim(),
                    categoryCombo.getValue(), blankNull(conceptField.getText()),
                    blankNull(descField.getText()), true, 0, null,
                    toLineRequests(lineRows));
            async(() -> isNew ? api.createTemplate(payload) : api.updateTemplate(existing.id(), payload),
                    saved -> loadTemplates(),
                    err -> showError(tt.apply("accounting.error.template_save"), err));
        });
    }

    /** Diálogo para aplicar la plantilla → genera un asiento. */
    private void openTemplateApply(AccountingModels.EntryTemplate tpl) {
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setResizable(true);
        dlg.setTitle(tt.apply("accounting.action.apply_template") + " — " + tpl.name());
        ButtonType applyBt = new ButtonType(tt.apply("accounting.action.generate_entry"), ButtonBar.ButtonData.OK_DONE);
        dlg.getDialogPane().getButtonTypes().addAll(applyBt, ButtonType.CANCEL);

        DatePicker datePicker = new DatePicker(LocalDate.now());
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(datePicker);
        TextField conceptField = new TextField(
                first(tpl.defaultConcept(), tpl.name()));
        CheckBox postNow = new CheckBox(tt.apply("accounting.tpl.post_now"));

        GridPane grid = new GridPane();
        grid.setHgap(8); grid.setVgap(6);
        grid.addRow(0, new Label(tt.apply("accounting.tpl.entry_date")), datePicker);
        grid.addRow(1, new Label(tt.apply("accounting.tpl.concept")), conceptField);
        grid.add(postNow, 1, 2);
        GridPane.setHgrow(conceptField, Priority.ALWAYS);
        conceptField.setMaxWidth(Double.MAX_VALUE);

        // Un campo por cada variable distinta de las líneas VARIABLE/FORMULA.
        java.util.LinkedHashMap<String, TextField> varFields = new java.util.LinkedHashMap<>();
        int rowIdx = 3;
        for (AccountingModels.EntryTemplateLine l : tpl.lines()) {
            String varName = "VARIABLE".equals(l.amountKind()) ? l.variableName()
                    : "FORMULA".equals(l.amountKind()) ? l.formula() : null;
            if (varName == null || varName.isBlank() || varFields.containsKey(varName)) continue;
            TextField vf = new TextField();
            vf.setPromptText("0,00");
            varFields.put(varName, vf);
            grid.addRow(rowIdx++, new Label(varName), vf);
        }
        if (!varFields.isEmpty()) {
            Label vh = new Label(tt.apply("accounting.tpl.variables_hint"));
            vh.setStyle("-fx-text-fill: #6e6e6e; -fx-font-style: italic;");
            grid.add(vh, 0, rowIdx, 2, 1);
        }

        GridPane.setHgrow(conceptField, Priority.ALWAYS);
        VBox content = new VBox(10, grid);
        content.setPadding(new Insets(6));
        ScrollPane sp = new ScrollPane(content);
        sp.setFitToWidth(true);
        dlg.getDialogPane().setContent(sp);
        dlg.getDialogPane().setPrefSize(460, 420);
        dlg.getDialogPane().setMinWidth(420);

        dlg.showAndWait().ifPresent(bt -> {
            if (bt != applyBt) return;
            java.util.Map<String, BigDecimal> vars = new java.util.HashMap<>();
            for (var e : varFields.entrySet()) vars.put(e.getKey(), parse(e.getValue().getText()));
            LocalDate date = datePicker.getValue();
            String concept = conceptField.getText();
            boolean post = postNow.isSelected();
            async(() -> api.applyTemplate(tpl.id(), date, concept, vars, post),
                    entryId -> {
                        loadTemplates();
                        com.benjagest.ui.support.RefreshBus.emit(
                                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                        showInfo(tt.apply("accounting.tpl.applied_title"),
                                tt.apply("accounting.tpl.applied_body"));
                    },
                    err -> showError(tt.apply("accounting.error.template_apply"), err));
        });
    }

    // ----- helpers ACC-TEMPLATES -----

    private List<AccountingModels.EntryTemplateLine> toLineRequests(List<TplLineRow> rows) {
        List<AccountingModels.EntryTemplateLine> out = new ArrayList<>();
        for (TplLineRow r : rows) {
            String kind = r.kind.get();
            BigDecimal fixed = "FIXED".equals(kind) ? parse(r.amount.get()) : null;
            String variableName = "VARIABLE".equals(kind) ? blankNull(r.variable.get()) : null;
            String formula = "FORMULA".equals(kind) ? blankNull(r.variable.get()) : null;
            out.add(new AccountingModels.EntryTemplateLine(
                    r.accountCode.get().trim(), blankNull(r.description.get()),
                    r.side.get(), kind, fixed, formula, variableName));
        }
        return out;
    }

    private String validateTemplate(String code, String name, List<TplLineRow> rows) {
        if (empty(code)) return tt.apply("accounting.error.code_required");
        if (empty(name)) return tt.apply("accounting.error.name_required");
        if (rows.size() < 2) return tt.apply("accounting.error.min_lines");
        for (TplLineRow r : rows) {
            if (empty(r.accountCode.get())) return tt.apply("accounting.error.account_required");
            if ("VARIABLE".equals(r.kind.get()) && empty(r.variable.get()))
                return tt.apply("accounting.error.variable_required");
            if ("FORMULA".equals(r.kind.get()) && empty(r.variable.get()))
                return tt.apply("accounting.error.formula_required");
        }
        return null;
    }

    /** Pista de cuadre solo sobre líneas FIXED (las VARIABLE no se conocen aún). */
    private String fixedBalanceHint(List<TplLineRow> rows) {
        BigDecimal debit = BigDecimal.ZERO, credit = BigDecimal.ZERO;
        boolean hasVariable = false;
        for (TplLineRow r : rows) {
            if (!"FIXED".equals(r.kind.get())) { hasVariable = true; continue; }
            BigDecimal amt = parse(r.amount.get());
            if ("DEBIT".equals(r.side.get())) debit = debit.add(amt);
            else credit = credit.add(amt);
        }
        String base = tt.apply("accounting.tpl.fixed_balance")
                .replace("{d}", debit.toPlainString())
                .replace("{h}", credit.toPlainString());
        if (debit.compareTo(credit) == 0) base += "  ✓";
        if (hasVariable) base += "  " + tt.apply("accounting.tpl.has_variables");
        return base;
    }

    private TableColumn<TplLineRow, String> editCol(String header,
            Function<TplLineRow, SimpleStringProperty> prop, double width) {
        TableColumn<TplLineRow, String> c = new TableColumn<>(header);
        c.setPrefWidth(width);
        c.setCellValueFactory(cd -> prop.apply(cd.getValue()));
        c.setCellFactory(TextFieldTableCell.forTableColumn());
        c.setOnEditCommit(ev -> prop.apply(ev.getRowValue()).set(ev.getNewValue()));
        return c;
    }

    /**
     * Columna ComboBox cuyo valor interno es un código (DEBIT, FIXED…) pero
     * que SE MUESTRA traducido (Debe, Fijo…) tanto en la celda como en el
     * desplegable, vía {@code i18nPrefix + código}.
     */
    private TableColumn<TplLineRow, String> comboColLoc(String header,
            Function<TplLineRow, SimpleStringProperty> prop, List<String> options,
            String i18nPrefix, double width) {
        TableColumn<TplLineRow, String> c = new TableColumn<>(header);
        c.setPrefWidth(width);
        c.setCellValueFactory(cd -> prop.apply(cd.getValue()));
        c.setCellFactory(ComboBoxTableCell.forTableColumn(
                codeLabelConverter(i18nPrefix, options),
                FXCollections.observableArrayList(options)));
        c.setOnEditCommit(ev -> prop.apply(ev.getRowValue()).set(ev.getNewValue()));
        return c;
    }

    private javafx.util.StringConverter<String> codeLabelConverter(String i18nPrefix, List<String> codes) {
        return new javafx.util.StringConverter<>() {
            @Override public String toString(String code) {
                return code == null ? "" : tt.apply(i18nPrefix + code);
            }
            @Override public String fromString(String label) {
                for (String code : codes) {
                    if (tt.apply(i18nPrefix + code).equals(label)) return code;
                }
                return label;
            }
        };
    }

    private javafx.scene.control.ListCell<String> tplCategoryCell() {
        return new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : tt.apply("accounting.tpl_cat." + item));
            }
        };
    }

    private String nz(String s) { return s == null ? "" : s; }
    private String blankNull(String s) { return s == null || s.isBlank() ? null : s.trim(); }

    // ====================================================================
    //  Tab: Cuadro de mando financiero (FIN-1)
    // ====================================================================

    private DatePicker finFrom;
    private DatePicker finTo;
    private FlowPane finCards;
    private Label finDraftWarn;
    private HBox finDraftWarnBox;
    private TableView<AccountingModels.MonthPoint> finMonthly;
    private FlowPane finProjection;
    private VBox finRecommendations;

    private static final java.text.NumberFormat MONEY =
            java.text.NumberFormat.getCurrencyInstance(java.util.Locale.forLanguageTag("es-ES"));

    private Node buildFinancialsTab() {
        int y = LocalDate.now().getYear();
        finFrom = new DatePicker(LocalDate.of(y, 1, 1));
        finTo = new DatePicker(LocalDate.now());
        Button refresh = new Button(tt.apply("accounting.action.refresh"));
        refresh.setOnAction(e -> loadFinancials());
        Button exportPdf = new Button(tt.apply("accounting.fin.export_pdf"));
        exportPdf.setOnAction(e -> downloadFinancialsPdf());

        // FIN-PERIOD — atajos de año / trimestre / mes. Elegirlos rellena
        // Desde/Hasta y recalcula solo; tocar las fechas a mano pasa el
        // periodo a "Personalizado". Todo se aplica sin pulsar Refrescar.
        ComboBox<Integer> yearCombo = new ComboBox<>();
        for (int yy = y; yy >= y - 6; yy--) yearCombo.getItems().add(yy);
        yearCombo.setValue(y);
        yearCombo.setPrefWidth(95);
        ComboBox<String> periodCombo = new ComboBox<>();
        periodCombo.getItems().addAll(FIN_PERIOD_YEAR, "Q1", "Q2", "Q3", "Q4");
        for (int m = 1; m <= 12; m++) periodCombo.getItems().add(String.format("M%02d", m));
        periodCombo.getItems().add(FIN_PERIOD_CUSTOM);
        periodCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String code) { return finPeriodLabel(code); }
            @Override public String fromString(String s) { return s; }
        });
        periodCombo.setValue(FIN_PERIOD_YEAR);
        periodCombo.setPrefWidth(170);

        boolean[] syncing = {false};
        Runnable applyPeriod = () -> {
            if (syncing[0]) return;
            Integer year = yearCombo.getValue();
            String code = periodCombo.getValue();
            if (year == null || code == null || FIN_PERIOD_CUSTOM.equals(code)) return;
            LocalDate[] range = finPeriodRange(year, code);
            syncing[0] = true;
            try {
                finFrom.setValue(range[0]);
                finTo.setValue(range[1]);
            } finally {
                syncing[0] = false;
            }
            loadFinancials();
        };
        yearCombo.setOnAction(e -> applyPeriod.run());
        periodCombo.setOnAction(e -> applyPeriod.run());
        javafx.beans.value.ChangeListener<LocalDate> manualDate = (o, ov, nv) -> {
            if (syncing[0] || nv == null) return;
            syncing[0] = true;
            try {
                periodCombo.setValue(FIN_PERIOD_CUSTOM);
            } finally {
                syncing[0] = false;
            }
            loadFinancials();
        };
        finFrom.valueProperty().addListener(manualDate);
        finTo.valueProperty().addListener(manualDate);

        HBox controls = new HBox(8,
                new Label(tt.apply("accounting.fin.year")), yearCombo,
                new Label(tt.apply("accounting.fin.period")), periodCombo,
                new Label(tt.apply("accounting.fin.from")), finFrom,
                new Label(tt.apply("accounting.fin.to")), finTo, refresh, exportPdf);
        controls.setAlignment(Pos.CENTER_LEFT);

        Label hint = new Label(tt.apply("accounting.fin.hint"));
        hint.setStyle("-fx-text-fill: #6e6e6e;");
        hint.setWrapText(true);

        finDraftWarn = new Label();
        finDraftWarn.setStyle("-fx-text-fill: #b8860b;");
        finDraftWarn.setWrapText(true);
        HBox.setHgrow(finDraftWarn, Priority.ALWAYS);
        Button goPending = new Button(tt.apply("accounting.fin.go_pending"));
        goPending.setOnAction(e -> goToPendingTab());
        finDraftWarnBox = new HBox(8, finDraftWarn, goPending);
        finDraftWarnBox.setAlignment(Pos.CENTER_LEFT);
        finDraftWarnBox.setVisible(false);
        finDraftWarnBox.setManaged(false);

        finCards = new FlowPane(14, 14);
        finCards.setPadding(new Insets(6, 0, 0, 0));

        // FIN-2 — evolución mensual del año (del 'Hasta').
        Label evoTitle = new Label(tt.apply("accounting.fin.evolution"));
        evoTitle.setStyle("-fx-font-weight: bold; -fx-font-size: 13px;");
        finMonthly = new TableView<>();
        finMonthly.setPlaceholder(new Label(tt.apply("accounting.fin.no_data")));
        finMonthly.setPrefHeight(360);
        finMonthly.getColumns().addAll(List.of(
                col(tt.apply("accounting.fin.month"), m -> monthName(m.month()), 120),
                col(tt.apply("accounting.fin.income"), m -> money(m.income()), 130),
                col(tt.apply("accounting.fin.expenses"), m -> money(m.expenses()), 130),
                col(tt.apply("accounting.fin.result"), m -> money(m.result()), 130)
        ));

        // FIN-3 — proyección de cierre + IS estimado (del año del 'Hasta').
        Label projTitle = new Label(tt.apply("accounting.fin.projection"));
        projTitle.setStyle("-fx-font-weight: bold; -fx-font-size: 13px;");
        Label projHint = new Label(tt.apply("accounting.fin.projection_hint"));
        projHint.setStyle("-fx-text-fill: #6e6e6e; -fx-font-style: italic;");
        projHint.setWrapText(true);
        finProjection = new FlowPane(14, 14);

        // FIN-4 — recomendaciones (reglas sobre los datos ya cargados).
        Label recTitle = new Label(tt.apply("accounting.fin.recommendations"));
        recTitle.setStyle("-fx-font-weight: bold; -fx-font-size: 13px;");
        Label recHint = new Label(tt.apply("accounting.fin.recommendations_hint"));
        recHint.setStyle("-fx-text-fill: #6e6e6e; -fx-font-style: italic;");
        recHint.setWrapText(true);
        finRecommendations = new VBox(6);

        // Orden: lo principal arriba (KPIs + evolución mensual) y lo derivado
        // abajo (proyección + recomendaciones). Antes la tabla de evolución
        // quedaba enterrada al fondo del scroll y había que bajar a buscarla.
        VBox content = new VBox(12, finCards, new Separator(),
                evoTitle, finMonthly, new Separator(),
                projTitle, projHint, finProjection, new Separator(),
                recTitle, recHint, finRecommendations);
        ScrollPane sp = new ScrollPane(content);
        sp.setFitToWidth(true);

        VBox box = new VBox(10, hint, controls, finDraftWarnBox, sp);
        box.setPadding(new Insets(8));
        VBox.setVgrow(sp, Priority.ALWAYS);
        loadFinancials();
        return box;
    }

    private static final String FIN_PERIOD_YEAR = "YEAR";
    private static final String FIN_PERIOD_CUSTOM = "CUSTOM";

    /** Texto visible de un código de periodo (YEAR, Q1..Q4, M01..M12, CUSTOM). */
    private String finPeriodLabel(String code) {
        if (code == null) return "";
        if (code.startsWith("M") && code.length() == 3) {
            String name = java.time.Month.of(Integer.parseInt(code.substring(1)))
                    .getDisplayName(java.time.format.TextStyle.FULL_STANDALONE,
                            com.benjagest.ui.i18n.I18n.current() == com.benjagest.ui.model.Language.EN
                                    ? java.util.Locale.ENGLISH : java.util.Locale.forLanguageTag("es-ES"));
            return name.substring(0, 1).toUpperCase() + name.substring(1);
        }
        return switch (code) {
            case FIN_PERIOD_YEAR -> tt.apply("accounting.fin.period.year");
            case "Q1" -> tt.apply("accounting.fin.period.q1");
            case "Q2" -> tt.apply("accounting.fin.period.q2");
            case "Q3" -> tt.apply("accounting.fin.period.q3");
            case "Q4" -> tt.apply("accounting.fin.period.q4");
            default -> tt.apply("accounting.fin.period.custom");
        };
    }

    /**
     * Desde/Hasta de un periodo. Si el periodo incluye hoy, el Hasta se corta
     * en hoy (igual que antes el cuadro abría con 1-ene..hoy).
     */
    static LocalDate[] finPeriodRange(int year, String code) {
        LocalDate start;
        LocalDate end;
        if (code.startsWith("Q")) {
            int q = Integer.parseInt(code.substring(1));
            start = LocalDate.of(year, (q - 1) * 3 + 1, 1);
            end = start.plusMonths(3).minusDays(1);
        } else if (code.startsWith("M")) {
            start = LocalDate.of(year, Integer.parseInt(code.substring(1)), 1);
            end = start.plusMonths(1).minusDays(1);
        } else {
            start = LocalDate.of(year, 1, 1);
            end = LocalDate.of(year, 12, 31);
        }
        LocalDate today = LocalDate.now();
        if (!start.isAfter(today) && end.isAfter(today)) end = today;
        return new LocalDate[]{start, end};
    }

    /** Refresca el cuadro de mando si su pestaña ya está construida (auto-refresh). */
    private void reloadFinancialsIfReady() {
        if (finFrom != null && finTo != null) loadFinancials();
    }

    private void loadFinancials() {
        LocalDate from = finFrom.getValue();
        LocalDate to = finTo.getValue();
        if (from == null || to == null) return;
        async(() -> api.clientFinancials(from, to),
                this::renderFinancials,
                err -> logSilent("load-financials", err));
        int year = to.getYear();
        async(() -> api.financialsMonthly(year),
                rows -> finMonthly.setItems(FXCollections.observableArrayList(rows)),
                err -> logSilent("load-financials-monthly", err));
        async(() -> api.financialsProjection(year),
                this::renderProjection,
                err -> logSilent("load-financials-projection", err));
    }

    /** FIN-5 — descarga el informe PDF del cuadro de mando y lo guarda. */
    private void downloadFinancialsPdf() {
        LocalDate from = finFrom.getValue();
        LocalDate to = finTo.getValue();
        if (from == null || to == null) return;
        int year = to.getYear();
        async(() -> api.financialsPdf(from, to, year),
                bytes -> {
                    javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
                    fc.setTitle(tt.apply("accounting.fin.export_pdf"));
                    fc.setInitialFileName("cuadro-mando-" + from + "_" + to + ".pdf");
                    fc.getExtensionFilters().add(
                            new javafx.stage.FileChooser.ExtensionFilter("PDF", "*.pdf"));
                    java.io.File target = fc.showSaveDialog(finCards.getScene() == null
                            ? null : finCards.getScene().getWindow());
                    if (target == null) return;
                    try {
                        java.nio.file.Files.write(target.toPath(), bytes);
                        showInfo(tt.apply("accounting.fin.export_ok_title"),
                                tt.apply("accounting.fin.export_ok_body") + "\n" + target.getAbsolutePath());
                    } catch (Exception ex) {
                        showError(tt.apply("accounting.fin.export_fail"), ex.getMessage());
                    }
                },
                err -> showError(tt.apply("accounting.fin.export_fail"), err));
    }

    /** Descarga genérica de un PDF (informes contables) → FileChooser + guardado. */
    private void savePdf(ApiCall<byte[]> supplier, String suggestedName, Node owner) {
        async(supplier,
                bytes -> {
                    javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
                    fc.setTitle(tt.apply("accounting.fin.export_pdf"));
                    fc.setInitialFileName(suggestedName);
                    fc.getExtensionFilters().add(
                            new javafx.stage.FileChooser.ExtensionFilter("PDF", "*.pdf"));
                    java.io.File target = fc.showSaveDialog(
                            owner.getScene() == null ? null : owner.getScene().getWindow());
                    if (target == null) return;
                    try {
                        java.nio.file.Files.write(target.toPath(), bytes);
                        showInfo(tt.apply("accounting.fin.export_ok_title"),
                                tt.apply("accounting.fin.export_ok_body") + "\n" + target.getAbsolutePath());
                    } catch (Exception ex) {
                        showError(tt.apply("accounting.fin.export_fail"), ex.getMessage());
                    }
                },
                err -> showError(tt.apply("accounting.fin.export_fail"), err));
    }

    private void renderProjection(AccountingModels.ClosingProjection p) {
        finProjection.getChildren().clear();
        finProjection.getChildren().addAll(
                kpiCard(tt.apply("accounting.fin.result_ytd"), money(p.resultToDate()),
                        tt.apply("accounting.fin.months_elapsed").replace("{n}", String.valueOf(p.monthsElapsed())),
                        p.resultToDate().signum() >= 0 ? "#2e7d32" : "#c62828"),
                kpiCard(tt.apply("accounting.fin.projected_result"), money(p.projectedResult()),
                        tt.apply("accounting.fin.year_end"),
                        p.projectedResult().signum() >= 0 ? "#2e7d32" : "#c62828"),
                kpiCard(tt.apply("accounting.fin.estimated_is"), money(p.estimatedCorporateTax()),
                        tt.apply("accounting.fin.is_rate"), "#1565c0"),
                kpiCard(tt.apply("accounting.fin.after_tax"), money(p.projectedAfterTax()), null,
                        p.projectedAfterTax().signum() >= 0 ? "#2e7d32" : "#c62828")
        );
    }

    private String monthName(int m) {
        if (m < 1 || m > 12) return String.valueOf(m);
        return java.time.Month.of(m).getDisplayName(
                java.time.format.TextStyle.FULL,
                java.util.Locale.forLanguageTag("es-ES"));
    }

    private void renderFinancials(AccountingModels.ClientFinancials f) {
        // M130-2 — se guarda la referencia para poder colar la tarjeta del 130
        // JUSTO detras de la del 303 (van juntas: son las dos estimaciones
        // fiscales del periodo).
        Node card303 = kpiCard(tt.apply("accounting.fin.model303"), money(f.model303Estimated()),
                tt.apply("accounting.fin.estimated"), "#6e6e6e");
        finCards.getChildren().clear();
        finCards.getChildren().addAll(
                kpiCard(tt.apply("accounting.fin.income"), money(f.income()), null, "#2e7d32"),
                kpiCard(tt.apply("accounting.fin.expenses"), money(f.expenses()), null, "#c62828"),
                kpiCard(tt.apply("accounting.fin.result"), money(f.result()),
                        tt.apply("accounting.fin.margin") + " " + pctStr(f.marginPct()),
                        f.result().signum() >= 0 ? "#2e7d32" : "#c62828"),
                kpiCard(tt.apply("accounting.fin.personnel"), money(f.personnelCost()),
                        tt.apply("accounting.fin.over_income") + " " + pctStr(f.personnelRatioPct()), "#1565c0"),
                kpiCard(tt.apply("accounting.fin.expense_ratio"), pctStr(f.expenseRatioPct()),
                        tt.apply("accounting.fin.over_income"), "#6e6e6e"),
                kpiCard(tt.apply("accounting.fin.vat_charged"), money(f.vatCharged()), null, "#6e6e6e"),
                kpiCard(tt.apply("accounting.fin.vat_borne"), money(f.vatBorne()), null, "#6e6e6e"),
                card303,
                // Los subtítulos van CORTOS a propósito: la tarjeta mide 210px y
                // un texto largo se corta con "..." (visto en el smoke). Si ya
                // hay un dato que contar (vencidas / sin pagar), ese manda; el
                // "pulsa" solo aparece cuando no hay nada más que decir.
                kpiCardLink(tt.apply("accounting.fin.pending_collections"), money(f.pendingCollections()),
                        f.overdueInvoices() > 0
                                ? tt.apply("accounting.fin.overdue").replace("{n}", String.valueOf(f.overdueInvoices()))
                                : tt.apply("accounting.fin.see_invoices"),
                        f.overdueInvoices() > 0 ? "#c62828" : "#1565c0",
                        () -> router.navigateTo("billing", "PENDING")),
                kpiCardLink(tt.apply("accounting.fin.pending_payments"), money(f.pendingPayments()),
                        f.unpaidPurchaseInvoices() > 0
                                ? tt.apply("accounting.fin.unpaid_bills")
                                        .replace("{n}", String.valueOf(f.unpaidPurchaseInvoices()))
                                : tt.apply("accounting.fin.suppliers"),
                        "#1565c0",
                        () -> router.navigateTo("purchases", "PENDING"))
        );
        // M130-2 — el 130 solo lo presenta el autonomo en estimacion directa; en
        // una SL o en modulos la tarjeta NO se pinta (un "IRPF a pagar" ahi seria
        // informacion falsa). Lo decide el backend, misma regla que en el cuadro
        // del cliente no vinculado.
        if (f.model130Applicable()) {
            finCards.getChildren().add(finCards.getChildren().indexOf(card303) + 1,
                    kpiCard(tt.apply("accounting.fin.model130"), money(f.model130Estimated()),
                            tt.apply("accounting.fin.model130.quarter")
                                    .replace("{q}", String.valueOf(f.model130Quarter())),
                            "#6e6e6e"));
        }
        if (f.draftCount() > 0) {
            finDraftWarn.setText(tt.apply("accounting.fin.draft_warn")
                    .replace("{n}", String.valueOf(f.draftCount())));
            finDraftWarnBox.setVisible(true);
            finDraftWarnBox.setManaged(true);
        } else {
            finDraftWarnBox.setVisible(false);
            finDraftWarnBox.setManaged(false);
        }
        renderRecommendations(f);
    }

    /**
     * FIN-4 — recomendaciones prescriptivas derivadas de las cifras del
     * periodo. Reglas simples y honestas; se presentan como sugerencias a
     * revisar por el asesor (no decisiones automáticas).
     */
    private void renderRecommendations(AccountingModels.ClientFinancials f) {
        finRecommendations.getChildren().clear();
        java.util.List<Node> recs = new ArrayList<>();

        if (f.overdueInvoices() > 0) {
            recs.add(recLine("WARN", tt.apply("accounting.rec.overdue")
                    .replace("{n}", String.valueOf(f.overdueInvoices()))
                    .replace("{x}", money(f.pendingCollections()))));
        }
        if (f.result().signum() < 0) {
            recs.add(recLine("WARN", tt.apply("accounting.rec.loss")
                    .replace("{x}", money(f.result()))));
        }
        if (f.income().signum() > 0 && f.personnelRatioPct().compareTo(new BigDecimal("40")) > 0) {
            recs.add(recLine("WARN", tt.apply("accounting.rec.personnel_high")
                    .replace("{p}", pctStr(f.personnelRatioPct()))));
        }
        if (f.income().signum() > 0 && f.expenseRatioPct().compareTo(new BigDecimal("90")) > 0
                && f.result().signum() >= 0) {
            recs.add(recLine("INFO", tt.apply("accounting.rec.thin_margin")
                    .replace("{p}", pctStr(f.expenseRatioPct()))));
        }
        if (f.model303Estimated().signum() > 0) {
            recs.add(recLine("INFO", tt.apply("accounting.rec.vat_to_pay")
                    .replace("{x}", money(f.model303Estimated()))));
        } else if (f.model303Estimated().signum() < 0) {
            recs.add(recLine("INFO", tt.apply("accounting.rec.vat_to_offset")
                    .replace("{x}", money(f.model303Estimated().abs()))));
        }
        if (f.draftCount() > 0) {
            recs.add(recLine("INFO", tt.apply("accounting.rec.validate_drafts")
                    .replace("{n}", String.valueOf(f.draftCount()))));
        }

        if (recs.isEmpty()) {
            recs.add(recLine("OK", tt.apply("accounting.rec.all_good")));
        }
        finRecommendations.getChildren().addAll(recs);
    }

    private Node recLine(String severity, String text) {
        String color = switch (severity) {
            case "WARN" -> "#c62828";
            case "OK" -> "#2e7d32";
            default -> "#1565c0";
        };
        Label dot = new Label("●");
        dot.setStyle("-fx-text-fill: " + color + ";");
        Label msg = new Label(text);
        msg.setWrapText(true);
        HBox h = new HBox(8, dot, msg);
        HBox.setHgrow(msg, Priority.ALWAYS);
        h.setAlignment(Pos.TOP_LEFT);
        return h;
    }

    /**
     * PAGO-2 — Tarjeta KPI CLICABLE: además de la cifra, lleva a la pantalla
     * donde está el detalle que la explica.
     *
     * <p>El motivo (Benjamin, 2026-08-14): "el cobro es fácil saber cuál es la
     * factura, pero el pago no". El importe pendiente de pago es un saldo
     * contable (400/410), no una lista, así que la tarjeta por sí sola no
     * responde "¿qué facturas me faltan por pagar?". Pulsándola se abre
     * Compras y Gastos ya filtrado por pendientes.
     */
    private Node kpiCardLink(String title, String value, String subtitle, String accent,
                             Runnable onClick) {
        Node card = kpiCard(title, value, subtitle, accent);
        if (router == null) {
            return card; // sin shell no hay a dónde ir: tarjeta normal
        }
        card.setCursor(javafx.scene.Cursor.HAND);
        card.setOnMouseClicked(e -> onClick.run());
        return card;
    }

    /**
     * Tarjeta KPI: título arriba, valor grande con color de acento, subtítulo
     * opcional. DASH-E3 — el cuerpo se movió a {@code UiBuilders.kpiCard}
     * para que el cuadro de mando de Facturación use EXACTAMENTE el mismo
     * estilo. Este método se queda como atajo local (hay ~20 llamadas).
     */
    private Node kpiCard(String title, String value, String subtitle, String accent) {
        return com.benjagest.ui.support.UiBuilders.kpiCard(title, value, subtitle, accent);
    }

    private String money(BigDecimal v) {
        return MONEY.format(v == null ? BigDecimal.ZERO : v);
    }

    private String pctStr(BigDecimal v) {
        return (v == null ? "0" : v.toPlainString()) + " %";
    }

    // ====================================================================
    //  Tab: Cierre de ejercicio (CONS-CIERRE)
    // ====================================================================

    private TableView<FiscalYearCloseEntry> closesTable;
    private VBox closeDetailBox;

    private Node buildYearCloseTab() {
        int currentYear = LocalDate.now().getYear();

        ComboBox<Integer> yearCombo = new ComboBox<>();
        for (int y = currentYear; y >= currentYear - 6; y--) yearCombo.getItems().add(y);
        yearCombo.setValue(currentYear - 1); // se cierra el ejercicio anterior
        yearCombo.setPrefWidth(110);

        Button precalc = new Button(tt.apply("accounting.yc.precalculate"));
        precalc.getStyleClass().add("button-primary");
        precalc.setOnAction(e -> {
            Integer y = yearCombo.getValue();
            if (y == null) return;
            async(() -> api.precalculateYear(y),
                    entry -> { loadYearCloses(); selectYearInTable(y); },
                    err -> showError(tt.apply("accounting.yc.error_precalculate"), err));
        });

        Button preview = new Button(tt.apply("accounting.yc.preview_reg"));
        preview.setOnAction(e -> {
            Integer y = yearCombo.getValue();
            if (y == null) return;
            async(() -> api.previewRegularization(y),
                    this::showRegularizationPreview,
                    err -> showError(tt.apply("accounting.yc.error_preview"), err));
        });

        Button refresh = new Button(tt.apply("accounting.action.refresh"));
        refresh.setOnAction(e -> loadYearCloses());

        HBox toolbar = new HBox(8,
                new Label(tt.apply("accounting.yc.fiscal_year")), yearCombo,
                precalc, preview, refresh);
        toolbar.setAlignment(Pos.CENTER_LEFT);

        closesTable = new TableView<>();
        closesTable.setPlaceholder(new Label(tt.apply("accounting.yc.empty")));
        // Solo para quien paga Impuesto de Sociedades (ver loadYearCloses).
        TableColumn<FiscalYearCloseEntry, String> taxCol =
                colMoney(tt.apply("accounting.yc.col.tax"), FiscalYearCloseEntry::taxAmount, 110);
        TableColumn<FiscalYearCloseEntry, String> afterTaxCol =
                colMoney(tt.apply("accounting.yc.col.after_tax"), FiscalYearCloseEntry::resultAfterTax, 120);
        taxCol.setVisible(false);
        afterTaxCol.setVisible(false);
        corporateOnlyColumns = List.of(taxCol, afterTaxCol);
        closesTable.getColumns().addAll(List.of(
                col(tt.apply("accounting.yc.col.year"), c -> String.valueOf(c.periodYear()), 80),
                col(tt.apply("accounting.yc.col.status"), c -> tt.apply("accounting.yc.status." + c.status()), 120),
                colMoney(tt.apply("accounting.yc.col.income"), FiscalYearCloseEntry::incomeTotal, 120),
                colMoney(tt.apply("accounting.yc.col.expense"), FiscalYearCloseEntry::expenseTotal, 120),
                colMoney(tt.apply("accounting.yc.col.result"), FiscalYearCloseEntry::resultAmount, 120),
                taxCol, afterTaxCol,
                col(tt.apply("accounting.yc.col.closed_at"), c -> localDate(c.closedAt()), 160)
        ));
        closesTable.getSelectionModel().selectedItemProperty().addListener(
                (o, a, b) -> renderCloseDetail(b));
        // Tabla de ejercicios pequeña (pocos años): altura fija para que NO
        // empuje el detalle/pie de cierre fuera de la vista. El detalle es lo
        // interactivo (reservas/dividendos/cerrar) y ocupa el espacio sobrante.
        closesTable.setPrefHeight(200);
        closesTable.setMaxHeight(260);

        closeDetailBox = new VBox(8);
        closeDetailBox.setPadding(new Insets(8, 0, 0, 0));

        Label hint = new Label(tt.apply("accounting.yc.hint"));
        hint.setWrapText(true);
        hint.setStyle("-fx-text-fill: #6e6e6e;");

        VBox box = new VBox(10, hint, toolbar, closesTable, new Separator(), closeDetailBox);
        VBox.setVgrow(closeDetailBox, Priority.ALWAYS);
        box.setPadding(new Insets(8));
        loadYearCloses();
        return box;
    }

    private List<TableColumn<FiscalYearCloseEntry, String>> corporateOnlyColumns = List.of();

    private void loadYearCloses() {
        async(api::listYearCloses,
                rows -> {
                    boolean corporate = rows.stream().anyMatch(FiscalYearCloseEntry::corporateTax);
                    corporateOnlyColumns.forEach(c -> c.setVisible(corporate));
                    closesTable.setItems(FXCollections.observableArrayList(rows));
                    renderCloseDetail(closesTable.getSelectionModel().getSelectedItem());
                },
                err -> logSilent("year-close-load", err));
    }

    private void selectYearInTable(int year) {
        for (FiscalYearCloseEntry e : closesTable.getItems()) {
            if (e.periodYear() == year) { closesTable.getSelectionModel().select(e); break; }
        }
    }

    /** Pinta el panel de detalle/cierre para el ejercicio seleccionado. */
    /** Instante del servidor (UTC) como día local dd/MM/yyyy. */
    private static String localDate(String instant) {
        if (instant == null || instant.isBlank()) return "";
        try {
            return java.time.Instant.parse(instant).atZone(java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        } catch (java.time.format.DateTimeParseException ex) {
            return instant;
        }
    }

    private void renderCloseDetail(FiscalYearCloseEntry e) {
        if (closeDetailBox == null) return;
        closeDetailBox.getChildren().clear();
        if (e == null) {
            Label none = new Label(tt.apply("accounting.yc.select_hint"));
            none.setStyle("-fx-text-fill: #6e6e6e; -fx-font-style: italic;");
            closeDetailBox.getChildren().add(none);
            return;
        }

        Label title = new Label(tt.apply("accounting.yc.detail_title").replace("{y}", String.valueOf(e.periodYear())));
        title.setStyle("-fx-font-weight: bold; -fx-font-size: 13px;");

        VBox figures = new VBox(3,
                kv(tt.apply("accounting.yc.col.income"), eur(e.incomeTotal())),
                kv(tt.apply("accounting.yc.col.expense"), eur(e.expenseTotal())),
                kv(tt.apply("accounting.yc.col.result"), eur(e.resultAmount())));
        if (e.corporateTax()) {
            figures.getChildren().addAll(
                    kv(tt.apply("accounting.yc.col.tax"), eur(e.taxAmount())),
                    kv(tt.apply("accounting.yc.col.after_tax"), eur(e.resultAfterTax())));
        }

        if ("CLOSED".equals(e.status())) {
            Label closed = new Label(tt.apply("accounting.yc.is_closed"));
            closed.setStyle("-fx-text-fill: #1e7e34; -fx-font-weight: bold;");
            Button reopen = new Button(tt.apply("accounting.yc.reopen"));
            reopen.setOnAction(ev -> confirmReopen(e));
            closeDetailBox.getChildren().addAll(title, figures, closed, reopen);
            return;
        }

        // Autónomos y comunidades de bienes: no hay impuesto ni reparto que decidir.
        if (!e.corporateTax()) {
            Label personal = new Label(tt.apply("accounting.yc.personal_hint"));
            personal.setWrapText(true);
            personal.setStyle("-fx-text-fill: #6e6e6e;");
            Button closeBtn = new Button(tt.apply("accounting.yc.close"));
            closeBtn.getStyleClass().add("button-primary");
            closeBtn.setOnAction(ev -> confirmClose(e, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO));
            closeDetailBox.getChildren().addAll(title, figures, personal, closeBtn);
            return;
        }

        // PRE_CLOSE / REOPENED → permitir cerrar con aplicación de resultado.
        BigDecimal after = e.resultAfterTax() == null ? BigDecimal.ZERO : e.resultAfterTax();
        boolean profit = after.signum() >= 0;

        TextField reservesField = new TextField(profit ? after.toPlainString() : "0");
        TextField dividendsField = new TextField("0");
        TextField lossesField = new TextField(profit ? "0" : after.toPlainString());
        reservesField.setPrefWidth(140);
        dividendsField.setPrefWidth(140);
        lossesField.setPrefWidth(140);

        Label balanceHint = new Label();
        Runnable updateBalance = () -> {
            BigDecimal sum = parse(reservesField.getText())
                    .add(parse(dividendsField.getText()))
                    .add(parse(lossesField.getText()));
            BigDecimal diff = after.subtract(sum);
            if (diff.abs().compareTo(new BigDecimal("0.01")) <= 0) {
                balanceHint.setText(tt.apply("accounting.yc.balanced"));
                balanceHint.setStyle("-fx-text-fill: #1e7e34;");
            } else {
                balanceHint.setText(tt.apply("accounting.yc.unbalanced").replace("{d}", eur(diff)));
                balanceHint.setStyle("-fx-text-fill: #b00020;");
            }
        };
        reservesField.textProperty().addListener((o, a, b) -> updateBalance.run());
        dividendsField.textProperty().addListener((o, a, b) -> updateBalance.run());
        lossesField.textProperty().addListener((o, a, b) -> updateBalance.run());
        updateBalance.run();

        Label allocTitle = new Label(tt.apply("accounting.yc.allocation_title"));
        allocTitle.setStyle("-fx-font-weight: bold;");

        Button closeBtn = new Button(tt.apply("accounting.yc.close"));
        closeBtn.getStyleClass().add("button-primary");
        closeBtn.setOnAction(ev -> {
            BigDecimal sum = parse(reservesField.getText())
                    .add(parse(dividendsField.getText()))
                    .add(parse(lossesField.getText()));
            if (after.subtract(sum).abs().compareTo(new BigDecimal("0.01")) > 0) {
                showError(tt.apply("accounting.yc.error_close"),
                        tt.apply("accounting.yc.unbalanced").replace("{d}", eur(after.subtract(sum))));
                return;
            }
            confirmClose(e, parse(reservesField.getText()), parse(dividendsField.getText()),
                    parse(lossesField.getText()));
        });

        closeDetailBox.getChildren().addAll(title, figures, new Separator(),
                allocTitle,
                row(tt.apply("accounting.yc.reserves"), reservesField),
                row(tt.apply("accounting.yc.dividends"), dividendsField),
                row(tt.apply("accounting.yc.losses"), lossesField),
                balanceHint, closeBtn);
    }

    private void confirmClose(FiscalYearCloseEntry e, BigDecimal reserves, BigDecimal dividends,
                              BigDecimal losses) {
        Alert confirm = new Alert(AlertType.CONFIRMATION,
                tt.apply("accounting.yc.confirm_close").replace("{y}", String.valueOf(e.periodYear())),
                ButtonType.YES, ButtonType.NO);
        confirm.setHeaderText(null);
        // Texto largo: sin altura mínima, JavaFX lo corta con "...".
        confirm.getDialogPane().setPrefWidth(540);
        confirm.getDialogPane().setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE);
        confirm.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.YES) return;
            async(() -> api.closeYear(e.periodYear(),
                            reserves, dividends, losses, null),
                    done -> {
                        // El cierre crea asientos: Diario y saldos al día.
                        com.benjagest.ui.support.RefreshBus.emit(
                                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                        loadYearCloses();
                        selectYearInTable(e.periodYear());
                        new Alert(AlertType.INFORMATION,
                                tt.apply("accounting.yc.closed_ok").replace("{y}", String.valueOf(e.periodYear())))
                                .showAndWait();
                    },
                    err -> showError(tt.apply("accounting.yc.error_close"), err));
        });
    }

    private void confirmReopen(FiscalYearCloseEntry e) {
        Alert confirm = new Alert(AlertType.WARNING,
                tt.apply("accounting.yc.confirm_reopen").replace("{y}", String.valueOf(e.periodYear())),
                ButtonType.YES, ButtonType.NO);
        confirm.setHeaderText(null);
        confirm.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.YES) return;
            async(() -> api.reopenYear(e.periodYear(), "Reapertura desde UI"),
                    done -> {
                        com.benjagest.ui.support.RefreshBus.emit(
                                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                        loadYearCloses();
                        selectYearInTable(e.periodYear());
                    },
                    err -> showError(tt.apply("accounting.yc.error_reopen"), err));
        });
    }

    private void showRegularizationPreview(RegularizationPreviewEntry p) {
        String body = tt.apply("accounting.yc.col.income") + ":  " + eur(p.incomesTotal()) + "\n"
                + tt.apply("accounting.yc.col.expense") + ":  " + eur(p.expensesTotal()) + "\n"
                + tt.apply("accounting.yc.col.result") + ":  " + eur(p.resultAmount());
        Alert a = new Alert(AlertType.INFORMATION, body);
        a.setHeaderText(tt.apply("accounting.yc.preview_title").replace("{y}", String.valueOf(p.periodYear())));
        a.showAndWait();
    }

    private TableColumn<FiscalYearCloseEntry, String> colMoney(
            String header, Function<FiscalYearCloseEntry, BigDecimal> getter, double width) {
        return col(header, e -> eur(getter.apply(e)), width);
    }

    private HBox kv(String k, String v) {
        Label key = new Label(k + ":");
        key.setMinWidth(170);
        key.setStyle("-fx-text-fill: #6e6e6e;");
        Label val = new Label(v);
        val.setStyle("-fx-font-weight: bold;");
        HBox h = new HBox(8, key, val);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    /** Muestra un ComboBox de códigos con etiqueta traducida (prefijo + código).
     *  El valor seleccionado sigue siendo el código (lo que espera el backend). */
    private void localizeCombo(ComboBox<String> combo, String prefix) {
        combo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String code) { return code == null ? "" : tt.apply(prefix + code); }
            @Override public String fromString(String s) { return s; }
        });
    }

    private String eur(BigDecimal v) {
        if (v == null) return "0,00 €";
        return String.format(java.util.Locale.of("es", "ES"), "%,.2f €", v);
    }

    // ====================================================================
    //  Tab: Recurrentes
    // ====================================================================

    private TableView<RecurringTask> recurringTable;

    private Node buildRecurringTab() {
        recurringTable = new TableView<>();
        recurringTable.getColumns().addAll(List.of(
                col(tt.apply("accounting.col.rec_kind"), r -> tt.apply("accounting.rec_kind." + r.kind()), 150),
                col(tt.apply("accounting.col.name"), RecurringTask::name, 200),
                col(tt.apply("accounting.col.frequency"), r -> tt.apply("accounting.frequency." + r.frequency()), 110),
                col(tt.apply("accounting.col.day"), r -> r.dayOfMonth() == null ? "" : String.valueOf(r.dayOfMonth()), 50),
                col(tt.apply("accounting.col.next_run"), r -> r.nextRunDate() == null ? "" : r.nextRunDate().toString(), 110),
                col(tt.apply("accounting.col.last_run"), r -> r.lastRunDate() == null ? "" : r.lastRunDate().toString(), 110),
                col(tt.apply("accounting.col.status"), r -> r.lastRunStatus() == null ? "" : tt.apply("accounting.run_status." + r.lastRunStatus()), 80),
                col(tt.apply("accounting.col.times_run"), r -> String.valueOf(r.timesRun()), 80),
                col(tt.apply("accounting.col.times_failed"), r -> String.valueOf(r.timesFailed()), 70),
                col(tt.apply("accounting.col.active"), r -> r.active() ? "✓" : "✗", 60)
        ));

        Button refresh = new Button(tt.apply("accounting.action.refresh"));
        refresh.setOnAction(e -> loadRecurring());
        Button runNow = new Button(tt.apply("accounting.action.run_now"));
        runNow.setOnAction(e -> {
            RecurringTask sel = recurringTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            LocalDate today = LocalDate.now();
            var choice = com.benjagest.ui.support.RecurringRunPrompt.ask(sel, today, tt);
            if (choice.isEmpty()) return;
            async(() -> { api.runRecurringNow(sel.id(), today, choice.get().mode()); return null; },
                    v -> com.benjagest.ui.support.RefreshBus.emit(
                            com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                            com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                            com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                            com.benjagest.ui.support.RefreshBus.TOPIC_RECURRING),
                    err -> showError(tt.apply("accounting.error.run_now"), err));
        });
        Button toggle = new Button(tt.apply("accounting.action.toggle"));
        toggle.setOnAction(e -> {
            RecurringTask sel = recurringTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            async(() -> { api.setRecurringActive(sel.id(), !sel.active()); return null; },
                    v -> loadRecurring(),
                    err -> showError(tt.apply("accounting.error.toggle"), err));
        });

        HBox actions = new HBox(8, refresh, runNow, toggle);
        Label hint = new Label(tt.apply("accounting.recurring.hint"));
        hint.setStyle("-fx-text-fill: #6e6e6e;");
        VBox box = new VBox(8, hint, actions, recurringTable);
        VBox.setVgrow(recurringTable, Priority.ALWAYS);
        box.setPadding(new Insets(8));
        loadRecurring();
        return box;
    }

    private void loadRecurring() {
        async(() -> api.listRecurring(null, null),
                rows -> recurringTable.setItems(FXCollections.observableArrayList(rows)),
                err -> logSilent("load", err));
    }

    // ====================================================================
    //  Editor de asiento (DRAFT review + manual)
    // ====================================================================

    private void openEntryEditor(String entryId) {
        async(() -> {
            JournalEntryDetail detail = entryId == null ? null : api.getEntry(entryId);
            List<AccountSummary> accounts = api.listAccounts(null);
            return new Object[]{detail, accounts};
        }, result -> {
            JournalEntryDetail detail = (JournalEntryDetail) result[0];
            @SuppressWarnings("unchecked")
            List<AccountSummary> accounts = (List<AccountSummary>) result[1];
            buildEntryDialog(detail, accounts).show();
        }, err -> showError(tt.apply("accounting.error.load"), err));
    }

    private javafx.stage.Stage buildEntryDialog(JournalEntryDetail detail, List<AccountSummary> accounts) {
        DatePicker datePicker = new DatePicker(
                detail == null ? LocalDate.now() : detail.entryDate());
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(datePicker);
        TextArea conceptArea = new TextArea(detail == null ? "" : detail.concept());
        conceptArea.setPrefRowCount(2);

        TableView<EditableLine> linesTable = new TableView<>();
        linesTable.setEditable(true);
        ObservableList<EditableLine> lines = FXCollections.observableArrayList();
        if (detail != null) {
            for (JournalLine l : detail.lines()) {
                lines.add(EditableLine.from(l));
            }
        }
        if (lines.isEmpty()) {
            lines.add(new EditableLine());
            lines.add(new EditableLine());
        }
        linesTable.setItems(lines);

        // ME-2/ME-3 — paneles de asistencia (facturas pendientes del tercero +
        // cuentas sugeridas). Se rellenan al confirmar una cuenta.
        VBox openInvBox = new VBox(2);
        FlowPane suggestPane = new FlowPane(6, 6);
        Label suggestTitle = new Label(tt.apply("accounting.assist.suggestions"));
        suggestTitle.setStyle("-fx-font-weight: bold; -fx-font-size: 12px;");
        VBox assistBox = new VBox(6, openInvBox, suggestTitle, suggestPane);
        assistBox.setVisible(false);
        assistBox.setManaged(false);

        // Holder para refrescar los totales tras rellenar líneas desde una
        // factura (refreshTotals se define más abajo; aquí aún no existe).
        final Runnable[] refreshHolder = new Runnable[1];

        java.util.function.Consumer<String> loadAssist = code -> {
            if (code == null || code.isBlank()) return;
            java.util.List<String> present = new java.util.ArrayList<>();
            for (EditableLine l : lines) {
                String c = l.accountCodeProp.get();
                if (c != null && !c.isBlank()) present.add(c);
            }
            boolean tercero = code.startsWith("43") || code.startsWith("44")
                    || code.startsWith("40") || code.startsWith("41");
            if (tercero) {
                async(() -> api.openInvoicesForAccount(code),
                        invs -> renderEntryOpenInvoices(openInvBox, invs, lines, code, accounts,
                                () -> { if (refreshHolder[0] != null) refreshHolder[0].run(); }),
                        err -> openInvBox.getChildren().clear());
            } else {
                openInvBox.getChildren().clear();
            }
            async(() -> api.suggestAccounts(code, present),
                    sugg -> renderEntrySuggestions(suggestPane, suggestTitle, sugg, lines),
                    err -> { suggestPane.getChildren().clear(); });
            assistBox.setVisible(true);
            assistBox.setManaged(true);
        };

        TableColumn<EditableLine, String> accCol = new TableColumn<>(tt.apply("accounting.col.account"));
        accCol.setPrefWidth(220);
        accCol.setCellValueFactory(c -> c.getValue().accountCodeProp);
        // Editable via ComboBox de cuentas. ME-2/ME-3: al confirmar, asistencia.
        accCol.setCellFactory(c -> {
            AccountComboCell cell = new AccountComboCell(accounts);
            cell.setOnCommit(loadAssist);
            return cell;
        });

        TableColumn<EditableLine, String> descCol = new TableColumn<>(tt.apply("accounting.col.description"));
        descCol.setPrefWidth(260);
        descCol.setCellValueFactory(c -> c.getValue().descriptionProp);
        descCol.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        descCol.setOnEditCommit(e -> e.getRowValue().descriptionProp.set(e.getNewValue()));

        TableColumn<EditableLine, String> debitCol = new TableColumn<>(tt.apply("accounting.col.debit"));
        debitCol.setPrefWidth(110);
        debitCol.setCellValueFactory(c -> c.getValue().debitProp);
        debitCol.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        debitCol.setOnEditCommit(e -> e.getRowValue().debitProp.set(e.getNewValue()));

        TableColumn<EditableLine, String> creditCol = new TableColumn<>(tt.apply("accounting.col.credit"));
        creditCol.setPrefWidth(110);
        creditCol.setCellValueFactory(c -> c.getValue().creditProp);
        creditCol.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        creditCol.setOnEditCommit(e -> e.getRowValue().creditProp.set(e.getNewValue()));

        linesTable.getColumns().addAll(List.of(accCol, descCol, debitCol, creditCol));

        // ME-1 — Tab recorre la FILA (cuenta → descripción → debe → haber) y,
        // al final, salta a la cuenta de la siguiente línea (creándola si es la
        // última). Shift+Tab va hacia atrás. Sin esto, la traversal por defecto
        // de JavaFX baja a la cuenta de la línea siguiente.
        linesTable.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, ev -> {
            if (ev.getCode() != javafx.scene.input.KeyCode.TAB) return;
            ev.consume();
            int nCols = linesTable.getColumns().size();
            int row, col;
            javafx.scene.control.TablePosition<EditableLine, ?> editing = linesTable.getEditingCell();
            if (editing != null) {
                row = editing.getRow();
                col = linesTable.getColumns().indexOf(editing.getTableColumn());
            } else {
                var f = linesTable.getFocusModel().getFocusedCell();
                row = Math.max(0, f.getRow());
                col = f.getTableColumn() == null ? 0 : linesTable.getColumns().indexOf(f.getTableColumn());
                if (col < 0) col = 0;
            }
            int next = col + (ev.isShiftDown() ? -1 : 1);
            int nextRow = row;
            if (next >= nCols) { next = 0; nextRow = row + 1; }
            else if (next < 0) { next = nCols - 1; nextRow = row - 1; }
            if (nextRow < 0) { nextRow = 0; next = 0; }
            if (nextRow >= lines.size()) lines.add(new EditableLine());
            final int fr = nextRow;
            final TableColumn<EditableLine, ?> fc = linesTable.getColumns().get(next);
            javafx.application.Platform.runLater(() -> {
                linesTable.getSelectionModel().clearAndSelect(fr, fc);
                linesTable.getFocusModel().focus(fr, fc);
                linesTable.scrollTo(fr);
                linesTable.edit(fr, fc);
            });
        });

        Label totals = new Label();
        Runnable refreshTotals = () -> {
            BigDecimal sumD = BigDecimal.ZERO;
            BigDecimal sumC = BigDecimal.ZERO;
            for (EditableLine l : lines) {
                sumD = sumD.add(parse(l.debitProp.get()));
                sumC = sumC.add(parse(l.creditProp.get()));
            }
            BigDecimal diff = sumD.subtract(sumC);
            totals.setText("Debe: " + sumD + "   Haber: " + sumC + "   Diferencia: " + diff);
            totals.setStyle(diff.abs().compareTo(new BigDecimal("0.01")) <= 0
                    ? "-fx-text-fill: green;" : "-fx-text-fill: #b00;");
        };
        // Refresh totals al editar.
        lines.addListener((javafx.collections.ListChangeListener<EditableLine>) c -> refreshTotals.run());
        linesTable.setOnKeyReleased(e -> refreshTotals.run());
        linesTable.setOnMouseClicked(e -> refreshTotals.run());
        refreshTotals.run();
        refreshHolder[0] = refreshTotals; // ME-2 fase 2: refrescar totales al rellenar desde factura

        Button addLine = new Button("+ línea");
        addLine.setOnAction(e -> { lines.add(new EditableLine()); refreshTotals.run(); });
        Button removeLine = new Button("- línea");
        removeLine.setOnAction(e -> {
            EditableLine sel = linesTable.getSelectionModel().getSelectedItem();
            if (sel != null) { lines.remove(sel); refreshTotals.run(); }
        });

        Button save = new Button(tt.apply("accounting.action.save_draft"));
        Button post = new Button(tt.apply("accounting.action.validate"));
        Button cancel = new Button(tt.apply("accounting.action.close"));

        javafx.stage.Stage dialog = new javafx.stage.Stage();
        dialog.setTitle(detail == null
                ? tt.apply("accounting.dialog.new_entry")
                : tt.apply("accounting.dialog.review_entry") + " #" + detail.entryNumber());

        save.setOnAction(e -> persistEntry(detail, datePicker.getValue(),
                conceptArea.getText(), lines, accounts, false, dialog));
        post.setOnAction(e -> persistEntry(detail, datePicker.getValue(),
                conceptArea.getText(), lines, accounts, true, dialog));
        cancel.setOnAction(e -> dialog.close());

        javafx.scene.layout.FlowPane actions = com.benjagest.ui.support.UiBuilders.actionFlow(
                save, post, cancel, addLine, removeLine);

        VBox header = new VBox(4,
                row(tt.apply("accounting.field.date"), datePicker),
                row(tt.apply("accounting.field.concept"), conceptArea));

        // ASI-2 — un asiento ya validado NO se edita. El backend siempre lo
        // rechazó (409 "Solo se pueden editar asientos en DRAFT"), pero el
        // diálogo se abría con todo habilitado y el usuario solo lo descubría
        // al chocar. Ahora se ve de entrada: campos bloqueados, botones de
        // guardar/validar fuera, y un aviso que explica el camino correcto
        // (Anular con contraasiento). Solo se puede leer y cerrar.
        boolean readOnly = detail != null && !"DRAFT".equalsIgnoreCase(detail.status());
        if (readOnly) {
            datePicker.setDisable(true);
            conceptArea.setEditable(false);
            linesTable.setEditable(false);
            actions.getChildren().setAll(cancel);

            Label lockBadge = new Label(tt.apply("accounting.entry.read_only"));
            lockBadge.setWrapText(true);
            lockBadge.setStyle("-fx-background-color: #e7f1ff; -fx-padding: 6 10; "
                    + "-fx-background-radius: 4; -fx-text-fill: #084298;");
            header.getChildren().add(0, lockBadge);
        }

        if (detail != null && detail.autoProposed()) {
            Label propBadge = new Label(tt.apply("accounting.badge.auto_proposed")
                    + (detail.proposedConfidence() == null
                            ? "" : "  (" + detail.proposedConfidence() + "%)"));
            propBadge.setStyle("-fx-background-color: #fff3cd; -fx-padding: 4 8; "
                    + "-fx-background-radius: 4; -fx-text-fill: #856404;");
            header.getChildren().add(0, propBadge);
        }

        BorderPane body = new BorderPane();
        body.setPadding(new Insets(12));
        body.setTop(header);
        body.setCenter(linesTable);
        body.setBottom(new VBox(6, assistBox, totals, actions));

        // Visor PDF embebido si el asiento es DRAFT y tiene PDF asociado
        // (típico en asientos creados por multi-import de gastos/ventas).
        // Hacemos un GET asíncrono al endpoint del PDF; si llega bytes
        // (200), envolvemos el body en SplitPane con visor a la izquierda.
        // Si responde 404 o el asiento no es DRAFT, no pasa nada — el
        // diálogo sale como antes. Una vez validado, el PDF queda
        // archivado pero la UI no lo muestra.
        javafx.scene.Parent rootForScene = body;
        javafx.scene.control.SplitPane split = null;
        com.benjagest.ui.support.PdfViewer viewer = null;
        if (detail != null && "DRAFT".equalsIgnoreCase(detail.status())) {
            viewer = new com.benjagest.ui.support.PdfViewer();
            viewer.setPrefWidth(550);
            viewer.attachAutoDispose();
            split = new javafx.scene.control.SplitPane(viewer, body);
            split.setDividerPositions(0.50);
            rootForScene = split;
        }
        final com.benjagest.ui.support.PdfViewer finalViewer = viewer;
        final javafx.scene.control.SplitPane finalSplit = split;
        if (finalViewer != null) {
            // Background fetch: si llegan bytes, los carga; si no, ocultamos
            // el panel izquierdo del SplitPane para no dejar espacio vacío.
            final String entryIdFetch = detail.id();
            Thread fetch = new Thread(() -> {
                try {
                    byte[] bytes = api.downloadEntrySourcePdf(entryIdFetch);
                    javafx.application.Platform.runLater(() -> {
                        if (bytes != null && bytes.length > 0) {
                            finalViewer.loadFromBytes(bytes);
                        } else if (finalSplit != null) {
                            finalSplit.getItems().remove(finalViewer);
                        }
                    });
                } catch (Exception ex) {
                    // 404 normal cuando el asiento no tiene PDF: ocultar.
                    javafx.application.Platform.runLater(() -> {
                        if (finalSplit != null) {
                            finalSplit.getItems().remove(finalViewer);
                        }
                    });
                }
            }, "entry-source-pdf-fetch");
            fetch.setDaemon(true);
            fetch.start();
        }

        int w = rootForScene == body ? 900 : 1400;
        javafx.scene.Scene scene = new javafx.scene.Scene(rootForScene, w, 600);
        dialog.setScene(scene);
        return dialog;
    }

    /**
     * ME-2 — pinta las facturas pendientes del tercero bajo el asiento. Cada
     * una es CLICABLE (fase 2): al pulsarla, rellena la línea del tercero y la
     * contrapartida de tesorería (572) con el importe en el debe/haber correcto.
     */
    private void renderEntryOpenInvoices(VBox box,
            java.util.List<AccountingModels.OpenInvoice> invs,
            ObservableList<EditableLine> lines, String terceroCode,
            List<AccountSummary> accounts, Runnable onChange) {
        box.getChildren().clear();
        if (invs == null || invs.isEmpty()) return;
        Label title = new Label(tt.apply("accounting.assist.open_invoices"));
        title.setStyle("-fx-font-weight: bold; -fx-font-size: 12px;");
        box.getChildren().add(title);
        int shown = 0;
        for (AccountingModels.OpenInvoice oi : invs) {
            if (shown++ >= 8) {
                Label more = new Label("… +" + (invs.size() - 8));
                more.setStyle("-fx-text-fill:#6e6e6e; -fx-font-size:12px;");
                box.getChildren().add(more);
                break;
            }
            String text = (oi.number() == null ? "" : oi.number()) + "   ·   "
                    + (oi.date() == null ? "" : oi.date().toString()) + "   ·   "
                    + tt.apply("accounting.assist.pending") + " " + eur(oi.pending());
            javafx.scene.control.Hyperlink link = new javafx.scene.control.Hyperlink(text);
            link.setStyle("-fx-font-size:12px;");
            link.setOnAction(e -> applyOpenInvoice(lines, terceroCode, oi, accounts, onChange));
            box.getChildren().add(link);
        }
    }

    /**
     * Rellena el asiento a partir de una factura pendiente del tercero:
     * - Cliente (43x): Haber en la cuenta del cliente + Debe en tesorería (572).
     * - Proveedor (40x/41x): Debe en la cuenta del proveedor + Haber en tesorería.
     * El importe = pendiente de la factura. Tesorería por defecto 572 (banco);
     * el usuario puede cambiarla a 570 (caja) o editar lo que quiera.
     */
    private void applyOpenInvoice(ObservableList<EditableLine> lines, String terceroCode,
            AccountingModels.OpenInvoice oi, List<AccountSummary> accounts, Runnable onChange) {
        boolean cliente = terceroCode.startsWith("43") || terceroCode.startsWith("44");
        BigDecimal amt = oi.pending() == null ? BigDecimal.ZERO : oi.pending();
        String amtStr = amt.toPlainString();
        String concept = (cliente ? "Cobro factura " : "Pago factura ")
                + (oi.number() == null ? "" : oi.number());
        // Cuenta de tesorería REAL (572 banco) — resuelta del plan de la empresa.
        String treasuryCode = resolveCodeByPrefix(accounts, "572");

        // Línea del tercero (la que ya tiene su cuenta) o la primera en blanco.
        EditableLine tline = findLineByCode(lines, terceroCode);
        if (tline == null) { tline = firstBlankOrAdd(lines); tline.accountCodeProp.set(terceroCode); }
        if (cliente) { tline.creditProp.set(amtStr); tline.debitProp.set(""); }
        else { tline.debitProp.set(amtStr); tline.creditProp.set(""); }
        if (isBlank(tline.descriptionProp.get())) tline.descriptionProp.set(concept);

        // Contrapartida de tesorería (572 banco por defecto) en el lado opuesto.
        EditableLine treas = firstBlankOrAdd(lines);
        treas.accountCodeProp.set(treasuryCode);
        if (cliente) { treas.debitProp.set(amtStr); treas.creditProp.set(""); }
        else { treas.creditProp.set(amtStr); treas.debitProp.set(""); }
        if (isBlank(treas.descriptionProp.get())) treas.descriptionProp.set(concept);

        if (onChange != null) onChange.run();
    }

    /** Resuelve un código de cuenta existente por prefijo (exacto o la subcuenta más corta). */
    private String resolveCodeByPrefix(List<AccountSummary> accounts, String prefix) {
        if (accounts != null) {
            for (AccountSummary a : accounts) if (prefix.equals(a.code())) return a.code();
            String best = null;
            for (AccountSummary a : accounts) {
                if (a.code() != null && a.code().startsWith(prefix)
                        && (best == null || a.code().length() < best.length())) best = a.code();
            }
            if (best != null) return best;
        }
        return prefix;
    }

    private EditableLine findLineByCode(ObservableList<EditableLine> lines, String code) {
        for (EditableLine l : lines) if (code.equals(l.accountCodeProp.get())) return l;
        return null;
    }

    private EditableLine firstBlankOrAdd(ObservableList<EditableLine> lines) {
        for (EditableLine l : lines) {
            if (isBlank(l.accountCodeProp.get())) return l;
        }
        EditableLine l = new EditableLine();
        lines.add(l);
        return l;
    }

    private boolean isBlank(String s) { return s == null || s.isBlank(); }

    /** ME-3 — pinta las cuentas sugeridas como botones; un clic rellena una línea. */
    private void renderEntrySuggestions(FlowPane pane, Label title,
            java.util.List<AccountingModels.SuggestedAccount> sugg,
            ObservableList<EditableLine> lines) {
        pane.getChildren().clear();
        boolean any = sugg != null && !sugg.isEmpty();
        title.setVisible(any);
        title.setManaged(any);
        if (!any) return;
        for (AccountingModels.SuggestedAccount s : sugg) {
            Button b = new Button(s.code() + "  " + (s.name() == null ? "" : s.name()));
            b.setStyle("-fx-background-color:#eef2ff; -fx-text-fill:#1e3a8a; -fx-font-size:12px;");
            b.setOnAction(e -> applyEntrySuggestion(lines, s.code(), s.name()));
            pane.getChildren().add(b);
        }
    }

    /** Rellena la primera línea en blanco (o añade una) con la cuenta sugerida. */
    private void applyEntrySuggestion(ObservableList<EditableLine> lines, String code, String name) {
        EditableLine target = null;
        for (EditableLine l : lines) {
            if (l.accountCodeProp.get() == null || l.accountCodeProp.get().isBlank()) { target = l; break; }
        }
        if (target == null) { target = new EditableLine(); lines.add(target); }
        target.accountCodeProp.set(code);
        if ((target.descriptionProp.get() == null || target.descriptionProp.get().isBlank()) && name != null) {
            target.descriptionProp.set(name);
        }
    }

    private void persistEntry(JournalEntryDetail original, LocalDate entryDate,
                                String concept, ObservableList<EditableLine> editable,
                                List<AccountSummary> accounts, boolean post,
                                javafx.stage.Stage dialog) {
        // Mapear líneas editables a JournalLine resolviendo accountId por code.
        Map<String, AccountSummary> byCode = new java.util.HashMap<>();
        for (AccountSummary a : accounts) byCode.put(a.code(), a);

        List<JournalLine> lines = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        int idx = 0;
        for (EditableLine el : editable) {
            idx++;
            String code = el.accountCodeProp.get();
            if (code == null || code.isBlank()) {
                if (parse(el.debitProp.get()).signum() == 0
                        && parse(el.creditProp.get()).signum() == 0) continue;
                errors.add("Línea " + idx + ": falta cuenta");
                continue;
            }
            AccountSummary a = byCode.get(code);
            if (a == null) {
                // Si el código no está en el catálogo cargado pero PARECE
                // sub-cuenta de tercero (4000xxx proveedor / 4300xxx
                // cliente), no bloqueamos: el backend la auto-creará
                // tomando el nombre del tercero del concepto del asiento.
                // Esto replica el flujo "crea el tercero" que hace CONTENDO.
                if (looksLikeTerceroCode(code)) {
                    lines.add(new JournalLine(null, null, code, null,
                            el.descriptionProp.get(),
                            parse(el.debitProp.get()), parse(el.creditProp.get())));
                    continue;
                }
                errors.add("Línea " + idx + ": cuenta " + code + " no existe");
                continue;
            }
            lines.add(new JournalLine(null, a.id(), a.code(), a.name(),
                    el.descriptionProp.get(),
                    parse(el.debitProp.get()), parse(el.creditProp.get())));
        }
        if (!errors.isEmpty()) {
            showError("Datos inválidos", String.join("\n", errors));
            return;
        }

        // Detectar correcciones de cuenta vs original (para entrenar el modelo).
        List<Runnable> corrections = new ArrayList<>();
        if (original != null) {
            List<JournalLine> orig = original.lines();
            int min = Math.min(orig.size(), lines.size());
            for (int i = 0; i < min; i++) {
                JournalLine before = orig.get(i);
                JournalLine after = lines.get(i);
                if (before.accountId() != null && after.accountId() != null
                        && !before.accountId().equals(after.accountId())) {
                    final String oldId = before.accountId();
                    final String newId = after.accountId();
                    final String newCode = after.accountCode();
                    corrections.add(() -> {
                        try {
                            api.recordCorrection(original.id(), before.id(),
                                    oldId, newId, newCode,
                                    null, null,
                                    safeKeyword(original.concept()),
                                    null);
                        } catch (Exception ex) {
                            System.err.println("[acc-learn] no se registró corrección: " + ex.getMessage());
                        }
                    });
                }
            }
        }

        async(() -> {
            JournalEntryDetail saved;
            if (original == null) {
                saved = api.createEntry(entryDate, concept, lines, post);
            } else {
                saved = api.updateEntry(original.id(), entryDate, concept, lines, false);
                for (Runnable c : corrections) c.run();
                if (post) saved = api.postEntry(original.id());
            }
            return saved;
        }, saved -> {
            dialog.close();
            com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
        }, err -> showError(tt.apply("accounting.error.save"), err));
    }

    // ====================================================================
    //  Helpers
    // ====================================================================

    // ====================================================================
    //  REPORTS-UI — Libro Mayor, Sumas y Saldos, Balance de Situación, PyG
    // ====================================================================

    /**
     * Hace un ComboBox editable FILTRABLE al teclear: con el campo vacío muestra
     * TODAS las opciones; al escribir filtra por subcadena (código o nombre). Es
     * la versión local del helper de la app (AccountingScreen es clase aparte).
     */
    /** Libro Mayor: elige cuenta + rango → movimientos con saldo corriente. */
    private Node buildLedgerTab() {
        // Selector de cuenta = campo de texto + desplegable PROPIO (Popup con un
        // ListView que controlamos entero). Antes era un ComboBox editable, pero al
        // filtrar (setAll) con el popup abierto y navegar con flechas, el ListView
        // NATIVO del ComboBox petaba (IndexOutOfBounds, bug JavaFX JDK-8145517) y su
        // redirector de eventos se peleaba con nuestro handler. Con Popup propio no
        // hay redirección: el foco se queda en el campo y movemos la selección a mano.
        TextField accountField = new TextField();
        accountField.setPrefWidth(360);
        accountField.setPromptText(tt.apply("accounting.ledger.account"));
        javafx.scene.control.ListView<String> suggestions = new javafx.scene.control.ListView<>();
        suggestions.setPrefWidth(360);
        suggestions.setMaxHeight(240);
        suggestions.setFocusTraversable(false); // el foco se queda en el campo
        javafx.stage.Popup accountPopup = new javafx.stage.Popup();
        accountPopup.setAutoHide(true);
        accountPopup.getContent().add(suggestions);

        final java.util.Map<String, AccountSummary> accountsByLabel = new java.util.LinkedHashMap<>();
        final List<String> accountLabels = new ArrayList<>();
        // Suprime el filtro cuando cambiamos el texto por código (elegir/limpiar).
        final boolean[] suppress = {false};
        java.util.function.Consumer<List<AccountSummary>> fillAccounts = accts -> {
            accountsByLabel.clear();
            accountLabels.clear();
            for (AccountSummary a : accts) {
                String label = a.code() + " — " + a.name();
                accountsByLabel.put(label, a);
                accountLabels.add(label);
            }
        };

        Runnable showSuggest = () -> {
            if (suggestions.getItems().isEmpty()) { accountPopup.hide(); return; }
            if (!accountPopup.isShowing() && accountField.getScene() != null) {
                var b = accountField.localToScreen(accountField.getBoundsInLocal());
                suggestions.setPrefWidth(accountField.getWidth());
                accountPopup.show(accountField, b.getMinX(), b.getMaxY());
            }
        };
        Runnable filterSuggest = () -> {
            String q = accountField.getText() == null ? "" : accountField.getText().toLowerCase().trim();
            List<String> f = new ArrayList<>();
            for (String it : accountLabels) if (q.isEmpty() || it.toLowerCase().contains(q)) f.add(it);
            suggestions.getItems().setAll(f);
            if (f.isEmpty()) {
                accountPopup.hide();
            } else {
                suggestions.setPrefHeight(Math.min(240, f.size() * 26 + 4)); // no salir gigante con pocas
                suggestions.getSelectionModel().select(0);
                suggestions.scrollTo(0);
                showSuggest.run();
            }
        };
        accountField.textProperty().addListener((o, ov, nv) -> { if (!suppress[0]) filterSuggest.run(); });

        DatePicker from = new DatePicker(LocalDate.now().withDayOfYear(1));
        DatePicker to = new DatePicker(LocalDate.now().withMonth(12).withDayOfMonth(31));
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(from);
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(to);

        Label opening = new Label("");
        opening.getStyleClass().add("settings-hint");
        Label closing = new Label("");
        closing.setStyle("-fx-font-weight: bold;");
        // MAYOR-TOTALES — suma del Debe y del Haber del periodo. En una cuenta de
        // cliente: Debe = lo facturado, Haber = lo cobrado (el saldo final, lo
        // que aún debe, puede ser 0 aunque se le haya facturado mucho).
        Label debitTotal = new Label("");
        debitTotal.setStyle("-fx-font-weight: bold;");
        Label creditTotal = new Label("");
        creditTotal.setStyle("-fx-font-weight: bold;");

        TableView<AccountingModels.LedgerLineView> table = new TableView<>();
        table.getColumns().addAll(List.of(
                col(tt.apply("accounting.col.date"), m -> m.entryDate() == null ? "" : m.entryDate().toString(), 100),
                col(tt.apply("accounting.col.num"), m -> m.entryNumber() <= 0 ? "—" : String.valueOf(m.entryNumber()), 60),
                // El Mayor muestra el CONCEPTO del asiento (la glosa, igual que el
                // Diario); cae a la descripción de línea solo si el asiento no tiene
                // concepto. Antes priorizaba la descripción de línea, que a menudo es
                // el nombre de la cuenta (redundante en el Mayor de esa misma cuenta).
                col(tt.apply("accounting.col.concept"), m -> first(m.concept(), m.lineDescription()), 280),
                col(tt.apply("accounting.col.status"), m -> m.status() == null ? "" : tt.apply("accounting.status." + m.status()), 90),
                col(tt.apply("accounting.col.debit_total"), m -> eur(m.debit()), 110),
                col(tt.apply("accounting.col.credit_total"), m -> eur(m.credit()), 110),
                col(tt.apply("accounting.col.balance"), m -> eur(m.runningBalance()), 120)));
        VBox.setVgrow(table, Priority.ALWAYS);

        // runLedger(showErrors): resuelve la cuenta del campo y trae el mayor.
        // showErrors=false en las auto-ejecuciones (cambio de fecha) para no soltar
        // un diálogo si aún no hay cuenta elegida. Ya NO hay botón "Ver": el mayor
        // se trae solo al elegir cuenta y al cambiar las fechas.
        java.util.function.Consumer<Boolean> runLedger = showErrors -> {
            AccountSummary sel = accountsByLabel.get(accountField.getText());
            if (sel == null) {
                if (showErrors) showError(tt.apply("accounting.report.fail"), tt.apply("accounting.ledger.pick_account"));
                return;
            }
            final String accId = sel.id();
            async(() -> api.ledger(accId, from.getValue(), to.getValue()), lv -> {
                table.setItems(FXCollections.observableArrayList(lv.movements()));
                opening.setText(tt.apply("accounting.ledger.opening") + " " + eur(lv.openingBalance()));
                closing.setText(tt.apply("accounting.ledger.closing") + " " + eur(lv.closingBalance()));
                java.math.BigDecimal sumD = java.math.BigDecimal.ZERO, sumH = java.math.BigDecimal.ZERO;
                for (var mv : lv.movements()) {
                    if (mv.debit() != null) sumD = sumD.add(mv.debit());
                    if (mv.credit() != null) sumH = sumH.add(mv.credit());
                }
                debitTotal.setText(tt.apply("accounting.ledger.debit_total") + " " + eur(sumD));
                creditTotal.setText(tt.apply("accounting.ledger.credit_total") + " " + eur(sumH));
            }, err -> { if (showErrors) showError(tt.apply("accounting.report.fail"), err); });
        };
        // PLAN-REFRESH: recarga las cuentas y, DESPUÉS (no en paralelo: el mayor
        // resuelve la cuenta elegida contra la lista recién cargada), los
        // movimientos y saldos de la cuenta que se esté viendo.
        Runnable loadAccounts = () -> async(() -> api.listAccounts(null), accts -> {
            fillAccounts.accept(accts);
            runLedger.accept(false);
        }, err -> logSilent("ledger-accounts", err));
        // Elegir la cuenta resaltada (o la primera) → rellena el campo y lanza la
        // consulta. Sirve para Enter y para el clic en el desplegable.
        Runnable pickAndRun = () -> {
            String sel = suggestions.getSelectionModel().getSelectedItem();
            if (sel == null && !suggestions.getItems().isEmpty()) sel = suggestions.getItems().get(0);
            if (sel != null) {
                suppress[0] = true;
                try { accountField.setText(sel); accountField.positionCaret(sel.length()); }
                finally { suppress[0] = false; }
                accountPopup.hide();
                runLedger.accept(true);
            }
        };
        suggestions.setOnMouseClicked(e -> pickAndRun.run());
        accountField.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, e -> {
            switch (e.getCode()) {
                case DOWN -> {
                    if (!accountPopup.isShowing()) {
                        filterSuggest.run();
                    } else {
                        int n = suggestions.getItems().size();
                        if (n > 0) {
                            int i = suggestions.getSelectionModel().getSelectedIndex();
                            int next = Math.min(n - 1, i < 0 ? 0 : i + 1);
                            suggestions.getSelectionModel().select(next);
                            suggestions.scrollTo(next);
                        }
                    }
                    e.consume();
                }
                case UP -> {
                    int n = suggestions.getItems().size();
                    if (n > 0) {
                        int i = suggestions.getSelectionModel().getSelectedIndex();
                        int next = Math.max(0, i < 0 ? 0 : i - 1);
                        suggestions.getSelectionModel().select(next);
                        suggestions.scrollTo(next);
                    }
                    e.consume();
                }
                case ENTER -> { pickAndRun.run(); e.consume(); }
                case ESCAPE -> accountPopup.hide();
                default -> { }
            }
        });
        // Auto-ejecución: al cambiar las fechas (silenciosa si aún no hay cuenta).
        from.valueProperty().addListener((o, ov, nv) -> runLedger.accept(false));
        to.valueProperty().addListener((o, ov, nv) -> runLedger.accept(false));

        Button clear = new Button(tt.apply("accounting.filter.clear"));
        clear.setOnAction(e -> {
            suppress[0] = true;
            try { accountField.clear(); } finally { suppress[0] = false; }
            accountPopup.hide();
            from.setValue(LocalDate.now().withDayOfYear(1));
            to.setValue(LocalDate.now().withMonth(12).withDayOfMonth(31));
            table.getItems().clear();
            opening.setText("");
            closing.setText("");
        });

        Button exportPdf = new Button(tt.apply("accounting.fin.export_pdf"));
        exportPdf.setOnAction(e -> {
            AccountSummary sel = accountsByLabel.get(accountField.getText());
            if (sel == null) { showError(tt.apply("accounting.report.fail"), tt.apply("accounting.ledger.pick_account")); return; }
            final String accId = sel.id();
            final String code = sel.code();
            savePdf(() -> api.ledgerPdf(accId, from.getValue(), to.getValue()),
                    "mayor-" + code + ".pdf", accountField);
        });

        HBox filters = new HBox(8,
                new Label(tt.apply("accounting.ledger.account")), accountField,
                new Label(tt.apply("accounting.filter.from")), from,
                new Label(tt.apply("accounting.filter.to")), to, clear, exportPdf);
        filters.setAlignment(Pos.CENTER_LEFT);
        // Saldos de apertura/final ARRIBA de la tabla: siempre visibles sin
        // hacer scroll hasta el fondo (la tabla de movimientos puede ser larga).
        HBox totals = new HBox(16, opening, debitTotal, creditTotal, closing);
        totals.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, filters, totals, table);
        box.setPadding(new Insets(8));
        VBox.setVgrow(box, Priority.ALWAYS);

        // Auto-refresh (CLAUDE.md §4). La pestaña se cachea en el TabPane; sin esto,
        // las subcuentas de tercero creadas al importar el diario (p.ej. proveedores
        // 40xx) no aparecían en el combo del Mayor hasta reiniciar. Recarga las
        // cuentas cada vez que la pestaña se muestra y, mientras está visible, se
        // suscribe a TOPIC_ACCOUNTS_CATALOG (que emite la importación al crear cuentas).
        //
        // PLAN-REFRESH (2026-12-19): solo escuchaba TOPIC_ACCOUNTS_CATALOG, que
        // únicamente emite la importación. Guardar un gasto de un proveedor NUEVO
        // crea su 40x en el backend pero emite PURCHASES/JOURNAL, así que el Mayor
        // no la veía hasta reiniciar (el TabPane mantiene la pestaña en la escena
        // y este listener no vuelve a dispararse). Ahora escucha todos los topics
        // tras los que puede haber cuentas nuevas (RefreshBus.ACCOUNT_CATALOG_SOURCES).
        box.sceneProperty().addListener((obs, oldScene, newScene) -> {
            for (String topic : com.benjagest.ui.support.RefreshBus.ACCOUNT_CATALOG_SOURCES) {
                if (newScene != null) {
                    com.benjagest.ui.support.RefreshBus.subscribe(topic, loadAccounts);
                } else {
                    com.benjagest.ui.support.RefreshBus.unsubscribe(topic, loadAccounts);
                }
            }
            if (newScene != null) loadAccounts.run();
        });
        return box;
    }

    /** Balance de Sumas y Saldos: por rango, debe/haber/saldo por cuenta + totales. */
    private Node buildTrialBalanceTab() {
        DatePicker from = new DatePicker(LocalDate.now().withDayOfYear(1));
        DatePicker to = new DatePicker(LocalDate.now().withMonth(12).withDayOfMonth(31));
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(from);
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(to);
        TextField prefix = new TextField();
        prefix.setPromptText(tt.apply("accounting.trial.prefix_prompt"));
        prefix.setPrefColumnCount(6);

        TableView<AccountingModels.TrialBalanceRow> table = new TableView<>();
        table.getColumns().addAll(List.of(
                col(tt.apply("accounting.col.account_code"), AccountingModels.TrialBalanceRow::code, 90),
                col(tt.apply("accounting.col.account_name"), AccountingModels.TrialBalanceRow::name, 280),
                col(tt.apply("accounting.col.debit_total"), r -> eur(r.totalDebit()), 110),
                col(tt.apply("accounting.col.credit_total"), r -> eur(r.totalCredit()), 110),
                col(tt.apply("accounting.trial.debtor"), r -> eur(r.saldoDeudor()), 110),
                col(tt.apply("accounting.trial.creditor"), r -> eur(r.saldoAcreedor()), 110)));
        VBox.setVgrow(table, Priority.ALWAYS);

        Label totals = new Label("");
        totals.setStyle("-fx-font-weight: bold;");

        Button view = new Button(tt.apply("accounting.action.view"));
        view.getStyleClass().add("primary-button");
        Runnable reloadTrial = () -> async(() -> api.trialBalance(from.getValue(), to.getValue(),
                prefix.getText() == null ? null : prefix.getText().trim()), rows -> {
            table.setItems(FXCollections.observableArrayList(rows));
            BigDecimal td = BigDecimal.ZERO, tc = BigDecimal.ZERO, sd = BigDecimal.ZERO, sa = BigDecimal.ZERO;
            for (var r : rows) {
                td = td.add(r.totalDebit() == null ? BigDecimal.ZERO : r.totalDebit());
                tc = tc.add(r.totalCredit() == null ? BigDecimal.ZERO : r.totalCredit());
                sd = sd.add(r.saldoDeudor() == null ? BigDecimal.ZERO : r.saldoDeudor());
                sa = sa.add(r.saldoAcreedor() == null ? BigDecimal.ZERO : r.saldoAcreedor());
            }
            totals.setText(tt.apply("accounting.trial.totals")
                    .replace("{debit}", eur(td)).replace("{credit}", eur(tc))
                    .replace("{debtor}", eur(sd)).replace("{creditor}", eur(sa)));
        }, err -> showError(tt.apply("accounting.report.fail"), err));
        view.setOnAction(e -> reloadTrial.run());
        // AUTO-REFRESH (CLAUDE.md §4) — Benjamin, 2026-09-05: "lo he reclasificado
        // al banco, pero no se actualiza en sumas y saldos, en cambio en balance
        // de situacion si sale actualizado". La accion SI emitia TOPIC_JOURNAL
        // (showReclassifyDialog); lo que faltaba era que estas pestanas
        // ESCUCHARAN. Se quedaban con lo cargado y el asesor veia un apunte que
        // ya no existia (uno anulado al reclasificar) hasta volver a pulsar Ver.
        // Solo se recarga si ya se habia consultado: si no hay nada en pantalla,
        // no hay nada que refrescar.
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                () -> { if (!table.getItems().isEmpty()) reloadTrial.run(); }, table);

        // SYS-DESGLOSE (2026-09-05, peticion Benjamin) - "cuando miro la cuenta
        // en sumas y saldos, o balance de situacion, no me salen las facturas
        // [...] podemos hacer que nos ensene en sumas y saldos a que se refiere
        // ese importe, cuando por ejemplo tenemos en generico un importe y
        // pertenece a varios terceros".
        //
        // Doble clic en la fila = de que se compone ese saldo. Reusa el endpoint
        // del Libro Mayor, que ya devuelve movimiento a movimiento con su saldo
        // acumulado; lo que faltaba era poder llegar a el desde aqui sin tener
        // que cambiar de pestana y volver a teclear la cuenta.
        table.setRowFactory(tv -> {
            javafx.scene.control.TableRow<AccountingModels.TrialBalanceRow> row =
                    new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(ev -> {
                if (ev.getClickCount() == 2 && !row.isEmpty()) {
                    showAccountBreakdown(row.getItem(), from.getValue(), to.getValue());
                }
            });
            return row;
        });
        // Boton explicito ADEMAS del doble clic: un doble clic sin nada que lo
        // anuncie no lo encuentra nadie (lo comprobo Benjamin: "hago doble clic
        // y no abre ningun apunte"). El boton se enciende al seleccionar fila.
        Button breakdownBtn = new Button(tt.apply("accounting.trial.breakdown"));
        breakdownBtn.setDisable(true);
        table.getSelectionModel().selectedItemProperty().addListener(
                (o, ov, nv) -> breakdownBtn.setDisable(nv == null));
        breakdownBtn.setOnAction(e -> showAccountBreakdown(
                table.getSelectionModel().getSelectedItem(), from.getValue(), to.getValue()));

        Label dblHint = new Label(tt.apply("accounting.trial.dblclick_hint"));
        dblHint.setWrapText(true);
        dblHint.getStyleClass().add("settings-hint");

        Button exportPdf = new Button(tt.apply("accounting.fin.export_pdf"));
        exportPdf.setOnAction(e -> savePdf(() -> api.trialBalancePdf(from.getValue(), to.getValue(),
                prefix.getText() == null ? null : prefix.getText().trim()),
                "sumas-y-saldos.pdf", view));

        HBox filters = new HBox(8,
                new Label(tt.apply("accounting.filter.from")), from,
                new Label(tt.apply("accounting.filter.to")), to,
                new Label(tt.apply("accounting.trial.prefix")), prefix,
                view, breakdownBtn, exportPdf);
        filters.setAlignment(Pos.CENTER_LEFT);
        // Totales ARRIBA de la tabla: siempre visibles sin scroll al fondo.
        // dblHint explica el atajo del doble clic, que si no es invisible.
        VBox box = new VBox(10, filters, totals, dblHint, table);
        box.setPadding(new Insets(8));
        VBox.setVgrow(box, Priority.ALWAYS);
        return box;
    }

    /** Balance de Situación a una fecha: Activo vs Pasivo + PN por masas. */
    /**
     * SYS-DESGLOSE - Movimientos que componen el saldo de una cuenta, tal cual
     * los devuelve el Libro Mayor. Responde a la pregunta de Benjamin: cuando la
     * cuenta es una generica y su saldo viene de varios terceros, aqui se ve
     * asiento a asiento de donde sale cada euro.
     */
    private void showAccountBreakdown(AccountingModels.TrialBalanceRow account,
                                      LocalDate from, LocalDate to) {
        if (account == null) return;
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setResizable(true);
        dlg.setTitle(account.code() + "  " + account.name());
        dlg.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        TableView<AccountingModels.LedgerLineView> t = new TableView<>();
        t.getStyleClass().add("data-table");
        t.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        t.setPlaceholder(new Label(tt.apply("accounting.report.empty")));
        t.getColumns().addAll(List.of(
                col(tt.apply("accounting.col.date"),
                        m -> m.entryDate() == null ? "" : m.entryDate().toString(), 100),
                col(tt.apply("accounting.col.number"), m -> String.valueOf(m.entryNumber()), 70),
                col(tt.apply("accounting.col.concept"),
                        m -> m.lineDescription() != null && !m.lineDescription().isBlank()
                                ? m.lineDescription() : m.concept(), 300),
                col(tt.apply("accounting.col.debit"), m -> money(m.debit()), 110),
                col(tt.apply("accounting.col.credit"), m -> money(m.credit()), 110),
                col(tt.apply("accounting.col.balance"), m -> money(m.runningBalance()), 110)));

        Label totals = new Label("");
        totals.setStyle("-fx-font-weight: bold;");
        Label hint = new Label(tt.apply("accounting.breakdown.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        VBox box = new VBox(10, hint, totals, t);
        box.setPadding(new Insets(12));
        VBox.setVgrow(t, Priority.ALWAYS);
        dlg.getDialogPane().setContent(box);
        dlg.getDialogPane().setPrefSize(900, 560);
        dlg.getDialogPane().setMinWidth(700);

        async(() -> api.ledger(account.accountId(), from, to), view -> {
            t.setItems(FXCollections.observableArrayList(
                    view.movements() == null ? List.of() : view.movements()));
            totals.setText(tt.apply("accounting.breakdown.totals")
                    .replace("{n}", String.valueOf(
                            view.movements() == null ? 0 : view.movements().size()))
                    .replace("{balance}", eur(view.closingBalance())));
        }, err -> showError(tt.apply("accounting.report.fail"), err));

        dlg.showAndWait();
    }

    private Node buildBalanceSheetTab() {
        DatePicker asOf = new DatePicker(LocalDate.now());
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(asOf);
        VBox content = new VBox(12);
        content.setPadding(new Insets(8));
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(content);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        Button view = new Button(tt.apply("accounting.action.view"));
        view.getStyleClass().add("primary-button");
        Runnable reloadBalance = () -> async(() -> api.balanceSheet(asOf.getValue()), bs -> {
            content.getChildren().setAll(
                    sectionGroup(tt.apply("accounting.balance.activo"), bs.activo(), bs.totalActivo()),
                    new javafx.scene.control.Separator(),
                    sectionGroup(tt.apply("accounting.balance.pasivo"), bs.pasivo(), bs.totalPasivo()));
        }, err -> showError(tt.apply("accounting.report.fail"), err));
        view.setOnAction(e -> reloadBalance.run());
        // AUTO-REFRESH (CLAUDE.md §4) — igual que Sumas y saldos: al reclasificar
        // o validar un asiento, este informe se quedaba con lo cargado. Solo se
        // recarga si ya se habia consultado.
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                () -> { if (!content.getChildren().isEmpty()) reloadBalance.run(); }, content);

        Button exportPdf = new Button(tt.apply("accounting.fin.export_pdf"));
        exportPdf.setOnAction(e -> savePdf(() -> api.balanceSheetPdf(asOf.getValue()),
                "balance-" + asOf.getValue() + ".pdf", view));

        HBox filters = new HBox(8, new Label(tt.apply("accounting.balance.as_of")), asOf, view, exportPdf);
        filters.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, filters, scroll);
        box.setPadding(new Insets(8));
        VBox.setVgrow(box, Priority.ALWAYS);
        return box;
    }

    /** ECPN — Estado de Cambios en el Patrimonio Neto: saldo inicial/final + variación. */
    private Node buildEcpnTab() {
        DatePicker from = new DatePicker(LocalDate.now().withDayOfYear(1));
        DatePicker to = new DatePicker(LocalDate.now().withMonth(12).withDayOfMonth(31));
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(from);
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(to);
        TableView<AccountingModels.EquityMovementRow> table = new TableView<>();
        table.getColumns().addAll(List.of(
                col(tt.apply("accounting.col.account_code"), AccountingModels.EquityMovementRow::code, 90),
                col(tt.apply("accounting.col.account_name"), AccountingModels.EquityMovementRow::name, 280),
                col(tt.apply("accounting.ecpn.opening"), r -> eur(r.openingBalance()), 120),
                col(tt.apply("accounting.ecpn.closing"), r -> eur(r.closingBalance()), 120),
                col(tt.apply("accounting.ecpn.variation"), r -> eur(r.variation()), 120)));
        VBox.setVgrow(table, Priority.ALWAYS);
        Button view = new Button(tt.apply("accounting.action.view"));
        view.getStyleClass().add("primary-button");
        view.setOnAction(e -> async(() -> api.equityChanges(from.getValue(), to.getValue()),
                rows -> table.setItems(FXCollections.observableArrayList(rows)),
                err -> showError(tt.apply("accounting.report.fail"), err)));
        HBox filters = new HBox(8,
                new Label(tt.apply("accounting.filter.from")), from,
                new Label(tt.apply("accounting.filter.to")), to, view);
        filters.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, filters, table);
        box.setPadding(new Insets(8));
        VBox.setVgrow(box, Priority.ALWAYS);
        return box;
    }

    /** Cuenta de Pérdidas y Ganancias de un periodo. */
    private Node buildPygTab() {
        DatePicker from = new DatePicker(LocalDate.now().withDayOfYear(1));
        DatePicker to = new DatePicker(LocalDate.now().withMonth(12).withDayOfMonth(31));
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(from);
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(to);
        VBox content = new VBox(12);
        content.setPadding(new Insets(8));
        javafx.scene.control.ScrollPane scroll = new javafx.scene.control.ScrollPane(content);
        scroll.setFitToWidth(true);
        VBox.setVgrow(scroll, Priority.ALWAYS);

        Button view = new Button(tt.apply("accounting.action.view"));
        view.getStyleClass().add("primary-button");
        Runnable reloadPyg = () -> async(() -> api.profitAndLoss(from.getValue(), to.getValue()), pl -> {
            Label result = new Label(tt.apply("accounting.pyg.result") + " " + eur(pl.resultadoExplotacion()));
            result.setStyle("-fx-font-weight: bold; -fx-font-size: 14px;");
            content.getChildren().setAll(
                    sectionGroup(tt.apply("accounting.pyg.ingresos"), pl.ingresos(), pl.totalIngresos()),
                    new javafx.scene.control.Separator(),
                    sectionGroup(tt.apply("accounting.pyg.gastos"), pl.gastos(), pl.totalGastos()),
                    new javafx.scene.control.Separator(), result);
        }, err -> showError(tt.apply("accounting.report.fail"), err));
        view.setOnAction(e -> reloadPyg.run());
        // AUTO-REFRESH (CLAUDE.md §4) — igual que Sumas y saldos: al reclasificar
        // o validar un asiento, este informe se quedaba con lo cargado. Solo se
        // recarga si ya se habia consultado.
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                () -> { if (!content.getChildren().isEmpty()) reloadPyg.run(); }, content);

        Button exportPdf = new Button(tt.apply("accounting.fin.export_pdf"));
        exportPdf.setOnAction(e -> savePdf(() -> api.profitAndLossPdf(from.getValue(), to.getValue()),
                "pyg-" + from.getValue() + "_" + to.getValue() + ".pdf", view));

        HBox filters = new HBox(8,
                new Label(tt.apply("accounting.filter.from")), from,
                new Label(tt.apply("accounting.filter.to")), to, view, exportPdf);
        filters.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, filters, scroll);
        box.setPadding(new Insets(8));
        VBox.setVgrow(box, Priority.ALWAYS);
        return box;
    }

    /**
     * EXPORT-CONTABLE + EXT-IMPORT — exportar a otros programas (CSV/Contasol/
     * JSON) y reimportar. Formatos implementados en backend: CSV, CONTASOL,
     * JSON_BENJAGEST (A3/SAGE = pendientes en backend).
     */
    private Node buildExportImportTab() {
        // ----- Exportar -----
        Label expTitle = new Label(tt.apply("accounting.exchange.export_title"));
        expTitle.getStyleClass().add("settings-section-title");
        ComboBox<String> expFormat = new ComboBox<>(FXCollections.observableArrayList("CSV", "CONTASOL", "JSON_BENJAGEST"));
        localizeCombo(expFormat, "accounting.exchange.fmt.");
        expFormat.setValue("CSV");
        ComboBox<String> expTarget = new ComboBox<>(FXCollections.observableArrayList(
                "JOURNAL_ENTRIES", "ACCOUNTS", "CUSTOMERS", "SUPPLIERS",
                "INVOICES_SALES", "INVOICES_PURCHASE", "FIXED_ASSETS", "LOANS"));
        localizeCombo(expTarget, "accounting.exchange.target.");
        expTarget.setValue("JOURNAL_ENTRIES");
        DatePicker expFrom = new DatePicker(LocalDate.now().withDayOfYear(1));
        DatePicker expTo = new DatePicker(LocalDate.now().withMonth(12).withDayOfMonth(31));
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(expFrom);
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(expTo);
        javafx.scene.control.CheckBox expDrafts = new javafx.scene.control.CheckBox(tt.apply("accounting.exchange.include_drafts"));
        Button expBtn = new Button(tt.apply("accounting.exchange.export_btn"));
        expBtn.getStyleClass().add("primary-button");
        expBtn.setOnAction(e -> async(
                () -> api.exportAccounting(expFormat.getValue(), expTarget.getValue(),
                        expFrom.getValue(), expTo.getValue(), expDrafts.isSelected()),
                content -> {
                    javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
                    fc.setTitle(tt.apply("accounting.exchange.export_btn"));
                    String ext = "JSON_BENJAGEST".equals(expFormat.getValue()) ? ".json"
                            : "CONTASOL".equals(expFormat.getValue()) ? ".txt" : ".csv";
                    fc.setInitialFileName(expTarget.getValue().toLowerCase() + "-"
                            + LocalDate.now() + ext);
                    java.io.File f = fc.showSaveDialog(expBtn.getScene().getWindow());
                    if (f == null) return;
                    try {
                        java.nio.file.Files.writeString(f.toPath(), content == null ? "" : content);
                        showInfo(tt.apply("accounting.exchange.export_done"), f.getName());
                    } catch (java.io.IOException ex) {
                        showInfo(tt.apply("accounting.exchange.export_fail"), ex.getMessage());
                    }
                },
                err -> showError(tt.apply("accounting.exchange.export_fail"), err)));
        GridPane expG = new GridPane();
        expG.setHgap(10); expG.setVgap(8);
        expG.add(new Label(tt.apply("accounting.exchange.format")), 0, 0); expG.add(expFormat, 1, 0);
        expG.add(new Label(tt.apply("accounting.exchange.target")), 2, 0); expG.add(expTarget, 3, 0);
        expG.add(new Label(tt.apply("accounting.filter.from")), 0, 1); expG.add(expFrom, 1, 1);
        expG.add(new Label(tt.apply("accounting.filter.to")), 2, 1); expG.add(expTo, 3, 1);
        expG.add(expDrafts, 1, 2); expG.add(expBtn, 3, 2);

        // ----- Importar -----
        Label impTitle = new Label(tt.apply("accounting.exchange.import_title"));
        impTitle.getStyleClass().add("settings-section-title");
        // Sin opción CONTENDO: el diario histórico se detecta solo por su cabecera
        // (isContendoDiarioHeader) y se enruta al importador histórico, aunque el
        // formato elegido sea CSV. Ya no hay que seleccionarlo a mano.
        ComboBox<String> impFormat = new ComboBox<>(FXCollections.observableArrayList(
                "CSV", "CONTASOL", "JSON_BENJAGEST"));
        localizeCombo(impFormat, "accounting.exchange.fmt.");
        impFormat.setValue("CSV");
        ComboBox<String> impTarget = new ComboBox<>(FXCollections.observableArrayList(
                "JOURNAL_ENTRIES", "ACCOUNTS", "CUSTOMERS", "SUPPLIERS"));
        localizeCombo(impTarget, "accounting.exchange.target.");
        impTarget.setValue("JOURNAL_ENTRIES");
        Label impFile = new Label(tt.apply("bank.import.no_file"));
        impFile.setStyle("-fx-text-fill: #6e6e6e;");
        final java.io.File[] impChosen = {null};
        Button impPick = new Button(tt.apply("bank.import.pick_file"));
        impPick.setOnAction(e -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.getExtensionFilters().addAll(
                    new javafx.stage.FileChooser.ExtensionFilter("CSV / TXT / JSON", "*.csv", "*.txt", "*.json"),
                    new javafx.stage.FileChooser.ExtensionFilter("Todos", "*.*"));
            java.io.File f = fc.showOpenDialog(impPick.getScene().getWindow());
            if (f != null) { impChosen[0] = f; impFile.setText(f.getName()); }
        });
        Button impBtn = new Button(tt.apply("accounting.exchange.import_btn"));
        impBtn.setOnAction(e -> {
            if (impChosen[0] == null) { showInfo(tt.apply("accounting.exchange.import_title"), tt.apply("bank.import.missing")); return; }
            final java.io.File f = impChosen[0];
            // Autodeteccion: un diario CONTENDO se reconoce por su cabecera y se
            // enruta SIEMPRE al importador historico, aunque el formato elegido
            // sea otro. Asi el usuario no tiene que acertar "CSV_CONTENDO" a mano
            // (elegir CSV/JOURNAL_ENTRIES sobre un diario daba cientos de errores).
            String firstLine;
            try (java.io.BufferedReader br = java.nio.file.Files.newBufferedReader(f.toPath())) {
                firstLine = br.readLine();
            } catch (Exception ex) {
                showError(tt.apply("accounting.exchange.import_fail"),
                        ex.getMessage() == null ? ex.toString() : ex.getMessage());
                return;
            }
            if (isContendoDiarioHeader(firstLine)) {
                async(() -> {
                    String content = java.nio.file.Files.readString(f.toPath());
                    return api.importContendo(f.getName(), content);
                }, this::showContendoSummary,
                   err -> showError(tt.apply("accounting.exchange.import_fail"), err));
                return;
            }
            async(() -> {
                String content = java.nio.file.Files.readString(f.toPath());
                return api.importExternal(impFormat.getValue(), impTarget.getValue(), f.getName(), content);
            }, res -> {
                showInfo(tt.apply("accounting.exchange.import_done"), tt.apply("accounting.exchange.import_done_body")
                        .replace("{total}", String.valueOf(res.rowsTotal()))
                        .replace("{imported}", String.valueOf(res.rowsImported()))
                        .replace("{skipped}", String.valueOf(res.rowsSkipped()))
                        .replace("{errors}", String.valueOf(res.rowsAutoMatched())));
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                        com.benjagest.ui.support.RefreshBus.TOPIC_ACCOUNTS_CATALOG,
                        com.benjagest.ui.support.RefreshBus.TOPIC_CUSTOMERS,
                        com.benjagest.ui.support.RefreshBus.TOPIC_SUPPLIERS);
            }, err -> showError(tt.apply("accounting.exchange.import_fail"), err));
        });
        GridPane impG = new GridPane();
        impG.setHgap(10); impG.setVgap(8);
        impG.add(new Label(tt.apply("accounting.exchange.format")), 0, 0); impG.add(impFormat, 1, 0);
        impG.add(new Label(tt.apply("accounting.exchange.target")), 2, 0); impG.add(impTarget, 3, 0);
        impG.add(new Label(tt.apply("accounting.exchange.file")), 0, 1); impG.add(new HBox(8, impPick, impFile), 1, 1, 3, 1);
        impG.add(impBtn, 3, 2);

        Label hint = new Label(tt.apply("accounting.exchange.hint"));
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");

        VBox box = new VBox(14, expTitle, expG, new javafx.scene.control.Separator(),
                impTitle, impG, new javafx.scene.control.Separator(), hint);
        box.setPadding(new Insets(12));
        return box;
    }

    /**
     * ¿La primera línea es la cabecera de un diario contable CONTENDO
     * ({@code Asiento;Fecha;Cuenta;Nombre Cuenta;Debe;Haber;Concepto})? Se usa
     * para autodetectar el formato al importar y enrutar al importador histórico
     * sin que el usuario elija "CSV_CONTENDO" a mano. Espejo (otro módulo) de
     * {@code ContendoCsvParser.headerMatches}; tolera BOM y mayúsculas.
     */
    private static boolean isContendoDiarioHeader(String firstLine) {
        if (firstLine == null || firstLine.isBlank()) return false;
        String s = firstLine;
        if (!s.isEmpty() && s.charAt(0) == '﻿') s = s.substring(1); // BOM
        String[] cols = s.replace("\r", "").trim().toLowerCase().split(";", -1);
        String[] expected = {"asiento", "fecha", "cuenta", "nombre cuenta", "debe", "haber", "concepto"};
        if (cols.length < expected.length) return false;
        for (int i = 0; i < expected.length; i++) {
            if (!cols[i].trim().equals(expected[i])) return false;
        }
        return true;
    }

    /** Diálogo de resumen del import histórico CONTENDO + refresco de vistas. */
    private void showContendoSummary(AccountingModels.ContendoImportResult r) {
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setResizable(true);
        dlg.setTitle(tt.apply("accounting.contendo.summary.title"));
        dlg.getDialogPane().getButtonTypes().add(ButtonType.CLOSE);

        GridPane g = new GridPane();
        g.setHgap(14); g.setVgap(6);
        int row = 0;
        row = summaryRow(g, row, "accounting.contendo.summary.asientos", r.asientosImportados());
        row = summaryRow(g, row, "accounting.contendo.summary.ventas", r.facturasVenta());
        row = summaryRow(g, row, "accounting.contendo.summary.rectificativas", r.rectificativas());
        row = summaryRow(g, row, "accounting.contendo.summary.gastos", r.gastos());
        row = summaryRow(g, row, "accounting.contendo.summary.cobros", r.cobrosVinculados());
        row = summaryRow(g, row, "accounting.contendo.summary.pagos", r.pagosVinculados());
        row = summaryRow(g, row, "accounting.contendo.summary.clientes", r.clientesCreados());
        row = summaryRow(g, row, "accounting.contendo.summary.proveedores", r.proveedoresCreados());
        row = summaryRow(g, row, "accounting.contendo.summary.cuentas", r.cuentasCreadas());
        row = summaryRow(g, row, "accounting.contendo.summary.saltados", r.asientosSaltados());
        row = summaryRow(g, row, "accounting.contendo.summary.errores", r.errores());

        VBox content = new VBox(10, g);
        content.setPadding(new Insets(6));
        if (r.avisos() != null && !r.avisos().isEmpty()) {
            Label avisosTitle = new Label(tt.apply("accounting.contendo.summary.avisos"));
            avisosTitle.getStyleClass().add("settings-section-title");
            TextArea ta = new TextArea(String.join("\n", r.avisos()));
            ta.setEditable(false);
            ta.setWrapText(true);
            ta.setPrefRowCount(8);
            VBox.setVgrow(ta, Priority.ALWAYS);
            content.getChildren().addAll(avisosTitle, ta);
        }
        dlg.getDialogPane().setContent(content);
        dlg.getDialogPane().setPrefSize(560, 460);

        // Refresco automático de todas las vistas afectadas por el import.
        com.benjagest.ui.support.RefreshBus.emit(
                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                com.benjagest.ui.support.RefreshBus.TOPIC_CUSTOMERS,
                com.benjagest.ui.support.RefreshBus.TOPIC_SUPPLIERS,
                com.benjagest.ui.support.RefreshBus.TOPIC_ACCOUNTS_CATALOG);

        dlg.showAndWait();
    }

    private int summaryRow(GridPane g, int row, String key, int value) {
        g.add(new Label(tt.apply(key)), 0, row);
        Label v = new Label(String.valueOf(value));
        v.setStyle("-fx-font-weight: bold;");
        g.add(v, 1, row);
        return row + 1;
    }

    /** Renderiza un grupo (Activo/Pasivo/Ingresos/Gastos) con sus masas, líneas y total. */
    private VBox sectionGroup(String title, List<AccountingModels.ReportSection> sections, BigDecimal grandTotal) {
        VBox group = new VBox(8);
        Label header = new Label(title + "   " + eur(grandTotal));
        header.setStyle("-fx-font-weight: bold; -fx-font-size: 15px;");
        group.getChildren().add(header);
        if (sections != null) {
            for (var sec : sections) {
                Label secName = new Label(sec.name() + "   " + eur(sec.total()));
                secName.setStyle("-fx-font-weight: bold;");
                VBox secBox = new VBox(2, secName);
                secBox.setPadding(new Insets(0, 0, 0, 12));
                if (sec.items() != null) {
                    for (var it : sec.items()) {
                        Label line = new Label((it.code() == null ? "" : it.code() + "  ")
                                + (it.name() == null ? "" : it.name()) + "   " + eur(it.amount()));
                        line.setPadding(new Insets(0, 0, 0, 16));
                        secBox.getChildren().add(line);
                    }
                }
                group.getChildren().add(secBox);
            }
        }
        return group;
    }

    private TableView<DiaryEntry> createDiaryTable(boolean showConfidence) {
        TableView<DiaryEntry> table = new TableView<>();
        // Columna Nº con ordenación NUMÉRICA (no alfabética). Antes
        // "10" salía antes que "2" porque comparaba como String.
        // entry_number = 0 / NULL → DRAFT sin número aún (se asigna al
        // validar). Mostramos "—" en lugar de "0".
        TableColumn<DiaryEntry, Integer> colNum =
                new TableColumn<>(tt.apply("accounting.col.num"));
        colNum.setCellValueFactory(cd -> new javafx.beans.property.SimpleObjectProperty<>(
                cd.getValue().entryNumber()));
        colNum.setCellFactory(c -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(Integer v, boolean empty) {
                super.updateItem(v, empty);
                setText(empty || v == null || v <= 0 ? "—" : String.valueOf(v));
            }
        });
        colNum.setComparator(Integer::compare);
        colNum.setPrefWidth(60);
        table.getColumns().add(colNum);

        List<TableColumn<DiaryEntry, String>> cols = new ArrayList<>();
        cols.add(col(tt.apply("accounting.col.date"), e -> e.entryDate() == null ? "" : e.entryDate().toString(), 100));
        cols.add(col(tt.apply("accounting.col.concept"), DiaryEntry::concept, 280));
        cols.add(col(tt.apply("accounting.col.source"),
                e -> e.sourceType() == null ? tt.apply("accounting.source_type.MANUAL")
                        : tt.apply("accounting.source_type." + e.sourceType()), 160));
        cols.add(col(tt.apply("accounting.col.status"),
                e -> e.status() == null ? "" : tt.apply("accounting.status." + e.status()), 100));
        cols.add(col(tt.apply("accounting.col.debit_total"), e -> e.totalDebit() == null ? "" : e.totalDebit().toString(), 100));
        cols.add(col(tt.apply("accounting.col.credit_total"), e -> e.totalCredit() == null ? "" : e.totalCredit().toString(), 100));
        if (showConfidence) {
            cols.add(col(tt.apply("accounting.col.confidence"),
                    e -> e.proposedConfidence() == null ? "" : e.proposedConfidence() + "%", 90));
        }
        table.getColumns().addAll(cols);
        table.setRowFactory(tv -> {
            javafx.scene.control.TableRow<DiaryEntry> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && row.getItem() != null) {
                    openEntryEditor(row.getItem().id());
                }
            });
            return row;
        });
        return table;
    }

    private <T> TableColumn<T, String> col(String header, Function<T, String> getter, double width) {
        TableColumn<T, String> c = new TableColumn<>(header);
        c.setPrefWidth(width);
        c.setCellValueFactory(cd -> new SimpleStringProperty(getter.apply(cd.getValue())));
        return c;
    }

    private HBox row(String label, Node control) {
        HBox h = new HBox(8, new Label(label), control);
        h.setAlignment(Pos.CENTER_LEFT);
        if (control instanceof Region r) HBox.setHgrow(r, Priority.ALWAYS);
        return h;
    }

    private BigDecimal parse(String v) {
        if (v == null || v.isBlank()) return BigDecimal.ZERO;
        try { return new BigDecimal(v.replace(',', '.').trim()); }
        catch (Exception ex) { return BigDecimal.ZERO; }
    }

    private String first(String... s) {
        for (String x : s) if (x != null && !x.isBlank()) return x;
        return "";
    }

    private boolean empty(String s) { return s == null || s.isBlank(); }

    /**
     * ¿El código tiene pinta de sub-cuenta de tercero (proveedor 4000xxx
     * o cliente 4300xxx)? Si sí, la UI no debe bloquear: el backend la
     * crea con el nombre del tercero extraído del concepto del asiento.
     */
    private boolean looksLikeTerceroCode(String code) {
        if (code == null) return false;
        String c = code.trim();
        if (c.length() < 4) return false;
        return (c.startsWith("4000") || c.startsWith("4300"))
                && c.chars().allMatch(Character::isDigit);
    }

    private String safeKeyword(String concept) {
        if (concept == null) return null;
        String s = concept.toLowerCase().replaceAll("[^a-záéíóúñ ]", "").trim();
        if (s.isEmpty()) return null;
        String[] words = s.split("\\s+");
        Comparator<String> byLen = Comparator.comparingInt(String::length).reversed();
        java.util.Arrays.sort(words, byLen);
        return words[0].length() < 4 ? null : words[0];
    }

    /**
     * DUP-VALIDAR (2026-07-10) — si el error de validar es el 409 de gasto
     * duplicado ("DUPLICADO|deleteId=…|detalle"), pregunta al usuario:
     * eliminar el duplicado propuesto (el que NO está en una declaración
     * presentada), validar igualmente (no era un error de importación), o
     * cancelar. Devuelve true si el error era de duplicado y ya se gestionó.
     */
    /** DUP-SCAN — pide al backend los duplicados POSTED y avisa uno a uno. */
    private void scanForDuplicateExpenses() {
        async(() -> api.getExpenseDuplicates(), list -> {
            for (String[] dup : list) {
                String deleteId = dup[0], detail = dup[1];
                ButtonType deleteBt = new ButtonType(tt.apply("accounting.dup.delete"),
                        javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
                ButtonType cancelBt = new ButtonType(tt.apply("accounting.dup.cancel"),
                        javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
                Alert alert = new Alert(AlertType.WARNING, detail + "\n\n"
                        + tt.apply("accounting.dup.question"));
                alert.setHeaderText(tt.apply("accounting.dup.title"));
                alert.getButtonTypes().setAll(deleteId.isEmpty()
                        ? new ButtonType[]{cancelBt}
                        : new ButtonType[]{deleteBt, cancelBt});
                alert.getDialogPane().setPrefWidth(560);
                var choice = alert.showAndWait().orElse(cancelBt);
                if (choice == deleteBt && !deleteId.isEmpty()) {
                    async(() -> { api.deleteDuplicateExpense(deleteId); return null; },
                            ok -> com.benjagest.ui.support.RefreshBus.emit(
                                    com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL),
                            e2 -> showError(tt.apply("accounting.dup.title"), e2));
                }
            }
        }, err -> { /* silencioso: el barrido no debe molestar si falla */ });
    }

    private boolean handleDuplicateExpense(Throwable err, String entryId) {
        String msg = err == null || err.getMessage() == null ? "" : err.getMessage();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("DUPLICADO\\|deleteId=([^|\"\\\\]*)\\|([^\"\\\\]*)").matcher(msg);
        if (!m.find()) return false;
        String deleteId = m.group(1).trim();
        String detalle = m.group(2).trim();

        ButtonType deleteBt = new ButtonType(tt.apply("accounting.dup.delete"),
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        ButtonType forceBt = new ButtonType(tt.apply("accounting.dup.force"),
                javafx.scene.control.ButtonBar.ButtonData.OTHER);
        ButtonType cancelBt = new ButtonType(tt.apply("accounting.dup.cancel"),
                javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(AlertType.WARNING, detalle + "\n\n"
                + tt.apply("accounting.dup.question"));
        alert.setHeaderText(tt.apply("accounting.dup.title"));
        alert.getButtonTypes().setAll(deleteId.isEmpty()
                ? new ButtonType[]{forceBt, cancelBt}
                : new ButtonType[]{deleteBt, forceBt, cancelBt});
        alert.getDialogPane().setPrefWidth(560);
        var choice = alert.showAndWait().orElse(cancelBt);
        if (choice == deleteBt && !deleteId.isEmpty()) {
            async(() -> { api.deleteDuplicateExpense(deleteId); return null; },
                    ok -> com.benjagest.ui.support.RefreshBus.emit(
                            com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL),
                    e2 -> showError(tt.apply("accounting.dup.title"), e2));
        } else if (choice == forceBt) {
            async(() -> { api.postEntry(entryId, true); return null; },
                    ok -> com.benjagest.ui.support.RefreshBus.emit(
                            com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL),
                    e2 -> showError(tt.apply("accounting.error.accept"), e2));
        }
        return true;
    }

    private <T> void async(ApiCall<T> call, Consumer<T> ok, Consumer<Throwable> err) {
        Thread t = new Thread(() -> {
            try {
                T result = call.call();
                Platform.runLater(() -> ok.accept(result));
            } catch (Throwable ex) {
                Platform.runLater(() -> err.accept(ex));
            }
        }, "accounting-api");
        t.setDaemon(true);
        t.start();
    }

    private void showError(String title, Throwable err) {
        // Si la causa es sesión expirada, no abrumes al usuario con el
        // JSON técnico — mensaje claro y sugerencia de relogueo.
        if (err instanceof com.benjagest.ui.service.SessionExpiredException
                || (err.getCause() instanceof com.benjagest.ui.service.SessionExpiredException)) {
            Alert a = new Alert(AlertType.WARNING,
                    tt.apply("accounting.error.session_expired_body"));
            a.setHeaderText(tt.apply("accounting.error.session_expired_title"));
            a.showAndWait();
            return;
        }
        // Si el cuerpo del error contiene un mensaje útil del backend
        // (módulo no activo, rol no permitido), lo mostramos legible
        // en vez del JSON crudo.
        String raw = err.getMessage() == null ? err.toString() : err.getMessage();
        String friendly = extractBackendMessage(raw);
        Alert a = new Alert(AlertType.ERROR,
                title + (friendly == null ? "\n\n" + raw : "\n\n" + friendly));
        a.showAndWait();
    }

    /**
     * Si el JSON de error del backend incluye una propiedad "message"
     * (ej: {@code "message":"El modulo 'accounting' no esta activo..."}),
     * la extrae. Si no, devuelve null y el caller muestra el crudo.
     */
    private String extractBackendMessage(String body) {
        if (body == null) return null;
        int i = body.indexOf("\"message\":\"");
        if (i < 0) return null;
        int start = i + 11;
        int end = body.indexOf('"', start);
        if (end < 0) return null;
        String msg = body.substring(start, end);
        return msg.isBlank() ? null : msg.replace("\\\"", "\"");
    }

    private void showError(String title, String body) {
        Alert a = new Alert(AlertType.ERROR, title + "\n\n" + body);
        a.showAndWait();
    }

    private void showInfo(String title, String body) {
        Alert a = new Alert(AlertType.INFORMATION, body);
        a.setHeaderText(title);
        a.showAndWait();
    }

    /**
     * Loguea sin popup. Para errores de carga inicial: si el endpoint
     * devuelve [] vacío o falla, la tabla queda vacía pero no molestamos
     * al usuario con un Alert. Sólo las acciones explícitas del usuario
     * (botones Validar/Borrar/etc.) deben mostrar Alert al fallar.
     */
    private void logSilent(String where, Throwable err) {
        System.err.println("[accounting-ui:" + where + "] "
                + (err.getMessage() == null ? err.toString() : err.getMessage()));
    }

    @FunctionalInterface
    private interface ApiCall<T> { T call() throws Exception; }

    // ====================================================================
    //  Modelo editable + cell con ComboBox de cuentas
    // ====================================================================

    private static class EditableLine {
        SimpleStringProperty accountCodeProp = new SimpleStringProperty("");
        SimpleStringProperty descriptionProp = new SimpleStringProperty("");
        SimpleStringProperty debitProp = new SimpleStringProperty("");
        SimpleStringProperty creditProp = new SimpleStringProperty("");

        static EditableLine from(JournalLine l) {
            EditableLine e = new EditableLine();
            e.accountCodeProp.set(l.accountCode() == null ? "" : l.accountCode());
            e.descriptionProp.set(l.description() == null ? "" : l.description());
            e.debitProp.set(l.debit() == null || l.debit().signum() == 0
                    ? "" : l.debit().toPlainString());
            e.creditProp.set(l.credit() == null || l.credit().signum() == 0
                    ? "" : l.credit().toPlainString());
            return e;
        }
    }

    /**
     * Celda con ComboBox editable que filtra el listado en vivo al
     * teclear el código de cuenta. Comportamiento:
     *
     * <ul>
     *   <li>Al teclear "70" → muestra dropdown con todas las cuentas
     *       cuyo code empieza por "70" (700, 7000, 7001, 705, ...).</li>
     *   <li>Al teclear "705" → muestra "705 Ventas de prestaciones..."
     *       y filtra al pasar.</li>
     *   <li>Al perder el foco (Tab, click fuera) persiste el valor en
     *       el modelo, no solo al pulsar Enter.</li>
     *   <li>Si el texto NO matchea ninguna cuenta, el modelo guarda lo
     *       tecleado tal cual — la validación al guardar el asiento
     *       reportará "cuenta X no existe en esta empresa" claro.</li>
     * </ul>
     */
    private static class AccountComboCell extends javafx.scene.control.TableCell<EditableLine, String> {
        private final ComboBox<String> combo;
        private final ObservableList<String> allOptions;
        private final List<AccountSummary> accounts;
        private boolean updatingFromFilter = false;
        /** ME-2/ME-3 — callback al confirmar una cuenta (código) para que el
         *  editor cargue facturas pendientes del tercero + sugerencias. */
        private java.util.function.Consumer<String> onCommit;

        void setOnCommit(java.util.function.Consumer<String> c) { this.onCommit = c; }

        AccountComboCell(List<AccountSummary> accounts) {
            this.accounts = accounts;
            this.combo = new ComboBox<>();
            this.allOptions = FXCollections.observableArrayList();
            for (AccountSummary a : accounts) allOptions.add(a.code() + "  " + a.name());
            combo.setItems(FXCollections.observableArrayList(allOptions));
            combo.setEditable(true);
            combo.setVisibleRowCount(12);
            combo.setMaxWidth(Double.MAX_VALUE);

            // Filtrado en vivo al teclear: cada cambio del texto del
            // editor recalcula la lista de items mostrando solo los que
            // empiezan por el código tecleado (case-insensitive).
            combo.getEditor().textProperty().addListener((obs, oldV, newV) -> {
                if (updatingFromFilter) return;
                String typed = newV == null ? "" : newV.trim();
                // Si el usuario seleccionó una opción "705 Ventas...", al
                // pasar de la línea el editor.text contiene "705  Ventas..."
                // — NO filtrar en ese caso (el dropdown ya cerró).
                if (typed.contains("  ")) return;
                String prefix = typed.toLowerCase();
                ObservableList<String> filtered = FXCollections.observableArrayList();
                for (String opt : allOptions) {
                    if (prefix.isEmpty() || opt.toLowerCase().startsWith(prefix)) {
                        filtered.add(opt);
                    }
                }
                updatingFromFilter = true;
                try {
                    combo.setItems(filtered);
                    if (!prefix.isEmpty() && !filtered.isEmpty() && !combo.isShowing()) {
                        combo.show();
                    }
                } finally {
                    updatingFromFilter = false;
                }
            });

            // Persistir al pulsar Enter / seleccionar de la lista.
            combo.setOnAction(ev -> persistCurrentValue());
            // Persistir también al perder foco (Tab / click fuera).
            combo.focusedProperty().addListener((obs, hadFocus, hasFocus) -> {
                if (hadFocus && !hasFocus) persistCurrentValue();
            });
            combo.getEditor().focusedProperty().addListener((obs, hadFocus, hasFocus) -> {
                if (hadFocus && !hasFocus) persistCurrentValue();
            });

            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        }

        private void persistCurrentValue() {
            String v = combo.getEditor().getText();
            if (v == null) return;
            // El editor puede mostrar "705  Ventas de..." cuando el
            // usuario seleccionó del dropdown. Nos quedamos solo con el
            // code (antes del doble espacio) o con el texto literal.
            String code = v.contains("  ") ? v.substring(0, v.indexOf("  ")).trim() : v.trim();
            if (getTableRow() != null && getTableRow().getItem() != null) {
                EditableLine row = getTableRow().getItem();
                row.accountCodeProp.set(code);
                // Si la descripción está vacía, rellenarla con el nombre
                // de la cuenta para que el Diario y el Mayor se lean bien.
                // Si el asesor ya tiene una descripción suya, NO la tocamos
                // — su trabajo de redacción se respeta al cambiar la cuenta.
                String currentDesc = row.descriptionProp.get();
                if (currentDesc == null || currentDesc.isBlank()) {
                    for (AccountSummary a : accounts) {
                        if (code.equals(a.code())) {
                            row.descriptionProp.set(a.name());
                            break;
                        }
                    }
                }
            }
            setText(code);
            if (onCommit != null && !code.isBlank()) onCommit.accept(code);
        }

        @Override
        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            if (empty) { setGraphic(null); return; }
            // Mostrar code + name si encontramos match — más informativo.
            String shown = item == null ? "" : item;
            if (item != null && !item.isBlank()) {
                for (AccountSummary a : accounts) {
                    if (item.equals(a.code())) {
                        shown = a.code() + "  " + a.name();
                        break;
                    }
                }
            }
            updatingFromFilter = true;
            try {
                combo.getEditor().setText(shown);
                combo.setItems(FXCollections.observableArrayList(allOptions));
            } finally {
                updatingFromFilter = false;
            }
            setGraphic(combo);
        }
    }
}
