package com.benjagest.ui.screens;

import com.benjagest.ui.model.*;
import com.benjagest.ui.service.*;
import com.benjagest.ui.support.Router;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;

/**
 * FAC-4b — Pestaña de Facturas (listado + filtros + acciones de fila), extraída
 * del God Object. El listado y sus acciones exclusivas (validar/anular/borrar
 * borrador/email/convertir proforma/PDF) viven aquí; las acciones COMPARTIDAS
 * con Compras / la ficha de cliente, o los diálogos grandes (multi-cobro,
 * conciliación bancaria, vencimientos, editor recurrente, editor de factura, el
 * gate AGR-2, el banner de candidatos a recurrencia, importar PDFs) se inyectan
 * vía {@link Host} y siguen viviendo en el shell.
 *
 * <p>El shell conserva {@code billingInvoicesTab(list)} como wrapper. Movido tal
 * cual (mover, no reescribir); reusa data-table/form-input/settings-* del CSS.
 */
public class BillingInvoicesScreen extends ScreenBase {

    /** Callbacks que viven en el shell (acciones compartidas o diálogos grandes). */
    public interface Host {
        /** Abre el editor de factura ({@code null} = nueva). */
        void showInvoiceEditor(String invoiceId);
        /** Validar un borrador desde el listado (AGR-2 + asiento + prompt recurrente). Compartido con la ficha de cliente. */
        void validateInvoiceFromList(SalesInvoiceSummary sel);
        /** Gate AGR-2: ¿hay acuerdo de facturación para operar (ventas/compras)? */
        boolean ensureBillingAllowed(boolean sales);
        /** Diálogo de pago multi-factura (cobro repartido). */
        void showMultiAllocationDialog();
        /** Diálogo de conciliación bancaria (match movimientos ↔ facturas). */
        void showBankReconciliationDialog();
        /** Diálogo de vencimientos (cobro por plazos). Compartido con Compras. */
        void openDueDatesDialog(String kind, String invoiceId, String partyName, java.math.BigDecimal total);
        /** COB-PAID — igual, pero con la factura ya cobrada: solo consulta y "Deshacer cobro". */
        default void openDueDatesDialog(String kind, String invoiceId, String partyName,
                                        java.math.BigDecimal total, boolean collectLocked) {
            openDueDatesDialog(kind, invoiceId, partyName, total);
        }
        /** Editor de plantilla recurrente desde una factura. Compartido. */
        void openRecurringEditorFromInvoice(String kind, String partyNif, String partyName,
                                            java.math.BigDecimal total, LocalDate invoiceDate);
        /** Banner de candidatos a recurrencia (facturas repetidas). Compartido con Compras. */
        Node buildRecurringCandidatesBanner(String kind);
        /** Importar uno o varios PDFs de venta (asesoría actuando-como cliente). Compartido. */
        void importSalesPdfsMulti();
        /** ¿Mostrar el botón "Importar PDFs"? (solo asesoría actuando-como cliente). */
        boolean showImportSalesButton();
        /** OPTYPE-3 — clasificar el tipo de operación de una factura (intracom → modelo 349). */
        void showSalesClassificationDialog(String invoiceId);
    }

    private final BillingApiClient billingApiClient;
    private final Host host;

    /**
     * PAGO-2 — Estado de cobro con el que debe aterrizar la pantalla cuando se
     * llega desde el KPI "Pendiente de cobro". Lo fija el shell antes de
     * construir la pestaña; se consume UNA vez.
     */
    private String paymentFilterIntent;

    private ComboBox<String> billingStatusFilter;
    private ComboBox<String> billingPaymentFilter;
    private ComboBox<String> billingTypeFilter;
    // FAC-FILTROS — año, periodo (año completo / trimestre / mes) y cliente.
    private ComboBox<String> billingYearFilter;
    private ComboBox<String> billingPeriodFilter;
    private TextField billingCustomerFilter;
    private boolean resettingFilters;
    private javafx.animation.PauseTransition customerDebounce;
    private static final String PERIOD_YEAR = "YEAR";
    // LIST-TOTALES — suma de lo que se ve en el listado.
    private com.benjagest.ui.support.ListTotalsBar billingTotals;
    private TableView<SalesInvoiceSummary> billingTable;

    public BillingInvoicesScreen(BillingApiClient billingApiClient,
                                 Function<String, String> tt, Router router, Host host) {
        super(tt, router);
        this.billingApiClient = billingApiClient;
        this.host = host;
    }

    /**
     * PAGO-2 — Fija el estado de cobro con el que aterrizar (antes de buildTab),
     * en todos los años. "ALL" = cualquier estado de cobro.
     */
    public void setPaymentFilterIntent(String paymentStatus) {
        this.paymentFilterIntent = paymentStatus;
    }

    public Node buildTab(List<SalesInvoiceSummary> initialList) {
        billingStatusFilter = new ComboBox<>();
        // Los items siguen siendo los códigos técnicos (DRAFT/VALIDATED/...)
        // para que mapAllOrValue() los mande al backend tal cual. La
        // visualización pasa por localizedInvoiceStatus en cellFactory+
        // buttonCell, así el filtro se ve traducido pero internamente
        // sigue hablando el idioma del API.
        billingStatusFilter.getItems().addAll(t("list.filter.all"), "DRAFT", "PENDING_CLIENT_APPROVAL", "VALIDATED", "CANCELLED", "VOIDED");
        billingStatusFilter.getSelectionModel().selectFirst();
        billingStatusFilter.getStyleClass().add("form-input");
        billingStatusFilter.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedInvoiceStatus(item));
            }
        });
        billingStatusFilter.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedInvoiceStatus(item));
            }
        });

        billingPaymentFilter = new ComboBox<>();
        billingPaymentFilter.getItems().addAll(t("list.filter.all"), "PENDING", "PARTIAL", "PAID", "OVERDUE");
        billingPaymentFilter.getSelectionModel().selectFirst();
        billingPaymentFilter.getStyleClass().add("form-input");
        billingPaymentFilter.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedPaymentStatus(item));
            }
        });
        billingPaymentFilter.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedPaymentStatus(item));
            }
        });

        // Filtro por tipo de factura: NORMAL / PROFORMA / RECTIFYING / HISTORICAL.
        // Misma técnica que los demás filtros: items=códigos técnicos,
        // visualización vía localizedInvoiceTypeLabel en cell/buttonCell.
        billingTypeFilter = new ComboBox<>();
        billingTypeFilter.getItems().addAll(
                t("list.filter.all"), "NORMAL", "SIMPLIFIED", "PROFORMA", "RECTIFYING", "HISTORICAL");
        billingTypeFilter.getSelectionModel().selectFirst();
        billingTypeFilter.getStyleClass().add("form-input");
        billingTypeFilter.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedInvoiceTypeLabel(item));
            }
        });
        billingTypeFilter.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedInvoiceTypeLabel(item));
            }
        });

        // PAGO-2 — Llegada con intención desde el KPI "Pendiente de cobro" del
        // cuadro de mando: aterrizamos con ese estado de cobro ya filtrado.
        boolean landedWithIntent = paymentFilterIntent != null;
        if (landedWithIntent && billingPaymentFilter.getItems().contains(paymentFilterIntent)) {
            billingPaymentFilter.getSelectionModel().select(paymentFilterIntent);
        }
        paymentFilterIntent = null;

        // FAC-FILTROS — año + periodo + cliente. Se aplican solos al cambiarlos
        // (el cliente, al dejar de escribir), sin pulsar "Aplicar filtros".
        billingYearFilter = new ComboBox<>();
        billingYearFilter.getItems().add(t("list.filter.all"));
        int thisYear = LocalDate.now().getYear();
        for (int y = thisYear; y >= thisYear - 6; y--) billingYearFilter.getItems().add(String.valueOf(y));
        // FILTRO-ANIO — se abre en el año actual. Si se llega desde un aviso o un
        // indicador, en "todos": lo pendiente puede ser de años anteriores.
        if (landedWithIntent) billingYearFilter.getSelectionModel().selectFirst();
        else billingYearFilter.setValue(String.valueOf(thisYear));
        billingYearFilter.getStyleClass().add("form-input");

        billingPeriodFilter = new ComboBox<>();
        billingPeriodFilter.getItems().addAll(PERIOD_YEAR, "Q1", "Q2", "Q3", "Q4");
        for (int m = 1; m <= 12; m++) billingPeriodFilter.getItems().add(String.format("M%02d", m));
        billingPeriodFilter.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String code) { return periodLabel(code); }
            @Override public String fromString(String txt) { return txt; }
        });
        billingPeriodFilter.setValue(PERIOD_YEAR);
        billingPeriodFilter.getStyleClass().add("form-input");
        // Sin año elegido el periodo no tiene sentido: se desactiva.
        billingPeriodFilter.setDisable(selectedYear() == null);

        billingCustomerFilter = new TextField();
        billingCustomerFilter.setPromptText(t("list.filter.customer.prompt"));
        billingCustomerFilter.setPrefColumnCount(14);
        customerDebounce = new javafx.animation.PauseTransition(javafx.util.Duration.millis(350));
        customerDebounce.setOnFinished(ev -> reloadInvoices());
        billingCustomerFilter.textProperty().addListener((o, ov, nv) -> {
            if (!resettingFilters) customerDebounce.playFromStart();
        });

        billingYearFilter.setOnAction(ev -> {
            billingPeriodFilter.setDisable(selectedYear() == null);
            autoReload();
        });
        billingPeriodFilter.setOnAction(ev -> autoReload());
        billingStatusFilter.setOnAction(ev -> autoReload());
        billingPaymentFilter.setOnAction(ev -> autoReload());
        billingTypeFilter.setOnAction(ev -> autoReload());

        Button apply = new Button(t("list.filter.apply"));
        apply.setGraphic(icon("fas-filter"));
        apply.setOnAction(event -> reloadInvoices());

        Button reset = new Button(t("list.filter.reset"));
        reset.setGraphic(icon("fas-sync-alt"));
        reset.setOnAction(event -> {
            resettingFilters = true;
            try {
                billingStatusFilter.getSelectionModel().selectFirst();
                billingPaymentFilter.getSelectionModel().selectFirst();
                billingTypeFilter.getSelectionModel().selectFirst();
                billingYearFilter.setValue(String.valueOf(LocalDate.now().getYear()));
                billingPeriodFilter.setValue(PERIOD_YEAR);
                billingPeriodFilter.setDisable(false);
                billingCustomerFilter.clear();
            } finally {
                resettingFilters = false;
            }
            reloadInvoices();
        });

        // Botón "Importar PDFs" en la fila de filtros (derecha) — un solo
        // botón que acepta uno o varios PDFs y crea asientos directos.
        // Para clientes no vinculados es el flujo natural para cerrar
        // trimestre con los PDFs que el cliente entrega.
        //
        // Tarde 2026-06-10 (feedback Benjamin): el empresario NO importa
        // SUS propias facturas — las crea con "Nueva factura". Solo tiene
        // sentido cuando es la asesoría actuando como cliente (vinculado
        // o no). Visible solo si appMode==ADVISORY && actingForClient.
        Button importSalesPdfsBtn = new Button(t("sales.action.import_pdfs"));
        importSalesPdfsBtn.setGraphic(icon("fas-file-import"));
        importSalesPdfsBtn.getStyleClass().add("button-primary");
        importSalesPdfsBtn.setOnAction(ev -> host.importSalesPdfsMulti());
        boolean showImportSales = host.showImportSalesButton();
        importSalesPdfsBtn.setVisible(showImportSales);
        importSalesPdfsBtn.setManaged(showImportSales);

        // DOBLE PANTALLA — fila de filtros que ENVUELVE (FlowPane): cada etiqueta va
        // pegada a su control en un grupo, y los grupos pasan de línea si no caben en
        // el ancho de la ventana (portátil), en vez de cortarse a la derecha sin scroll.
        javafx.scene.layout.FlowPane filters = actionFlow(
                filterGroup(t("list.filter.label.year"), billingYearFilter),
                filterGroup(t("list.filter.label.period"), billingPeriodFilter),
                filterGroup(t("list.filter.label.customer"), billingCustomerFilter),
                filterGroup(t("list.filter.label.status"), billingStatusFilter),
                filterGroup(t("list.filter.label.collection"), billingPaymentFilter),
                filterGroup(t("list.filter.label.type"), billingTypeFilter),
                apply, reset, importSalesPdfsBtn);

        billingTable = new TableView<>();
        billingTable.getStyleClass().add("data-table");
        billingTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        billingTable.setPlaceholder(new Label(t("list.placeholder.empty")));

        TableColumn<SalesInvoiceSummary, String> colNumber = new TableColumn<>(t("list.column.number"));
        colNumber.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().invoiceNumber() == null || c.getValue().invoiceNumber().isBlank()
                        ? t("list.draft_label")
                        : c.getValue().invoiceNumber()
        ));
        colNumber.setPrefWidth(160);

        TableColumn<SalesInvoiceSummary, String> colCustomer = new TableColumn<>(t("list.column.customer"));
        colCustomer.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().customerLegalName()));
        colCustomer.setPrefWidth(220);

        TableColumn<SalesInvoiceSummary, String> colDate = new TableColumn<>(t("list.column.date"));
        colDate.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().invoiceDate()));
        colDate.setPrefWidth(110);
        colDate.setComparator(ISO_DATE_COMPARATOR);

        TableColumn<SalesInvoiceSummary, String> colDue = new TableColumn<>(t("list.column.due_date"));
        colDue.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().dueDate()));
        colDue.setPrefWidth(120);
        colDue.setComparator(ISO_DATE_COMPARATOR);

        TableColumn<SalesInvoiceSummary, String> colStatus = new TableColumn<>(t("list.column.status"));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(localizedInvoiceStatus(c.getValue().status())));
        colStatus.setPrefWidth(110);

        TableColumn<SalesInvoiceSummary, String> colPayment = new TableColumn<>(t("list.column.collection"));
        colPayment.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().collectionNotApplicable()
                        ? "—" : localizedPaymentStatus(c.getValue().paymentStatus())));
        colPayment.setPrefWidth(100);

        TableColumn<SalesInvoiceSummary, String> colTotal = new TableColumn<>(t("list.column.total"));
        colTotal.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().total() == null ? "" : money(c.getValue().total().toPlainString())));
        colTotal.setPrefWidth(110);
        // Sin esto "1.234,56 €" ordenaría alfabéticamente — "9" caería
        // después de "10" porque "9" > "1". El comparator extrae el
        // número y compara como BigDecimal.
        colTotal.setComparator(NUMERIC_STRING_COMPARATOR);

        // REFLEJO — columna que marca "↪ reflejada como gasto en {cliente}". El
        // mapa se rellena async tras cargar el listado (no hay vista de detalle).
        final java.util.Map<String, String> reflMap = new java.util.HashMap<>();
        TableColumn<SalesInvoiceSummary, String> colReflejo = new TableColumn<>(t("list.column.reflected"));
        colReflejo.setCellValueFactory(c -> {
            String name = c.getValue().id() == null ? null : reflMap.get(c.getValue().id());
            return new SimpleStringProperty(name == null || name.isBlank() ? "" : "↪ " + name);
        });
        colReflejo.setPrefWidth(170);

        billingTable.getColumns().addAll(List.of(colNumber, colCustomer, colDate, colDue, colStatus, colPayment, colTotal, colReflejo));
        billingTotals = new com.benjagest.ui.support.ListTotalsBar(
                "list.totals.invoices", "list.totals.pending_collection", "list.totals.sales_note");
        billingTable.itemsProperty().addListener((o, ov, nv) -> refreshTotals());
        billingTable.setItems(FXCollections.observableArrayList(initialList));
        refreshTotals();
        // PAGO-2 — la lista inicial que trae el shell es la del año actual; si
        // hemos aterrizado con intención hay que volver a pedirla ya filtrada.
        if (landedWithIntent) {
            reloadInvoices();
        }
        // Cargar las facturas reflejadas y refrescar la columna.
        Task<java.util.List<java.util.Map<String, String>>> reflTask = new Task<>() {
            @Override protected java.util.List<java.util.Map<String, String>> call() throws Exception {
                return billingApiClient.listInvoiceReflections();
            }
        };
        reflTask.setOnSucceeded(ev -> {
            reflMap.clear();
            for (var m : reflTask.getValue()) {
                String sid = m.get("salesInvoiceId");
                if (sid != null && !sid.isBlank()) reflMap.put(sid, m.get("companyName"));
            }
            billingTable.refresh();
        });
        start(reflTask, "billing-reflections");
        // Doble click sobre fila editable -> abrir editor. Editable =
        // cualquier DRAFT, o una PROFORMA aunque ya esté VALIDATED
        // (las proformas no son documentos fiscales y siguen siendo
        // borradores comerciales hasta que se convierten a factura).
        billingTable.setRowFactory(tv -> {
            javafx.scene.control.TableRow<SalesInvoiceSummary> row = new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(ev -> {
                if (ev.getClickCount() == 2 && !row.isEmpty()) {
                    SalesInvoiceSummary inv = row.getItem();
                    // TPB-3: PENDING_CLIENT_APPROVAL tambien abre el editor
                    // — del lado de la asesoria para corregir si el cliente
                    // la ha rechazado, del lado del cliente para revisarla
                    // antes de aprobar. El backend ya impide cambios
                    // ilegales (numeracion ya consumida, status check).
                    boolean editable = "DRAFT".equals(inv.status())
                            || "PENDING_CLIENT_APPROVAL".equals(inv.status())
                            || "PROFORMA".equals(inv.invoiceType());
                    if (editable) {
                        host.showInvoiceEditor(inv.id());
                    } else {
                        Alert info = new Alert(Alert.AlertType.INFORMATION,
                                t("list.dialog.validated_no_edit"),
                                ButtonType.OK);
                        info.setHeaderText(t("list.dialog.validated_no_edit.header"));
                        info.showAndWait();
                    }
                }
            });
            return row;
        });

        Label header = label(t("list.header"), "settings-section-title");
        Label hint = new Label(t("list.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        VBox topBlock = new VBox(8, header, hint, filters, billingTotals.node());

        // Barra de acciones contextual: validar borrador, eliminar
        // borrador, generar PDF. Cada boton se autohabilita segun el
        // estado de la fila seleccionada (no tiene sentido validar una
        // VALIDATED ni borrar fisicamente algo que ya tiene numero
        // legal).
        Button validateRowBtn = new Button(t("editor.action.validate"));
        validateRowBtn.setGraphic(icon("fas-check"));
        validateRowBtn.getStyleClass().add("invoice-validate-action");
        validateRowBtn.setDisable(true);
        validateRowBtn.setOnAction(ev -> {
            SalesInvoiceSummary sel = billingTable.getSelectionModel().getSelectedItem();
            if (sel != null) host.validateInvoiceFromList(sel);
        });

        Button deleteDraftBtn = new Button(t("list.action.delete_draft"));
        deleteDraftBtn.setGraphic(icon("fas-trash-alt"));
        deleteDraftBtn.setDisable(true);
        deleteDraftBtn.setOnAction(ev -> {
            SalesInvoiceSummary sel = billingTable.getSelectionModel().getSelectedItem();
            if (sel != null) deleteDraftFromList(sel);
        });

        Button voidBtn = new Button(t("list.action.void"));
        voidBtn.setGraphic(icon("fas-ban"));
        voidBtn.setDisable(true);
        voidBtn.setOnAction(ev -> {
            SalesInvoiceSummary sel = billingTable.getSelectionModel().getSelectedItem();
            if (sel != null) voidInvoiceFromList(sel);
        });

        // RECT — rectificativa PARCIAL: corrige importes sin anular. Crea
        // el borrador con las líneas en negativo y abre el editor para
        // que el usuario deje solo la diferencia y valide.
        Button rectifyBtn = new Button(t("list.action.rectify"));
        rectifyBtn.setGraphic(icon("fas-edit"));
        rectifyBtn.setDisable(true);
        rectifyBtn.setOnAction(ev -> {
            SalesInvoiceSummary sel = billingTable.getSelectionModel().getSelectedItem();
            if (sel != null) rectifyInvoiceFromList(sel);
        });

        // Botón "mutante" según si el PDF ya está guardado en la ruta
        // configurada (F-STORAGE) o no:
        //   - pdfStored=true  → "Abrir PDF" (lo lanza con el visor del SO).
        //   - pdfStored=false → "Guardar PDF" (genera y escribe en la ruta,
        //                       creando companyId/YYYY/T{q}/ si no existen).
        // El listener de selección actualiza texto + handler.
        Button pdfBtn = new Button(t("list.action.save_pdf"));
        pdfBtn.setGraphic(icon("fas-file-pdf"));
        pdfBtn.setDisable(true);
        pdfBtn.setUserData(Boolean.FALSE);  // estado pdfStored asociado al botón

        // F-EMAIL: enviar factura por email al cliente. Solo VALIDATED
        // — borradores no son documentos legales, anuladas tampoco se
        // envian por defecto (si llega caso de uso real, se abre slice
        // aparte).
        Button emailBtn = new Button(t("list.action.send_email"));
        emailBtn.setGraphic(icon("fas-paper-plane"));
        emailBtn.setDisable(true);
        emailBtn.setOnAction(ev -> {
            SalesInvoiceSummary sel = billingTable.getSelectionModel().getSelectedItem();
            if (sel != null) sendInvoiceByEmail(sel);
        });

        // Acción de conversión proforma → factura standard. Aparece
        // activa para cualquier PROFORMA (DRAFT o VALIDATED — porque
        // una proforma "validada" sigue siendo borrador comercial
        // mientras no se convierte). Al pulsar, el server reemite el
        // siguiente número de la serie STANDARD (FRA-XXXX), cambia el
        // invoice_type y registra en VeriFactu.
        //
        // No hay botón "A borrador" para proformas: como las proformas
        // no son fiscales, no necesitan paso por borrador NORMAL. El
        // usuario edita la proforma, y cuando el cliente la acepta,
        // pulsa "Convertir y validar".
        Button toValidatedBtn = new Button(t("list.action.proforma_to_validated"));
        toValidatedBtn.setGraphic(icon("fas-check-double"));
        toValidatedBtn.setDisable(true);
        toValidatedBtn.setOnAction(ev -> {
            SalesInvoiceSummary sel = billingTable.getSelectionModel().getSelectedItem();
            if (sel != null) convertProforma(sel, true);
        });

        // Wire up de habilitacion segun la fila seleccionada.
        // - Validar / Eliminar borrador: solo en DRAFT.
        // - Anular: solo en STANDARD VALIDATED. Una rectificativa YA es el
        //   acto legal de anular; anularla a su vez no tiene sentido (y
        //   el backend lo rechazaría con 409).
        // - PDF: cualquier estado EXCEPTO DRAFT. Un borrador no es
        //   documento legal (no tiene número emitido), pero VALIDATED /
        //   VOIDED / CANCELLED sí — debe poder regenerarse el PDF por
        //   archivo o si el usuario lo perdió.
        // - Email: solo VALIDATED. Borrador no procede; anulada se
        //   comunica por otros medios (telefono, presencial) por
        //   defecto.
        billingTable.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
            boolean isDraft = newV != null && "DRAFT".equals(newV.status());
            boolean isValidated = newV != null && "VALIDATED".equals(newV.status());
            boolean isRectifying = newV != null && "RECTIFYING".equals(newV.invoiceType());
            boolean isProforma = newV != null && "PROFORMA".equals(newV.invoiceType());
            // IMP-H: una factura historica importada (CONTENDO) es de solo
            // lectura. No se anula (no esta en VeriFactu), no genera PDF
            // oficial y no se envia por email desde aqui.
            boolean isHistorical = newV != null && "HISTORICAL".equals(newV.invoiceType());
            // Validar y eliminar borrador: solo DRAFT que NO sea proforma
            // (la proforma se valida en su flujo propio: "Convertir y
            // validar", y se elimina con su propio botón aunque esté
            // VALIDATED porque no tiene valor fiscal).
            validateRowBtn.setDisable(!isDraft || isProforma);
            // Eliminar: DRAFT normales O cualquier proforma (no fiscal).
            deleteDraftBtn.setDisable(!(isDraft && !isProforma) && !isProforma);
            // Anular: solo facturas legales (NORMAL VALIDATED, no
            // rectificativas ni proformas). Una proforma no tiene valor
            // fiscal: no hay nada legal que anular.
            voidBtn.setDisable(!isValidated || isRectifying || isProforma || isHistorical);
            // Rectificar (parcial): mismas condiciones que Anular — solo
            // documentos fiscales validados (NORMAL o SIMPLIFIED).
            rectifyBtn.setDisable(!isValidated || isRectifying || isProforma || isHistorical);
            // COB-PDF-H (2026-10-18): una HISTORICA no genera PDF oficial (IMP-H),
            // pero si tiene su PDF guardado (importado, o el de CONTENDO enlazado)
            // se puede ABRIR. Antes el boton se apagaba para todas las historicas
            // y FRA-2026-0009 no dejaba ver un PDF que estaba en disco.
            boolean storedPdf = newV != null && Boolean.TRUE.equals(newV.pdfStored());
            pdfBtn.setDisable(newV == null || isDraft || (isHistorical && !storedPdf));
            // "Convertir y validar": cualquier proforma en DRAFT o
            // VALIDATED. Editarla sigue siendo posible hasta que se
            // convierte (entra al editor con doble click).
            toValidatedBtn.setDisable(!isProforma || (!isDraft && !isValidated));
            // Mutación del botón PDF: si la factura ya tiene PDF
            // almacenado en la ruta configurada, ofrecemos "Abrir";
            // si no, "Guardar". El estado se guarda en userData del
            // botón para que el handler pueda discriminar sin volver
            // a leer la fila seleccionada.
            boolean stored = newV != null && Boolean.TRUE.equals(newV.pdfStored());
            pdfBtn.setUserData(stored);
            pdfBtn.setText(stored ? t("list.action.open_pdf") : t("list.action.save_pdf"));
            pdfBtn.setGraphic(icon(stored ? "fas-file-pdf" : "fas-save"));
            // COB-MAIL-H: una historica se envia si tiene su PDF original guardado
            // (Benjamin: "en las historicas el boton enviar no se activa").
            emailBtn.setDisable(!isValidated || (isHistorical && !storedPdf));
        });

        pdfBtn.setOnAction(ev -> {
            SalesInvoiceSummary sel = billingTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            if (Boolean.TRUE.equals(pdfBtn.getUserData())) {
                openInvoicePdf(sel);
            } else {
                storeInvoicePdf(sel);
            }
        });

        // Slice 3E-1 — Botón "Hacer recurrente" para convertir
        // una factura VALIDATED NORMAL en plantilla recurrente
        // directamente, sin tener que esperar al banner de detección.
        // Solo se habilita para facturas legales (VALIDATED + NORMAL):
        // proformas y rectificativas no aplican como plantillas.
        Button makeRecurringBtn = new Button(t("list.action.make_recurring"));
        makeRecurringBtn.setGraphic(icon("fas-arrows-rotate"));
        makeRecurringBtn.setDisable(true);
        makeRecurringBtn.setOnAction(ev -> {
            SalesInvoiceSummary sel = billingTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            LocalDate invDate = null;
            try {
                if (sel.invoiceDate() != null && !sel.invoiceDate().isBlank()) {
                    invDate = LocalDate.parse(sel.invoiceDate());
                }
            } catch (Exception ignored) { /* fecha en formato inesperado */ }
            host.openRecurringEditorFromInvoice(
                    "SALES_INVOICE", sel.customerTaxId(), sel.customerLegalName(),
                    sel.total(), invDate);
        });

        // Hook al listener existente: activar el botón cuando la
        // selección sea una NORMAL VALIDATED.
        billingTable.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
            boolean isValidated = newV != null && "VALIDATED".equals(newV.status());
            boolean isNormal = newV != null
                    && ("NORMAL".equals(newV.invoiceType()) || newV.invoiceType() == null);
            makeRecurringBtn.setDisable(!(isValidated && isNormal));
        });

        // MULTI-ALLOCATION (#67) — boton para registrar un pago real
        // que se reparte entre varias facturas VALIDATED pendientes del
        // mismo cliente. Es una herramienta general (no usa la fila), pero
        // COB-PAID: se apaga si la fila seleccionada ya esta COBRADA, para no
        // invitar a cobrarla otra vez. Sin seleccion sigue activo.
        Button multiAllocBtn = new Button(t("list.action.multi_allocation"));
        multiAllocBtn.setGraphic(icon("fas-coins"));
        multiAllocBtn.setOnAction(ev -> host.showMultiAllocationDialog());

        // REC-BANCARIA (#68) — abre dialogo con sugerencias de match
        // entre movimientos bancarios no conciliados y facturas
        // pendientes. El asesor confirma cada match.
        Button bankReconcileBtn = new Button(t("list.action.bank_reconcile"));
        bankReconcileBtn.setGraphic(icon("fas-link"));
        bankReconcileBtn.setOnAction(ev -> host.showBankReconciliationDialog());

        // PV-7 — cobro por plazos: vencimientos de la factura de venta.
        // Solo para facturas VALIDATED (un borrador no tiene cobro).
        Button dueDatesSalesBtn = new Button(t("duedates.action.open_sales"));
        dueDatesSalesBtn.setGraphic(icon("fas-calendar-check"));
        dueDatesSalesBtn.setDisable(true);
        // COB-PAID: sobre una factura COBRADA sigue activo, pero el dialogo se
        // abre bloqueado (solo consulta + "Deshacer cobro" = la devolucion).
        dueDatesSalesBtn.setOnAction(ev -> {
            SalesInvoiceSummary sel = billingTable.getSelectionModel().getSelectedItem();
            if (sel != null) host.openDueDatesDialog("SALES", sel.id(),
                    sel.customerLegalName(), sel.total(), isFullyPaid(sel));
        });
        billingTable.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
            // COB-RECT (Benjamin: "por que la rectificativa 0006R sigue teniendo la
            // opcion de cobro, cuando esta es la que salda la anulada"): una
            // rectificativa en negativo no se cobra. Misma regla que pinta "—" en
            // la columna Cobro (collectionNotApplicable).
            dueDatesSalesBtn.setDisable(newV == null || !"VALIDATED".equals(newV.status())
                    || newV.collectionNotApplicable());
            // Sin seleccion siguen activos (son herramientas generales). Con una
            // fila, solo si esa factura se puede cobrar: no PAGADA, ni anulada /
            // cancelada / borrador, ni rectificativa en negativo (Benjamin: "existen
            // anuladas y el boton de cobrar varias si se activa").
            boolean blocked = newV != null && !isCollectable(newV);
            multiAllocBtn.setDisable(blocked);
            bankReconcileBtn.setDisable(blocked);
        });

        // OPTYPE-3 — clasificación fiscal del tipo de operación (para marcar una
        // entrega intracomunitaria → clave E del modelo 349). Solo tiene sentido
        // en facturas VALIDATED (las que declara el 349).
        Button classifySalesBtn = new Button(t("list.action.classify"));
        classifySalesBtn.setGraphic(icon("fas-tags"));
        classifySalesBtn.setDisable(true);
        classifySalesBtn.setOnAction(ev -> {
            SalesInvoiceSummary sel = billingTable.getSelectionModel().getSelectedItem();
            if (sel != null) host.showSalesClassificationDialog(sel.id());
        });
        billingTable.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) ->
                classifySalesBtn.setDisable(newV == null || !"VALIDATED".equals(newV.status())));

        // DOBLE PANTALLA — barra de acciones en FlowPane: si no cabe en el ancho de
        // la ventana (portátil), los botones ENVUELVEN a la línea siguiente y se ven
        // todos. Antes era un HBox con overflow horizontal SIN scroll -> botones
        // atrapados fuera. La función `actionFlow` es reutilizable para otras barras.
        javafx.scene.layout.FlowPane rowActions = actionFlow(
                validateRowBtn, deleteDraftBtn, voidBtn, rectifyBtn, toValidatedBtn, makeRecurringBtn,
                multiAllocBtn, bankReconcileBtn, dueDatesSalesBtn, emailBtn, pdfBtn, classifySalesBtn);

        // Slice 3V — Acciones SOBRE la tabla, no debajo. Antes vivían
        // bajo el listado y el asesor tenía que hacer scroll para
        // verlos cuando había muchas facturas. Ahora van encima.
        //
        // Slice 3D-2 — banner de candidatos a recurrencia (facturas
        // repetidas con mismo cliente + importe). Si no hay
        // candidatos el banner se oculta solo.
        Node candidatesBanner = host.buildRecurringCandidatesBanner("SALES_INVOICE");
        VBox bottomBlock = new VBox(12, rowActions, candidatesBanner, billingTable);
        // LAYOUT-FILL: la tabla crece para llenar el alto disponible y scrollea
        // por dentro (un solo scroll), en vez de quedar fija en pantalla pequena.
        VBox.setVgrow(billingTable, Priority.ALWAYS);

        // Auto-refresh cuando alguien emite SALES (crear/validar/anular/
        // borrar/cobrar factura). Auto-baja al desmontar la pantalla.
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                this::reloadInvoices, billingTable);

        return tabLayoutFill(topBlock, bottomBlock, new HBox());
    }

    /**
     * Abre el PDF de la factura ya almacenada (pdfStored=true). Descarga
     * la copia que vive en la ruta configurada por el backend a un
     * archivo temporal y lanza el visor con {@code Desktop.open()}.
     *
     * Por qué temp y no abrir directamente el path del backend: la UI
     * podría correr en una máquina distinta de la del backend en el
     * futuro; bajar por HTTP funciona siempre. El TMP se sobrescribe
     * en cada apertura, sin acumular ficheros.
     */
    private void openInvoicePdf(SalesInvoiceSummary sel) {
        String filename = (sel.invoiceNumber() == null || sel.invoiceNumber().isBlank())
                ? "borrador-" + shortId(sel.id()) + ".pdf"
                : sel.invoiceNumber().replaceAll("[^A-Za-z0-9._-]", "_") + ".pdf";

        Task<byte[]> task = new Task<>() {
            @Override
            protected byte[] call() throws Exception {
                return billingApiClient.downloadInvoicePdf(sel.id());
            }
        };
        task.setOnSucceeded(ev -> {
            try {
                java.io.File tempFile = new java.io.File(
                        System.getProperty("java.io.tmpdir"), filename);
                java.nio.file.Files.write(tempFile.toPath(), task.getValue());
                try {
                    java.awt.Desktop.getDesktop().open(tempFile);
                } catch (Exception openEx) {
                    showError(t("list.dialog.pdf.open_failed.title"),
                            t("list.dialog.pdf.open_failed.body"));
                }
            } catch (Exception writeEx) {
                showError(t("list.dialog.pdf.save_failed.title"),
                        t("list.dialog.pdf.save_failed.body"));
            }
        });
        task.setOnFailed(ev -> showError(t("list.dialog.pdf.download_failed.title"),
                t("list.dialog.pdf.download_failed.body")));
        start(task, "billing-invoice-pdf");
    }

    /**
     * Genera y guarda el PDF en la ruta configurada
     * ({@code {root}/{companyId}/{YYYY}/T{q}/{nº}.pdf}). El backend
     * crea las subcarpetas año y trimestre si no existen. Tras éxito,
     * recarga la lista para que el botón mute a "Abrir PDF".
     *
     * Útil para facturas legacy (validadas antes de F-STORAGE) o
     * cuando el archivo se borró manualmente del disco.
     */
    private void storeInvoicePdf(SalesInvoiceSummary sel) {
        Task<String> task = new Task<>() {
            @Override
            protected String call() throws Exception {
                return billingApiClient.storeInvoicePdf(sel.id());
            }
        };
        task.setOnSucceeded(ev -> {
            Alert ok = new Alert(Alert.AlertType.INFORMATION,
                    t("list.dialog.pdf.stored_prefix") + task.getValue()
                            + t("list.dialog.pdf.stored_suffix"),
                    ButtonType.OK);
            ok.setHeaderText(null);
            ok.showAndWait();
            // Refresca el listado para que el SUMMARY traiga
            // pdfStored=true y el botón mute a "Abrir PDF".
            reloadInvoices();
        });
        task.setOnFailed(ev -> showError(t("list.dialog.pdf.store_failed.title"),
                t("list.dialog.pdf.store_failed.body")));
        start(task, "billing-invoice-store-pdf");
    }

    /**
     * Envía la factura validada al email del cliente. F-EMAIL.
     *
     * MAIL-CC (2026-10-17, petición de Benjamin): antes el diálogo decía
     * "vacío = email registrado" sin enseñar CUÁL era. Ahora primero se pide
     * al backend el email registrado del cliente y el diálogo lo muestra; el
     * campo vacío es solo para mandarla a OTRO email, y hay un "con copia a"
     * opcional (varias direcciones separadas por comas).
     */
    private void sendInvoiceByEmail(SalesInvoiceSummary sel) {
        Task<String> lookup = new Task<>() {
            @Override
            protected String call() throws Exception {
                return billingApiClient.invoiceRegisteredEmail(sel.id());
            }
        };
        lookup.setOnSucceeded(ev -> showSendEmailDialog(sel, lookup.getValue()));
        // Si no se pudo consultar, el diálogo se abre igual (sin email
        // registrado visible): el envío sigue siendo posible con otro email.
        lookup.setOnFailed(ev -> showSendEmailDialog(sel, null));
        start(lookup, "billing-invoice-email-recipient");
    }

    private void showSendEmailDialog(SalesInvoiceSummary sel, String registeredEmail) {
        boolean hasRegistered = registeredEmail != null && !registeredEmail.isBlank();
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t("list.dialog.email.window_title"));
        dialog.setHeaderText(t("list.dialog.email.title") + " " + sel.invoiceNumber());

        Label registeredTitle = new Label(t("list.dialog.email.registered_label"));
        registeredTitle.getStyleClass().add("invoice-field-label");
        Label registeredValue = new Label(hasRegistered
                ? registeredEmail : t("list.dialog.email.registered_none"));
        registeredValue.setStyle("-fx-font-weight: bold;");
        registeredValue.setWrapText(true);

        TextField other = new TextField();
        other.setPromptText(hasRegistered
                ? t("list.dialog.email.other_prompt")
                : t("list.dialog.email.other_prompt_required"));
        TextField cc = new TextField();
        cc.setPromptText(t("list.dialog.email.cc_prompt"));

        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        ColumnConstraints labelCol = new ColumnConstraints();
        labelCol.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints fieldCol = new ColumnConstraints();
        fieldCol.setHgrow(Priority.ALWAYS);
        fieldCol.setFillWidth(true);
        grid.getColumnConstraints().addAll(labelCol, fieldCol);
        grid.addRow(0, registeredTitle, registeredValue);
        Label otherLabel = new Label(t("list.dialog.email.other_label"));
        otherLabel.getStyleClass().add("invoice-field-label");
        Label ccLabel = new Label(t("list.dialog.email.cc_label"));
        ccLabel.getStyleClass().add("invoice-field-label");
        grid.addRow(1, otherLabel, other);
        grid.addRow(2, ccLabel, cc);

        Label hint = new Label(hasRegistered
                ? t("list.dialog.email.hint")
                : t("list.dialog.email.hint_no_registered"));
        hint.getStyleClass().add("settings-hint");
        hint.setWrapText(true);
        hint.setMinHeight(Region.USE_PREF_SIZE);

        VBox content = new VBox(12, grid, hint);
        content.setPadding(new Insets(8, 0, 0, 0));
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().setPrefSize(600, 300);
        dialog.setResizable(true);

        ButtonType sendType = new ButtonType(t("list.dialog.email.send"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.CANCEL, sendType);
        Node sendBtn = dialog.getDialogPane().lookupButton(sendType);
        // Sin email registrado y sin "otro email" no hay a quién mandarla.
        if (!hasRegistered) {
            sendBtn.disableProperty().bind(other.textProperty().isEmpty());
        }
        javafx.application.Platform.runLater(other::requestFocus);

        Optional<ButtonType> ans = dialog.showAndWait();
        if (ans.isEmpty() || ans.get() != sendType) return;
        String override = other.getText() == null ? "" : other.getText().trim();
        String ccText = cc.getText() == null ? "" : cc.getText().trim();

        Task<BillingApiClient.EmailReceipt> task = new Task<>() {
            @Override
            protected BillingApiClient.EmailReceipt call() throws Exception {
                return billingApiClient.sendInvoiceByEmail(sel.id(),
                        override.isEmpty() ? null : override,
                        ccText.isEmpty() ? null : ccText);
            }
        };
        task.setOnSucceeded(ev -> {
            BillingApiClient.EmailReceipt receipt = task.getValue();
            String body = t("list.dialog.email.success_prefix")
                    + (receipt == null || receipt.recipient() == null ? "" : receipt.recipient())
                    + t("list.dialog.email.success_suffix");
            if (receipt != null && receipt.cc() != null) {
                body += "\n" + t("list.dialog.email.success_cc") + receipt.cc();
            }
            Alert ok = new Alert(Alert.AlertType.INFORMATION, body, ButtonType.OK);
            ok.setHeaderText(null);
            ok.showAndWait();
        });
        task.setOnFailed(ev -> {
            // Mostrar la causa REAL del backend (humanizada) en vez del genérico
            // de "comprueba SMTP", que ocultaba el motivo real: cliente sin email,
            // fallo de envío Gmail, SMTP mal configurado, etc. (mismo patrón que
            // validateInvoiceFromList). showError ya humaniza; el guard evita
            // mostrar el "HTTP 400: {json}" crudo si no se pudo extraer el message.
            String raw = task.getException() == null ? null : task.getException().getMessage();
            String real = com.benjagest.ui.support.BackendErrors.humanize(raw);
            String body = (real == null || real.isBlank() || real.equals(raw))
                    ? t("list.dialog.email.fail.body")
                    : real;
            showError(t("list.dialog.email.fail.title"), body);
        });
        start(task, "billing-invoice-email");
    }

    /**
     * Convierte una proforma (DRAFT o VALIDATED) en factura NORMAL
     * validada en la misma transacción: cambia el invoice_type, emite
     * el siguiente número STANDARD (FRA-XXXX), calcula hash VeriFactu,
     * genera PDF con QR oficial AEAT y lo almacena.
     *
     * Confirmación obligatoria — emitir un número STANDARD es
     * irreversible aunque luego se anule (la posición queda quemada).
     *
     * @param validate siempre TRUE en el flujo actual (parámetro
     *                 conservado por compat con la API del backend
     *                 que sigue aceptando validate=false para futuros
     *                 casos de uso).
     */
    private void convertProforma(SalesInvoiceSummary sel, boolean validate) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                t("list.dialog.proforma.convert_validate.body"),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(t("list.dialog.proforma.convert_validate.title"));
        Optional<ButtonType> ans = confirm.showAndWait();
        if (ans.isEmpty() || ans.get() != ButtonType.OK) return;

        Task<SalesInvoiceSummary> task = new Task<>() {
            @Override
            protected SalesInvoiceSummary call() throws Exception {
                return billingApiClient.convertProformaToStandard(sel.id(), validate);
            }
        };
        task.setOnSucceeded(ev -> {
            SalesInvoiceSummary result = task.getValue();
            Alert ok = new Alert(Alert.AlertType.INFORMATION,
                    t("list.dialog.proforma.success_prefix")
                            + (result.invoiceNumber() == null ? "—" : result.invoiceNumber())
                            + t("list.dialog.proforma.success_suffix"),
                    ButtonType.OK);
            ok.setHeaderText(null);
            ok.showAndWait();
            reloadInvoices();
            // REFRESH-AUDIT — al validar la conversión se crea asiento de ventas:
            // avisar a Contabilidad (y al listado de ventas embebido en la ficha).
            com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                    com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
        });
        task.setOnFailed(ev -> showError(t("list.dialog.proforma.fail.title"),
                t("list.dialog.proforma.fail.body")));
        start(task, "billing-invoice-convert-proforma");
    }

    /**
     * RECT — selector de causa legal R1-R4 compartido por Anular y
     * Rectificar. Si la factura es SIMPLIFIED no hay elección: la ley
     * fija R5 (el backend la aplica solo) y se muestra un aviso fijo.
     * Devuelve la causa elegida, o null si el usuario cancela.
     */
    private String askRectificationCause(SalesInvoiceSummary sel, String titleKey, String bodyKey) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t(titleKey));
        dialog.setHeaderText(t(titleKey));
        Label body = new Label(t(bodyKey));
        body.setWrapText(true);
        VBox content = new VBox(10, body);
        content.setPrefWidth(560);
        ComboBox<String> causeCombo = new ComboBox<>();
        boolean simplified = "SIMPLIFIED".equals(sel.invoiceType());
        if (simplified) {
            Label r5 = new Label(t("rect.cause.r5_auto"));
            r5.setWrapText(true);
            content.getChildren().add(r5);
        } else {
            causeCombo.getItems().addAll("R1", "R2", "R3", "R4");
            causeCombo.setConverter(new javafx.util.StringConverter<>() {
                @Override public String toString(String c) {
                    return c == null ? "" : c + " — " + t("rect.cause." + c);
                }
                @Override public String fromString(String s) { return s; }
            });
            causeCombo.getSelectionModel().select("R4");
            causeCombo.setMaxWidth(Double.MAX_VALUE);
            content.getChildren().addAll(new Label(t("rect.cause.label")), causeCombo);
        }
        dialog.getDialogPane().setContent(content);
        dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Optional<ButtonType> ans = dialog.showAndWait();
        if (ans.isEmpty() || ans.get() != ButtonType.OK) return null;
        return simplified ? "R5" : causeCombo.getValue();
    }

    /** COB-PAID — se puede cobrar: VALIDADA, no proforma, importe positivo y no cobrada del todo. */
    private static boolean isCollectable(SalesInvoiceSummary inv) {
        return inv != null && "VALIDATED".equals(inv.status())
                && !"PROFORMA".equals(inv.invoiceType())
                && inv.total() != null && inv.total().signum() > 0
                && !inv.collectionNotApplicable()
                && !isFullyPaid(inv);
    }

    /** COB-PAID — la factura esta COBRADA del todo (payment_status = PAID). */
    private static boolean isFullyPaid(SalesInvoiceSummary inv) {
        return inv != null && "PAID".equals(inv.paymentStatus());
    }

    private void voidInvoiceFromList(SalesInvoiceSummary sel) {
        if (!host.ensureBillingAllowed(true)) return; // AGR-2
        // COB-PAID — anular una factura con cobros: el cobro (Debe 572 / Haber
        // 430) sigue en los libros y la rectificativa deja al cliente con saldo
        // a su favor en la 430. Si el dinero se le ha devuelto, lo correcto es
        // "Deshacer cobro" en Vencimientos ANTES de anular. Solo avisamos (no
        // bloqueamos): un cobro de "Cobrar varias" no se puede deshacer desde
        // Vencimientos y la factura quedaria imposible de anular.
        if ("PAID".equals(sel.paymentStatus()) || "PARTIAL".equals(sel.paymentStatus())) {
            Alert warn = new Alert(Alert.AlertType.WARNING, t("list.dialog.void.paid_warning.body"),
                    ButtonType.OK, ButtonType.CANCEL);
            warn.setTitle(t("list.dialog.void.paid_warning.title"));
            warn.setHeaderText(t("list.dialog.void.paid_warning.title"));
            warn.getDialogPane().setPrefWidth(560);
            Optional<ButtonType> ans = warn.showAndWait();
            if (ans.isEmpty() || ans.get() != ButtonType.OK) return;
        }
        String cause = askRectificationCause(sel, "list.dialog.void.title", "list.dialog.void.body");
        if (cause == null) return;

        Task<SalesInvoiceSummary> task = new Task<>() {
            @Override
            protected SalesInvoiceSummary call() throws Exception {
                return billingApiClient.voidInvoice(sel.id(), cause);
            }
        };
        task.setOnSucceeded(ev -> {
            SalesInvoiceSummary rect = task.getValue();
            // El server ya devuelve la rectificativa VALIDATED, así que
            // invoiceNumber viene relleno (ej. RECT-2026-0001).
            String rectLabel = rect.invoiceNumber() == null || rect.invoiceNumber().isBlank()
                    ? shortId(rect.id())
                    : rect.invoiceNumber();
            Alert ok = new Alert(Alert.AlertType.INFORMATION,
                    t("list.dialog.void.success_prefix") + rectLabel
                            + t("list.dialog.void.success_suffix"),
                    ButtonType.OK);
            ok.setHeaderText(null);
            ok.showAndWait();
            // Anular emite la rectificativa: cambian ambas facturas + el
            // asiento de cada una.
            com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                    com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
        });
        task.setOnFailed(ev -> showError(t("list.dialog.void.failure.title"),
                t("list.dialog.void.failure.body")));
        start(task, "billing-invoice-void");
    }

    /**
     * RECT — rectificativa PARCIAL. El backend crea el borrador con las
     * líneas de la original en NEGATIVO; abrimos el editor sobre él para
     * que el usuario deje solo la corrección y valide. La original no
     * se anula (sigue VALIDATED, con vínculo).
     */
    private void rectifyInvoiceFromList(SalesInvoiceSummary sel) {
        if (!host.ensureBillingAllowed(true)) return; // AGR-2
        String cause = askRectificationCause(sel, "list.dialog.rectify.title", "list.dialog.rectify.body");
        if (cause == null) return;

        Task<SalesInvoiceSummary> task = new Task<>() {
            @Override
            protected SalesInvoiceSummary call() throws Exception {
                return billingApiClient.rectifyInvoice(sel.id(), cause);
            }
        };
        task.setOnSucceeded(ev -> {
            SalesInvoiceSummary draft = task.getValue();
            com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_SALES);
            host.showInvoiceEditor(draft.id());
        });
        // showError ya humaniza el mensaje del backend (BackendErrors.humanize).
        task.setOnFailed(ev -> showError(t("list.dialog.rectify.failure.title"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "billing-invoice-rectify");
    }

    private void deleteDraftFromList(SalesInvoiceSummary sel) {
        if (!host.ensureBillingAllowed(true)) return; // AGR-2
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                t("list.dialog.delete.body"),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(t("list.dialog.delete.title"));
        Optional<ButtonType> ans = confirm.showAndWait();
        if (ans.isEmpty() || ans.get() != ButtonType.OK) return;

        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                billingApiClient.deleteInvoice(sel.id());
                return null;
            }
        };
        task.setOnSucceeded(ev -> com.benjagest.ui.support.RefreshBus.emit(
                com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL));
        task.setOnFailed(ev -> showError(t("list.dialog.delete.failure_title"),
                t("list.dialog.delete.failure_body")));
        start(task, "billing-invoice-delete-from-list");
    }

    private void reloadInvoices() {
        String status = mapAllOrValue(billingStatusFilter.getValue());
        String payment = mapAllOrValue(billingPaymentFilter.getValue());
        String type = billingTypeFilter == null ? null : mapAllOrValue(billingTypeFilter.getValue());
        LocalDate[] range = selectedRange();
        String customer = billingCustomerFilter == null ? null : billingCustomerFilter.getText();
        // Con un periodo elegido se traen todas las de ese periodo (hasta 500).
        int limit = range[0] != null ? 500 : 200;
        Task<List<SalesInvoiceSummary>> task = new Task<>() {
            @Override
            protected List<SalesInvoiceSummary> call() throws Exception {
                return billingApiClient.listInvoices(status, payment, type, limit,
                        range[0], range[1], customer);
            }
        };
        task.setOnSucceeded(event -> billingTable.setItems(FXCollections.observableArrayList(task.getValue())));
        task.setOnFailed(event -> showError(t("list.dialog.reload_failed.title"), t("list.dialog.reload_failed.body")));
        start(task, "billing-invoices-reload");
    }

    /**
     * Traduce el código técnico del estado de una factura
     * (DRAFT/VALIDATED/CANCELLED/VOIDED) a la versión visible del idioma
     * activo. Si el código no se reconoce, lo devuelve tal cual — útil
     * para el "(todos)" del filtro u otros placeholders.
     */
    private String localizedInvoiceStatus(String code) {
        if (code == null) return "";
        return switch (code) {
            case "DRAFT" -> t("status.invoice.draft");
            case "PENDING_CLIENT_APPROVAL" -> t("status.invoice.pending_client_approval");
            case "VALIDATED" -> t("status.invoice.validated");
            case "CANCELLED" -> t("status.invoice.cancelled");
            case "VOIDED" -> t("status.invoice.voided");
            default -> code;
        };
    }

    /**
     * Traduce el código de payment_status
     * (PENDING/PARTIAL/PAID/OVERDUE) al idioma activo.
     */
    private String localizedPaymentStatus(String code) {
        if (code == null) return "";
        return switch (code) {
            case "PENDING" -> t("status.payment.pending");
            case "PARTIAL" -> t("status.payment.partial");
            case "PAID" -> t("status.payment.paid");
            case "OVERDUE" -> t("status.payment.overdue");
            default -> code;
        };
    }

    /** Etiqueta humana de un invoice_type (NORMAL/PROFORMA) traducida. */
    private String localizedInvoiceTypeLabel(String code) {
        if (code == null) return "";
        return switch (code) {
            case "NORMAL" -> t("editor.kind.normal");
            case "SIMPLIFIED" -> t("editor.kind.simplified");
            case "PROFORMA" -> t("editor.kind.proforma");
            case "RECTIFYING" -> t("editor.kind.rectifying");
            case "HISTORICAL" -> t("editor.kind.historical");
            default -> code;
        };
    }

    /**
     * LIST-TOTALES — suma lo facturado de verdad entre lo que se ve: fuera
     * borradores, pendientes de aprobar, borradores cancelados y proformas.
     * Una anulada (VOIDED) cuenta y su rectificativa en negativo la deja a 0.
     */
    private void refreshTotals() {
        if (billingTotals == null || billingTable == null || billingTable.getItems() == null) return;
        int n = 0;
        java.math.BigDecimal base = java.math.BigDecimal.ZERO, vat = java.math.BigDecimal.ZERO,
                total = java.math.BigDecimal.ZERO, pending = java.math.BigDecimal.ZERO;
        for (SalesInvoiceSummary inv : billingTable.getItems()) {
            boolean issued = "VALIDATED".equals(inv.status()) || "VOIDED".equals(inv.status());
            if (!issued || "PROFORMA".equals(inv.invoiceType())) continue;
            n++;
            base = base.add(com.benjagest.ui.support.ListTotalsBar.nz(inv.subtotal()));
            vat = vat.add(com.benjagest.ui.support.ListTotalsBar.nz(inv.vatTotal()));
            total = total.add(com.benjagest.ui.support.ListTotalsBar.nz(inv.total()));
            if (!inv.collectionNotApplicable()) {
                java.math.BigDecimal due = com.benjagest.ui.support.ListTotalsBar.nz(inv.total())
                        .subtract(com.benjagest.ui.support.ListTotalsBar.nz(inv.paidAmount()));
                if (due.signum() > 0) pending = pending.add(due);
            }
        }
        billingTotals.update(n, base, vat, total, pending);
    }

    private void autoReload() {
        if (!resettingFilters) reloadInvoices();
    }

    private Integer selectedYear() {
        String v = billingYearFilter == null ? null : mapAllOrValue(billingYearFilter.getValue());
        if (v == null) return null;
        try { return Integer.parseInt(v); } catch (NumberFormatException ex) { return null; }
    }

    /** FAC-FILTROS — [desde, hasta] del año/periodo elegido; [null, null] = sin fecha. */
    private LocalDate[] selectedRange() {
        Integer year = selectedYear();
        if (year == null) return new LocalDate[] {null, null};
        String code = billingPeriodFilter == null ? PERIOD_YEAR : billingPeriodFilter.getValue();
        if (code == null || PERIOD_YEAR.equals(code)) {
            return new LocalDate[] {LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31)};
        }
        if (code.startsWith("Q")) {
            int q = Integer.parseInt(code.substring(1));
            LocalDate from = LocalDate.of(year, (q - 1) * 3 + 1, 1);
            return new LocalDate[] {from, from.plusMonths(3).minusDays(1)};
        }
        LocalDate from = LocalDate.of(year, Integer.parseInt(code.substring(1)), 1);
        return new LocalDate[] {from, from.withDayOfMonth(from.lengthOfMonth())};
    }

    /** Texto del periodo: "Año completo", "1T (ene-mar)"…, "Enero"… (igual que Cuadro de mando). */
    private String periodLabel(String code) {
        if (code == null) return "";
        if (code.startsWith("M") && code.length() == 3) {
            String name = java.time.Month.of(Integer.parseInt(code.substring(1)))
                    .getDisplayName(java.time.format.TextStyle.FULL_STANDALONE,
                            com.benjagest.ui.i18n.I18n.current() == com.benjagest.ui.model.Language.EN
                                    ? java.util.Locale.ENGLISH : java.util.Locale.forLanguageTag("es-ES"));
            return name.substring(0, 1).toUpperCase() + name.substring(1);
        }
        return switch (code) {
            case PERIOD_YEAR -> t("accounting.fin.period.year");
            case "Q1" -> t("accounting.fin.period.q1");
            case "Q2" -> t("accounting.fin.period.q2");
            case "Q3" -> t("accounting.fin.period.q3");
            case "Q4" -> t("accounting.fin.period.q4");
            default -> code;
        };
    }

    private String mapAllOrValue(String selection) {
        // Comparamos contra ambas variantes (ES y EN) del "todos" porque el
        // ComboBox se rellena con t() y el usuario puede haber cambiado de
        // idioma entre selecciones.
        return selection == null
                || t("list.filter.all").equals(selection)
                || "(todos)".equals(selection)
                || "(all)".equals(selection)
                ? null : selection;
    }

    // ----- helpers locales (copias stateless del shell) -----

    // actionFlow se hereda de ScreenBase (antes había una copia privada aquí;
    // extraída a UiBuilders.actionFlow en el arreglo de botones cortados 2026-07-17).

    /** Grupo etiqueta+control que se mantiene junto al envolver un {@link #actionFlow}. */
    private HBox filterGroup(String labelText, javafx.scene.Node control) {
        HBox g = new HBox(6, label(labelText, "form-label"), control);
        g.setAlignment(Pos.CENTER_LEFT);
        return g;
    }

    /**
     * LAYOUT-FILL — variante de tabLayout para tabs cuyo cuerpo es una
     * TABLA/listado. El cuerpo va DIRECTO al centro del BorderPane (sin
     * ScrollPane), de modo que el centro lo redimensiona al alto disponible y la
     * tabla (con {@code VBox.setVgrow(tabla, ALWAYS)}) se ADAPTA a ese alto y
     * scrollea por DENTRO (un solo scroll).
     */
    private Node tabLayoutFill(Node header, Node body, Node footerActions) {
        VBox bottom = new VBox(12, new Separator(), footerActions);
        BorderPane layout = new BorderPane();
        layout.setTop(header);
        layout.setCenter(body);
        layout.setBottom(bottom);
        layout.getStyleClass().add("settings-tab-body");
        BorderPane.setMargin(body, new Insets(12, 0, 12, 0));
        return layout;
    }
}
