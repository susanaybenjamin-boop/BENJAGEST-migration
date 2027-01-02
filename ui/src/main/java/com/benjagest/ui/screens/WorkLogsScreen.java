package com.benjagest.ui.screens;

import com.benjagest.ui.model.WorkLogEntry;
import com.benjagest.ui.model.WorkRateEntry;
import com.benjagest.ui.service.AltaApiClient;
import com.benjagest.ui.service.BillingApiClient;
import com.benjagest.ui.service.CustomerApiClient;
import com.benjagest.ui.service.LaborApiClient;
import com.benjagest.ui.support.EditableCells;
import com.benjagest.ui.support.PdfViewer;
import com.benjagest.ui.support.RefreshBus;
import com.benjagest.ui.support.Router;
import com.benjagest.ui.support.UiBuilders;
import com.benjagest.ui.support.WorkLogAction;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyObjectWrapper;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ListChangeListener;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.*;
import javafx.stage.Modality;
import javafx.stage.Stage;

/**
 * TRB-R — Trabajos facturables (rediseño aprobado el 2027-01-02, ver
 * {@code docs/superpowers/specs/2027-01-02-trabajos-rediseno-design.md}).
 *
 * <p>Cifras arriba, filtros en una línea y árbol cliente &gt; mes &gt; trabajo.
 * Se cargan TODOS los trabajos de una vez y se filtra en memoria: así las
 * cifras y la lista salen siempre de los mismos datos.
 */
public class WorkLogsScreen extends ScreenBase {

    /** Lo que esta pantalla necesita del shell. */
    public interface Host {
        /** Abre el editor con una factura borrador. */
        void showInvoiceEditor(String invoiceId);
    }

    private enum View { ALL, PENDING, BILLED }

    private enum Kind { CUSTOMER, MONTH, JOB }

    private static final LocalDate MIN_DATE = LocalDate.of(2000, 1, 1);
    private static final String QUIET = "worklog-quiet-button";

    private final AltaApiClient altaApiClient;
    private final LaborApiClient laborApiClient;
    private final CustomerApiClient customerApiClient;
    private final BillingApiClient billingApiClient;
    private final Locale locale;
    private final Host host;

    private final Map<String, String> empById = new LinkedHashMap<>();
    private final LinkedHashMap<String, String> custIdByName = new LinkedHashMap<>();
    private List<WorkLogEntry> all = List.of();
    private boolean loaded;
    private boolean loading;
    private boolean reloadAgain;
    private boolean suppress;

    /** Clientes que el usuario ha plegado y meses que ha abierto: sobreviven a los refrescos. */
    private final Set<String> collapsedCustomers = new HashSet<>();
    private final Set<String> expandedMonths = new HashSet<>();

    private final HBox cards = new HBox(12);
    private final ComboBox<String> yearFilter = new ComboBox<>();
    private final ComboBox<String> custFilter = new ComboBox<>();
    private final ComboBox<String> statusFilter = new ComboBox<>();
    private final DatePicker fromPick = new DatePicker();
    private final DatePicker toPick = new DatePicker();
    private final ToggleGroup viewGroup = new ToggleGroup();
    private final Button moreBtn = new Button();
    private final TreeTableView<WorkNode> tree = new TreeTableView<>();
    private TreeTableColumn<WorkNode, WorkNode> employeeCol;

    private final Label selectionLbl = new Label();
    private final Button billBtn = new Button();
    private final Button invoiceBtn = new Button();
    private final Button editBtn = new Button();
    private final Button dupBtn = new Button();
    private final Button approveBtn = new Button();
    private final Button delBtn = new Button();

    public WorkLogsScreen(AltaApiClient altaApiClient, LaborApiClient laborApiClient,
                          CustomerApiClient customerApiClient, BillingApiClient billingApiClient,
                          Locale locale, Function<String, String> tt, Router router, Host host) {
        super(tt, router);
        this.altaApiClient = altaApiClient;
        this.laborApiClient = laborApiClient;
        this.customerApiClient = customerApiClient;
        this.billingApiClient = billingApiClient;
        this.locale = locale;
        this.host = host;
    }

    public Node build() {
        VBox content = new VBox(12);
        content.getStyleClass().add("content");
        Node more = buildMoreFilters();
        content.getChildren().addAll(buildHeader(), cards, buildFilters(more), more,
                buildSelectionBar(), buildTree());
        // Borrar la factura borrador devuelve sus trabajos a pendientes.
        RefreshBus.subscribe(RefreshBus.TOPIC_SALES, this::load, content);
        renderCards();
        updateSelectionBar();
        loadMeta();
        return content;
    }

    // ------------------------------------------------------------------
    //  Cabecera, filtros y barra de selección
    // ------------------------------------------------------------------

    private Node buildHeader() {
        Label title = label(t("trabajos.title"), "module-detail-title");
        Label subtitle = label(t("trabajos.subtitle"), "module-detail-description");
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        Button rates = button("trabajos.action.rates", "fas-tags", true);
        rates.setOnAction(e -> showWorkRatesManager(custIdByName));
        Button add = button("trabajos.action.new", "fas-plus", false);
        add.setOnAction(e -> showWorkLogForm(null, false));
        HBox header = new HBox(12, new VBox(4, title, subtitle),
                iconBubble("fas-briefcase", "module-title-icon"), space, rates, add);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");
        return header;
    }

    private Node buildFilters(Node more) {
        yearFilter.getItems().setAll(t("list.filter.all"), currentYear());
        yearFilter.setValue(currentYear());
        custFilter.getItems().setAll(t("trabajos.filter.all_customers"));
        custFilter.getSelectionModel().selectFirst();
        custFilter.setMaxWidth(300);
        // Año y fechas a mano son dos formas de decir lo mismo: manda la última.
        yearFilter.valueProperty().addListener((o, a, b) -> changeFilter(() -> {
            fromPick.setValue(null);
            toPick.setValue(null);
        }));
        custFilter.valueProperty().addListener((o, a, b) -> changeFilter(null));

        HBox views = new HBox(4, viewButton("trabajos.view.all", View.ALL),
                viewButton("trabajos.view.pending", View.PENDING),
                viewButton("trabajos.view.billed", View.BILLED));
        viewGroup.selectToggle(viewGroup.getToggles().get(0));
        viewGroup.selectedToggleProperty().addListener((o, a, b) -> {
            if (b == null) viewGroup.selectToggle(a); // siempre hay una vista elegida
            else changeFilter(null);
        });

        moreBtn.setGraphic(icon("fas-sliders-h"));
        moreBtn.getStyleClass().add(QUIET);
        moreBtn.setOnAction(e -> {
            more.setVisible(!more.isVisible());
            more.setManaged(more.isVisible());
        });
        updateMoreButton();
        return filterRow(filterGroup("list.filter.label.year", yearFilter),
                filterGroup("list.filter.label.customer", custFilter), views, moreBtn);
    }

    private ToggleButton viewButton(String key, View view) {
        ToggleButton b = new ToggleButton(t(key));
        b.setUserData(view);
        b.setToggleGroup(viewGroup);
        b.getStyleClass().add("worklog-view-button");
        b.setMinWidth(Region.USE_PREF_SIZE);
        return b;
    }

    private Node buildMoreFilters() {
        for (DatePicker p : List.of(fromPick, toPick)) {
            p.setPromptText(t("trabajos.filter.date_any"));
            EditableCells.installFlexibleConverter(p);
            p.valueProperty().addListener((o, a, b) -> {
                if (b == null) changeFilter(null);
                else changeFilter(() -> yearFilter.setValue(t("list.filter.all")));
            });
        }
        statusFilter.getItems().setAll("", "DRAFT", "SUBMITTED", "APPROVED", "BILLED");
        statusFilter.setValue("");
        statusFilter.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String s) {
                return s == null || s.isBlank() ? t("trabajos.filter.all_status") : t("worklog_status." + s);
            }
            @Override public String fromString(String s) { return s; }
        });
        statusFilter.valueProperty().addListener((o, a, b) -> changeFilter(null));
        Button expand = button("trabajos.action.expand_all", "fas-angle-double-down", true);
        expand.setOnAction(e -> expandAll(true));
        Button collapse = button("trabajos.action.collapse_all", "fas-angle-double-up", true);
        collapse.setOnAction(e -> expandAll(false));
        FlowPane row = filterRow(filterGroup("accounting.filter.from", fromPick),
                filterGroup("accounting.filter.to", toPick),
                filterGroup("trabajos.col.status", statusFilter), expand, collapse);
        row.setVisible(false);
        row.setManaged(false);
        return row;
    }

    /** Aplica un cambio de filtro (y su arrastre a otros filtros) pintando una sola vez. */
    private void changeFilter(Runnable alsoSet) {
        if (suppress) return;
        suppress = true;
        try {
            if (alsoSet != null) alsoSet.run();
        } finally {
            suppress = false;
        }
        updateMoreButton();
        render();
    }

    /** Con la fila de filtros cerrada, el botón avisa de cuántos hay puestos. */
    private void updateMoreButton() {
        int n = (fromPick.getValue() == null ? 0 : 1) + (toPick.getValue() == null ? 0 : 1)
                + (blank(statusFilter.getValue()) ? 0 : 1);
        moreBtn.setText(t("trabajos.filter.more") + (n == 0 ? "" : " (" + n + ")"));
    }

    private Node buildSelectionBar() {
        setup(billBtn, "trabajos.action.bill", "fas-file-invoice-dollar", false);
        setup(invoiceBtn, "trabajos.action.open_invoice", "fas-file-invoice", true);
        setup(editBtn, "trabajos.action.edit", "fas-edit", true);
        setup(dupBtn, "trabajos.action.duplicate", "fas-copy", true);
        setup(approveBtn, "trabajos.action.approve", "fas-check", true);
        setup(delBtn, "trabajos.action.delete", "fas-trash", true);

        billBtn.setOnAction(e -> showWorkLogBillingDialog(billingSelection(), this::load));
        invoiceBtn.setOnAction(e -> openInvoice(selectedJob()));
        editBtn.setOnAction(e -> showWorkLogForm(selectedJob(), false));
        // TRB-DUP — vale también para los ya facturados: se guarda como trabajo NUEVO.
        dupBtn.setOnAction(e -> showWorkLogForm(selectedJob(), true));
        approveBtn.setOnAction(e -> {
            WorkLogEntry sel = selectedJob();
            // APPROVED → DRAFT (desaprobar); DRAFT o SUBMITTED → APPROVED (aprobar).
            String next = "APPROVED".equals(sel.status()) ? "DRAFT" : "APPROVED";
            runWorkLogTask(() -> altaApiClient.setWorkLogStatus(sel.id(), next), this::load);
        });
        delBtn.setOnAction(e -> {
            WorkLogEntry sel = selectedJob();
            Alert c = new Alert(Alert.AlertType.CONFIRMATION, t("trabajos.delete.confirm"),
                    ButtonType.OK, ButtonType.CANCEL);
            c.setHeaderText(null);
            c.showAndWait().ifPresent(bt -> {
                if (bt == ButtonType.OK) {
                    runWorkLogTask(() -> altaApiClient.deleteWorkLog(sel.id()), this::load);
                }
            });
        });

        selectionLbl.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(selectionLbl, Priority.ALWAYS);
        HBox bar = new HBox(6, selectionLbl, billBtn, invoiceBtn, editBtn, dupBtn, approveBtn, delBtn);
        bar.setAlignment(Pos.CENTER_LEFT);
        // Alto fijo: si la barra creciera al seleccionar, la tabla saltaría bajo el ratón.
        bar.getStyleClass().add("worklog-selection-bar");
        return bar;
    }

    private void updateSelectionBar() {
        WorkLogEntry one = selectedJob();
        List<WorkLogEntry> sel = billingSelection();
        boolean editable = one != null && !billed(one);
        show(billBtn, sameCustomerBillable(sel));
        show(invoiceBtn, one != null && !blank(one.invoiceId()));
        show(editBtn, editable);
        show(dupBtn, one != null);
        show(approveBtn, editable);
        show(delBtn, editable);
        approveBtn.setText(one != null && "APPROVED".equals(one.status())
                ? t("trabajos.action.unapprove") : t("trabajos.action.approve"));
        if (tree.getSelectionModel().getSelectedItems().isEmpty()) {
            selectionLbl.setText(t("trabajos.selection.none"));
        } else if (sel.isEmpty()) {
            selectionLbl.setText(t("trabajos.selection.nothing_pending"));
        } else {
            selectionLbl.setText(summary(sel) + " · " + money(sum(sel)));
        }
    }

    // ------------------------------------------------------------------
    //  Árbol cliente > mes > trabajo
    // ------------------------------------------------------------------

    private Node buildTree() {
        tree.getStyleClass().add("data-table");
        tree.setShowRoot(false);
        tree.setColumnResizePolicy(TreeTableView.CONSTRAINED_RESIZE_POLICY_FLEX_NEXT_COLUMN);
        tree.setPlaceholder(new Label(""));
        tree.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        VBox.setVgrow(tree, Priority.ALWAYS);
        tree.setRowFactory(tv -> workRow());

        Comparator<WorkNode> byWork = Comparator.comparing(n -> switch (n.kind) {
            case CUSTOMER -> n.name.toLowerCase(Locale.ROOT);
            case MONTH -> n.month.toString();
            case JOB -> text(n.entry.logDate()) + text(n.entry.description());
        });
        employeeCol = column("trabajos.col.employee", 130, false,
                n -> n.kind == Kind.JOB ? employeeName(n.entry) : "", null);
        tree.getColumns().setAll(List.of(
                column("trabajos.col.work", 480, false, this::workText, byWork),
                employeeCol,
                column("trabajos.col.quantity", 90, true, this::quantityText,
                        Comparator.comparing(n -> n.hours)),
                column("trabajos.col.price", 110, true,
                        n -> n.kind == Kind.JOB ? priceText(n.entry) : "", null),
                column("trabajos.col.amount", 110, true,
                        n -> n.total.signum() == 0 ? "" : money(n.total),
                        Comparator.comparing(n -> n.total)),
                statusColumn(), invoiceColumn()));
        tree.getSelectionModel().getSelectedItems().addListener(
                (ListChangeListener<TreeItem<WorkNode>>) ch -> updateSelectionBar());
        return tree;
    }

    private TreeTableRow<WorkNode> workRow() {
        TreeTableRow<WorkNode> row = new TreeTableRow<>() {
            @Override protected void updateItem(WorkNode item, boolean empty) {
                super.updateItem(item, empty);
                getStyleClass().removeAll("worklog-group-row", "worklog-month-row", "worklog-outside-row");
                if (empty || item == null) return;
                if (item.kind == Kind.CUSTOMER) getStyleClass().add("worklog-group-row");
                if (item.kind == Kind.MONTH) getStyleClass().add("worklog-month-row");
                if (item.outside) getStyleClass().add("worklog-outside-row");
            }
        };
        row.setOnMouseClicked(ev -> {
            if (ev.getButton() != MouseButton.PRIMARY || row.getItem() == null) return;
            if (row.getItem().kind == Kind.JOB) {
                if (ev.getClickCount() == 2 && !billed(row.getItem().entry)) {
                    showWorkLogForm(row.getItem().entry, false);
                }
                return;
            }
            // Con Ctrl o Mayús se está seleccionando, no abriendo; la flechita ya alterna sola.
            if (ev.isControlDown() || ev.isShiftDown() || isDisclosureTarget(ev.getTarget())) return;
            TreeItem<WorkNode> ti = row.getTreeItem();
            if (ti != null) ti.setExpanded(!ti.isExpanded());
        });
        return row;
    }

    /** Columna cuyo valor es el nodo entero: ordena por dato real, no por el texto pintado. */
    private TreeTableColumn<WorkNode, WorkNode> column(String key, double width, boolean right,
                                                       Function<WorkNode, String> text,
                                                       Comparator<WorkNode> order) {
        return column(key, width, order == null ? Comparator.comparing(text) : order, (cell, n) -> {
            cell.setText(text.apply(n));
            cell.setAlignment(right ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        });
    }

    private TreeTableColumn<WorkNode, WorkNode> column(
            String key, double width, Comparator<WorkNode> order,
            java.util.function.BiConsumer<TreeTableCell<WorkNode, WorkNode>, WorkNode> paint) {
        TreeTableColumn<WorkNode, WorkNode> col = new TreeTableColumn<>(t(key));
        col.setPrefWidth(width);
        col.setMinWidth(Math.min(width, 100));
        col.setComparator(order);
        col.setCellValueFactory(c -> new ReadOnlyObjectWrapper<>(
                c.getValue() == null ? null : c.getValue().getValue()));
        col.setCellFactory(c -> new TreeTableCell<>() {
            @Override protected void updateItem(WorkNode n, boolean empty) {
                super.updateItem(n, empty);
                setText(null);
                setGraphic(null);
                if (!empty && n != null) paint.accept(this, n);
            }
        });
        return col;
    }

    private TreeTableColumn<WorkNode, WorkNode> statusColumn() {
        return column("trabajos.col.status", 110, Comparator.comparing(this::statusText), (cell, n) -> {
            String text = statusText(n);
            if (text.isEmpty()) return;
            Label pill = new Label(text);
            pill.getStyleClass().addAll("worklog-pill", n.kind == Kind.JOB
                    ? "worklog-pill-" + text(n.entry.status()).toLowerCase(Locale.ROOT)
                    : n.toBill ? "worklog-pill-pending" : "worklog-pill-billed");
            pill.setMinWidth(Region.USE_PREF_SIZE);
            cell.setAlignment(Pos.CENTER_LEFT);
            cell.setGraphic(pill);
        });
    }

    private String statusText(WorkNode n) {
        if (n.kind == Kind.JOB) return t("worklog_status." + n.entry.status());
        if (n.toBill) return t("trabajos.group.to_bill");
        return n.kind == Kind.CUSTOMER ? t("trabajos.group.up_to_date") : "";
    }

    private TreeTableColumn<WorkNode, WorkNode> invoiceColumn() {
        return column("trabajos.col.invoice", 120, Comparator.comparing(this::invoiceText), (cell, n) -> {
            String text = invoiceText(n);
            if (text.isEmpty()) return;
            Hyperlink link = new Hyperlink(text);
            link.setOnAction(e -> openInvoice(n.entry));
            cell.setAlignment(Pos.CENTER_LEFT);
            cell.setGraphic(link);
        });
    }

    private String invoiceText(WorkNode n) {
        if (n.kind != Kind.JOB || blank(n.entry.invoiceId())) return "";
        return blank(n.entry.invoiceNumber()) ? t("trabajos.invoice.draft") : n.entry.invoiceNumber();
    }

    private String workText(WorkNode n) {
        if (n.kind == Kind.JOB) {
            LocalDate d = parseDateSafe(n.entry.logDate());
            String day = d == null ? "" : d.format(DateTimeFormatter.ofPattern("EEE dd/MM", locale));
            return day + "   " + (blank(n.entry.description())
                    ? t("trabajos.row.no_description") : n.entry.description().strip().replaceAll("\\s+", " "));
        }
        StringBuilder s = new StringBuilder(n.name);
        if (!n.jobs.isEmpty()) s.append("  ·  ").append(jobsText(n.jobs.size()));
        if (n.kind == Kind.MONTH && n.outside) s.append("  ·  ").append(t("trabajos.row.outside"));
        if (!n.outsideJobs.isEmpty()) {
            s.append("  ·  ").append(t("trabajos.group.outside").replace("{amount}", money(sum(n.outsideJobs))));
        }
        return s.toString();
    }

    private String quantityText(WorkNode n) {
        if (n.kind != Kind.JOB || n.hours.signum() != 0) {
            return n.hours.signum() == 0 ? "" : hoursText(n.hours);
        }
        WorkLogEntry w = n.entry;
        if (w.quantity() == null || blank(w.billingUnit()) || "FIXED".equals(w.billingUnit())) return "";
        return number(w.quantity()) + " " + t("trabajos.unit." + w.billingUnit());
    }

    private String priceText(WorkLogEntry w) {
        if (!w.billable()) return t("trabajos.price.not_billable");
        if ("FIXED".equals(w.billingUnit())) return t("trabajos.unit.FIXED");
        return w.unitPrice() == null ? "" : money(w.unitPrice());
    }

    private String employeeName(WorkLogEntry w) {
        // El parser devuelve "" (no null) para los campos nulos.
        if (blank(w.employeeId())) return t("trabajos.field.owner");
        if (!blank(w.employeeName())) return w.employeeName();
        return empById.getOrDefault(w.employeeId(), shortId(w.employeeId()));
    }

    private void expandAll(boolean open) {
        if (tree.getRoot() == null) return;
        for (TreeItem<WorkNode> c : tree.getRoot().getChildren()) {
            c.setExpanded(open);
            for (TreeItem<WorkNode> m : c.getChildren()) m.setExpanded(open);
        }
    }

    /** True si el click cayó en la flechita de desplegar. */
    private static boolean isDisclosureTarget(javafx.event.EventTarget target) {
        Node n = target instanceof Node node ? node : null;
        while (n != null) {
            if (n.getStyleClass().contains("tree-disclosure-node") || n.getStyleClass().contains("arrow")) {
                return true;
            }
            n = n.getParent();
        }
        return false;
    }

    // ------------------------------------------------------------------
    //  Carga y pintado
    // ------------------------------------------------------------------

    private void loadMeta() {
        Task<Void> meta = new Task<>() {
            @Override protected Void call() throws Exception {
                Map<String, String> emps = new LinkedHashMap<>();
                Map<String, String> custs = new LinkedHashMap<>();
                for (var e : laborApiClient.listEmployees(true)) emps.put(e.id(), e.fullName());
                for (var c : customerApiClient.list()) custs.put(c.legalName(), c.id());
                Platform.runLater(() -> {
                    empById.putAll(emps);
                    custIdByName.putAll(custs);
                    custFilter.getItems().addAll(custs.keySet());
                });
                return null;
            }
        };
        meta.setOnSucceeded(ev -> load());
        meta.setOnFailed(ev -> load());
        start(meta, taskKey("worklogs-meta"));
    }

    private void load() {
        // El router descarta una tarea repetida mientras la anterior corre: sin esto
        // se perdería el refresco de una acción hecha durante la carga.
        if (loading) {
            reloadAgain = true;
            return;
        }
        loading = true;
        Task<List<WorkLogEntry>> task = new Task<>() {
            @Override protected List<WorkLogEntry> call() throws Exception {
                return altaApiClient.listWorkLogs(MIN_DATE, LocalDate.now().plusYears(5), null, null, false);
            }
        };
        task.setOnSucceeded(ev -> {
            all = task.getValue();
            loaded = true;
            refreshYears();
            render();
            loadFinished();
        });
        task.setOnFailed(ev -> {
            loadFinished();
            showError(t("trabajos.load.fail"),
                    task.getException() == null ? "" : task.getException().getMessage());
        });
        start(task, taskKey("worklogs-load"));
    }

    /** Clave propia de esta instancia: al volver a entrar no la bloquea la carga de la anterior. */
    private String taskKey(String name) { return name + "-" + System.identityHashCode(this); }

    private void loadFinished() {
        loading = false;
        if (reloadAgain) {
            reloadAgain = false;
            load();
        }
    }

    private void refreshYears() {
        TreeSet<String> years = new TreeSet<>(Comparator.reverseOrder());
        years.add(currentYear());
        if (selectedYear() != null) years.add(selectedYear());
        for (WorkLogEntry w : all) if (!blank(w.logDate())) years.add(w.logDate().substring(0, 4));
        List<String> items = new ArrayList<>(years);
        items.add(0, t("list.filter.all"));
        if (items.equals(yearFilter.getItems())) return;
        String keep = yearFilter.getValue();
        suppress = true;
        try {
            yearFilter.getItems().setAll(items);
            yearFilter.setValue(keep);
        } finally {
            suppress = false;
        }
    }

    private void render() {
        if (!loaded) return;
        String customer = custIdByName.get(custFilter.getValue());
        String status = statusFilter.getValue();
        View view = (View) viewGroup.getSelectedToggle().getUserData();
        List<WorkLogEntry> ofCustomer = all.stream()
                .filter(w -> customer == null || customer.equals(w.customerId())).toList();

        Map<String, WorkNode> customers = new LinkedHashMap<>();
        for (WorkLogEntry w : ofCustomer) {
            if (!blank(status) && !status.equals(w.status())) continue;
            if (view == View.PENDING && !pending(w)) continue;
            if (view == View.BILLED && !billed(w)) continue;
            boolean outside = !inPeriod(w);
            // TRB-G5 — lo pendiente de otro periodo se ve igualmente, atenuado: si no,
            // se leería "0 € pendiente" en un cliente que sí lo tiene de otro mes.
            if (outside && !pending(w)) continue;
            String id = text(w.customerId());
            String name = !blank(w.customerName()) ? w.customerName()
                    : id.isEmpty() ? t("trabajos.group.no_customer") : shortId(id);
            WorkNode node = customers.computeIfAbsent(id, k -> WorkNode.customer(k, name));
            if (outside) node.outsideJobs.add(w);
            else node.add(w);
        }

        List<WorkNode> groups = new ArrayList<>(customers.values());
        // Primero quien más tiene por facturar; "Sin cliente" siempre al final.
        groups.sort(Comparator.comparing((WorkNode n) -> n.customerId.isEmpty())
                .thenComparing(n -> n.pending.add(sum(n.outsideJobs)), Comparator.reverseOrder())
                .thenComparing(n -> n.total, Comparator.reverseOrder())
                .thenComparing(n -> n.name, String.CASE_INSENSITIVE_ORDER));
        TreeItem<WorkNode> root = new TreeItem<>();
        for (WorkNode g : groups) {
            // "Al día" habla del cliente, no de lo que deja ver el filtro.
            g.toBill = ofCustomer.stream().anyMatch(w -> pending(w) && g.customerId.equals(text(w.customerId())));
            TreeItem<WorkNode> item = new TreeItem<>(g);
            addMonths(item, g, g.jobs, false);
            addMonths(item, g, g.outsideJobs, true);
            remember(item, collapsedCustomers, g.customerId, false);
            root.getChildren().add(item);
        }
        root.setExpanded(true);
        employeeCol.setVisible(all.stream().anyMatch(w -> !blank(w.employeeId())));
        tree.setRoot(root);
        if (!tree.getSortOrder().isEmpty()) tree.sort();
        tree.setPlaceholder(emptyState(ofCustomer));
        renderCards();
        updateSelectionBar();
    }

    private void addMonths(TreeItem<WorkNode> parent, WorkNode customer,
                           List<WorkLogEntry> jobs, boolean outside) {
        Map<YearMonth, WorkNode> months = new java.util.TreeMap<>(Comparator.reverseOrder());
        for (WorkLogEntry w : jobs) {
            YearMonth ym = YearMonth.parse(w.logDate().substring(0, 7));
            months.computeIfAbsent(ym, k -> WorkNode.month(customer.customerId, k, monthName(k), outside)).add(w);
        }
        for (WorkNode m : months.values()) {
            TreeItem<WorkNode> item = new TreeItem<>(m);
            for (WorkLogEntry w : m.jobs) item.getChildren().add(new TreeItem<>(WorkNode.job(w, outside)));
            remember(item, expandedMonths, customer.customerId + "|" + m.month + "|" + outside, true);
            parent.getChildren().add(item);
        }
    }

    /** Abre o cierra según lo guardado y apunta los cambios. {@code whenOpen}: el conjunto guarda los abiertos. */
    private static void remember(TreeItem<WorkNode> item, Set<String> set, String key, boolean whenOpen) {
        item.setExpanded(set.contains(key) == whenOpen);
        item.expandedProperty().addListener((o, a, open) -> {
            if (open == whenOpen) set.add(key);
            else set.remove(key);
        });
    }

    private void renderCards() {
        String customer = custIdByName.get(custFilter.getValue());
        List<WorkLogEntry> base = all.stream()
                .filter(w -> customer == null || customer.equals(w.customerId())).toList();
        List<WorkLogEntry> toBill = base.stream().filter(WorkLogsScreen::pending).toList();
        YearMonth now = YearMonth.now();
        List<WorkLogEntry> month = base.stream().filter(w -> text(w.logDate()).startsWith(now.toString())).toList();
        String year = selectedYear();
        List<WorkLogEntry> ofYear = base.stream()
                .filter(w -> year == null || text(w.logDate()).startsWith(year)).toList();
        BigDecimal billedSum = sum(ofYear.stream().filter(WorkLogsScreen::billed).toList());
        cards.getChildren().setAll(
                card(t("trabajos.view.pending"), money(sum(toBill)), summary(toBill),
                        toBill.isEmpty() ? "#0f172a" : "#b45309"),
                card(monthName(now), money(sum(month)), summary(month), "#0f172a"),
                card(year == null ? t("trabajos.card.all_years") : t("trabajos.card.year").replace("{year}", year),
                        money(sum(ofYear)), summary(ofYear) + " · "
                                + t("trabajos.card.billed").replace("{amount}", money(billedSum)), "#0f172a"));
    }

    private static VBox card(String title, String value, String subtitle, String color) {
        VBox card = UiBuilders.kpiCard(title, value, subtitle, color);
        card.setPrefWidth(300);
        return card;
    }

    /** Lista vacía: dice por qué y ofrece el año más reciente que sí tiene trabajos. */
    private Node emptyState(List<WorkLogEntry> ofCustomer) {
        String year = selectedYear();
        VBox box = new VBox(10);
        box.setAlignment(Pos.CENTER);
        boolean yearEmpty = year != null && ofCustomer.stream().noneMatch(this::inPeriod);
        box.getChildren().add(new Label(yearEmpty
                ? t("trabajos.empty.year").replace("{year}", year) : t("trabajos.empty")));
        if (yearEmpty) {
            ofCustomer.stream().map(w -> text(w.logDate())).filter(d -> d.length() >= 4)
                    .max(Comparator.naturalOrder()).map(d -> d.substring(0, 4)).ifPresent(y -> {
                        Hyperlink go = new Hyperlink(t("trabajos.empty.see_year").replace("{year}", y));
                        go.setOnAction(e -> yearFilter.setValue(y));
                        box.getChildren().add(go);
                    });
        }
        return box;
    }

    private boolean inPeriod(WorkLogEntry w) {
        String d = text(w.logDate());
        String year = selectedYear();
        if (year != null && !d.startsWith(year)) return false;
        if (fromPick.getValue() != null && d.compareTo(fromPick.getValue().toString()) < 0) return false;
        return toPick.getValue() == null || d.compareTo(toPick.getValue().toString()) <= 0;
    }

    private String selectedYear() {
        String v = yearFilter.getValue();
        return v == null || v.equals(t("list.filter.all")) ? null : v;
    }

    private static String currentYear() { return String.valueOf(LocalDate.now().getYear()); }

    // ------------------------------------------------------------------
    //  Selección y factura
    // ------------------------------------------------------------------

    /** El trabajo seleccionado, solo si es uno y no una cabecera. */
    private WorkLogEntry selectedJob() {
        List<TreeItem<WorkNode>> sel = tree.getSelectionModel().getSelectedItems();
        if (sel.size() != 1 || sel.get(0) == null || sel.get(0).getValue() == null) return null;
        return sel.get(0).getValue().entry;
    }

    /**
     * TRB-G2 — lo que se facturaría: los trabajos seleccionados y, por cada
     * cabecera de cliente o mes, sus pendientes. Lo atenuado de otro periodo no
     * entra con el cliente entero; sí al elegir su mes o el trabajo.
     */
    private List<WorkLogEntry> billingSelection() {
        LinkedHashMap<String, WorkLogEntry> out = new LinkedHashMap<>();
        for (TreeItem<WorkNode> ti : tree.getSelectionModel().getSelectedItems()) {
            if (ti == null || ti.getValue() == null) continue;
            WorkNode n = ti.getValue();
            if (n.kind == Kind.JOB) out.put(n.entry.id(), n.entry);
            else for (WorkLogEntry w : n.jobs) if (pending(w)) out.put(w.id(), w);
        }
        return new ArrayList<>(out.values());
    }

    /** True si todo es facturable, está sin facturar y es del mismo cliente. */
    private static boolean sameCustomerBillable(List<WorkLogEntry> sel) {
        return !sel.isEmpty() && sel.stream().allMatch(WorkLogsScreen::pending)
                && !blank(sel.get(0).customerId())
                && sel.stream().map(WorkLogEntry::customerId).distinct().count() == 1;
    }

    private static boolean billed(WorkLogEntry w) {
        return "BILLED".equals(w.status()) || !blank(w.billedInvoiceLineId());
    }

    private static boolean pending(WorkLogEntry w) { return w.billable() && !billed(w); }

    /** Borrador → editor. Emitida → su PDF: una factura emitida no se edita. */
    private void openInvoice(WorkLogEntry w) {
        if (Set.of("DRAFT", "PENDING_CLIENT_APPROVAL").contains(text(w.invoiceStatus()))) {
            host.showInvoiceEditor(w.invoiceId());
            return;
        }
        Task<byte[]> task = new Task<>() {
            @Override protected byte[] call() throws Exception {
                return billingApiClient.downloadInvoicePdf(w.invoiceId());
            }
        };
        task.setOnSucceeded(ev -> {
            PdfViewer viewer = new PdfViewer();
            Stage dlg = new Stage();
            dlg.setTitle(t("trabajos.invoice.title").replace("{number}", text(w.invoiceNumber())));
            dlg.initModality(Modality.APPLICATION_MODAL);
            Button close = new Button(t("dialog.close"));
            close.setOnAction(e -> dlg.close());
            HBox top = new HBox(close);
            top.setAlignment(Pos.CENTER_RIGHT);
            VBox.setVgrow(viewer, Priority.ALWAYS);
            VBox root = new VBox(8, top, viewer);
            root.setPadding(new Insets(10));
            root.setPrefSize(900, 760);
            dlg.setScene(styledScene(root));
            dlg.setOnHidden(e -> viewer.dispose());
            viewer.loadFromBytes(task.getValue());
            dlg.show();
        });
        task.setOnFailed(ev -> showError(t("list.dialog.pdf.download_failed.title"),
                t("list.dialog.pdf.download_failed.body")));
        start(task, "worklog-invoice-pdf");
    }

    // ------------------------------------------------------------------
    //  Alta, edición y duplicado
    // ------------------------------------------------------------------

    /**
     * Alta ({@code existing} null), edición o duplicado de un trabajo. TRB-MULTI:
     * al crear se puede repetir hasta una fecha (un trabajo por día).
     */
    private void showWorkLogForm(WorkLogEntry existing, boolean duplicate) {
        final boolean isNew = existing == null || duplicate;
        Stage dlg = new Stage();
        dlg.setTitle(existing == null ? t("trabajos.form.add")
                : duplicate ? t("trabajos.form.duplicate") : t("trabajos.form.edit"));
        dlg.initModality(Modality.APPLICATION_MODAL);

        // "Yo / titular" = trabajo SIN empleado (autónomo que trabaja solo).
        final String ownerLabel = t("trabajos.field.owner");
        LinkedHashMap<String, String> empIdByName = new LinkedHashMap<>();
        empIdByName.put(ownerLabel, null);
        empById.forEach((id, name) -> empIdByName.put(name, id));
        ComboBox<String> empCombo = new ComboBox<>(FXCollections.observableArrayList(empIdByName.keySet()));
        empCombo.setValue(ownerLabel);
        ComboBox<String> custCombo = new ComboBox<>();
        custCombo.getItems().add("");
        custCombo.getItems().addAll(custIdByName.keySet());
        custCombo.setValue("");
        DatePicker dateP = new DatePicker(LocalDate.now());
        EditableCells.installFlexibleConverter(dateP);
        TextArea desc = new TextArea();
        desc.setWrapText(true);
        desc.setPrefRowCount(3);
        CheckBox billable = new CheckBox(t("trabajos.field.billable"));
        ComboBox<String> unitCombo = new ComboBox<>(FXCollections.observableArrayList(
                "HOURS", "DAYS", "MONTHS", "FIXED"));
        unitCombo.setConverter(unitConverter());
        unitCombo.setValue("HOURS");
        TextField qty = new TextField();
        qty.setPromptText("0");
        TextField price = new TextField();
        price.setPromptText("0,00");
        TextField fixedAmount = new TextField();
        fixedAmount.setPromptText("0,00");
        Label qtyLbl = new Label(t("trabajos.field.quantity"));
        Label priceLbl = new Label(t("trabajos.field.unit_price"));
        Label fixedLbl = new Label(t("trabajos.field.fixed_amount"));
        // TRB-4 — tarifas del cliente (+ generales) para la unidad elegida.
        Label rateLbl = new Label(t("trabajos.field.rate"));
        ComboBox<WorkRateEntry> rateCombo = new ComboBox<>();
        rateCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(WorkRateEntry rt) {
                return rt == null ? "" : rt.concept() + "  ·  " + money(rt.price());
            }
            @Override public WorkRateEntry fromString(String s) { return null; }
        });
        final List<WorkRateEntry> rateCache = new ArrayList<>();
        DatePicker repeatUntil = new DatePicker();
        EditableCells.installFlexibleConverter(repeatUntil);
        CheckBox skipWeekends = new CheckBox(t("trabajos.field.skip_weekends"));
        skipWeekends.setSelected(true);
        Label totalLbl = label("", "worklog-form-total");
        Label savedLbl = label("", "settings-hint");

        Supplier<List<LocalDate>> days = () -> isNew
                ? daysToCreate(dateP.getValue(), repeatUntil.getValue(), skipWeekends.isSelected())
                : dateP.getValue() == null ? List.of() : List.of(dateP.getValue());
        Runnable refreshFields = () -> {
            boolean bill = billable.isSelected();
            boolean fixed = "FIXED".equals(unitCombo.getValue());
            for (Node n : List.of(qtyLbl, qty, priceLbl, price)) show(n, bill && !fixed);
            for (Node n : List.of(fixedLbl, fixedAmount)) show(n, bill && fixed);
            unitCombo.setDisable(!bill);
            List<WorkRateEntry> matching = rateCache.stream()
                    .filter(rt -> Objects.equals(rt.unit(), unitCombo.getValue())).toList();
            if (!matching.equals(rateCombo.getItems())) rateCombo.setItems(FXCollections.observableArrayList(matching));
            show(rateLbl, bill && !matching.isEmpty());
            show(rateCombo, bill && !matching.isEmpty());
            BigDecimal q = parseDecSafe(qty.getText());
            BigDecimal p = parseDecSafe(price.getText());
            BigDecimal each = fixed ? parseDecSafe(fixedAmount.getText()) : q == null || p == null ? null : q.multiply(p);
            BigDecimal one = each == null ? BigDecimal.ZERO : each.setScale(2, RoundingMode.HALF_UP);
            int n = days.get().size();
            String prefix = n > 1 ? jobsText(n) + " · " : "";
            totalLbl.setText(prefix + (bill
                    ? t("trabajos.form.total").replace("{total}", money(one.multiply(BigDecimal.valueOf(Math.max(1, n)))))
                    : t("trabajos.price.not_billable")));
        };

        // Propone unidad, cantidad y precio del último trabajo del cliente, sin pisar
        // nunca lo que el usuario haya escrito.
        final String[] proposed = {"", ""};
        Runnable propose = () -> {
            if (existing != null || !text(qty.getText()).equals(proposed[0])
                    || !text(price.getText()).equals(proposed[1]) || !blank(fixedAmount.getText())) return;
            WorkLogEntry last = lastOf(custIdByName.get(custCombo.getValue()));
            proposed[0] = last == null ? "" : number(last.quantity());
            proposed[1] = last == null ? "" : number(last.unitPrice());
            if (last != null) unitCombo.setValue(last.billingUnit());
            qty.setText(proposed[0]);
            price.setText(proposed[1]);
        };
        Runnable loadRates = () -> {
            String cust = custIdByName.get(custCombo.getValue());
            Task<List<WorkRateEntry>> tk = new Task<>() {
                @Override protected List<WorkRateEntry> call() throws Exception {
                    return altaApiClient.listWorkRates(cust, true);
                }
            };
            Consumer<List<WorkRateEntry>> done = rates -> {
                // Respuesta de un cliente que ya no es el elegido: se ignora.
                if (!Objects.equals(cust, custIdByName.get(custCombo.getValue()))) return;
                rateCache.clear();
                rateCache.addAll(rates);
                refreshFields.run();
            };
            tk.setOnSucceeded(ev -> done.accept(tk.getValue()));
            tk.setOnFailed(ev -> done.accept(List.of()));
            start(tk, "form-rates-" + cust);
        };

        if (existing != null) {
            if (!blank(existing.employeeId())) {
                String name = employeeName(existing);
                empIdByName.putIfAbsent(name, existing.employeeId());
                if (!empCombo.getItems().contains(name)) empCombo.getItems().add(name);
                empCombo.setValue(name);
            }
            custCombo.setValue(text(existing.customerName()));
            dateP.setValue(parseDateSafe(existing.logDate()));
            desc.setText(text(existing.description()));
            billable.setSelected(existing.billable());
            unitCombo.setValue(blank(existing.billingUnit()) ? "HOURS" : existing.billingUnit());
            qty.setText(number(existing.quantity()));
            price.setText(number(existing.unitPrice()));
            if ("FIXED".equals(existing.billingUnit())) fixedAmount.setText(number(existing.billableAmount()));
        } else {
            billable.setSelected(true);
            // Si ya se está mirando un cliente, o solo hay uno, no hay que volver a elegirlo.
            String viewing = custFilter.getValue();
            if (custIdByName.containsKey(viewing)) custCombo.setValue(viewing);
            else if (custIdByName.size() == 1) custCombo.setValue(custIdByName.keySet().iterator().next());
            propose.run();
        }
        custCombo.valueProperty().addListener((o, a, b) -> { propose.run(); loadRates.run(); refreshFields.run(); });
        for (javafx.beans.Observable p : List.of(unitCombo.valueProperty(), billable.selectedProperty(),
                qty.textProperty(), price.textProperty(), fixedAmount.textProperty(), dateP.valueProperty(),
                repeatUntil.valueProperty(), skipWeekends.selectedProperty())) {
            p.addListener(o -> refreshFields.run());
        }
        rateCombo.valueProperty().addListener((o, ov, rt) -> {
            if (rt == null) return;
            if ("FIXED".equals(rt.unit())) {
                fixedAmount.setText(number(rt.price()));
                if (blank(desc.getText())) desc.setText(rt.concept());
            } else {
                price.setText(number(rt.price()));
            }
        });
        refreshFields.run();
        loadRates.run();

        GridPane g = new GridPane();
        g.setHgap(10);
        g.setVgap(8);
        g.setPadding(new Insets(12));
        ColumnConstraints c0 = new ColumnConstraints();
        c0.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints c1 = new ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS);
        c1.setFillWidth(true);
        g.getColumnConstraints().addAll(c0, c1);
        for (ComboBox<?> c : List.of(empCombo, custCombo, unitCombo, rateCombo)) c.setMaxWidth(Double.MAX_VALUE);
        int r = 0;
        g.addRow(r++, new Label(t("trabajos.field.customer")), custCombo);
        g.addRow(r++, new Label(t("trabajos.field.date")), dateP);
        if (isNew) {
            HBox repeat = new HBox(12, repeatUntil, skipWeekends);
            repeat.setAlignment(Pos.CENTER_LEFT);
            g.addRow(r++, new Label(t("trabajos.field.repeat_until")), repeat);
        }
        g.addRow(r++, new Label(t("trabajos.field.description")), desc);
        g.addRow(r++, new Label(t("trabajos.field.employee")), empCombo);
        if (existing != null && existing.minutesWorked() > 0) {
            g.addRow(r++, new Label(t("trabajos.field.minutes")),
                    new Label(hoursText(minutesAsHours(existing.minutesWorked()))));
        }
        g.add(billable, 1, r++);
        g.addRow(r++, new Label(t("trabajos.field.unit")), unitCombo);
        g.addRow(r++, rateLbl, rateCombo);
        g.addRow(r++, qtyLbl, qty);
        g.addRow(r++, priceLbl, price);
        g.addRow(r, fixedLbl, fixedAmount);

        Button save = new Button(t("dialog.save"));
        save.setGraphic(icon("fas-check"));
        Button saveNext = button("trabajos.form.save_next", "fas-plus", true);
        show(saveNext, isNew);
        Consumer<Boolean> doSave = another -> {
            boolean bill = billable.isSelected();
            String custId = custIdByName.get(custCombo.getValue());
            if (custId == null && existing != null && text(custCombo.getValue()).equals(text(existing.customerName()))) {
                custId = blank(existing.customerId()) ? null : existing.customerId(); // cliente ya no listado
            }
            if (bill && custId == null) {
                showError(t("trabajos.fail.title"), t("trabajos.fail.customer"));
                return;
            }
            if (dateP.getValue() == null) {
                showError(t("trabajos.fail.title"), t("trabajos.fail.date"));
                return;
            }
            List<LocalDate> dates = days.get();
            if (dates.isEmpty()) {
                showError(t("trabajos.fail.title"), t("trabajos.fail.repeat_range"));
                return;
            }
            String unit = bill ? unitCombo.getValue() : null;
            boolean fixed = "FIXED".equals(unit);
            BigDecimal q = bill && !fixed ? parseDecSafe(qty.getText()) : null;
            BigDecimal p = bill && !fixed ? parseDecSafe(price.getText()) : null;
            BigDecimal amount = fixed ? parseDecSafe(fixedAmount.getText()) : null;
            // Los minutos que apuntó el empleado viajan tal cual: aquí no se editan.
            int minutes = existing == null ? 0 : existing.minutesWorked();
            String cust = custId;
            Function<LocalDate, WorkLogEntry> payload = d -> new WorkLogEntry(
                    isNew ? null : existing.id(), empIdByName.get(empCombo.getValue()), null, d.toString(),
                    minutes, cust, null, desc.getText(), bill, unit, q, p, amount,
                    isNew ? "DRAFT" : existing.status(), null);
            save.setDisable(true);
            saveNext.setDisable(true);
            runWorkLogTask(() -> {
                if (!isNew) altaApiClient.updateWorkLog(existing.id(), payload.apply(dates.get(0)));
                else for (LocalDate d : dates) altaApiClient.createWorkLog(payload.apply(d));
            }, () -> {
                load();
                if (!another) {
                    dlg.close();
                    return;
                }
                save.setDisable(false);
                saveNext.setDisable(false);
                savedLbl.setText(t("trabajos.form.saved").replace("{jobs}", jobsText(dates.size())));
                LocalDate next = dates.get(dates.size() - 1).plusDays(1);
                while (skipWeekends.isSelected() && weekend(next)) next = next.plusDays(1);
                repeatUntil.setValue(null);
                dateP.setValue(next);
            }, () -> {
                save.setDisable(false);
                saveNext.setDisable(false);
                load(); // en una repetición pueden haberse creado algunos días
            });
        };
        save.setOnAction(e -> doSave.accept(false));
        saveNext.setOnAction(e -> doSave.accept(true));
        Button cancel = button("dialog.cancel", null, true);
        cancel.setOnAction(e -> dlg.close());
        Region space = new Region();
        HBox.setHgrow(space, Priority.ALWAYS);
        HBox btns = new HBox(10, totalLbl, space, cancel, saveNext, save);
        btns.setAlignment(Pos.CENTER_RIGHT);
        for (Node n : btns.getChildren()) if (n instanceof Button b) b.setMinWidth(Region.USE_PREF_SIZE);

        ScrollPane scroll = new ScrollPane(g);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        VBox root = new VBox(10, scroll, savedLbl, btns);
        root.setPadding(new Insets(12));
        root.setPrefSize(700, 580);
        dlg.setScene(styledScene(root));
        dlg.setResizable(true);
        dlg.showAndWait();
    }

    /** Días a crear: la fecha, o el rango hasta {@code until} (máx. 92 días). Vacío si el rango no vale. */
    private static List<LocalDate> daysToCreate(LocalDate first, LocalDate until, boolean skipWeekends) {
        if (first == null) return List.of();
        if (until == null) return List.of(first);
        if (until.isBefore(first) || first.plusDays(92).isBefore(until)) return List.of();
        return first.datesUntil(until.plusDays(1)).filter(d -> !skipWeekends || !weekend(d)).toList();
    }

    private static boolean weekend(LocalDate d) {
        return d.getDayOfWeek() == DayOfWeek.SATURDAY || d.getDayOfWeek() == DayOfWeek.SUNDAY;
    }

    /** Último trabajo del cliente valorado por unidad (los de precio cerrado no se repiten igual). */
    private WorkLogEntry lastOf(String customerId) {
        if (customerId == null) return null;
        return all.stream().filter(w -> customerId.equals(w.customerId()) && w.billable()
                        && w.quantity() != null && w.unitPrice() != null
                        && !blank(w.billingUnit()) && !"FIXED".equals(w.billingUnit()))
                .max(Comparator.comparing(w -> text(w.logDate()))).orElse(null);
    }

    /**
     * TRB-3 — Facturar los trabajos seleccionados (mismo cliente, facturables, sin
     * facturar). Pregunta: una LÍNEA por trabajo o AGRUPAR en una (concepto editable
     * + suma). Crea una factura BORRADOR del cliente y marca los trabajos BILLED.
     */
    private static String percent(BigDecimal v) {
        return v.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    private void showWorkLogBillingDialog(List<WorkLogEntry> sel,
                                          Runnable onDone) {
        if (!sameCustomerBillable(sel)) {
            showError(t("trabajos.fail.title"), t("trabajos.bill.invalid_selection"));
            return;
        }
        Stage dlg = new Stage();
        dlg.setTitle(t("trabajos.bill.title"));
        dlg.initModality(Modality.APPLICATION_MODAL);

        BigDecimal total = sel.stream()
                .map(w -> w.billableAmount() == null ? BigDecimal.ZERO : w.billableAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        Label info = new Label(t("trabajos.bill.summary")
                .replace("{n}", String.valueOf(sel.size()))
                .replace("{customer}", sel.get(0).customerName() == null ? "" : sel.get(0).customerName())
                .replace("{total}", money(total.toPlainString())));
        info.setWrapText(true);
        // El IVA sale de la ficha del cliente: se enseña antes de crear nada.
        Label taxes = new Label(t("trabajos.bill.taxes.loading"));
        taxes.setWrapText(true);
        taxes.setMinHeight(Region.USE_PREF_SIZE);
        Task<com.benjagest.ui.model.CustomerExtendedEntry> card = new Task<>() {
            @Override protected com.benjagest.ui.model.CustomerExtendedEntry call() throws Exception {
                return altaApiClient.getCustomerExtended(sel.get(0).customerId());
            }
        };
        card.setOnSucceeded(e -> {
            var c = card.getValue();
            BigDecimal vat = c.vatExempt() ? BigDecimal.ZERO
                    : c.defaultVatPercent() == null ? new BigDecimal("21") : c.defaultVatPercent();
            BigDecimal ret = c.defaultRetentionPercent() == null ? BigDecimal.ZERO : c.defaultRetentionPercent();
            taxes.setText(t(vat.signum() == 0 ? "trabajos.bill.taxes.no_vat" : "trabajos.bill.taxes")
                    .replace("{v}", percent(vat)).replace("{r}", percent(ret)));
            dlg.sizeToScene();
        });
        card.setOnFailed(e -> taxes.setText(t("trabajos.bill.taxes.failed")));
        start(card, null);

        ToggleGroup mode = new ToggleGroup();
        RadioButton perJob = new RadioButton(t("trabajos.bill.per_job"));
        perJob.setToggleGroup(mode); perJob.setSelected(true);
        RadioButton merge = new RadioButton(t("trabajos.bill.merge"));
        merge.setToggleGroup(mode);
        TextField mergedConcept = new TextField(t("trabajos.bill.merged_default"));
        mergedConcept.disableProperty().bind(merge.selectedProperty().not());

        Button create = new Button(t("trabajos.bill.create"));
        create.setGraphic(icon("fas-file-invoice-dollar"));
        create.getStyleClass().add("button-primary");
        create.setOnAction(e -> {
            boolean mergeMode = merge.isSelected();
            List<String> ids = sel.stream().map(WorkLogEntry::id).toList();
            String concept = mergeMode ? mergedConcept.getText() : null;
            runWorkLogTask(() -> altaApiClient.billWorkLogs(ids, mergeMode, concept),
                    () -> {
                        dlg.close();
                        RefreshBus.emit(RefreshBus.TOPIC_SALES);
                        onDone.run();
                        // Aplazado: mostrar el aviso DESPUÉS de cerrar el modal evita que el
                        // Alert salga en blanco/sin botón (carrera al cerrar el Stage modal).
                        Platform.runLater(() ->
                                showInfo(t("trabajos.bill.ok.title"), t("trabajos.bill.ok.body")));
                    });
        });
        Button cancel = new Button(t("dialog.cancel"));
        cancel.setOnAction(e -> dlg.close());
        HBox btns = new HBox(10, cancel, create);
        btns.setAlignment(Pos.CENTER_RIGHT);

        VBox root = new VBox(12, info, taxes, new Separator(), perJob, merge, mergedConcept, btns);
        root.setPadding(new Insets(16));
        root.setPrefWidth(520);
        Scene scene = new Scene(root);
        scene.getStylesheets().add(stylesheet());
        dlg.setScene(scene);
        dlg.showAndWait();
    }

    /** TRB-4 — Gestor de tarifas: elige ámbito (General o un cliente) y gestiona sus tarifas. */
    private void showWorkRatesManager(LinkedHashMap<String, String> custIdByName) {
        Stage dlg = new Stage();
        dlg.setTitle(t("trabajos.rates.title"));
        dlg.initModality(Modality.APPLICATION_MODAL);

        final String generalLabel = t("trabajos.rates.general");
        ComboBox<String> scope = new ComboBox<>();
        scope.getItems().add(generalLabel);
        scope.getItems().addAll(custIdByName.keySet());
        scope.setValue(generalLabel);
        Supplier<String> scopeCustomerId = () ->
                generalLabel.equals(scope.getValue()) ? null : custIdByName.get(scope.getValue());

        TableView<WorkRateEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("trabajos.rates.empty")));
        VBox.setVgrow(table, Priority.ALWAYS);
        TableColumn<WorkRateEntry, String> rUnit = new TableColumn<>(t("trabajos.field.unit"));
        rUnit.setCellValueFactory(c -> new SimpleStringProperty(t("trabajos.unit." + c.getValue().unit())));
        rUnit.setPrefWidth(120);
        TableColumn<WorkRateEntry, String> rConcept = new TableColumn<>(t("trabajos.col.description"));
        rConcept.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().concept()));
        TableColumn<WorkRateEntry, String> rPrice = new TableColumn<>(t("trabajos.rates.price"));
        rPrice.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().price() == null ? "" : money(c.getValue().price().toPlainString())));
        rPrice.setPrefWidth(110);
        table.getColumns().addAll(List.of(rUnit, rConcept, rPrice));

        Runnable reload = () -> {
            String cust = scopeCustomerId.get();
            Task<List<WorkRateEntry>> tk = new Task<>() {
                @Override protected List<WorkRateEntry> call() throws Exception {
                    return altaApiClient.listWorkRates(cust, false);
                }
            };
            tk.setOnSucceeded(ev -> table.setItems(FXCollections.observableArrayList(tk.getValue())));
            tk.setOnFailed(ev -> showError(t("trabajos.rates.fail"),
                    tk.getException() == null ? "" : tk.getException().getMessage()));
            start(tk, "rates-load");
        };
        scope.valueProperty().addListener((o, a, b) -> reload.run());
        reload.run();

        Button add = new Button(t("trabajos.rates.add"));
        add.setGraphic(icon("fas-plus"));
        add.getStyleClass().add("button-primary");
        add.setOnAction(e -> showWorkRateForm(null, scopeCustomerId.get(), reload));
        Button edit = new Button(t("trabajos.action.edit"));
        edit.setGraphic(icon("fas-edit"));
        edit.setDisable(true);
        edit.setOnAction(e -> {
            var s = table.getSelectionModel().getSelectedItem();
            if (s != null) showWorkRateForm(s, scopeCustomerId.get(), reload);
        });
        Button del = new Button(t("trabajos.action.delete"));
        del.setGraphic(icon("fas-trash"));
        del.setDisable(true);
        del.setOnAction(e -> {
            var s = table.getSelectionModel().getSelectedItem();
            if (s != null) runWorkLogTask(() -> altaApiClient.deleteWorkRate(s.id()), reload);
        });
        table.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            edit.setDisable(b == null); del.setDisable(b == null);
        });
        Button close = new Button(t("dialog.close"));
        close.setOnAction(e -> dlg.close());

        FlowPane actions = actionFlow(add, edit, del);
        Region sp = new Region(); HBox.setHgrow(sp, Priority.ALWAYS);
        HBox top = new HBox(8, new Label(t("trabajos.rates.scope")), scope, sp, close);
        top.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label(t("trabajos.rates.hint"));
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");

        VBox root = new VBox(12, top, hint, actions, table);
        root.setPadding(new Insets(16));
        root.setPrefSize(620, 480);
        Scene scene = new Scene(root);
        scene.getStylesheets().add(stylesheet());
        dlg.setScene(scene);
        dlg.showAndWait();
    }

    /** Alta/edición de una tarifa de un ámbito (cliente o general). */
    private void showWorkRateForm(WorkRateEntry existing,
                                  String customerId, Runnable onSaved) {
        Stage dlg = new Stage();
        dlg.setTitle(existing == null ? t("trabajos.rates.add") : t("trabajos.rates.edit"));
        dlg.initModality(Modality.APPLICATION_MODAL);

        ComboBox<String> unit = new ComboBox<>(FXCollections.observableArrayList("HOURS", "DAYS", "MONTHS", "FIXED"));
        unit.setConverter(unitConverter());
        unit.setValue(existing == null ? "HOURS" : existing.unit());
        TextField concept = new TextField(existing == null ? "" : existing.concept());
        TextField price = new TextField(existing == null || existing.price() == null ? "" : existing.price().toPlainString());
        price.setPromptText("0,00");

        GridPane g = new GridPane();
        g.setHgap(10); g.setVgap(8); g.setPadding(new Insets(12));
        g.add(new Label(t("trabajos.field.unit")), 0, 0); g.add(unit, 1, 0);
        g.add(new Label(t("trabajos.rates.concept")), 0, 1); g.add(concept, 1, 1);
        g.add(new Label(t("trabajos.rates.price")), 0, 2); g.add(price, 1, 2);

        Button save = new Button(t("dialog.save"));
        save.setGraphic(icon("fas-check")); save.getStyleClass().add("button-primary");
        save.setOnAction(e -> {
            if (concept.getText() == null || concept.getText().isBlank()) {
                showError(t("trabajos.rates.fail"), t("trabajos.rates.fail_concept")); return;
            }
            BigDecimal p = parseDecSafe(price.getText());
            if (p == null) { showError(t("trabajos.rates.fail"), t("trabajos.rates.fail_price")); return; }
            runWorkLogTask(() -> {
                if (existing == null) altaApiClient.createWorkRate(customerId, unit.getValue(), concept.getText().trim(), p);
                else altaApiClient.updateWorkRate(existing.id(), customerId, unit.getValue(), concept.getText().trim(), p);
            }, () -> { dlg.close(); onSaved.run(); });
        });
        Button cancel = new Button(t("dialog.cancel"));
        cancel.setOnAction(e -> dlg.close());
        HBox btns = new HBox(10, cancel, save);
        btns.setAlignment(Pos.CENTER_RIGHT);

        VBox root = new VBox(10, g, btns);
        root.setPadding(new Insets(8));
        root.setPrefWidth(420);
        Scene scene = new Scene(root);
        scene.getStylesheets().add(stylesheet());
        dlg.setScene(scene);
        dlg.showAndWait();
    }

    // ------------------------------------------------------------------
    //  Utilidades
    // ------------------------------------------------------------------

    private void runWorkLogTask(WorkLogAction action, Runnable onDone) {
        runWorkLogTask(action, onDone, () -> { });
    }

    private void runWorkLogTask(WorkLogAction action, Runnable onDone, Runnable onFail) {
        Task<Void> task = new Task<>() {
            @Override protected Void call() throws Exception { action.run(); return null; }
        };
        task.setOnSucceeded(s -> onDone.run());
        task.setOnFailed(s -> {
            onFail.run();
            showError(t("trabajos.fail.title"),
                    task.getException() == null ? "" : task.getException().getMessage());
        });
        start(task, "worklog-action");
    }

    private Button button(String key, String iconName, boolean quiet) {
        Button b = new Button();
        setup(b, key, iconName, quiet);
        return b;
    }

    private void setup(Button b, String key, String iconName, boolean quiet) {
        b.setText(t(key));
        if (iconName != null) b.setGraphic(icon(iconName));
        if (quiet) b.getStyleClass().add(QUIET);
        b.setMinWidth(Region.USE_PREF_SIZE);
    }

    /** Fila de filtros: como actionFlow, pero alineada a la izquierda con lo que filtra. */
    private FlowPane filterRow(Node... children) {
        FlowPane row = actionFlow(children);
        row.setStyle("-fx-alignment: center-left;");
        return row;
    }

    private HBox filterGroup(String key, Node control) {
        HBox g = new HBox(6, label(t(key), "form-label"), control);
        g.setAlignment(Pos.CENTER_LEFT);
        return g;
    }

    private static void show(Node n, boolean visible) {
        n.setVisible(visible);
        n.setManaged(visible);
    }

    private String stylesheet() {
        return getClass().getResource("/com/benjagest/ui/app.css").toExternalForm();
    }

    private Scene styledScene(Region root) {
        Scene scene = new Scene(root);
        scene.getStylesheets().add(stylesheet());
        EditableCells.enableDateMaskOnFocus(scene);
        return scene;
    }

    private javafx.util.StringConverter<String> unitConverter() {
        return new javafx.util.StringConverter<>() {
            @Override public String toString(String code) {
                return code == null ? "" : t("trabajos.unit." + code);
            }
            @Override public String fromString(String s) { return s; }
        };
    }

    private String monthName(YearMonth ym) {
        String s = ym.format(DateTimeFormatter.ofPattern("LLLL yyyy", locale));
        return s.substring(0, 1).toUpperCase(locale) + s.substring(1);
    }

    private String jobsText(int n) {
        return n == 1 ? t("trabajos.count.one") : t("trabajos.count.many").replace("{n}", String.valueOf(n));
    }

    /** "3 trabajos · 27 h". */
    private String summary(List<WorkLogEntry> jobs) {
        BigDecimal hours = jobs.stream().map(WorkLogsScreen::hours).reduce(BigDecimal.ZERO, BigDecimal::add);
        return jobsText(jobs.size()) + (hours.signum() == 0 ? "" : " · " + hoursText(hours));
    }

    private static String hoursText(BigDecimal h) { return number(h) + " h"; }

    /** Número con coma decimal y sin ceros sobrantes; "" si no hay. Exacto: también rellena campos editables. */
    private static String number(BigDecimal v) {
        return v == null ? "" : v.stripTrailingZeros().toPlainString().replace('.', ',');
    }

    /** Horas de un trabajo: las valoradas por hora o, si no, los minutos que apuntó el empleado. */
    private static BigDecimal hours(WorkLogEntry w) {
        if (w.billable() && "HOURS".equals(w.billingUnit()) && w.quantity() != null) return w.quantity();
        return minutesAsHours(w.minutesWorked());
    }

    private static BigDecimal minutesAsHours(int minutes) {
        return BigDecimal.valueOf(minutes).divide(BigDecimal.valueOf(60), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal amount(WorkLogEntry w) {
        return w.billableAmount() == null ? BigDecimal.ZERO : w.billableAmount();
    }

    private static BigDecimal sum(List<WorkLogEntry> jobs) {
        return jobs.stream().map(WorkLogsScreen::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static boolean blank(String s) { return s == null || s.isBlank(); }

    private static String text(String s) { return s == null ? "" : s; }

    /** Nodo del árbol: cliente, mes o trabajo. Los dos primeros llevan la suma de los suyos. */
    private static final class WorkNode {
        final Kind kind;
        final String customerId;
        final String name;
        final YearMonth month;
        final WorkLogEntry entry;
        /** Pendiente de otro periodo: se ve, pero atenuado. */
        final boolean outside;
        final List<WorkLogEntry> jobs = new ArrayList<>();
        /** Solo en clientes: pendientes de otro periodo. No suman en la cabecera. */
        final List<WorkLogEntry> outsideJobs = new ArrayList<>();
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal pending = BigDecimal.ZERO;
        BigDecimal hours = BigDecimal.ZERO;
        boolean toBill;

        private WorkNode(Kind kind, String customerId, String name, YearMonth month,
                         WorkLogEntry entry, boolean outside) {
            this.kind = kind;
            this.customerId = customerId;
            this.name = name;
            this.month = month;
            this.entry = entry;
            this.outside = outside;
        }

        static WorkNode customer(String id, String name) {
            return new WorkNode(Kind.CUSTOMER, id, name, null, null, false);
        }

        static WorkNode month(String customerId, YearMonth ym, String name, boolean outside) {
            return new WorkNode(Kind.MONTH, customerId, name, ym, null, outside);
        }

        static WorkNode job(WorkLogEntry w, boolean outside) {
            WorkNode n = new WorkNode(Kind.JOB, w.customerId(), "", null, w, outside);
            n.add(w);
            return n;
        }

        void add(WorkLogEntry w) {
            jobs.add(w);
            total = total.add(amount(w));
            hours = hours.add(WorkLogsScreen.hours(w));
            if (WorkLogsScreen.pending(w)) {
                pending = pending.add(amount(w));
                toBill = true;
            }
        }
    }
}
