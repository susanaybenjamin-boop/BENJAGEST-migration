package com.benjagest.ui;

import com.benjagest.ui.model.AccountingModels.AccountSummary;
import com.benjagest.ui.model.AppMode;
import com.benjagest.ui.model.Language;
import com.benjagest.ui.model.ModuleLink;
import com.benjagest.ui.model.PaletteAction;
import com.benjagest.ui.support.ConsolAction;
import com.benjagest.ui.support.ThrowingRunnable;
import com.benjagest.ui.support.WorkLogAction;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.TextStyle;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;

import org.kordamp.ikonli.javafx.FontIcon;

import com.benjagest.ui.model.AuditEvent;
import com.benjagest.ui.model.CertificateOption;
import com.benjagest.ui.model.CompanyData;
import com.benjagest.ui.model.CompanyModuleEntry;
import com.benjagest.ui.model.CustomerSummary;
import com.benjagest.ui.model.DashboardData;
import com.benjagest.ui.model.DashboardItem;
import com.benjagest.ui.model.EmailConfig;
import com.benjagest.ui.model.InvoiceLineDraft;
import com.benjagest.ui.model.InvoiceTexts;
import com.benjagest.ui.model.Membership;
import com.benjagest.ui.model.ModuleData;
import com.benjagest.ui.model.ModuleRow;
import com.benjagest.ui.model.SalesInvoiceSummary;
import com.benjagest.ui.model.SeriesEntry;
import com.benjagest.ui.model.SessionInfo;
import com.benjagest.ui.model.VerifactuConfig;
import com.benjagest.ui.service.AltaApiClient;
import com.benjagest.ui.service.LaborApiClient;
import com.benjagest.ui.service.AuthApiClient;
import com.benjagest.ui.service.AuthSession;
import com.benjagest.ui.service.BillingApiClient;
import com.benjagest.ui.service.CustomerApiClient;
import com.benjagest.ui.service.PurchaseInvoiceApiClient;
import com.benjagest.ui.service.SettingsApiClient;
import com.benjagest.ui.service.WorkspaceApiClient;

import javafx.animation.FadeTransition;
import javafx.animation.Interpolator;
import javafx.animation.ParallelTransition;
import javafx.animation.TranslateTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.CategoryAxis;
import javafx.scene.chart.NumberAxis;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.Alert;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.PasswordField;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.Separator;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TreeTableColumn;
import javafx.scene.control.TreeTableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.TilePane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.Duration;

public class BenjagestUiApplication extends Application
        implements com.benjagest.ui.support.Router,
                   com.benjagest.ui.screens.InvoiceEditorScreen.Host,
                   com.benjagest.ui.screens.BillingDialogsScreen.Host,
                   com.benjagest.ui.screens.BillingConfigScreen.Host,
                   com.benjagest.ui.screens.ContractsScreen.Host {

    private static final List<ModuleLink> ADVISORY_MODULES = List.of(
            // Slice 3G-2 — Acceso directo a la propia gestión de la
            // asesoría como si fuese un cliente vinculado más. La
            // V64 y AdvisoryService#ensureSelfLink garantizan la
            // self-link en advisory_invitations. Click en este item
            // activa actingForCompanyId = ID de la propia asesoría y
            // abre la pantalla de cliente vinculado (Diario, Mayor,
            // Recurrentes, Modelos AEAT, etc.). NO va dentro de "Mis
            // clientes" para que la asesoría tenga clara la
            // separación entre su gestión y la de sus clientes.
            new ModuleLink("myCompany", "Mi gestión", "fas-briefcase"),
            new ModuleLink("customers", "Clientes", "fas-users"),
            // 2026-06-15 (decisión Benjamin): el sidebar de asesoría es
            // ADMINISTRACIÓN; la OPERATIVA del propio negocio (Fiscal,
            // Laboral, Facturación, Compras) se accede entrando en "Mi
            // gestión", donde ahora se muestran las pantallas COMPLETAS
            // (no versiones reducidas). Por eso ya NO se listan aquí Fiscal,
            // Laboral, Facturación ni Compras como módulos sueltos.
            new ModuleLink("calendar", "Agenda", "fas-calendar-alt"),
            // Slice 5C — Módulo EQUIPO solo visible para asesorías.
            // El OWNER reparte aquí sus clientes entre sus empleados y
            // decide qué módulos lleva cada uno. Empleados normales no
            // necesitan ver este módulo; el chequeo de visibilidad real
            // (solo OWNER puede gestionar) lo hace el backend.
            new ModuleLink("team", "Equipo", "fas-users-cog"),
            // Nota: "comm" (Comunicación) NO se hardcodea aquí. El
            // backend lo inyecta dinámicamente en /api/modules-catalog/active
            // cuando detecta vinculación real asesoría↔cliente
            // (ModuleAccessService + ModuleRepository.hasCommLink).
            new ModuleLink("settings", "Configuracion", "fas-cog")
    );

    private static final List<ModuleLink> BUSINESS_MODULES = List.of(
            new ModuleLink("customers", "Clientes", "fas-users"),
            new ModuleLink("billing", "Facturacion", "fas-file-invoice-dollar"),
            new ModuleLink("purchases", "Compras", "fas-receipt"),
            new ModuleLink("labor", "Laboral", "fas-hard-hat"),
            new ModuleLink("tax", "Fiscal", "fas-percentage"),
            new ModuleLink("calendar", "Agenda", "fas-calendar-alt"),
            new ModuleLink("settings", "Configuracion", "fas-cog")
    );

    private static final DateTimeFormatter DISPLAY_DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final NumberFormat CURRENCY_FORMAT = NumberFormat.getCurrencyInstance(Locale.forLanguageTag("es-ES"));

    private final WorkspaceApiClient apiClient = new WorkspaceApiClient();
    private final AuthApiClient authApiClient = new AuthApiClient();
    private final SettingsApiClient settingsApiClient = new SettingsApiClient();
    private final BillingApiClient billingApiClient = new BillingApiClient();
    private final CustomerApiClient customerApiClient = new CustomerApiClient();
    private final com.benjagest.ui.service.ConsolidationApiClient consolidationApiClient =
            new com.benjagest.ui.service.ConsolidationApiClient();
    private final com.benjagest.ui.service.UpdateService updateService =
            new com.benjagest.ui.service.UpdateService();
    private boolean updateCheckDone = false;
    private final com.benjagest.ui.service.AccountingApiClient accountingApiClient =
            new com.benjagest.ui.service.AccountingApiClient();
    private final Map<String, Button> navigationButtons = new LinkedHashMap<>();

    private BorderPane root;
    /** Raíz de la escena principal: {@link #root} y, bloqueado, la cortina encima. */
    private StackPane windowStack;
    private SessionInfo session;
    private Language language = Language.ES;
    private AppMode appMode = AppMode.ADVISORY;
    private String currentModule = "dashboard";
    // Cache de los modulos activos en el catalogo (lo rellena
    // loadActiveModulesCache desde /api/modules-catalog/active). Cuando
    // esta vacio, activeModules() cae al fallback hardcodeado.
    private List<ModuleLink> activeModulesCache = List.of();
    // Cambios pendientes en la pestana Modulos: slug -> nuevo estado.

    // ----- Historial de navegacion (mouse BACK/FORWARD) -----
    // Cada pantalla "principal" registra el Runnable que la repinta. Asi
    // BACK/FORWARD pueden repetirlo sin tocar el resto del flujo. Limite
    // de 20 entradas por mano (si lo dejamos crecer, se acumulan
    // Runnables-clausura con referencias indirectas a Bundle/Tabs que
    // chuparian RAM).
    private final java.util.Deque<Runnable> navBack = new java.util.ArrayDeque<>();
    private final java.util.Deque<Runnable> navForward = new java.util.ArrayDeque<>();
    private Runnable navCurrent;
    private boolean navReplaying = false;

    // Slugs del catalogo que la UI sabe pintar. Si llega un slug activo
    // que no esta aqui, se ignora en el sidebar (no hay vista para el).
    private static final java.util.Set<String> KNOWN_VIEWS = java.util.Set.of(
            "customers", "billing", "purchases", "labor",
            "tax", "calendar", "settings",
            "advisory", "self-employed", "notifications", "time-clock",
            // Slice 5C — Módulo EQUIPO / Reparto de clientes (advisory_only).
            "team",
            // COMM-MOD 2026-06-11 — Comunicación asesoría↔cliente
            // (mensajes + documentos compartidos). Mismo nombre en
            // ambos modos.
            "comm"
            // NOTA (2026-06-10 tarde, decisión Benjamin):
            //   - "employee-portal" eliminado del sidebar — el portal va a
            //     una app móvil/tablet futura. Backend /api/portal/* sigue.
            //   - "profile" eliminado — todo lo personal de usuario se
            //     consolida en Configuración → Sesión.
            //   - "shifts" eliminado — pasa a sub-pestaña dentro de Labor.
    );

    /** Ventana principal (para guardar su geometría al cerrar; ver {@link #stop()}). */
    private Stage primaryStage;

    /** SYS-INFO — true solo si estamos en entorno de PRUEBA (BD 3307). En producción
     *  (embebida) queda false → título "BENJAGEST" y pie LIMPIO. Lo fija applyEnvironmentTitle. */
    private boolean envKnownDev = false;

    @Override
    public void start(Stage stage) {
        root = new BorderPane();
        root.getStyleClass().add("app-root");

        // DOBLE PANTALLA — no abrir más grande que la pantalla donde aparece (un
        // portátil tras venir de un monitor grande): el tamaño de diseño se acota a
        // los límites VISIBLES (sin barra de tareas) de la pantalla primaria.
        javafx.geometry.Rectangle2D vb = javafx.stage.Screen.getPrimary().getVisualBounds();
        double w = Math.min(1180, vb.getWidth());
        double h = Math.min(760, vb.getHeight());

        // LOCK-VISTA: la ventana es una pila para poder echar la cortina del
        // bloqueo por encima sin sacar `root` de la escena.
        windowStack = new StackPane(root);
        Scene scene = new Scene(windowStack, w, h);
        scene.getStylesheets().add(getClass().getResource("/com/benjagest/ui/app.css").toExternalForm());
        setupGlobalShortcuts(scene);
        // Máscara de fecha (dd-MM-yyyy) en todos los DatePicker de la ventana.
        com.benjagest.ui.support.EditableCells.enableDateMaskOnFocus(scene);

        stage.setTitle("BENJAGEST");
        stage.getIcons().add(AppBrand.loadWindowIcon());
        // El mínimo tampoco puede superar la pantalla (portátiles pequeños).
        stage.setMinWidth(Math.min(920, vb.getWidth()));
        stage.setMinHeight(Math.min(640, vb.getHeight()));
        stage.setScene(scene);
        showInitialScreen();
        this.primaryStage = stage;
        // La X de la ventana principal debe comportarse como "Salir": GUARDAR la
        // geometría (con la ventana aún posicionada, antes de cerrarse) y salir
        // limpio. Sin esto, cerrar por X no registraba de forma fiable dónde quedó
        // la app y el vigilante no la reabría en ese monitor.
        stage.setOnCloseRequest(ev -> {
            com.benjagest.ui.support.WindowGeometry.save(stage);
            javafx.application.Platform.exit();
            System.exit(0);
        });
        // MULTIMON — Reabrir en la pantalla/posición donde se cerró la app, si esa
        // pantalla sigue conectada. Si no hay dato guardado o esa pantalla ya no
        // existe, se centra en la primaria (comportamiento anterior). El tamaño ya
        // viene acotado arriba; restore() también acota a la pantalla destino.
        boolean restored = com.benjagest.ui.support.WindowGeometry.restore(stage, w, h);
        if (!restored) {
            stage.setX(vb.getMinX() + Math.max(0, (vb.getWidth() - w) / 2));
            stage.setY(vb.getMinY() + Math.max(0, (vb.getHeight() - h) / 2));
        }
        // Recordar la geometría (mientras no esté maximizada) para guardarla al cerrar.
        com.benjagest.ui.support.WindowGeometry.track(stage);
        // DOBLE-PANTALLA (MULTIMON) — registrar la ventana principal como owner
        // por defecto de los diálogos, para que aparezcan en el MISMO monitor
        // que la app (no siempre en el primario).
        com.benjagest.ui.support.Dialogs.setPrimaryWindow(stage);
        // MULTIMON — Vigilante global: recoloca en el monitor de la app cualquier
        // diálogo que se abra en otro monitor (validar, reclasificar, editores…),
        // sin tener que tocar cada ventana. Se instala una sola vez.
        com.benjagest.ui.support.Dialogs.installGlobalPositioner();
        // CERT-SWEEP (2026-07-18) — Barrer al arrancar cualquier certificado de
        // cliente que BENJAGEST importó y que un cierre abrupto (crash, cerrar la
        // app con el gestor abierto) dejó colgado en el almacén de Windows: eso
        // contaminaba Chrome (la AEAT ofrecía el cert equivocado). Solo quita los
        // marcados por BENJAGEST, nunca el propio del usuario. En hilo aparte para
        // no retrasar el arranque (lanza PowerShell). Y un shutdown hook por si el
        // cierre normal no ejecuta la limpieza del gestor.
        Thread certSweep = new Thread(
                com.benjagest.ui.service.WindowsCertImporter::sweepManagedCerts, "cert-sweep");
        certSweep.setDaemon(true);
        certSweep.start();
        Runtime.getRuntime().addShutdownHook(new Thread(
                com.benjagest.ui.service.WindowsCertImporter::sweepManagedCerts,
                "cert-sweep-shutdown"));
        stage.show();
    }

    /**
     * MULTIMON — Al cerrar la app, guardar en qué pantalla/posición quedó la
     * ventana principal para reabrirla ahí la próxima vez (ver
     * {@link com.benjagest.ui.support.WindowGeometry}). JavaFX llama a stop() al
     * cerrar la última ventana o en Platform.exit().
     */
    @Override
    public void stop() {
        com.benjagest.ui.support.WindowGeometry.save(primaryStage);
    }

    // ===================================================================
    //  Atajos globales (Scene-level event filter)
    //  ----------------------------------------------------------------
    //  Tab/Shift+Tab → navegacion entre campos (default JavaFX, sin
    //                   tocar nada — las TextField estan en orden de
    //                   declaracion).
    //  Ctrl+K        → command palette (buscador rapido de acciones).
    //  Ctrl+N        → nueva factura (si hay sesion).
    //  Ctrl+F        → ir a Facturacion.
    //  Ctrl+H        → ir a Inicio / dashboard.
    //  F5            → recargar dashboard.
    //
    //  Se ignoran si el foco esta dentro de un TextField/TextArea para
    //  no pisar el texto que el usuario esta escribiendo (Ctrl+N en un
    //  textarea seria una sorpresa horrible). Ctrl+K es la unica
    //  excepcion: siempre captura.
    // ===================================================================

    /**
     * Registra la pantalla actual en el historial. Si se llama desde un
     * replay (navigateBack/navigateForward) no apila — esto evita que
     * BACK quede atascado en bucle entre dos pantallas.
     */
    private void recordNav(Runnable showAgain) {
        if (navReplaying) return;
        if (navCurrent != null) {
            navBack.push(navCurrent);
            while (navBack.size() > 20) navBack.pollLast();
        }
        navForward.clear();
        navCurrent = showAgain;
    }

    private void navigateBack() {
        if (navBack.isEmpty()) return;
        Runnable previous = navBack.pop();
        if (navCurrent != null) navForward.push(navCurrent);
        navCurrent = previous;
        navReplaying = true;
        try { previous.run(); } finally { navReplaying = false; }
    }

    private void navigateForward() {
        if (navForward.isEmpty()) return;
        Runnable next = navForward.pop();
        if (navCurrent != null) navBack.push(navCurrent);
        navCurrent = next;
        navReplaying = true;
        try { next.run(); } finally { navReplaying = false; }
    }

    private void setupGlobalShortcuts(Scene scene) {
        // Listados: Escape y click en zona vacía deseleccionan en CUALQUIER
        // TableView de la aplicación (presentes y futuros). Un único punto
        // de instalación cubre los 38+ listados.
        com.benjagest.ui.support.TableSelectionHelper.attachToScene(scene);

        // Botones laterales del raton: 4 = BACK, 5 = FORWARD.
        scene.addEventFilter(javafx.scene.input.MouseEvent.MOUSE_PRESSED, ev -> {
            // Si hay algún diálogo/alert/popup modal abierto, NO navegamos
            // — el back debe afectar al dialog o ser ignorado, nunca
            // sacar al usuario del cliente cuando está leyendo un mensaje.
            // Iteramos las ventanas: si alguna está visible y NO es el
            // stage principal, asumimos que es un modal.
            for (javafx.stage.Window w : javafx.stage.Stage.getWindows()) {
                if (w.isShowing() && w != scene.getWindow()) {
                    return; // hay modal → no consumimos, dejamos que el dialog actúe
                }
            }
            if (ev.getButton() == javafx.scene.input.MouseButton.BACK) {
                navigateBack();
                ev.consume();
            } else if (ev.getButton() == javafx.scene.input.MouseButton.FORWARD) {
                navigateForward();
                ev.consume();
            }
        });

        scene.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, ev -> {
            // Ctrl+K abre el command palette siempre (incluso desde un
            // TextField — es el "alfred" del app).
            if (ev.isControlDown() && ev.getCode() == javafx.scene.input.KeyCode.K) {
                if (session != null) {
                    showCommandPalette();
                }
                ev.consume();
                return;
            }

            // El resto de atajos se ignoran si el foco esta en un campo
            // de texto, para no comerse pulsaciones del usuario.
            javafx.scene.Node focused = scene.getFocusOwner();
            boolean inTextInput = focused instanceof javafx.scene.control.TextInputControl;
            if (inTextInput) {
                return;
            }

            if (session == null) {
                return;
            }

            if (ev.isControlDown() && ev.getCode() == javafx.scene.input.KeyCode.N) {
                showInvoiceEditor(null);
                ev.consume();
            } else if (ev.isControlDown() && ev.getCode() == javafx.scene.input.KeyCode.F) {
                showModule("billing");
                ev.consume();
            } else if (ev.isControlDown() && ev.getCode() == javafx.scene.input.KeyCode.H) {
                showDashboard();
                ev.consume();
            } else if (ev.getCode() == javafx.scene.input.KeyCode.F5) {
                showDashboard();
                ev.consume();
            }
        });
    }

    /**
     * Lista de acciones del command palette. Slug + label + runnable.
     * Tab fija un orden estable y lo mantiene a la hora de filtrar por
     * texto (substring case-insensitive).
     */
    private List<PaletteAction> commandPaletteActions() {
        List<PaletteAction> all = new java.util.ArrayList<>();
        all.add(new PaletteAction(t("palette.action.home"), "fas-home", this::showDashboard));
        all.add(new PaletteAction(t("palette.action.customers"), "fas-users", () -> showModule("customers")));
        all.add(new PaletteAction(t("palette.action.billing"), "fas-file-invoice-dollar", () -> showModule("billing")));
        all.add(new PaletteAction(t("palette.action.new_invoice"), "fas-plus", () -> showInvoiceEditor(null)));
        all.add(new PaletteAction(t("palette.action.settings"), "fas-cog", () -> showModule("settings")));
        all.add(new PaletteAction(t("palette.action.calendar"), "fas-calendar-alt", () -> showModule("calendar")));
        all.add(new PaletteAction(t("palette.action.purchases"), "fas-receipt", () -> showModule("purchases")));
        all.add(new PaletteAction(t("palette.action.tax"), "fas-percentage", () -> showModule("tax")));
        all.add(new PaletteAction(t("palette.action.labor"), "fas-hard-hat", () -> showModule("labor")));
        return all;
    }

    private void showCommandPalette() {
        Dialog<PaletteAction> dialog = new Dialog<>();
        dialog.setTitle(t("palette.title"));
        dialog.setHeaderText(null);
        dialog.initStyle(javafx.stage.StageStyle.UTILITY);

        TextField search = new TextField();
        search.setPromptText(t("palette.search.prompt"));
        search.getStyleClass().add("form-input");
        search.setMaxWidth(Double.MAX_VALUE);

        javafx.scene.control.ListView<PaletteAction> listView = new javafx.scene.control.ListView<>();
        listView.setPrefHeight(280);
        listView.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override
            protected void updateItem(PaletteAction item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    setText(item.label());
                    setGraphic(icon(item.icon()));
                }
            }
        });

        List<PaletteAction> all = commandPaletteActions();
        javafx.collections.ObservableList<PaletteAction> items = FXCollections.observableArrayList(all);
        listView.setItems(items);
        if (!items.isEmpty()) {
            listView.getSelectionModel().selectFirst();
        }

        search.textProperty().addListener((obs, oldV, newV) -> {
            String q = newV == null ? "" : newV.trim().toLowerCase(Locale.ROOT);
            if (q.isBlank()) {
                items.setAll(all);
            } else {
                items.setAll(all.stream()
                        .filter(a -> a.label().toLowerCase(Locale.ROOT).contains(q))
                        .toList());
            }
            if (!items.isEmpty()) {
                listView.getSelectionModel().selectFirst();
            }
        });

        // Flechas mueven la seleccion en la lista aunque el foco este en
        // el TextField; Enter elige; Esc cierra.
        search.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, ev -> {
            if (ev.getCode() == javafx.scene.input.KeyCode.DOWN) {
                listView.getSelectionModel().selectNext();
                ev.consume();
            } else if (ev.getCode() == javafx.scene.input.KeyCode.UP) {
                listView.getSelectionModel().selectPrevious();
                ev.consume();
            } else if (ev.getCode() == javafx.scene.input.KeyCode.ENTER) {
                PaletteAction sel = listView.getSelectionModel().getSelectedItem();
                if (sel != null) {
                    dialog.setResult(sel);
                    dialog.close();
                }
                ev.consume();
            } else if (ev.getCode() == javafx.scene.input.KeyCode.ESCAPE) {
                dialog.setResult(null);
                dialog.close();
                ev.consume();
            }
        });
        listView.setOnMouseClicked(ev -> {
            if (ev.getClickCount() == 2) {
                PaletteAction sel = listView.getSelectionModel().getSelectedItem();
                if (sel != null) {
                    dialog.setResult(sel);
                    dialog.close();
                }
            }
        });

        VBox box = new VBox(10, search, listView);
        box.setPadding(new Insets(12));
        box.setPrefWidth(420);
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);
        // Esto fuerza el foco al search cuando se abre.
        Platform.runLater(search::requestFocus);

        Optional<PaletteAction> result = dialog.showAndWait();
        result.ifPresent(action -> action.action().run());
    }

    /** SM-4 - modulo Autenticacion (extraido a AuthScreen). */
    private void showInitialScreen() {
        authScreen().showInitialScreen();
    }

    private void showLogin() {
        authScreen().showLogin();
    }

    private void showEmailLogin() {
        authScreen().showEmailLogin();
    }

    private void showRegister() {
        authScreen().showRegister();
    }

    private com.benjagest.ui.screens.AuthScreen authScreen() {
        return new com.benjagest.ui.screens.AuthScreen(authApiClient, this::t, this,
                new com.benjagest.ui.screens.AuthScreen.Host() {
                    @Override public void showAuthCenter(javafx.scene.Node content) {
                        root.setTop(null);
                        root.setLeft(null);
                        root.setCenter(content);
                        root.setBottom(null);
                    }
                    @Override public void bringToFront() { BenjagestUiApplication.this.bringToFront(); }
                    @Override public void handleLoginSuccess() { BenjagestUiApplication.this.handleLoginSuccess(); }
                });
    }

    /** Trae la ventana de la app al frente (tras entrar con Google, que deja el
     *  foco en el navegador del sistema). */
    private void bringToFront() {
        try {
            if (root != null && root.getScene() != null
                    && root.getScene().getWindow() instanceof javafx.stage.Stage st) {
                st.setIconified(false);
                st.toFront();
                st.requestFocus();
            }
        } catch (Exception ignored) {
        }
    }



    /** Comprueba si hay actualización. {@code manual}=true avisa también si ya está al día. */
    private void checkForUpdates(boolean manual) {
        Task<com.benjagest.ui.service.UpdateService.CheckResult> task = new Task<>() {
            @Override protected com.benjagest.ui.service.UpdateService.CheckResult call() {
                return updateService.check();
            }
        };
        task.setOnSucceeded(e -> {
            var result = task.getValue();
            // SUPERV — que la comprobacion falle se reporta al backend para que
            // salga en Configuracion -> Estado del sistema junto a las demas
            // tareas. Si no, esta seria la unica que habria que mirar aparte.
            reportUpdateCheck(result);
            // SUPERV — "no se pudo preguntar" ya NO se confunde con "estas al
            // dia". Antes las dos eran null y la app decia alegremente que
            // tenias la ultima version aunque llevara meses sin poder mirar.
            if (result != null && !result.reachable()) {
                if (manual) {
                    showError(t("update.unreachable.title"),
                            t("update.unreachable.body")
                                    + (result.error() == null ? "" : "\n\n" + result.error()));
                }
                return;
            }
            var info = result == null ? null : result.update();
            if (info == null) {
                if (manual) showInfo(t("update.none.title"),
                        t("update.none.body").replace("{v}",
                                com.benjagest.ui.service.UpdateService.APP_VERSION));
                return;
            }
            // Si la app está BLOQUEADA (pantalla de PIN always-on-top), el diálogo
            // quedaría tapado y no se podría pulsar. Guardamos la actualización y la
            // mostramos al desbloquear (ver showLockStage). El botón manual solo se
            // pulsa estando desbloqueado, así que ese caso siempre muestra.
            if (!manual && lockShowing) {
                pendingUpdateInfo = info;
                return;
            }
            promptUpdate(info);
        });
        task.setOnFailed(e -> {
            reportUpdateCheck(com.benjagest.ui.service.UpdateService.CheckResult
                    .failed(e.getSource().getException() == null
                            ? "" : e.getSource().getException().toString()));
            if (manual) showError(t("update.fail.title"), "");
        });
        start(task, "update-check");
    }

    /**
     * SUPERV — cuenta al backend como fue la comprobacion de actualizaciones,
     * que la hace la UI y no el servicio. En un hilo aparte y tragandose
     * cualquier fallo: avisar de que algo va mal no puede ser lo que estropee
     * la sesion del usuario.
     */
    private void reportUpdateCheck(com.benjagest.ui.service.UpdateService.CheckResult r) {
        if (r == null) return;
        String status = r.reachable() ? "OK" : "ERROR";
        String message = r.reachable()
                ? (r.update() == null ? "Al dia" : "Hay version " + r.update().latestVersion())
                : r.error();
        Thread.ofVirtual().name("superv-update-report").start(() -> {
            try {
                altaApiClient.reportJobRun("update-check", status, message);
            } catch (Exception ignored) {
                // Sin conexion con el backend no hay nada que reportar ni que hacer.
            }
        });
    }

    /** Actualización detectada pero pendiente de mostrar (la app estaba bloqueada). */
    private com.benjagest.ui.service.UpdateService.UpdateInfo pendingUpdateInfo;

    /** Bytes → MB con un decimal, para la barra de progreso de la actualización. */
    private static String mb(long bytes) {
        return String.format(java.util.Locale.ROOT, "%.1f", bytes / 1048576.0);
    }

    /** Muestra el diálogo de "hay actualización" y, si acepta, descarga e instala. */
    private void promptUpdate(com.benjagest.ui.service.UpdateService.UpdateInfo info) {
        if (info == null) return;
        Alert a = new Alert(Alert.AlertType.CONFIRMATION,
                t("update.available.body").replace("{v}", info.latestVersion()),
                ButtonType.OK, ButtonType.CANCEL);
        a.setHeaderText(t("update.available.title"));
        if (a.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
            downloadAndInstall(info);
        }
    }

    /**
     * UPD-2 (2026-07-15, pedido de Benjamin) — Descarga con ventana de progreso
     * que BLOQUEA la app.
     *
     * <p>Antes esto era un {@code showInfo("descargando…")} y a continuación un
     * Task mudo: aceptabas el aviso y te quedabas varios minutos sin ver nada
     * mientras bajaban 302 MB, con la app entera usable (invitando a ponerte a
     * trabajar justo antes de que se cerrara sola). Ahora: diálogo modal, barra
     * de progreso real y MB descargados. No se puede cerrar con la X — sí con
     * Cancelar, que aborta la descarga y te deja la app como estaba.
     */
    private void downloadAndInstall(com.benjagest.ui.service.UpdateService.UpdateInfo info) {
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setTitle(t("update.downloading.title"));
        dlg.setHeaderText(t("update.progress.header").replace("{v}", info.latestVersion()));
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        javafx.scene.control.ProgressBar bar = new javafx.scene.control.ProgressBar(0);
        bar.setPrefWidth(430);
        Label detail = new Label();
        Label warn = new Label(t("update.progress.body"));
        warn.setWrapText(true);
        VBox box = new VBox(10, warn, bar, detail);
        box.setPadding(new Insets(12));
        dlg.getDialogPane().setContent(box);
        dlg.getDialogPane().setPrefWidth(500);
        dlg.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);

        // UPD-3 (2026-07-15) — Ya NO descarga la app: se lo encarga al SERVICIO.
        //
        // El actualizador rompió esta instalación TRES veces el mismo día. La
        // causa, probada mirando PendingFileRenameOperations: cuando msiexec iba
        // a copiar, quedaban 41 ficheros en uso — 39 jar de app\ y el
        // runtime\lib\modules. Los tenía abiertos LA PROPIA APP, no el servicio
        // (donde estaba puesto todo el arreglo anterior). Windows aplazaba el
        // reemplazo al reinicio y dejaba el JRE a medias.
        //
        // Ahora manda el servicio, que ya es LocalSystem: no hay UAC (lo pidió
        // Benjamin) y, sobre todo, el helper ESPERA a que esta app muera antes
        // de tocar nada. Aquí solo seguimos su progreso y nos quitamos de en
        // medio.
        String api = com.benjagest.ui.service.UpdateService.apiBaseUrl();
        String bearer = com.benjagest.ui.service.AuthSession.get().accessToken();
        Task<java.nio.file.Path> dl = new Task<>() {
            @Override protected java.nio.file.Path call() throws Exception {
                if (!updateService.startServiceUpdate(api, bearer)) {
                    throw new IllegalStateException(t("update.service.unavailable"));
                }
                // Sondeo hasta que el servicio pase a instalar (o falle).
                for (int i = 0; i < 1200; i++) { // 20 min de techo
                    var st = updateService.serviceUpdateStatus(api, bearer);
                    if (st == null) { Thread.sleep(1000); continue; }
                    if ("FAILED".equals(st.state())) {
                        throw new IllegalStateException(st.message() == null ? "" : st.message());
                    }
                    if ("INSTALLING".equals(st.state())) return null; // toca cerrarse
                    if (st.bytesTotal() > 0) {
                        updateProgress(st.bytesDone(), st.bytesTotal());
                        updateMessage(mb(st.bytesDone()) + " / " + mb(st.bytesTotal()) + " MB");
                    }
                    Thread.sleep(1000);
                }
                throw new IllegalStateException(t("update.service.timeout"));
            }
        };
        bar.progressProperty().bind(dl.progressProperty());
        detail.textProperty().bind(dl.messageProperty());

        // La X no cierra: cerrar a medias dejaría la descarga huérfana y al
        // usuario sin saber si se actualizó o no. Para salir, Cancelar.
        javafx.stage.Window w = dlg.getDialogPane().getScene().getWindow();
        w.setOnCloseRequest(javafx.event.Event::consume);

        dl.setOnSucceeded(e -> {
            bar.progressProperty().unbind();
            detail.textProperty().unbind();
            detail.setText(t("update.progress.installing"));
            // Ya no hay vuelta atrás: el servicio está instalando.
            dlg.getDialogPane().lookupButton(ButtonType.CANCEL).setDisable(true);
            try {
                // UPD-3: el servicio ya está instalando. Dejamos un vigía en NUESTRA
                // sesión para reabrir la app al terminar — el servicio no puede
                // hacerlo: lo que él lanza corre en la sesión 0, sin escritorio.
                java.nio.file.Path marker = com.benjagest.ui.service.UpdateService
                        .doneMarkerPath();
                updateService.spawnRelauncher(com.benjagest.ui.Launcher.installDir(), marker);
            } catch (Exception ex) {
                // Sin vigía la actualización sigue igual; solo habrá que abrir la
                // app a mano. No es motivo para abortar.
                System.err.println("[update] no pude dejar el vigía: " + ex);
            }
            // UPD-AVISO: el aviso tiene que verse ANTES de cerrarnos, para que no haya
            // un hueco sin nada en pantalla. Espera acotada (unos segundos): el helper
            // del servicio aguarda 60 s a que esta app muera. En otro hilo para no
            // congelar la ventana.
            Thread.ofVirtual().name("update-notice").start(() -> {
                updateService.showUpdateNotice(info.latestVersion(),
                        com.benjagest.ui.Launcher.installDir(),
                        com.benjagest.ui.service.UpdateService.doneMarkerPath());
                javafx.application.Platform.runLater(() -> {
                    // Cerrarse YA: mientras esta app viva, sus jar están bloqueados y
                    // msiexec aplazaría el reemplazo al reinicio (el bug de hoy).
                    com.benjagest.ui.support.WindowGeometry.save(primaryStage); // MULTIMON: antes de morir la JVM
                    javafx.application.Platform.exit();
                    System.exit(0);
                });
            });
        });
        dl.setOnFailed(e -> {
            bar.progressProperty().unbind();
            detail.textProperty().unbind();
            dlg.close();
            showError(t("update.fail.title"),
                    dl.getException() == null ? "" : dl.getException().getMessage());
        });
        dl.setOnCancelled(e -> {
            bar.progressProperty().unbind();
            detail.textProperty().unbind();
            dlg.close();
        });
        // Cancelar aborta la descarga (el diálogo se cierra en setOnCancelled).
        dlg.setResultConverter(bt -> {
            if (bt == ButtonType.CANCEL) dl.cancel();
            return bt;
        });

        dlg.show();
        start(dl, "update-download");
    }

    /**
     * SYS-INFO — Consulta al backend a qué BD está conectado. SOLO señaliza el
     * entorno cuando es DEV (BD de prueba, 3307): título "BENJAGEST — PRUEBA · …"
     * y pie con la info técnica. En PRODUCCIÓN (embebida 13307, o cualquier otra)
     * NO se muestra nada del entorno: título "BENJAGEST" y pie LIMPIO. Decisión
     * Benjamin 2026-07-18: producción debe verse limpia. Best-effort.
     */
    private void applyEnvironmentTitle() {
        Task<com.benjagest.ui.service.AltaApiClient.SystemInfo> tk = new Task<>() {
            @Override
            protected com.benjagest.ui.service.AltaApiClient.SystemInfo call() throws Exception {
                return altaApiClient.fetchSystemInfo();
            }
        };
        tk.setOnSucceeded(e -> {
            com.benjagest.ui.service.AltaApiClient.SystemInfo info = tk.getValue();
            if (info == null) return;
            envKnownDev = isDevEnvironment(info);
            if (root != null && root.getScene() != null
                    && root.getScene().getWindow() instanceof javafx.stage.Stage stage) {
                stage.setTitle(envKnownDev
                        ? "BENJAGEST — PRUEBA · " + shortDb(info.database())
                        : "BENJAGEST");
            }
            // Refrescar el pie: en dev aparece la info técnica, en producción se
            // queda limpio (si el shell ya está montado).
            if (root != null && root.getCenter() != null) {
                applyFooter();
            }
        });
        tk.setOnFailed(e -> { /* sin info → título por defecto "BENJAGEST", pie limpio */ });
        start(tk, "system-info");
    }

    /** Entorno de PRUEBA = BD 3307 y NO embebida. Cualquier otra cosa se trata como producción. */
    private static boolean isDevEnvironment(com.benjagest.ui.service.AltaApiClient.SystemInfo info) {
        String db = info.database() == null ? "" : info.database();
        return !info.embedded() && db.contains(":3307");
    }

    /** jdbc:mariadb://host:puerto/bd → host:puerto/bd (para el título). */
    private static String shortDb(String jdbc) {
        if (jdbc == null || jdbc.isBlank()) return "?";
        int i = jdbc.indexOf("//");
        return i >= 0 ? jdbc.substring(i + 2) : jdbc;
    }

    private void handleLoginSuccess() {
        AuthSession auth = AuthSession.get();
        if (auth.memberships().size() > 1) {
            showCompanyChooser(auth.memberships());
            return;
        }
        enterApp();
    }

    private void enterApp() {
        // Auto-actualización: comprobación silenciosa al arrancar, solo en el
        // instalable (no en desarrollo con mvn) y una vez por sesión.
        if (!updateCheckDone && Boolean.getBoolean("benjagest.launch.backend")) {
            updateCheckDone = true;
            checkForUpdates(false);
        }
        AuthSession auth = AuthSession.get();
        session = new SessionInfo(
                auth.userId(),
                auth.userDisplayName(),
                auth.activeCompanyId(),
                auth.activeCompanyLegalName() == null || auth.activeCompanyLegalName().isBlank()
                        ? "BENJAGEST"
                        : auth.activeCompanyLegalName(),
                auth.roleInActiveCompany(),
                auth.accessToken(),
                deriveDefaultMode(auth.activeCompanyType())
        );
        appMode = AppMode.from(session.defaultMode());
        // SYS-INFO — Poner en el título a qué BD está conectada (PRUEBA 3307 vs
        // PRODUCCIÓN embebida 13307). Evita el susto de operar sobre datos reales
        // creyendo estar en pruebas.
        applyEnvironmentTitle();
        // Antes de pintar el shell, intentamos cargar los modulos activos
        // de esta empresa. Si falla (sin red, sin permiso, etc.), el
        // sidebar usa la lista hardcodeada como fallback.
        refreshActiveModulesAndRender();
        // PORT-4 SESSION — arma el bloqueo por inactividad desde los ajustes
        // guardados al ENTRAR (antes solo se armaba al abrir Configuración →
        // Sesión, por lo que en cada arranque quedaba apagado).
        armSessionLockFromSettings();
    }

    /** Carga el timeout/PIN/salvapantallas guardados y arma el checker de bloqueo. */
    private void armSessionLockFromSettings() {
        Task<com.benjagest.ui.model.SessionStatusEntry> task = new Task<>() {
            @Override protected com.benjagest.ui.model.SessionStatusEntry call() throws Exception {
                return altaApiClient.getSessionStatus();
            }
        };
        task.setOnSucceeded(e -> {
            var s = task.getValue();
            this.screensaverStyle = s.screensaverStyle() == null || s.screensaverStyle().isBlank()
                    ? "clock" : s.screensaverStyle();
            refreshLockTimeout(s.pinTimeoutMin());
            // Medida de seguridad: si hay PIN de sesión definido, se ENTRA bloqueado
            // (hay que meter el PIN para empezar). Diferido para no chocar con el
            // render del shell.
            if (s.pinConfigured() && !lockShowing) {
                lockShowing = true;
                javafx.application.Platform.runLater(this::showLockStage);
            }
        });
        // Si falla (sin red, etc.) no se arma el bloqueo; no es bloqueante.
        start(task, "session-lock-arm");
    }

    private void refreshActiveModulesAndRender() {
        Task<List<CompanyModuleEntry>> task = new Task<>() {
            @Override
            protected List<CompanyModuleEntry> call() throws Exception {
                // EMP-SCOPED-UI: cargar el scope del usuario en paralelo
                // (lo guardamos en AuthSession antes de pintar el shell
                // para que el sidebar ya pueda filtrar). Si falla, se
                // queda null y AuthSession.isFullAccess() = true por
                // defensa.
                try {
                    AuthSession.get().setUserScope(altaApiClient.loadMyScope());
                } catch (Exception scopeErr) {
                    AuthSession.get().setUserScope(null);
                }
                return settingsApiClient.listActiveCatalog();
            }
        };
        task.setOnSucceeded(event -> {
            activeModulesCache = mapToModuleLinks(task.getValue());
            showShell();
            showDashboard();
        });
        task.setOnFailed(event -> {
            // Fallback silencioso: cache vacio + sidebar hardcodeado.
            activeModulesCache = List.of();
            showShell();
            showDashboard();
        });
        start(task, "modules-active-load");
    }

    /**
     * Filtra los modulos activos por la whitelist KNOWN_VIEWS, los
     * ordena por displayOrder y los convierte a ModuleLink (slug + label
     * + icon) que es lo que consume el sidebar.
     *
     * El modulo "settings" siempre queda al final del sidebar, aunque su
     * displayOrder en BD sea bajo (es sub-modulo de "core" con orden 2).
     * Es una opcion de mantenimiento, no de uso diario.
     */
    private List<ModuleLink> mapToModuleLinks(List<CompanyModuleEntry> active) {
        return active.stream()
                .filter(m -> KNOWN_VIEWS.contains(m.slug()))
                .sorted(Comparator
                        .comparingInt((CompanyModuleEntry m) -> "settings".equals(m.slug()) ? 1 : 0)
                        .thenComparingInt(CompanyModuleEntry::displayOrder))
                .map(m -> new ModuleLink(
                        m.slug(),
                        moduleTitle(m.slug()),
                        m.icon() == null || m.icon().isBlank() ? "fas-cube" : m.icon(),
                        m.advisoryOnly()
                ))
                .toList();
    }

    private String deriveDefaultMode(String companyType) {
        if ("INTERNAL".equalsIgnoreCase(companyType) || "ADVISORY".equalsIgnoreCase(companyType)) {
            return "ADVISORY";
        }
        return "BUSINESS";
    }

    private void showCompanyChooser(List<Membership> memberships) {
        Dialog<Membership> dialog = new Dialog<>();
        dialog.setTitle("BENJAGEST");
        dialog.setHeaderText("Tienes varias empresas - elige cual abrir");

        VBox list = new VBox(10);
        list.setPadding(new Insets(8));
        for (Membership m : memberships) {
            Button card = new Button();
            card.setMaxWidth(Double.MAX_VALUE);
            VBox cardContent = new VBox(2,
                    label(m.companyLegalName(), "form-title"),
                    label(humanizeMemberRole(m.roleName()) + " | " + m.companyType(), "status-detail")
            );
            card.setGraphic(cardContent);
            card.setOnAction(event -> dialog.setResult(m));
            list.getChildren().add(card);
        }
        dialog.getDialogPane().setContent(list);
        dialog.getDialogPane().getButtonTypes().add(ButtonType.CANCEL);

        Optional<Membership> chosen = dialog.showAndWait();
        chosen.ifPresentOrElse(m -> switchToCompany(m.companyId()),
                this::enterApp);
    }

    private void switchToCompany(String companyId) {
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                authApiClient.switchCompany(companyId);
                return null;
            }
        };
        task.setOnSucceeded(event -> enterApp());
        task.setOnFailed(event -> showError(t("loginFailed"), "No se pudo cambiar de empresa"));
        start(task, "auth-switch-company");
    }

    private void showShell() {
        // El top se compone de un VBox para poder insertar/quitar el
        // banner de modo cliente sin reconstruir el header.
        topContainer = new VBox(header());
        root.setTop(topContainer);
        refreshClientModeBanner();
        // Sidebar envuelto en ScrollPane: en portatil con muchos modulos
        // activos no caben todos verticalmente. Aparece scrollbar solo
        // cuando hace falta (vbarPolicy AS_NEEDED).
        ScrollPane sidebarScroll = new ScrollPane(sidebar());
        sidebarScroll.setFitToWidth(true);
        sidebarScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        sidebarScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        sidebarScroll.getStyleClass().add("sidebar-scroll");
        root.setLeft(sidebarScroll);
        applyFooter();
        startInvitationsPolling();
        startAdvisoryClientsPolling();
        startRealtime();
    }

    /**
     * NOTIF-RT — Arranca el cliente SSE. Cada evento del backend refresca SOLO lo
     * afectado (vía RefreshBus) + el contador de la campana, sin recargar en bucle.
     */
    private void startRealtime() {
        if (realtimeClient != null) return;
        realtimeClient = new com.benjagest.ui.service.RealtimeClient(this::onRealtimeEvent);
        realtimeClient.start();
    }

    private void stopRealtime() {
        if (realtimeClient != null) { realtimeClient.stop(); realtimeClient = null; }
    }

    /** Mapea el evento SSE (hilo de red) a refrescos de UI (RefreshBus marshalla al FX). */
    private void onRealtimeEvent(String type, String data) {
        switch (type) {
            case "timeclock" -> com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_TIMECLOCK,
                    com.benjagest.ui.support.RefreshBus.TOPIC_AUDIT);
            case "leave" -> {
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_LEAVE_REQUESTS);
                javafx.application.Platform.runLater(this::refreshAdvisoryNotificationsCount);
            }
            case "payslip" -> com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_PAYSLIPS);
            case "invitation" -> javafx.application.Platform.runLater(this::pollPendingInvitations);
            case "clients" -> javafx.application.Platform.runLater(this::pollAdvisoryClients);
            default -> { /* ready / desconocido: ignorar */ }
        }
    }

    /**
     * Limpia el modo "operando como cliente": elimina el override
     * actingForCompanyId en AuthSession (las próximas llamadas vuelven
     * al activeCompanyId real de la asesoría), borra el nombre cacheado
     * y refresca el banner. Llamado por todos los handlers del sidebar
     * para evitar que la asesoría se quede atrapada.
     */
    private void exitClientMode() {
        if (!AuthSession.get().isActingForClient()) return;
        closeGestorNavegador(); // GESTOR-CLOSE: la ventana lleva el cert de ESTE cliente
        AuthSession.get().setActingForCompanyId(null);
        actingClientName = null;
        actingForClientLinked = true; // Slice 3T — reset al default
        activeClientEntry = null;     // NAV-CLIENT-BACK — limpiar ref
        activeClientModules = List.of("*");
        refreshClientModeBanner();
    }

    /**
     * GESTOR-CLOSE (2026-07-16) — cierra el gestor-navegador del cliente si
     * sigue abierto. Se llama al salir del cliente: su ventana lleva el
     * certificado de ese cliente en el almacen, así que no debe sobrevivir al
     * cambio de contexto. Al morir el proceso, el Task que lo lanzó despierta de
     * su {@code waitFor()} y quita la huella del almacen (limpieza normal).
     */
    private void closeGestorNavegador() {
        Process p = gestorProcess;
        gestorProcess = null;
        if (p != null && p.isAlive()) {
            // Matar tambien los subprocesos de Chromium (render/gpu/network) que
            // JCEF lanza; si solo se mata el java principal quedarian huerfanos.
            p.descendants().forEach(ProcessHandle::destroy);
            p.destroy();
        }
    }

    /**
     * Reconstruye (o quita) el banner amber permanente que indica que
     * el asesor está operando dentro del tenant de un cliente concreto.
     * El banner siempre lleva un botón "✕ Salir" para volver al modo
     * asesoría con un solo click.
     */
    private void refreshClientModeBanner() {
        if (topContainer == null) return;
        topContainer.getChildren().removeIf(n -> "client-mode-banner".equals(n.getId()));
        if (!AuthSession.get().isActingForClient()) return;
        topContainer.getChildren().add(buildClientModeBanner());
    }

    private Node buildClientModeBanner() {
        Label icon = new Label("👤");
        icon.setStyle("-fx-font-size: 16;");
        String name = actingClientName == null
                ? t("client_mode.banner.title_generic")
                : t("client_mode.banner.title") + " " + actingClientName;
        Label text = new Label(name);
        text.setStyle("-fx-font-weight: bold; -fx-text-fill: #92400e;");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button exit = new Button("✕ " + t("client_mode.banner.exit"));
        exit.setStyle(
                "-fx-background-color: transparent;"
              + " -fx-text-fill: #92400e;"
              + " -fx-border-color: #92400e;"
              + " -fx-border-radius: 4;"
              + " -fx-padding: 2 10 2 10;");
        exit.setOnAction(ev -> {
            exitClientMode();
            showAdvisoryClients();
        });
        HBox banner = new HBox(10, icon, text, spacer, exit);
        banner.setPadding(new Insets(8, 16, 8, 16));
        banner.setStyle(
                "-fx-background-color: #fef3c7;"
              + " -fx-border-color: #f59e0b;"
              + " -fx-border-width: 0 0 1 0;");
        banner.setAlignment(Pos.CENTER_LEFT);
        banner.setId("client-mode-banner");
        return banner;
    }

    /**
     * Arranca el polling de invitaciones (live). Cada 30s consulta al
     * backend y actualiza el banner si está visible o muestra un aviso
     * si hay invitaciones nuevas y el usuario está en otra pantalla.
     */
    private void startInvitationsPolling() {
        // NOTIF-RT: ya NO sondeamos cada 5s (causaba parpadeo al reconstruir las
        // tarjetas). Carga inicial una vez; los cambios llegan por push SSE
        // (evento "invitation" -> onRealtimeEvent -> pollPendingInvitations()).
        pollPendingInvitations();
    }

    private void stopInvitationsPolling() {
        if (invitationsPoller != null) {
            invitationsPoller.stop();
            invitationsPoller = null;
        }
        seenInvitationIds.clear();
        invitationsBootstrapped = false;
        dashboardInvitationsSlot = null;
    }

    /**
     * Polling para la asesoría: cada 30s comprueba si han aparecido
     * clientes nuevos (típicamente porque alguien acaba de aceptar
     * una invitación). Solo arranca si appMode == ADVISORY.
     */
    private void startAdvisoryClientsPolling() {
        if (appMode != AppMode.ADVISORY) return;
        // NOTIF-RT: ya NO sondeamos cada 5s (causaba parpadeo al hacer setAll de la
        // tabla de cartera). Carga inicial una vez; las (des)vinculaciones llegan por
        // push SSE (evento "clients" -> onRealtimeEvent -> pollAdvisoryClients()).
        pollAdvisoryClients();
    }

    private void stopAdvisoryClientsPolling() {
        if (advisoryClientsPoller != null) {
            advisoryClientsPoller.stop();
            advisoryClientsPoller = null;
        }
        seenLinkedCompanyIds.clear();
        advisoryClientsBootstrapped = false;
        advisoryPortfolioTable = null;
    }

    // ============================================================
    //  Notificaciones del asesor — campana con badge en el header
    // ============================================================

    private javafx.scene.layout.StackPane buildAdvisoryNotificationsBell() {
        Button bell = new Button();
        bell.setGraphic(icon("fas-bell"));
        bell.getStyleClass().addAll("icon-only-button", "advisory-bell");
        bell.setTooltip(new javafx.scene.control.Tooltip(t("advisory.notif.tooltip")));
        bell.setOnAction(e -> showAdvisoryNotificationsDialog());

        Label badge = new Label("");
        badge.getStyleClass().add("advisory-bell-badge");
        badge.setVisible(false);
        badge.setManaged(false);
        badge.setStyle("-fx-background-color: #e53935; -fx-text-fill: white; "
                + "-fx-padding: 1 6 1 6; -fx-background-radius: 10; "
                + "-fx-font-size: 10px; -fx-font-weight: bold;");

        javafx.scene.layout.StackPane stack = new javafx.scene.layout.StackPane(bell, badge);
        javafx.scene.layout.StackPane.setAlignment(badge, javafx.geometry.Pos.TOP_RIGHT);
        javafx.scene.layout.StackPane.setMargin(badge, new javafx.geometry.Insets(-2, -4, 0, 0));

        this.advisoryNotificationsBell = stack;
        this.advisoryNotificationsBadge = badge;
        applyAdvisoryNotificationsBadge(advisoryNotificationsLastCount);
        startAdvisoryNotificationsPolling();
        return stack;
    }

    private void startAdvisoryNotificationsPolling() {
        // Activa en ambos modos (ADVISORY y BUSINESS). El refresh elige
        // el endpoint correcto según appMode.
        if (advisoryNotificationsPoller != null) return;
        advisoryNotificationsPoller = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.ZERO,
                        ev -> refreshAdvisoryNotificationsCount()),
                new javafx.animation.KeyFrame(javafx.util.Duration.seconds(30)));
        advisoryNotificationsPoller.setCycleCount(javafx.animation.Animation.INDEFINITE);
        advisoryNotificationsPoller.play();
    }

    private void stopAdvisoryNotificationsPolling() {
        if (advisoryNotificationsPoller != null) {
            advisoryNotificationsPoller.stop();
            advisoryNotificationsPoller = null;
        }
        advisoryNotificationsBell = null;
        advisoryNotificationsBadge = null;
        advisoryNotificationsLastCount = 0;
    }

    private void refreshAdvisoryNotificationsCount() {
        if (!com.benjagest.ui.service.AuthSession.get().isAuthenticated()) return;
        if (appMode == null) return;
        boolean advisoryMode = appMode == AppMode.ADVISORY;
        Task<Integer> task = new Task<>() {
            @Override
            protected Integer call() throws Exception {
                return advisoryMode
                        ? altaApiClient.countUnreadAdvisoryNotifications()
                        : altaApiClient.countUnreadBusinessNotifications();
            }
        };
        task.setOnSucceeded(e -> applyAdvisoryNotificationsBadge(task.getValue()));
        task.setOnFailed(e -> { /* backend caído → silencio */ });
        start(task, "notif-count");
    }

    private void applyAdvisoryNotificationsBadge(int count) {
        advisoryNotificationsLastCount = count;
        if (advisoryNotificationsBadge == null) return;
        if (count <= 0) {
            advisoryNotificationsBadge.setText("");
            advisoryNotificationsBadge.setVisible(false);
            advisoryNotificationsBadge.setManaged(false);
        } else {
            advisoryNotificationsBadge.setText(count > 99 ? "99+" : String.valueOf(count));
            advisoryNotificationsBadge.setVisible(true);
            advisoryNotificationsBadge.setManaged(true);
        }
    }

    private void showAdvisoryNotificationsDialog() {
        javafx.stage.Stage dlg = new javafx.stage.Stage();
        dlg.initModality(javafx.stage.Modality.WINDOW_MODAL);
        if (advisoryNotificationsBell != null && advisoryNotificationsBell.getScene() != null) {
            dlg.initOwner(advisoryNotificationsBell.getScene().getWindow());
        }
        dlg.setTitle(t("advisory.notif.dialog.title"));

        Label heading = new Label(t("advisory.notif.dialog.title"));
        heading.getStyleClass().add("module-detail-title");

        javafx.scene.control.ListView<com.benjagest.ui.model.AdvisoryNotificationEntry> list =
                new javafx.scene.control.ListView<>();
        list.setPrefHeight(420);
        // Nombre del cliente por id (cartera de la asesoría). Se rellena async; hasta
        // entonces la campana funciona igual, solo que sin el nombre del cliente.
        final java.util.Map<String, com.benjagest.ui.model.ManagedClientEntry> notifClientsById =
                new java.util.HashMap<>();
        list.setCellFactory(lv -> new javafx.scene.control.ListCell<com.benjagest.ui.model.AdvisoryNotificationEntry>() {
            @Override
            protected void updateItem(com.benjagest.ui.model.AdvisoryNotificationEntry n, boolean empty) {
                super.updateItem(n, empty);
                if (empty || n == null) {
                    setText((String) null);
                    setGraphic((javafx.scene.Node) null);
                    return;
                }
                Label sevDot = new Label("●");
                sevDot.setStyle("-fx-font-size: 18px; -fx-text-fill: "
                        + severityColor(n.severity()) + ";");
                Label title = new Label(n.title());
                title.setStyle("-fx-font-weight: " + (n.unread() ? "bold" : "normal") + ";");
                // Subtítulo: tipo · cliente (si la notificación es de uno) · fecha legible.
                String clientName = null;
                if (n.clientCompanyId() != null && !n.clientCompanyId().isBlank()) {
                    com.benjagest.ui.model.ManagedClientEntry c =
                            notifClientsById.get(n.clientCompanyId());
                    if (c != null) clientName = c.legalName();
                }
                String dateStr = formatNotifDate(n.createdAt());
                Label sub = new Label(humanizeNotifType(n.notificationType())
                        + (clientName == null ? "" : "  ·  " + clientName)
                        + (dateStr.isBlank() ? "" : "  ·  " + dateStr));
                sub.getStyleClass().add("settings-hint");
                javafx.scene.Node msg = notifMessageNode(n.message());
                VBox texts = new VBox(2, title, sub, msg);
                HBox row = new HBox(10, sevDot, texts);
                row.setAlignment(javafx.geometry.Pos.TOP_LEFT);
                setGraphic(row);
                setText((String) null);
            }
        });

        Button refresh = new Button(t("refresh"));
        refresh.setGraphic(icon("fas-sync-alt"));
        Button markAll = new Button(t("advisory.notif.mark_all_read"));
        markAll.setGraphic(icon("fas-check-double"));
        Button dismissAll = new Button(t("advisory.notif.dismiss_all"));
        dismissAll.setGraphic(icon("fas-broom"));
        Button markRead = new Button(t("advisory.notif.mark_read"));
        Button dismiss = new Button(t("advisory.notif.dismiss"));
        // Ir directo al cliente de la notificación (solo si es de uno y está en cartera).
        Button openClient = new Button(t("pending.open_client"));
        openClient.setGraphic(icon("fas-arrow-right"));
        markRead.setDisable(true);
        dismiss.setDisable(true);
        openClient.setDisable(true);

        list.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> {
            boolean has = b != null;
            markRead.setDisable(!has || !b.unread());
            dismiss.setDisable(!has);
            openClient.setDisable(!has || appMode != AppMode.ADVISORY
                    || b.clientCompanyId() == null || b.clientCompanyId().isBlank()
                    || notifClientsById.get(b.clientCompanyId()) == null);
        });
        openClient.setOnAction(e -> {
            com.benjagest.ui.model.AdvisoryNotificationEntry sel =
                    list.getSelectionModel().getSelectedItem();
            if (sel == null || sel.clientCompanyId() == null) return;
            com.benjagest.ui.model.ManagedClientEntry entry =
                    notifClientsById.get(sel.clientCompanyId());
            if (entry == null) return;
            dlg.close();
            boolean linked = "CLIENT".equalsIgnoreCase(entry.companyType());
            switchToClient(entry, linked);
        });

        final boolean advisoryMode = appMode == AppMode.ADVISORY;
        Runnable reload = () -> {
            Task<List<com.benjagest.ui.model.AdvisoryNotificationEntry>> tk = new Task<>() {
                @Override
                protected List<com.benjagest.ui.model.AdvisoryNotificationEntry> call()
                        throws Exception {
                    return advisoryMode
                            ? altaApiClient.listAdvisoryNotifications(false)
                            : altaApiClient.listBusinessNotifications(false);
                }
            };
            tk.setOnSucceeded(e -> list.getItems().setAll(tk.getValue()));
            tk.setOnFailed(e -> showError(t("advisory.notif.fail.title"),
                    tk.getException().getMessage()));
            start(tk, "notif-list");
        };
        refresh.setOnAction(e -> reload.run());
        markAll.setOnAction(e -> {
            Task<Integer> tk = new Task<>() {
                @Override
                protected Integer call() throws Exception {
                    return advisoryMode
                            ? altaApiClient.markAllAdvisoryNotificationsRead()
                            : altaApiClient.markAllBusinessNotificationsRead();
                }
            };
            tk.setOnSucceeded(ev -> { reload.run(); refreshAdvisoryNotificationsCount(); });
            tk.setOnFailed(ev -> showError(t("advisory.notif.fail.title"),
                    tk.getException().getMessage()));
            start(tk, "notif-mark-all");
        });
        markRead.setOnAction(e -> {
            com.benjagest.ui.model.AdvisoryNotificationEntry sel = list.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            Task<Void> tk = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    if (advisoryMode) altaApiClient.markAdvisoryNotificationRead(sel.id());
                    else altaApiClient.markBusinessNotificationRead(sel.id());
                    return null;
                }
            };
            tk.setOnSucceeded(ev -> { reload.run(); refreshAdvisoryNotificationsCount(); });
            tk.setOnFailed(ev -> showError(t("advisory.notif.fail.title"),
                    tk.getException().getMessage()));
            start(tk, "notif-read");
        });
        dismiss.setOnAction(e -> {
            com.benjagest.ui.model.AdvisoryNotificationEntry sel = list.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            Task<Void> tk = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    if (advisoryMode) altaApiClient.dismissAdvisoryNotification(sel.id());
                    else altaApiClient.dismissBusinessNotification(sel.id());
                    return null;
                }
            };
            tk.setOnSucceeded(ev -> { reload.run(); refreshAdvisoryNotificationsCount(); });
            tk.setOnFailed(ev -> showError(t("advisory.notif.fail.title"),
                    tk.getException().getMessage()));
            start(tk, "notif-dismiss");
        });

        Button close = new Button(t("close"));
        close.setOnAction(e -> dlg.close());
        // Dos filas para que ningún botón se trunque incluso con i18n
        // largo (ES "Marcar todas como leídas" cabe sobrado a 760).
        HBox toolbarTop = new HBox(8, refresh, markAll, dismissAll);
        toolbarTop.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox toolbarBot = new HBox(8, markRead, dismiss, openClient, sp, close);
        toolbarBot.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        VBox toolbar = new VBox(8, toolbarTop, toolbarBot);

        dismissAll.setOnAction(e -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setHeaderText(t("advisory.notif.dismiss_all.confirm"));
            confirm.showAndWait().ifPresent(rsp -> {
                if (rsp != javafx.scene.control.ButtonType.OK) return;
                java.util.List<com.benjagest.ui.model.AdvisoryNotificationEntry> all =
                        new java.util.ArrayList<>(list.getItems());
                Task<Integer> tk = new Task<>() {
                    @Override
                    protected Integer call() throws Exception {
                        int n = 0;
                        for (var entry : all) {
                            if (advisoryMode) altaApiClient.dismissAdvisoryNotification(entry.id());
                            else altaApiClient.dismissBusinessNotification(entry.id());
                            n++;
                        }
                        return n;
                    }
                };
                tk.setOnSucceeded(ev -> {
                    reload.run();
                    refreshAdvisoryNotificationsCount();
                });
                tk.setOnFailed(ev -> showError(t("advisory.notif.fail.title"),
                        tk.getException().getMessage()));
                start(tk, "notif-dismiss-all");
            });
        });

        VBox root = new VBox(12, heading, list, toolbar);
        root.setPadding(new javafx.geometry.Insets(16));
        root.setPrefWidth(760);

        javafx.scene.Scene scene = new javafx.scene.Scene(root);
        if (advisoryNotificationsBell != null && advisoryNotificationsBell.getScene() != null) {
            scene.getStylesheets().addAll(advisoryNotificationsBell.getScene().getStylesheets());
        }
        dlg.setScene(scene);
        // Cargar la cartera para poner NOMBRE al cliente de cada notificación y
        // habilitar "Abrir cliente". Best-effort: si falla, la campana va igual.
        if (advisoryMode) {
            Task<java.util.List<com.benjagest.ui.model.ManagedClientEntry>> ck = new Task<>() {
                @Override
                protected java.util.List<com.benjagest.ui.model.ManagedClientEntry> call()
                        throws Exception {
                    return altaApiClient.listManagedClients();
                }
            };
            ck.setOnSucceeded(e -> {
                notifClientsById.clear();
                for (com.benjagest.ui.model.ManagedClientEntry c : ck.getValue()) {
                    notifClientsById.put(c.id(), c);
                }
                list.refresh();
            });
            start(ck, "notif-clients");
        }
        reload.run();
        dlg.show();
    }

    private static String severityColor(String sev) {
        if (sev == null) return "#888";
        return switch (sev) {
            case "URGENT"  -> "#e53935";
            case "WARNING" -> "#fb8c00";
            default        -> "#1e88e5";
        };
    }

    /** Fecha de notificación (Instant ISO del backend) → "dd/MM/yyyy HH:mm". Crudo si no parsea. */
    private static String formatNotifDate(String iso) {
        if (iso == null || iso.isBlank()) return "";
        try {
            java.time.Instant inst = java.time.Instant.parse(iso);
            return java.time.LocalDateTime.ofInstant(inst, java.time.ZoneId.systemDefault())
                    .format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
        } catch (Exception ex) {
            return iso;
        }
    }

    /**
     * Cuerpo de una notificación con los enlaces (http/https) convertidos en
     * hipervínculos clicables que abren el navegador del sistema. Lo usa la campana
     * para que el enlace del BOE sea pulsable (antes era texto plano en un Label).
     */
    private javafx.scene.Node notifMessageNode(String message) {
        javafx.scene.text.TextFlow flow = new javafx.scene.text.TextFlow();
        flow.setMaxWidth(440);
        if (message == null || message.isBlank()) return flow;
        java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("https?://\\S+").matcher(message);
        int idx = 0;
        while (m.find()) {
            if (m.start() > idx) {
                flow.getChildren().add(new javafx.scene.text.Text(message.substring(idx, m.start())));
            }
            String url = m.group();
            javafx.scene.control.Hyperlink link = new javafx.scene.control.Hyperlink(url);
            link.setPadding(javafx.geometry.Insets.EMPTY);
            link.setOnAction(ev -> {
                try {
                    getHostServices().showDocument(url);
                } catch (Exception ignored) {
                    // sin navegador disponible → no rompemos la campana
                }
            });
            flow.getChildren().add(link);
            idx = m.end();
        }
        if (idx < message.length()) {
            flow.getChildren().add(new javafx.scene.text.Text(message.substring(idx)));
        }
        return flow;
    }

    private String humanizeNotifType(String type) {
        if (type == null || type.isBlank()) return "";
        String key = "advisory.notif.type." + type.toLowerCase(java.util.Locale.ROOT);
        String tx = t(key);
        return tx.equals(key) ? type : tx;
    }

    private void pollAdvisoryClients() {
        if (!com.benjagest.ui.service.AuthSession.get().isAuthenticated()) return;
        if (appMode != AppMode.ADVISORY) return;
        Task<java.util.List<com.benjagest.ui.model.CustomerPortfolioEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.CustomerPortfolioEntry> call() throws Exception {
                return altaApiClient.listAdvisoryPortfolio();
            }
        };
        task.setOnSucceeded(e -> {
            var list = task.getValue();
            if (list == null) list = java.util.List.of();

            // Construir set de linkedCompanyIds VIGENTES tras la query.
            // SOLO incluimos los REALMENTE vinculados (invitación
            // aceptada). Crear una shadow company NO debe disparar el
            // toast "Nuevo cliente vinculado" porque el cliente no ha
            // aceptado nada — solo el asesor empezó a gestionar.
            java.util.Set<String> currentlyLinked = new java.util.HashSet<>();
            for (var c : list) {
                if (c.fullyLinked() && c.linkedCompanyId() != null) {
                    currentlyLinked.add(c.linkedCompanyId());
                }
            }

            boolean hadNewLinks = false;
            boolean hadUnlinks = false;
            boolean activeClientUnlinked = false;
            String actingFor = AuthSession.get().getActingForCompanyId();
            if (advisoryClientsBootstrapped) {
                // Nuevos vínculos: están en currentlyLinked pero no en seen.
                for (String id : currentlyLinked) {
                    if (seenLinkedCompanyIds.add(id)) hadNewLinks = true;
                }
                // Desvinculaciones: están en seen pero no en currentlyLinked.
                var toRemove = new java.util.ArrayList<String>();
                for (String id : seenLinkedCompanyIds) {
                    if (!currentlyLinked.contains(id)) {
                        toRemove.add(id);
                        hadUnlinks = true;
                        // Si el cliente que la asesoría está viendo en este
                        // momento es uno de los desvinculados, hay que
                        // sacarla del modo cliente o se queda haciendo
                        // peticiones en nombre de un cliente al que ya no
                        // tiene acceso (todas devolverían 403).
                        if (actingFor != null && actingFor.equals(id)) {
                            activeClientUnlinked = true;
                        }
                    }
                }
                seenLinkedCompanyIds.removeAll(toRemove);
            } else {
                seenLinkedCompanyIds.addAll(currentlyLinked);
                advisoryClientsBootstrapped = true;
            }

            // Refrescar la tabla del portfolio si está visible. setAll
            // reemplaza todas las filas con el estado nuevo del backend,
            // así que badges (linked / pending / not_linked) y filas
            // desaparecidas se reflejan automáticamente.
            boolean tableVisible = advisoryPortfolioTable != null
                    && advisoryPortfolioTable.getScene() != null;
            if (tableVisible) {
                advisoryPortfolioTable.getItems().setAll(list);
            }

            // Caso crítico: si el cliente que la asesoría estaba
            // mirando se ha desvinculado, sacarla del modo cliente AHORA
            // y notificarla. Hacerlo antes de cualquier otra
            // notificación porque marca el cambio de contexto más
            // importante para esta UI.
            if (activeClientUnlinked) {
                exitClientMode();
                showInfo(t("advisory.toast.active_client_unlinked.title"),
                        t("advisory.toast.active_client_unlinked.body"));
                showDashboard();
            }

            // Notificaciones nativas cuando NO estamos viendo la pantalla.
            if (!tableVisible && !activeClientUnlinked) {
                if (hadNewLinks) {
                    showInfo(t("advisory.toast.new_client.title"),
                            t("advisory.toast.new_client.body"));
                } else if (hadUnlinks) {
                    showInfo(t("advisory.toast.unlinked.title"),
                            t("advisory.toast.unlinked.body"));
                }
            }
            // COMM-LINK 2026-06-11: si pasamos de "sin clientes" a
            // "con clientes" (o al revés), el módulo Comunicación
            // aparece/desaparece. Refrescamos módulos para que el
            // sidebar lo refleje sin esperar al siguiente login.
            if (hadNewLinks || hadUnlinks) {
                refreshActiveModulesAndRender();
            }
        });
        task.setOnFailed(e -> { /* silencio */ });
        start(task, "advisory-clients-poll");
    }

    private void pollPendingInvitations() {
        if (!com.benjagest.ui.service.AuthSession.get().isAuthenticated()) return;
        // Las invitaciones solo tienen sentido para CLIENTs — una
        // asesoría no recibe invitaciones de otra asesoría. Saltamos.
        if (appMode == AppMode.ADVISORY) return;
        Task<java.util.List<com.benjagest.ui.model.AdvisoryInvitationEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.AdvisoryInvitationEntry> call() throws Exception {
                return invitationsApi.listPending();
            }
        };
        task.setOnSucceeded(e -> {
            var list = task.getValue();
            if (list == null) list = java.util.List.of();
            // Detección de invitaciones NUEVAS desde el último ciclo.
            boolean hadNewOnes = false;
            if (invitationsBootstrapped) {
                for (var inv : list) {
                    if (inv.id() != null && seenInvitationIds.add(inv.id())) {
                        hadNewOnes = true;
                    }
                }
            } else {
                // Primera carga tras login: marca todo como visto sin notificar.
                for (var inv : list) if (inv.id() != null) seenInvitationIds.add(inv.id());
                invitationsBootstrapped = true;
            }
            // Refrescar el banner si el dashboard sigue montado.
            if (dashboardInvitationsSlot != null
                    && dashboardInvitationsSlot.getScene() != null) {
                dashboardInvitationsSlot.getChildren().clear();
                for (var inv : list) {
                    dashboardInvitationsSlot.getChildren().add(
                            buildInvitationCard(inv, dashboardInvitationsSlot));
                }
            }
            // Si hay nuevas y NO estamos en el Home (slot no visible),
            // notificar con un alert nativo discreto.
            if (hadNewOnes && (dashboardInvitationsSlot == null
                    || dashboardInvitationsSlot.getScene() == null)) {
                showInfo(t("advisory.invitation.toast.title"),
                        t("advisory.invitation.toast.body"));
            }
        });
        task.setOnFailed(e -> { /* backend caído → silencio para no spamear */ });
        start(task, "advisory-invitations-poll");
    }

    private HBox header() {
        // El titulo refleja el modo derivado de company_type, no es
        // elegible por el usuario. ADVISORY -> "Asesoria", BUSINESS ->
        // "Empresario". Se decidio en el registro de la empresa.
        Label title = new Label(t(appMode.labelKey()));
        title.getStyleClass().add("app-title");
        Label subtitle = new Label(session.companyName());
        subtitle.getStyleClass().add("app-subtitle");
        // Tras la unificacion (decision 2026-06-01), la empresa es su propio
        // emisor: no hace falta una linea "Facturando como:" porque siempre
        // facturas como tu empresa. Si cambia el legal_name desde la
        // pantalla de Configuracion, el subtitle se refresca solo.
        VBox titleBlock = new VBox(2, title, subtitle);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button refresh = new Button(t("refresh"));
        refresh.setGraphic(icon("fas-sync-alt"));
        // FIX Benjamin 2026-07-10: "Actualizar" hacía showDashboard() a
        // secas — dentro de un cliente te sacaba al inicio de la asesoría
        // PERO con el X-Company-Id del cliente aún activo, así que la
        // cartera/KPIs se pedían al tenant equivocado y salían vacíos.
        // Ahora: dentro de un cliente refresca LA FICHA DE ESE CLIENTE;
        // fuera, limpia el contexto y refresca el inicio.
        refresh.setOnAction(event -> {
            if (AuthSession.get().isActingForClient() && activeClientEntry != null) {
                switchToClient(activeClientEntry);
            } else {
                exitClientMode();
                showDashboard();
            }
        });

        Button languageButton = new Button(language == Language.ES ? "EN" : "ES");
        languageButton.setGraphic(icon("fas-globe-europe"));
        languageButton.setOnAction(event -> toggleLanguage());

        Button logout = new Button(t("logout"));
        logout.setGraphic(icon("fas-sign-out-alt"));
        logout.setOnAction(event -> logoutAndExit());
        // MODE-UP: el mismo camino lo usa Configuracion -> Empresa tras subir a
        // asesoria (hay que reabrir la app para que el shell se arme en el modo
        // nuevo), por eso vive en un metodo y no en el handler del boton.

        HBox header = new HBox(14, AppBrand.createLogoMark(), titleBlock, spacer);
        // Campana en AMBOS modos. El bell decide internamente qué
        // endpoint usar según appMode (advisory vs business).
        header.getChildren().add(buildAdvisoryNotificationsBell());
        header.getChildren().addAll(languageButton, refresh, logout);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("app-header");
        return header;
    }

    /**
     * Cierra la sesion y la aplicacion, en ese orden y por el camino ordenado.
     *
     * <p>Primero se revoca el refresh token en el backend y luego se limpia el
     * estado local, para que un refresh robado ya no sirva para emitir accesses.
     *
     * <p>FIX Benjamin 2026-07-10: "Salir" volvia a la pantalla de login con la
     * BD embebida ya apagada y no funcionaban ni contrasena ni PIN. Salir =
     * CERRAR el programa entero; para reentrar se vuelve a abrir la app. MODE-UP
     * reutiliza esto tras subir a asesoria, porque el modo se arma al arrancar
     * el shell.
     */
    private void logoutAndExit() {
        stopInvitationsPolling();
        stopAdvisoryClientsPolling();
        stopAdvisoryNotificationsPolling();
        stopDehuPolling();
        stopRealtime();
        authApiClient.logout();
        session = null;
        activeModulesCache = List.of();
        AuthSession.get().clear();
        refreshLockTimeout(0); // desarma el bloqueo por inactividad al salir
        com.benjagest.ui.support.WindowGeometry.save(primaryStage); // MULTIMON: antes de morir la JVM
        javafx.application.Platform.exit();
        System.exit(0);
    }

    private VBox sidebar() {
        VBox sidebar = new VBox(8);
        sidebar.getStyleClass().add("sidebar");
        sidebar.setPrefWidth(230);
        navigationButtons.clear();

        Button home = navButton("dashboard", t("home"), "fas-home");
        // Sidebar SIEMPRE limpia el modo cliente. Si la asesoría estaba
        // viendo un cliente y pulsa cualquier botón del sidebar, debe
        // volver a operar como asesoría — no quedarse atrapada en el
        // tenant del cliente.
        home.setOnAction(event -> { exitClientMode(); showDashboard(); });

        List<ModuleLink> modules = activeModules();

        // Sidebar dual SOLO para la asesoría operando sobre sí misma.
        // Cuando entra en un cliente (actingForCompanyId != null), no se
        // muestran los módulos advisory_only — está actuando como ese
        // cliente y debe ver SU sidebar empresarial; el banner ámbar
        // permite volver.
        boolean dualMode = appMode == AppMode.ADVISORY
                && !AuthSession.get().isActingForClient()
                && modules.stream().anyMatch(ModuleLink::advisoryOnly);

        if (dualMode) {
            Label myCompanySection = new Label(t("sidebar.section.my_company"));
            myCompanySection.getStyleClass().add("sidebar-section");
            sidebar.getChildren().addAll(myCompanySection, home);
            // Módulos empresariales: gestión propia (Personal, Mi
            // facturación, Mis compras, Configuración, etc.).
            for (ModuleLink link : modules) {
                if (link.advisoryOnly()) continue;
                if (!shouldShowInSidebar(link.id())) continue;
                Button button = navButton(link.id(), moduleTitle(link.id()), link.icon());
                button.setOnAction(event -> { exitClientMode(); showModule(link.id()); });
                sidebar.getChildren().add(button);
            }
            // MÓDULO TRABAJOS — entrada propia de la asesoría (su propia empresa).
            if (hasShiftsModule(modules)) {
                Button trabajos = navButton("work-logs", t("trabajos.title"), "fas-briefcase");
                trabajos.setOnAction(event -> { exitClientMode(); showWorkLogsModule(); });
                sidebar.getChildren().add(trabajos);
            }
            // Sección "Mis clientes" con los módulos advisory_only.
            Label clientsSection = new Label(t("sidebar.section.my_clients"));
            clientsSection.getStyleClass().add("sidebar-section");
            // Separador visual con un margin top mayor.
            VBox.setMargin(clientsSection, new Insets(16, 0, 0, 0));
            sidebar.getChildren().add(clientsSection);
            for (ModuleLink link : modules) {
                if (!link.advisoryOnly()) continue;
                if (!shouldShowInSidebar(link.id())) continue;
                Button button = navButton(link.id(), moduleTitle(link.id()), link.icon());
                button.setOnAction(event -> { exitClientMode(); showModule(link.id()); });
                sidebar.getChildren().add(button);
            }
            // AVISOS — Tareas pendientes de toda la cartera (admin).
            Button tareas = navButton("pending-tasks", t("pending.title"), "fas-clipboard-list");
            tareas.setOnAction(event -> { exitClientMode(); showPendingTasksPanel(); });
            sidebar.getChildren().add(tareas);
            addConsolidationNav(sidebar);
        } else {
            // Empresario, o asesoría operando dentro de un cliente:
            // sidebar plano con una sola sección "Módulos".
            Label section = new Label(t("modules"));
            section.getStyleClass().add("sidebar-section");
            sidebar.getChildren().addAll(section, home);
            for (ModuleLink link : modules) {
                if (!shouldShowInSidebar(link.id())) continue;
                Button button = navButton(link.id(), moduleTitle(link.id()), link.icon());
                button.setOnAction(event -> { exitClientMode(); showModule(link.id()); });
                sidebar.getChildren().add(button);
                // CLIENTES — justo bajo Facturación: directorio de clientes
                // (destinatarios de factura) con alta/edición. El tercero
                // contable (subcuenta 430) se crea al FACTURAR, no aquí, con la
                // numeración que configura la asesoría: el alta no toca el plan
                // contable. Acceso directo sin tener que abrir "Nueva factura".
                if ("billing".equals(link.id())) {
                    Button clientes = navButton("customers", t("customers.sidebar"), "fas-users");
                    clientes.setOnAction(event -> { exitClientMode(); showCustomersModule(); });
                    sidebar.getChildren().add(clientes);
                }
            }
            // MÓDULO TRABAJOS — entrada propia (bajo el módulo de Fichajes/shifts).
            if (hasShiftsModule(modules)) {
                Button trabajos = navButton("work-logs", t("trabajos.title"), "fas-briefcase");
                trabajos.setOnAction(event -> { exitClientMode(); showWorkLogsModule(); });
                sidebar.getChildren().add(trabajos);
            }
            // AVISOS — Tareas pendientes de la empresa.
            Button tareas = navButton("pending-tasks", t("pending.title"), "fas-clipboard-list");
            tareas.setOnAction(event -> showPendingTasksPanel());
            sidebar.getChildren().add(tareas);
            addConsolidationNav(sidebar);
        }

        Region spacer = new Region();
        VBox.setVgrow(spacer, Priority.ALWAYS);
        VBox account = new VBox(4,
                label(t("session"), "account-caption"),
                label(session.employeeName(), "account-title"),
                label(session.role(), "account-caption")
        );
        account.getStyleClass().add("sidebar-account");
        sidebar.getChildren().addAll(spacer, account);
        return sidebar;
    }

    /** ¿Está activo el módulo bajo el que vive Trabajos (Fichajes/shifts o Laboral)? */
    private boolean hasShiftsModule(List<ModuleLink> modules) {
        return modules.stream().anyMatch(m ->
                "time-clock".equals(m.id()) || "shifts".equals(m.id()) || "labor".equals(m.id()));
    }

    private List<ModuleLink> activeModules() {
        // Si el backend nos dio una lista valida la usamos. Si no, caemos
        // al fallback hardcodeado por modo (mantiene la app utilizable
        // sin conexion al endpoint /modules-catalog/active).
        List<ModuleLink> base;
        if (activeModulesCache != null && !activeModulesCache.isEmpty()) {
            base = activeModulesCache;
        } else {
            base = appMode == AppMode.ADVISORY ? ADVISORY_MODULES : BUSINESS_MODULES;
        }
        // BUZÓN DEHú FUERA DEL SIDEBAR (decisión Benjamin 2026-07-18) — el módulo
        // 'notifications' (buzón DEHú) se retira del menú: el conector DEHú exige
        // persona jurídica y nunca se conectó el pull automático; la pantalla y sus
        // datos SIGUEN en el código (showDehuModule) por si se retoma, solo se
        // oculta el acceso. Filtrado aquí para que valga en todos los modos.
        base = base.stream()
                .filter(m -> !"notifications".equals(m.id()))
                .toList();
        // 2026-06-15 (decisión Benjamin): en el cockpit PROPIO de la asesoría
        // (modo ADVISORY y NO actuando por un cliente) el sidebar es de
        // ADMINISTRACIÓN. La operativa del propio negocio (Fiscal, Laboral,
        // Facturación, Compras, Contabilidad) se accede entrando en "Mi
        // gestión", donde se muestran las pantallas COMPLETAS. Por eso se
        // filtran esos módulos del sidebar (vengan del catálogo backend o del
        // fallback). NO aplica cuando se actúa por un cliente (ahí el sidebar
        // es el del cliente).
        if (appMode == AppMode.ADVISORY && !AuthSession.get().isActingForClient()) {
            java.util.Set<String> ownOperativa = java.util.Set.of(
                    "tax", "labor", "billing", "purchases", "accounting", "self-employed");
            base = base.stream()
                    .filter(m -> !ownOperativa.contains(m.id()))
                    .toList();
        } else if (appMode == AppMode.BUSINESS) {
            // Empresario (decisión Benjamin 2026-06-26): RETA (self-employed),
            // buzón DEHú (notifications) y Modelos AEAT (tax) son de la ASESORÍA
            // → no se muestran. El resto de módulos van activos; el empresario
            // desactiva los que no quiera desde Configuración.
            java.util.Set<String> advisoryOnly = java.util.Set.of(
                    "self-employed", "notifications", "tax");
            base = base.stream()
                    .filter(m -> !advisoryOnly.contains(m.id()))
                    .toList();
        }
        // Slice 3L — "Mi gestión" es un acceso virtual al modo cliente de la
        // propia asesoría (no es un módulo de BD). Se añade al principio en modo
        // ADVISORY y no actuando como cliente.
        List<ModuleLink> result = new java.util.ArrayList<>(base);
        if (appMode == AppMode.ADVISORY
                && !AuthSession.get().isActingForClient()
                && result.stream().noneMatch(m -> "myCompany".equals(m.id()))) {
            result.add(0, new ModuleLink("myCompany", "Mi gestión", "fas-briefcase"));
        }
        // Configuración SIEMPRE la última del sidebar (decisión Benjamin 2026-06-26).
        ModuleLink settings = result.stream()
                .filter(m -> "settings".equals(m.id())).findFirst().orElse(null);
        if (settings != null) {
            result.removeIf(m -> "settings".equals(m.id()));
            result.add(settings);
        }
        return result;
    }

    /**
     * EMP-SCOPED-UI — Panel "Sin acceso" para deep-links/atajos que
     * apuntan a módulos que el empleado no tiene permitidos. Estilo
     * coherente con errorPanel (icono grande + título + descripción +
     * botón "Volver al inicio").
     */
    private VBox buildNoAccessPanel(String moduleId) {
        VBox box = content();
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(40));

        StackPane bubble = iconBubble("fas-lock", "module-title-icon");
        Label title = new Label(t("scope.no_access.title"));
        title.getStyleClass().add("module-detail-title");
        Label sub = new Label(t("scope.no_access.subtitle"));
        sub.getStyleClass().add("module-detail-description");
        sub.setWrapText(true);
        sub.setMaxWidth(420);

        Label modName = new Label("• " + moduleTitle(moduleId));
        modName.getStyleClass().add("settings-section-title");

        Button back = new Button(t("scope.no_access.back_home"));
        back.setGraphic(icon("fas-home"));
        back.getStyleClass().add("primary-button");
        back.setOnAction(ev -> showDashboard());

        box.getChildren().addAll(bubble, title, modName, sub, back);
        return box;
    }

    /**
     * EMP-SCOPED-UI — Decide si un item del sidebar debe mostrarse al
     * usuario actual.
     *
     * <p>Usa {@link AuthSession#isOwnerOrAdmin()} para decidir si filtra,
     * NO el scope async. Razón: scope se carga después del login y puede
     * fallar (404, timeout); el role local es sincrónico y siempre fiable
     * desde el momento del login. Si el user es OWNER o ADMIN → todo
     * visible. En caso contrario (EMPLOYEE, ACCOUNTANT, ADVISOR…) →
     * filtramos los items "administrativos" + los que el scope diga.
     */
    private boolean shouldShowInSidebar(String moduleId) {
        if (moduleId == null) return true;
        AuthSession auth = AuthSession.get();
        // OWNER y ADMIN ven TODO. Decisión basada en roleInActiveCompany.
        if (auth.isOwnerOrAdmin()) return true;
        // Resto de roles — empleado, contable interno, asesor externo…
        if (isSidebarBlockedItem(moduleId)) return false;
        // CASO ESPECIAL — "Mi gestión" depende de si el empleado tiene
        // asignada la propia asesoría como cliente. Si el OWNER le
        // QUITA esa asignación, debe desaparecer del sidebar.
        // Check EXPLÍCITO sobre scope: si no se ha cargado, ocultamos
        // por defecto. canSeeCustomer no nos sirve aquí porque tiene
        // el fallback null→true que para Mi gestión es demasiado
        // permisivo (Benjamin reportó que seguía viéndose).
        if ("myCompany".equals(moduleId)) {
            if (auth.userScope() == null) return false;
            String advisoryId = auth.activeCompanyId();
            if (advisoryId == null) return false;
            return auth.userScope().customerIds().contains(advisoryId);
        }
        // Items que SIEMPRE muestro (no participan del scope por módulo).
        // dashboard / clients / dehu son la base operativa mínima sin
        // la cual el empleado quedaría aislado.
        switch (moduleId) {
            case "dashboard":
            case "clients":
            case "customers":
            case "myClients":
            case "advisory":
            case "notifications":
            case "dehu":
            case "help":
            case "profile":
                return true;
            default:
        }
        // Si el scope está cargado, usamos su info de slugs.
        // Si NO está cargado todavía, conservadoramente ocultamos los
        // módulos pesados — preferimos que se vea menos pero coherente
        // a que el empleado vea botones que dan 403.
        if (auth.userScope() == null) {
            // Por defecto, el empleado solo ve lo esencial hasta que
            // llegue el scope. Si quería más, no aparecerá hasta
            // refrescar.
            return false;
        }
        return auth.canAccessModule(moduleId);
    }

    /**
     * EMP-SCOPED-UI — TRUE si el módulo está SIEMPRE prohibido a todo
     * usuario que NO sea OWNER/ADMIN (gestión interna de la asesoría).
     * Estos disparan el panel "Sin acceso" incluso por deep-link/atajo.
     * No depende de scope: solo del role local.
     */
    private boolean isSidebarBlockedItem(String moduleId) {
        if (moduleId == null) return false;
        AuthSession auth = AuthSession.get();
        if (auth.isOwnerOrAdmin()) return false;
        return switch (moduleId) {
            case "team", "settings", "configuration", "recurringAdvisory" -> true;
            default -> false;
        };
    }

    private Button navButton(String id, String text, String iconLiteral) {
        Button button = new Button(text);
        button.setGraphic(icon(iconLiteral));
        button.getStyleClass().add("nav-item");
        button.setMaxWidth(Double.MAX_VALUE);
        navigationButtons.put(id, button);
        return button;
    }

    private void select(String id) {
        navigationButtons.values().forEach(button -> button.getStyleClass().remove("nav-item-selected"));
        Button button = navigationButtons.get(id);
        if (button != null) {
            button.getStyleClass().add("nav-item-selected");
        }
    }

    /** CONSOL-1 — entrada al módulo Grupos/Consolidación en el sidebar (solo OWNER/ADMIN). */
    private void addConsolidationNav(VBox sidebar) {
        String role = session == null ? null : session.role();
        if (!"OWNER".equals(role) && !"ADMIN".equals(role)) return;
        Button g = navButton("consolidation", t("consol.sidebar"), "fas-sitemap");
        g.setOnAction(event -> { exitClientMode(); showConsolidationModule(); });
        sidebar.getChildren().add(g);
    }

    private void showDashboard() {
        recordNav(this::showDashboard);
        currentModule = "dashboard";
        select("dashboard");
        Task<DashboardData> task = new Task<>() {
            @Override
            protected DashboardData call() throws Exception {
                return apiClient.dashboard(appMode.apiValue());
            }
        };
        task.setOnSucceeded(event -> setCenterAnimated(scroll(dashboard(task.getValue()))));
        task.setOnFailed(event -> setCenterAnimated(scroll(errorPanel(t("dashboardLoadFailed")))));
        start(task, "dashboard-load");
    }

    /**
     * Carga las invitaciones PENDING dirigidas al empresario actual y
     * las pinta como banner destacado en el Home. Si no hay
     * invitaciones (caso habitual), el slot queda vacío.
     *
     * Guarda referencia al slot en {@link #dashboardInvitationsSlot} para
     * que el polling periódico ({@link #pollPendingInvitations()}) pueda
     * refrescarlo sin necesidad de reentrar al Home.
     */
    /**
     * CAL-FISCAL — Aviso de Inicio con las declaraciones vencidas o que vencen
     * pronto: las de toda la cartera en el panel de la asesoría, las del cliente
     * cuando se actúa por él.
     */
    private void loadTaxCalendarBanner(VBox slot) {
        boolean portfolio = !AuthSession.get().isActingForClient();
        Task<java.util.List<com.benjagest.ui.model.TaxNoticeEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.TaxNoticeEntry> call() throws Exception {
                return altaApiClient.taxNotices(portfolio);
            }
        };
        task.setOnSucceeded(ev -> {
            slot.getChildren().clear();
            if (!task.getValue().isEmpty()) {
                slot.getChildren().add(buildTaxCalendarBannerCard(task.getValue(), portfolio));
            }
        });
        // Si falla, el aviso simplemente no aparece (es opcional).
        start(task, "tax-calendar-banner");
    }

    private Node buildTaxCalendarBannerCard(
            java.util.List<com.benjagest.ui.model.TaxNoticeEntry> list, boolean portfolio) {
        long overdue = list.stream().filter(com.benjagest.ui.model.TaxNoticeEntry::overdue).count();
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (overdue > 0) parts.add(t("taxcal.banner.overdue").replace("{n}", String.valueOf(overdue)));
        if (list.size() > overdue) {
            parts.add(t("taxcal.banner.upcoming").replace("{n}", String.valueOf(list.size() - overdue)));
        }
        Label headline = new Label(t("taxcal.banner.headline") + " " + String.join("   ·   ", parts));
        // Color de texto explícito: el fondo del banner es azul claro fijo
        // (#e0f2fe); sin -fx-text-fill el label hereda el color del tema, que
        // en oscuro es blanco → texto invisible (bug Benjamin 2026-06-23).
        headline.setStyle("-fx-font-weight: bold; -fx-text-fill: #0c4a6e;");
        // Vienen por fecha: la primera que no ha vencido es la próxima.
        var next = list.stream().filter(n -> !n.overdue()).findFirst();
        Label sub = new Label(next.map(n -> t("taxcal.banner.body") + " " + n.modelCode() + " " + n.period()
                + " · " + n.dueDateText() + (portfolio ? " · " + n.companyName() : "")).orElse(""));
        sub.setWrapText(true);
        sub.setStyle("-fx-text-fill: #0c4a6e;");
        VBox copy = next.isPresent() ? new VBox(2, headline, sub) : new VBox(headline);
        copy.setAlignment(Pos.CENTER_LEFT);
        Button review = new Button(t("taxcal.banner.review"));
        review.setGraphic(icon("fas-calendar-check"));
        review.getStyleClass().add("button-primary");
        review.setOnAction(e -> {
            if (portfolio) showPendingTasksPanel(); else showTaxCalendar();
        });
        HBox card = new HBox(14, copy, review);
        HBox.setHgrow(copy, Priority.ALWAYS);
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(14, 18, 14, 18));
        card.setStyle("-fx-background-color: #e0f2fe;"
                + " -fx-background-radius: 10;"
                + " -fx-border-color: #0284c7;"
                + " -fx-border-width: 1.5;"
                + " -fx-border-radius: 10;");
        return card;
    }

    /**
     * Banner home "por validar": suma de asientos (DRAFT auto-propuestos) +
     * facturas recibidas (DRAFT) pendientes de validar. Empresa actual en modo
     * empresario; cartera completa en cockpit de asesoría. Botón → vista Avisos.
     */
    private void loadValidationBanner(VBox slot) {
        slot.getChildren().clear();
        boolean portfolio = appMode == AppMode.ADVISORY
                && !com.benjagest.ui.service.AuthSession.get().isActingForClient();
        Task<java.util.List<com.benjagest.ui.model.PendingTaskBucket>> task = new Task<>() {
            @Override protected java.util.List<com.benjagest.ui.model.PendingTaskBucket> call()
                    throws Exception {
                return laborApiClient.pendingTasks(portfolio);
            }
        };
        task.setOnSucceeded(e -> {
            int journal = 0, expenses = 0, invoices = 0;
            for (var b : task.getValue()) {
                switch (b.type()) {
                    case "DRAFT_JOURNAL" -> journal = b.count();
                    case "DRAFT_PURCHASES" -> expenses = b.count();
                    case "DRAFT_SALES" -> invoices = b.count();
                    default -> { }
                }
            }
            // El empresario no lleva contabilidad → no ve "asientos por validar".
            if (!bucketVisible("DRAFT_JOURNAL")) journal = 0;
            if (journal + expenses + invoices > 0) {
                slot.getChildren().add(buildValidationBannerCard(journal, expenses, invoices));
            }
        });
        // Si falla, el banner simplemente no aparece (es opcional).
        start(task, "validation-banner");
    }

    private Node buildValidationBannerCard(int journal, int expenses, int invoices) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (journal > 0) parts.add(t("dashboard.validate.entries").replace("{n}", String.valueOf(journal)));
        if (expenses > 0) parts.add(t("dashboard.validate.expenses").replace("{n}", String.valueOf(expenses)));
        if (invoices > 0) parts.add(t("dashboard.validate.invoices").replace("{n}", String.valueOf(invoices)));
        Label headline = new Label(t("dashboard.validate.title"));
        headline.setStyle("-fx-font-weight: bold; -fx-text-fill: #7c2d12;");
        Label sub = new Label(String.join("   ·   ", parts));
        sub.setWrapText(true);
        sub.setStyle("-fx-text-fill: #7c2d12;");
        VBox copy = new VBox(2, headline, sub);
        Button review = new Button(t("taxcal.banner.review"));
        review.setGraphic(icon("fas-clipboard-check"));
        review.getStyleClass().add("button-primary");
        review.setOnAction(e -> showPendingTasksPanel());
        HBox card = new HBox(14, copy, new Region(), review);
        HBox.setHgrow(copy, Priority.ALWAYS);
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(14, 18, 14, 18));
        card.setStyle("-fx-background-color: #fff7ed;"
                + " -fx-background-radius: 10;"
                + " -fx-border-color: #fb8c00;"
                + " -fx-border-width: 1.5;"
                + " -fx-border-radius: 10;");
        return card;
    }

    /** TPB-3 — Banner home con facturas pendientes de aprobación. */
    private void loadTpbPendingInvoicesBanner(VBox slot) {
        slot.getChildren().clear();
        Task<java.util.List<com.benjagest.ui.model.SalesInvoiceSummary>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.SalesInvoiceSummary> call() throws Exception {
                return billingApiClient.listPendingClientApproval();
            }
        };
        task.setOnSucceeded(ev -> {
            var list = task.getValue();
            if (list == null || list.isEmpty()) return;
            slot.getChildren().add(buildTpbInvoicesBannerCard(list.size(), slot));
        });
        task.setOnFailed(ev -> { /* sin acuerdo o sin BD — silencio */ });
        start(task, "tpb-pending-invoices");
    }

    private Node buildTpbInvoicesBannerCard(int count, VBox parentSlot) {
        Label headline = new Label(t("tpb.invoices.banner.headline")
                .replace("{n}", String.valueOf(count)));
        headline.setStyle("-fx-font-weight: bold;");
        Label sub = new Label(t("tpb.invoices.banner.body"));
        sub.setWrapText(true);
        sub.getStyleClass().add("settings-hint");
        VBox copy = new VBox(2, headline, sub);
        Button review = new Button(t("tpb.invoices.banner.review"));
        review.setGraphic(icon("fas-list-check"));
        review.getStyleClass().add("button-primary");
        review.setOnAction(e -> showTpbPendingInvoicesDialog(parentSlot));
        HBox card = new HBox(14, copy, new Region(), review);
        HBox.setHgrow(copy, Priority.ALWAYS);
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(14, 18, 14, 18));
        card.setStyle("-fx-background-color: #ffedd5;"
                + " -fx-background-radius: 10;"
                + " -fx-border-color: #ea580c;"
                + " -fx-border-width: 1.5;"
                + " -fx-border-radius: 10;");
        return card;
    }

    private void showTpbPendingInvoicesDialog(VBox bannerSlot) {
        javafx.scene.control.Dialog<Void> dlg = new javafx.scene.control.Dialog<>();
        dlg.setTitle(t("tpb.invoices.dialog.title"));
        dlg.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);

        TableView<com.benjagest.ui.model.SalesInvoiceSummary> table = new TableView<>();
        table.setPrefSize(820, 420);
        table.setPlaceholder(new Label(t("tpb.invoices.dialog.empty")));

        TableColumn<com.benjagest.ui.model.SalesInvoiceSummary, String> cNum =
                new TableColumn<>(t("tpb.invoices.col.number"));
        cNum.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().invoiceNumber()));
        cNum.setPrefWidth(140);
        TableColumn<com.benjagest.ui.model.SalesInvoiceSummary, String> cDate =
                new TableColumn<>(t("tpb.invoices.col.date"));
        cDate.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().invoiceDate()));
        cDate.setPrefWidth(110);
        cDate.setComparator(ISO_DATE_COMPARATOR);
        TableColumn<com.benjagest.ui.model.SalesInvoiceSummary, String> cCust =
                new TableColumn<>(t("tpb.invoices.col.customer"));
        cCust.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().customerLegalName()));
        TableColumn<com.benjagest.ui.model.SalesInvoiceSummary, String> cTotal =
                new TableColumn<>(t("tpb.invoices.col.total"));
        cTotal.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().total() == null ? "" : c.getValue().total().toPlainString() + " €"));
        cTotal.setComparator(NUMERIC_STRING_COMPARATOR);
        cTotal.setPrefWidth(110);
        table.getColumns().addAll(java.util.List.of(cNum, cDate, cCust, cTotal));

        Button approveBtn = new Button(t("tpb.invoices.approve"));
        approveBtn.setGraphic(icon("fas-check"));
        approveBtn.getStyleClass().add("button-primary");
        approveBtn.setDisable(true);
        Button rejectBtn = new Button(t("tpb.invoices.reject"));
        rejectBtn.setGraphic(icon("fas-times"));
        rejectBtn.setDisable(true);

        table.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> {
            boolean sel = nv != null;
            approveBtn.setDisable(!sel);
            rejectBtn.setDisable(!sel);
        });

        Runnable reload = () -> {
            Task<java.util.List<com.benjagest.ui.model.SalesInvoiceSummary>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.SalesInvoiceSummary> call() throws Exception {
                    return billingApiClient.listPendingClientApproval();
                }
            };
            tk.setOnSucceeded(e -> {
                table.setItems(FXCollections.observableArrayList(tk.getValue()));
                if (tk.getValue().isEmpty()) {
                    loadTpbPendingInvoicesBanner(bannerSlot); // hace que desaparezca
                    dlg.close();
                }
            });
            tk.setOnFailed(e -> showError(t("tpb.invoices.fail.title"),
                    tk.getException() == null ? "" : tk.getException().getMessage()));
            start(tk, "tpb-invoices-reload");
        };

        approveBtn.setOnAction(e -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            Task<com.benjagest.ui.model.SalesInvoiceSummary> tk = new Task<>() {
                @Override protected com.benjagest.ui.model.SalesInvoiceSummary call() throws Exception {
                    return billingApiClient.clientApprove(sel.id());
                }
            };
            tk.setOnSucceeded(s -> reload.run());
            tk.setOnFailed(s -> showError(t("tpb.invoices.fail.title"),
                    tk.getException() == null ? "" : tk.getException().getMessage()));
            start(tk, "tpb-invoice-approve");
        });
        rejectBtn.setOnAction(e -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            javafx.scene.control.TextInputDialog td = new javafx.scene.control.TextInputDialog();
            td.setTitle(t("tpb.invoices.reject"));
            td.setHeaderText(t("tpb.invoices.reject_prompt"));
            String reason = td.showAndWait().orElse(null);
            if (reason == null) return;
            Task<com.benjagest.ui.model.SalesInvoiceSummary> tk = new Task<>() {
                @Override protected com.benjagest.ui.model.SalesInvoiceSummary call() throws Exception {
                    return billingApiClient.clientReject(sel.id(), reason);
                }
            };
            tk.setOnSucceeded(s -> reload.run());
            tk.setOnFailed(s -> showError(t("tpb.invoices.fail.title"),
                    tk.getException() == null ? "" : tk.getException().getMessage()));
            start(tk, "tpb-invoice-reject");
        });

        HBox actions = new HBox(8, approveBtn, rejectBtn);
        actions.setAlignment(Pos.CENTER_LEFT);
        // Acciones ARRIBA de la tabla (no debajo): con muchas facturas no hay
        // que hacer scroll dentro del diálogo para llegar a Aprobar/Rechazar.
        VBox box = new VBox(10, actions, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        box.setPadding(new Insets(8));
        dlg.getDialogPane().setContent(box);
        reload.run();
        dlg.showAndWait();
    }

    /** TPB-1 — Banner home del empresario con acuerdo TPB pendiente. */
    private void loadTpbPendingBanner(VBox slot) {
        slot.getChildren().clear();
        Task<Object[]> task = new Task<>() {
            @Override
            protected Object[] call() throws Exception {
                var linked = invitationsApi.getLinkedAdvisory();
                if (linked == null || linked.id() == null) return null;
                var a = altaApiClient.tpbFindCurrent(linked.id());
                return new Object[]{ a, linked };
            }
        };
        task.setOnSucceeded(ev -> {
            Object[] res = task.getValue();
            if (res == null) return;
            var a = (com.benjagest.ui.model.TpbAgreementEntry) res[0];
            var linked = (com.benjagest.ui.service.AdvisoryInvitationApiClient.LinkedAdvisory) res[1];
            if (a == null || !a.isPending()) return;
            slot.getChildren().add(buildTpbBannerCard(a, slot, linked));
        });
        task.setOnFailed(ev -> { /* sin vínculo o sin BD — silencio */ });
        start(task, "tpb-banner-load");
    }

    private Node buildTpbBannerCard(com.benjagest.ui.model.TpbAgreementEntry a,
                                      VBox parentSlot,
                                      com.benjagest.ui.service.AdvisoryInvitationApiClient.LinkedAdvisory linked) {
        Label icon = new Label("");
        icon.setStyle("-fx-font-size: 20px;");
        // Personaliza el headline con el nombre de la asesoría (tradeName si lo
        // tiene, si no legalName). Sin esto el empresario no sabe quién le
        // está proponiendo el acuerdo si trabaja con varias asesorías.
        String advisoryName = linked == null ? null
                : (linked.tradeName() != null && !linked.tradeName().isBlank()
                        ? linked.tradeName() : linked.legalName());
        String headlineText = (advisoryName != null && !advisoryName.isBlank())
                ? advisoryName + " " + t("tpb.banner.headline.from")
                : t("tpb.banner.headline");
        Label headline = new Label(headlineText);
        headline.setStyle("-fx-font-weight: bold;");
        Label sub = new Label(t("tpb.banner.body"));
        sub.setWrapText(true);
        sub.getStyleClass().add("settings-hint");
        VBox copy = new VBox(2, headline, sub);
        Button sign = new Button(t("tpb.banner.sign"));
        sign.setGraphic(icon("fas-signature"));
        sign.getStyleClass().add("button-primary");
        sign.setOnAction(e -> showTpbSignWithPinDialog(a, parentSlot));
        HBox card = new HBox(14, icon, copy, new Region(), sign);
        HBox.setHgrow(copy, Priority.ALWAYS);
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(14, 18, 14, 18));
        card.setStyle("-fx-background-color: #fef3c7;"
                + " -fx-background-radius: 10;"
                + " -fx-border-color: #f59e0b;"
                + " -fx-border-width: 1.5;"
                + " -fx-border-radius: 10;");
        return card;
    }

    private void showTpbSignWithPinDialog(com.benjagest.ui.model.TpbAgreementEntry a,
                                            VBox parentSlot) {
        // Antes de pedir el PIN para firmar, comprobar si el empresario
        // ya tiene PIN de sesion configurado. Si no, abrir primero el
        // modal de "Define tu PIN" — sin PIN no puede firmar y ese mismo
        // PIN lo usara despues para desbloquear la app cuando se active
        // el salvapantallas (Configuracion > Sesion).
        Task<com.benjagest.ui.model.SessionStatusEntry> check = new Task<>() {
            @Override
            protected com.benjagest.ui.model.SessionStatusEntry call() throws Exception {
                return altaApiClient.getSessionStatus();
            }
        };
        check.setOnSucceeded(ev -> {
            var s = check.getValue();
            if (s != null && s.pinConfigured()) {
                openTpbSignDialogWithPin(a, parentSlot);
            } else {
                showDefinePinFirstDialog(() -> openTpbSignDialogWithPin(a, parentSlot));
            }
        });
        check.setOnFailed(ev -> showError(t("tpb.sign.fail.title"),
                check.getException() == null ? "" : check.getException().getMessage()));
        start(check, "tpb-pin-check");
    }

    private void showDefinePinFirstDialog(Runnable onPinSet) {
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setTitle(t("tpb.pin.setup.title"));
        dlg.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Node okBtn = dlg.getDialogPane().lookupButton(ButtonType.OK);
        okBtn.setDisable(true);

        Label intro = new Label(t("tpb.pin.setup.intro"));
        intro.setWrapText(true);
        Label hint = new Label(t("tpb.pin.setup.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        PasswordField p1 = new PasswordField();
        p1.setPromptText(t("tpb.pin.setup.prompt_new"));
        PasswordField p2 = new PasswordField();
        p2.setPromptText(t("tpb.pin.setup.prompt_repeat"));

        Label feedback = new Label("");
        feedback.setStyle("-fx-text-fill: #b91c1c;");
        feedback.setWrapText(true);

        Runnable validate = () -> {
            String a = p1.getText();
            String b = p2.getText();
            boolean ok = a != null && a.length() >= 4 && a.length() <= 12 && a.matches("\\d+") && a.equals(b);
            if (a == null || a.isBlank() || b == null || b.isBlank()) {
                feedback.setText("");
            } else if (!a.matches("\\d+") || a.length() < 4 || a.length() > 12) {
                feedback.setText(t("tpb.pin.setup.err_format"));
            } else if (!a.equals(b)) {
                feedback.setText(t("tpb.pin.setup.err_mismatch"));
            } else {
                feedback.setText("");
            }
            okBtn.setDisable(!ok);
        };
        p1.textProperty().addListener((o, ov, nv) -> validate.run());
        p2.textProperty().addListener((o, ov, nv) -> validate.run());

        VBox content = new VBox(10, intro, hint, p1, p2, feedback);
        content.setPadding(new Insets(16));
        content.setPrefWidth(480);
        dlg.getDialogPane().setContent(content);

        dlg.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            String pin = p1.getText();
            Task<Void> save = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    altaApiClient.setSessionPin(null, pin);
                    return null;
                }
            };
            save.setOnSucceeded(e -> {
                showInfo(t("tpb.pin.setup.ok.title"), t("tpb.pin.setup.ok.body"));
                onPinSet.run();
            });
            save.setOnFailed(e -> showError(t("tpb.pin.setup.fail.title"),
                    save.getException() == null ? "" : save.getException().getMessage()));
            start(save, "tpb-pin-setup");
        });
    }

    private void openTpbSignDialogWithPin(com.benjagest.ui.model.TpbAgreementEntry a,
                                            VBox parentSlot) {
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setTitle(t("tpb.sign.dialog.title"));
        dlg.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
        Node okBtn = dlg.getDialogPane().lookupButton(ButtonType.OK);
        okBtn.setDisable(true);

        Label intro = new Label(t("tpb.sign.dialog.intro"));
        intro.setWrapText(true);

        Label scope = new Label(t("tpb.field.scope") + " " + humanizeTpbScope(a));
        scope.setStyle("-fx-font-weight: bold;");

        Label legal = new Label(t("tpb.sign.dialog.legal"));
        legal.setWrapText(true);
        legal.getStyleClass().add("settings-hint");

        CheckBox accept = new CheckBox(t("tpb.sign.dialog.accept"));
        PasswordField pin = new PasswordField();
        pin.setPromptText(t("tpb.sign.dialog.pin_prompt"));

        Runnable refreshOk = () ->
                okBtn.setDisable(!accept.isSelected()
                        || pin.getText() == null || pin.getText().isBlank());
        accept.selectedProperty().addListener((o, ov, nv) -> refreshOk.run());
        pin.textProperty().addListener((o, ov, nv) -> refreshOk.run());

        VBox content = new VBox(10, intro, scope, legal, accept, pin);
        content.setPadding(new Insets(16));
        content.setPrefWidth(520);
        dlg.getDialogPane().setContent(content);

        dlg.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            String pinValue = pin.getText();
            Task<com.benjagest.ui.model.TpbAgreementEntry> task = new Task<>() {
                @Override
                protected com.benjagest.ui.model.TpbAgreementEntry call() throws Exception {
                    return altaApiClient.tpbSignWithPin(a.id(), pinValue);
                }
            };
            task.setOnSucceeded(e -> {
                showInfo(t("tpb.sign.ok.title"), t("tpb.sign.ok.body"));
                loadTpbPendingBanner(parentSlot);
            });
            task.setOnFailed(e -> showError(t("tpb.sign.fail.title"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "tpb-sign-pin");
        });
    }

    private void loadPendingInvitationsBanner(VBox slot) {
        dashboardInvitationsSlot = slot;
        Task<java.util.List<com.benjagest.ui.model.AdvisoryInvitationEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.AdvisoryInvitationEntry> call() throws Exception {
                return invitationsApi.listPending();
            }
        };
        task.setOnSucceeded(ev -> {
            slot.getChildren().clear();
            var list = task.getValue();
            if (list == null || list.isEmpty()) return;
            for (var inv : list) {
                slot.getChildren().add(buildInvitationCard(inv, slot));
                // Mantener el set sincronizado para no notificar invitaciones
                // que el usuario YA está viendo en pantalla.
                if (inv.id() != null) seenInvitationIds.add(inv.id());
            }
            invitationsBootstrapped = true;
        });
        task.setOnFailed(ev -> { /* silencioso: backend caído no debe romper el dashboard */ });
        start(task, "advisory-pending-invitations");
    }

    private Node buildInvitationCard(com.benjagest.ui.model.AdvisoryInvitationEntry inv,
                                       VBox parentSlot) {
        Label icon = new Label("📩"); // 📩
        icon.setStyle("-fx-font-size: 28;");
        String fromHint = inv.invitedCompanyName() == null
                ? t("advisory.invitation.banner.from_generic")
                : t("advisory.invitation.banner.from") + " " + inv.invitedCompanyName();
        Label title = new Label(t("advisory.invitation.banner.title"));
        title.getStyleClass().add("section-title");
        Label hint = new Label(fromHint + "\n" + t("advisory.invitation.banner.body"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        Button accept = new Button(t("advisory.invitation.banner.accept"));
        accept.getStyleClass().add("button-primary");
        accept.setOnAction(ev -> acceptInvitationFromBanner(inv, parentSlot));
        Button reject = new Button(t("advisory.invitation.banner.reject"));
        reject.getStyleClass().add("button-danger-outline");
        reject.setOnAction(ev -> rejectInvitationFromBanner(inv, parentSlot));

        HBox actions = new HBox(8, accept, reject);
        VBox copy = new VBox(6, title, hint, actions);
        HBox card = new HBox(16, icon, copy);
        card.setAlignment(Pos.CENTER_LEFT);
        card.setPadding(new Insets(16));
        card.setStyle(
                "-fx-background-color: #fff8e1;"
              + " -fx-background-radius: 10;"
              + " -fx-border-color: #f4b400;"
              + " -fx-border-width: 1.5;"
              + " -fx-border-radius: 10;"
        );
        HBox.setHgrow(copy, Priority.ALWAYS);
        return card;
    }

    private void acceptInvitationFromBanner(com.benjagest.ui.model.AdvisoryInvitationEntry inv,
                                              VBox parentSlot) {
        Task<com.benjagest.ui.model.AdvisoryInvitationEntry> task = new Task<>() {
            @Override
            protected com.benjagest.ui.model.AdvisoryInvitationEntry call() throws Exception {
                return invitationsApi.accept(inv.token());
            }
        };
        task.setOnSucceeded(e -> {
            showInfo(t("advisory.invitation.accept.ok.title"),
                    t("advisory.invitation.accept.ok.body"));
            // Refresco local inmediato: banner del Home (que mostrará
            // que ya no hay PENDING) + tick de polling (que recargará
            // pestaña "Mi asesoría" si está visible). El polling de la
            // asesoría se enterará en ≤5s por su propio ciclo.
            loadPendingInvitationsBanner(parentSlot);
            pollPendingInvitations();
            // COMM-LINK 2026-06-11: el módulo Comunicación solo
            // aparece cuando hay vínculo. Tras aceptar la invitación
            // ya existe → forzamos refresh de módulos activos para
            // que el sidebar se redibuje con "Comunicación" incluido.
            refreshActiveModulesAndRender();
        });
        task.setOnFailed(e -> showError(t("advisory.invitation.accept.fail.title"),
                t("advisory.invitation.accept.fail.body")));
        start(task, "advisory-invitation-accept");
    }

    private void rejectInvitationFromBanner(com.benjagest.ui.model.AdvisoryInvitationEntry inv,
                                              VBox parentSlot) {
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                invitationsApi.reject(inv.token());
                return null;
            }
        };
        task.setOnSucceeded(e -> {
            showInfo(t("advisory.invitation.reject.ok.title"),
                    t("advisory.invitation.reject.ok.body"));
            loadPendingInvitationsBanner(parentSlot);
            pollPendingInvitations();
        });
        task.setOnFailed(e -> showError(t("advisory.invitation.reject.fail.title"),
                t("advisory.invitation.reject.fail.body")));
        start(task, "advisory-invitation-reject");
    }

    private VBox dashboard(DashboardData data) {
        VBox content = content();

        Label eyebrow = new Label(t(appMode.eyebrowKey()));
        eyebrow.getStyleClass().add("eyebrow");
        Label title = new Label(session.companyName());
        title.getStyleClass().add("dashboard-title");
        Label body = new Label(t(appMode.descriptionKey()) + " " + t("operationalSummary") + " " + LocalDate.now().format(DISPLAY_DATE));
        body.getStyleClass().add("hero-body");
        Label user = new Label(t("sessionOf") + " " + session.employeeName() + " - " + t(appMode.labelKey()) + " - " + session.role());
        user.getStyleClass().add("dashboard-context");

        TilePane metrics = new TilePane();
        metrics.setHgap(12);
        metrics.setVgap(12);
        metrics.setPrefTileWidth(218);
        metrics.setPrefTileHeight(132);
        // DASH-E1 - el ejercicio va EN EL SUBTITULO de las cuatro tarjetas que
        // ahora son del ano en curso. Sin el, "Facturado 12.400 EUR" no dice de
        // que periodo habla y era justo la razon de que no cuadrase con nada.
        // data.periodYear() puede llegar "0" si el backend es viejo (el parser
        // devuelve "0" cuando falta el campo): en ese caso el subtitulo se
        // queda como antes, sin ano inventado.
        String yr = data.periodYear();
        boolean hasYear = yr != null && !yr.isBlank() && !"0".equals(yr);
        java.util.function.BinaryOperator<String> per =
                (base, year) -> hasYear ? base + " " + year : base;
        metrics.getChildren().addAll(
                metric(t("billed"), money(data.billed()), per.apply(t("totalIssued"), yr), "fas-euro-sign", "metric-green"),
                metric(t("pendingCollection"), money(data.pending()), t("uncollectedAmount"), "fas-hourglass-half", "metric-amber"),
                metric(t("registeredExpenses"), money(data.expenses()), per.apply(t("purchasesSuppliers"), yr), "fas-receipt", "metric-blue"),
                metric(t("payrollCost"), money(data.payrollNet()), per.apply(t("monthlyNet"), yr), "fas-money-check", "metric-rose"),
                metric(t("customers"), data.customers(), t("activeCompanies"), "fas-users", "module-teal"),
                metric(t("invoices"), data.invoices(), per.apply(t("issuedDocuments"), yr), "fas-file-invoice-dollar", "module-blue"),
                metric(t("employees"), data.employees(), t("operationalTeam"), "fas-hard-hat", "module-violet"),
                metric(t("openAlerts"), data.openAlerts(), t("pendingReview"), "fas-bell", "module-red")
        );

        TilePane launchers = new TilePane();
        launchers.getStyleClass().add("quick-actions");
        launchers.setHgap(12);
        launchers.setVgap(12);
        launchers.setPrefTileWidth(104);
        launchers.setPrefTileHeight(96);
        for (ModuleLink link : activeModules()) {
            launchers.getChildren().add(actionTile(moduleTitle(link.id()), link.icon(), () -> showModule(link.id())));
        }

        VBox heroCopy = new VBox(8, eyebrow, title, body, user);
        heroCopy.getStyleClass().add("hero-copy");
        Button customizeBtn = new Button(t("home.customize"));
        customizeBtn.setGraphic(icon("fas-cog"));
        customizeBtn.setOnAction(e -> showHomeCustomizeDialog());
        Region heroSpacer = new Region();
        HBox.setHgrow(heroSpacer, Priority.ALWAYS);
        HBox hero = new HBox(24, heroCopy, heroSpacer, customizeBtn);
        hero.getStyleClass().add("hero-panel");
        HBox.setHgrow(heroCopy, Priority.ALWAYS);

        TilePane activity = new TilePane();
        activity.getStyleClass().add("activity-row");
        activity.setHgap(14);
        activity.setVgap(14);
        activity.setPrefTileWidth(300);
        activity.getChildren().addAll(
                activityPanel(t("latestInvoices"), "fas-file-invoice-dollar", data.latestInvoices()),
                activityPanel(t("alerts"), "fas-bell", data.alerts()),
                activityPanel(t("agenda"), "fas-calendar-alt", data.calendar())
        );

        content.getChildren().add(hero);

        // Banner de invitaciones pendientes — solo se carga si el
        // usuario es CLIENT (las asesorías no reciben invitaciones de
        // otras asesorías).
        if (appMode != AppMode.ADVISORY) {
            VBox invBannerSlot = new VBox();
            content.getChildren().add(invBannerSlot);
            loadPendingInvitationsBanner(invBannerSlot);
            // TPB-1: si la asesoría ha propuesto un acuerdo de
            // facturación por tercero y está pendiente de firma, banner
            // amarillo prominente en home (solo modo empresario y solo
            // si hay asesoría vinculada).
            VBox tpbBannerSlot = new VBox();
            content.getChildren().add(tpbBannerSlot);
            loadTpbPendingBanner(tpbBannerSlot);
            // TPB-3: si la asesoría ha emitido facturas que esperan tu
            // aprobación, banner naranja prominente con botón para
            // revisarlas todas y aprobar/rechazar una a una.
            VBox tpbInvoicesSlot = new VBox();
            content.getChildren().add(tpbInvoicesSlot);
            loadTpbPendingInvoicesBanner(tpbInvoicesSlot);
        } else {
            // CAL-FISCAL — Solo ASESORÍA: las declaraciones son cosa suya, no del
            // empresario (decisión Benjamin 2026-06-26, coherente con ocultarle el
            // módulo Modelos AEAT).
            VBox taxCalendarSlot = new VBox();
            content.getChildren().add(taxCalendarSlot);
            loadTaxCalendarBanner(taxCalendarSlot);
            com.benjagest.ui.support.RefreshBus.subscribe(
                    com.benjagest.ui.support.RefreshBus.TOPIC_AEAT_MODELS,
                    () -> loadTaxCalendarBanner(taxCalendarSlot), taxCalendarSlot);
        }

        // REFLEJO-5/6 — banner "por validar" (asientos + facturas recibidas) en
        // los DOS modos (empresario y asesoría). Surfacea en la home lo que antes
        // solo se veía entrando a la vista Avisos.
        VBox validationSlot = new VBox();
        content.getChildren().add(validationSlot);
        loadValidationBanner(validationSlot);

        // DASH-CUSTOM — secciones del inicio que el usuario puede ocultar/mostrar
        // (preferencia local por usuario). Los banners ya se auto-ocultan vacíos.
        java.util.Set<String> hidden = hiddenHomeSections();
        if (!hidden.contains("kpis")) {
            content.getChildren().addAll(
                    label(t("mainIndicators"), "section-title"),
                    metrics);
        }
        // PANORAMA-ASESORIA — bloque KPIs cartera solo en modo asesoría.
        if (appMode == AppMode.ADVISORY && !hidden.contains("panorama")) {
            content.getChildren().addAll(
                    sectionHeader(t("panorama.title"), t("panorama.subtitle")),
                    buildPortfolioBlock());
        }
        if (!hidden.contains("quick")) {
            content.getChildren().addAll(
                    sectionHeader(t("quickAccess"), t("quickAccessDetail")),
                    launchers);
        }
        if (!hidden.contains("activity")) {
            content.getChildren().addAll(
                    sectionHeader(t("recentActivity"), t("recentActivityDetail")),
                    activity);
        }
        return content;
    }

    /** DASH-CUSTOM — secciones del inicio ocultas para el usuario actual (prefs locales). */
    private java.util.Set<String> hiddenHomeSections() {
        java.util.Set<String> s = new java.util.HashSet<>();
        try {
            java.util.prefs.Preferences p = java.util.prefs.Preferences.userRoot().node("benjagest/home");
            String uid = AuthSession.get() == null ? "x" : AuthSession.get().userId();
            for (String x : p.get("hidden." + uid, "").split(",")) {
                if (!x.isBlank()) s.add(x.trim());
            }
        } catch (Exception ignored) { }
        return s;
    }

    private void saveHiddenHomeSections(java.util.Set<String> hidden) {
        try {
            java.util.prefs.Preferences p = java.util.prefs.Preferences.userRoot().node("benjagest/home");
            String uid = AuthSession.get() == null ? "x" : AuthSession.get().userId();
            p.put("hidden." + uid, String.join(",", hidden));
        } catch (Exception ignored) { }
    }

    /** Diálogo "Personalizar inicio": casillas para mostrar/ocultar secciones. */
    private void showHomeCustomizeDialog() {
        java.util.Set<String> hidden = hiddenHomeSections();
        CheckBox kpis = new CheckBox(t("mainIndicators"));
        kpis.setSelected(!hidden.contains("kpis"));
        CheckBox quick = new CheckBox(t("quickAccess"));
        quick.setSelected(!hidden.contains("quick"));
        CheckBox activity = new CheckBox(t("recentActivity"));
        activity.setSelected(!hidden.contains("activity"));
        CheckBox panorama = new CheckBox(t("panorama.title"));
        panorama.setSelected(!hidden.contains("panorama"));
        panorama.setManaged(appMode == AppMode.ADVISORY);
        panorama.setVisible(appMode == AppMode.ADVISORY);

        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(t("home.customize"));
        dialog.setHeaderText(t("home.customize.hint"));
        VBox box = new VBox(8, kpis, quick, activity, panorama);
        box.setPadding(new Insets(10));
        dialog.getDialogPane().setContent(box);
        ButtonType saveType = new ButtonType(t("settings.session.save"),
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveType, ButtonType.CANCEL);
        Button sb = (Button) dialog.getDialogPane().lookupButton(saveType);
        sb.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            java.util.Set<String> h = new java.util.HashSet<>();
            if (!kpis.isSelected()) h.add("kpis");
            if (!quick.isSelected()) h.add("quick");
            if (!activity.isSelected()) h.add("activity");
            if (appMode == AppMode.ADVISORY && !panorama.isSelected()) h.add("panorama");
            saveHiddenHomeSections(h);
            showDashboard(); // refrescar el inicio con la nueva configuración
        });
        dialog.showAndWait();
    }

    /**
     * CARTERA-FILTRO (2026-11-22) — el bloque "Mi cartera" con sus dos
     * selectores ENCIMA de los indicadores (patron Slice 3V: los controles
     * arriba, nunca debajo de lo que filtran).
     *
     * <p>Peticion de Benjamin: el bloque sumaba siempre el mes en curso de TODA
     * la cartera y no habia forma de mirar un cliente suelto.
     *
     * <p>Los selectores se construyen UNA vez y viven fuera del hueco que se
     * repinta, porque {@code loadPortfolioFinancials} lo vacia entero en cada
     * carga: si estuvieran dentro, cambiar el periodo borraria el propio combo
     * que acabas de tocar.
     */
    private javafx.scene.Node buildPortfolioBlock() {
        VBox slot = new VBox();

        // --- cliente ---
        ComboBox<PortfolioClientChoice> clientCombo = new ComboBox<>();
        clientCombo.getStyleClass().add("form-input");
        clientCombo.setPrefWidth(280);
        PortfolioClientChoice todos = new PortfolioClientChoice(null, t("panorama.filter.all"));
        clientCombo.getItems().add(todos);
        clientCombo.setValue(todos);
        clientCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(PortfolioClientChoice c) {
                return c == null ? "" : c.label();
            }
            @Override public PortfolioClientChoice fromString(String s) { return null; }
        });

        // --- periodo ---
        ComboBox<String> periodCombo = new ComboBox<>();
        periodCombo.getStyleClass().add("form-input");
        periodCombo.setPrefWidth(200);
        periodCombo.getItems().addAll("CURRENT_MONTH", "PREVIOUS_MONTH",
                "CURRENT_QUARTER", "PREVIOUS_QUARTER", "CURRENT_YEAR", "PREVIOUS_YEAR");
        periodCombo.setValue("CURRENT_MONTH");
        periodCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String code) {
                return code == null ? "" : t("panorama.period." + code);
            }
            @Override public String fromString(String s) { return null; }
        });

        Runnable reload = () -> {
            PortfolioClientChoice c = clientCombo.getValue();
            loadPortfolioFinancials(slot, c == null ? null : c.id(), periodCombo.getValue());
        };
        clientCombo.setOnAction(ev -> reload.run());
        periodCombo.setOnAction(ev -> reload.run());

        HBox filters = new HBox(10,
                label(t("panorama.filter.client"), "form-label"), clientCombo,
                label(t("panorama.filter.period"), "form-label"), periodCombo);
        filters.setAlignment(Pos.CENTER_LEFT);

        // Auto-refresh: validar o cobrar una factura cambia estos numeros, y el
        // usuario no tiene que pulsar nada para verlo (regla del proyecto).
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_SALES, reload, slot);

        loadPortfolioClients(clientCombo);
        reload.run();
        return new VBox(10, filters, slot);
    }

    /** Una opcion del selector de cliente; {@code id} null = toda la cartera. */
    private record PortfolioClientChoice(String id, String label) {}

    /**
     * Rellena el selector con las empresas gestionadas. Si falla, el combo se
     * queda solo con "Todos los clientes": se pierde el filtro, no el bloque.
     */
    private void loadPortfolioClients(ComboBox<PortfolioClientChoice> combo) {
        Task<java.util.List<com.benjagest.ui.model.ManagedClientEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.ManagedClientEntry> call()
                    throws Exception {
                return altaApiClient.listManagedClients();
            }
        };
        task.setOnSucceeded(ev -> {
            for (var c : task.getValue()) {
                String name = (c.tradeName() == null || c.tradeName().isBlank())
                        ? c.legalName() : c.tradeName();
                combo.getItems().add(new PortfolioClientChoice(c.id(), name));
            }
        });
        start(task, "portfolio-clients");
    }

    /** PANORAMA-ASESORIA — Carga KPIs cartera y los pinta como tiles. */
    private void loadPortfolioFinancials(VBox slot, String companyId, String period) {
        slot.getChildren().clear();
        Label loading = new Label(t("panorama.loading"));
        loading.getStyleClass().add("settings-hint");
        slot.getChildren().add(loading);
        Task<com.benjagest.ui.model.PortfolioFinancialsEntry> task = new Task<>() {
            @Override
            protected com.benjagest.ui.model.PortfolioFinancialsEntry call() throws Exception {
                return altaApiClient.getPortfolioFinancials(companyId, period);
            }
        };
        task.setOnSucceeded(ev -> {
            slot.getChildren().clear();
            var p = task.getValue();
            TilePane tiles = new TilePane();
            tiles.setHgap(12);
            tiles.setVgap(12);
            tiles.setPrefTileWidth(218);
            tiles.setPrefTileHeight(110);
            tiles.getChildren().addAll(
                    metric(t("panorama.billed"), money(String.valueOf(p.billed())),
                            t("panorama.billed.sub"), "fas-euro-sign", "metric-green"),
                    metric(t("panorama.pending"), money(String.valueOf(p.pendingPayment())),
                            t("panorama.pending.sub"), "fas-hourglass-half", "metric-amber"),
                    metric(t("panorama.overdue"), String.valueOf(p.overdueInvoices()),
                            t("panorama.overdue.sub"), "fas-exclamation-triangle", "module-red"),
                    metric(t("panorama.active_clients"), String.valueOf(p.activeClients()),
                            t("panorama.active_clients.sub"), "fas-users", "module-teal"),
                    metric(t("panorama.tpb_pending"), String.valueOf(p.pendingTpbApprovals()),
                            t("panorama.tpb_pending.sub"), "fas-file-signature", "module-violet")
            );
            slot.getChildren().add(tiles);
        });
        task.setOnFailed(ev -> {
            slot.getChildren().clear();
            Label err = new Label(t("panorama.fail"));
            err.getStyleClass().add("settings-hint");
            err.setStyle("-fx-text-fill: #b91c1c;");
            slot.getChildren().add(err);
        });
        start(task, "portfolio-financials");
    }

    // ---- Router (UIR-4): adaptadores del shell para las pantallas extraídas ----
    @Override public void navigateTo(String module) { showModule(module); }

    /**
     * PAGO-2 — Navegación con intención. Hoy la entiende Compras
     * ({@code purchases:PENDING|PAID} → filtro de estado de pago) y
     * Facturación ({@code billing:PENDING|...} → filtro de cobro); "ALL" solo
     * abre la lista en todos los años, sin filtrar por cobro o pago. Se guarda
     * en el campo "pending*" que la pantalla lee y limpia al construirse.
     */
    @Override public void navigateTo(String module, String intent) {
        if ("purchases".equals(module)) {
            pendingPurchasesPaidFilter = intent;
        } else if ("billing".equals(module)) {
            pendingBillingPaymentFilter = intent;
        }
        showModule(module);
    }
    @Override public void setCenter(Node node) { setCenterAnimated(node); }
    @Override public void runTask(Task<?> task, String name) { start(task, name); }
    @Override public String currentModule() { return currentModule; }

    private void showModule(String module) {
        recordNav(() -> showModule(module));
        currentModule = module;
        select(module);
        // EMP-SCOPED-UI — Defensa solo aplicable a items que SIEMPRE
        // están vetados al empleado (team, settings, configuration,
        // recurringAdvisory). El resto pasa al despachador normal;
        // si el backend devuelve 403, ya está humanizado. Bloquear
        // todo desde aquí rompía la navegación incluso del OWNER si
        // el scope tardaba en cargar o el endpoint fallaba.
        if (isSidebarBlockedItem(module)) {
            setCenterAnimated(scroll(buildNoAccessPanel(module)));
            return;
        }
        if ("myCompany".equals(module)) {
            // Slice 3G-2 — Entra a la propia gestión de la asesoría
            // como si fuese un cliente vinculado más. Reusa todo el
            // flujo de cliente vinculado (Diario, Mayor, Recurrentes,
            // Modelos AEAT, Empleados, etc.) sin duplicar pantallas.
            goToMyCompany();
            return;
        }
        if ("billing".equals(module)) {
            showBilling();
            return;
        }
        if ("settings".equals(module)) {
            // Configuracion tampoco pasa por /api/modules: tiene 3 pestanas
            // (Empresa / Email / Modulos) sobre /api/settings/*.
            showSettings();
            return;
        }
        if ("time-clock".equals(module)) {
            // C4 (RD 8/2019): modulo de fichaje tiene su propia pantalla
            // — no usa el moduleView genérico porque tiene flujo distinto
            // (botón grande "Fichar entrada/salida" + listado últimos).
            showTimeClock();
            return;
        }
        if ("purchases".equals(module)) {
            // C3: módulo Compras con extractor PDF de facturas. La vista
            // genérica de módulo se enriquece con un botón "Importar PDF"
            // que abre un FileChooser y muestra los campos detectados.
            showPurchasesWithImport();
            return;
        }
        if ("tax".equals(module)) {
            // ALTA-6: módulo Modelos AEAT con tabla de declaraciones,
            // editores específicos por modelo (303 IVA, 130 IRPF) y
            // calendario fiscal del año seleccionado.
            showTaxModels();
            return;
        }
        if ("advisory".equals(module)) {
            // ALTA-3: módulo asesoría — listado de clientes gestionados
            // con switch de tenant al hacer doble-click.
            showAdvisoryClients();
            return;
        }
        if ("labor".equals(module)) {
            // Entrar desde el menú abre en la 1ª categoría (Personal → Empleados).
            laborCatIndex = 0;
            laborSubIndex = 0;
            showLaborModule();
            return;
        }
        if ("accounting".equals(module)) {
            // Módulo Contabilidad (ACC-LEARN-UI + ACC-UI-DIARIO):
            // tabs Por validar / Diario / Asientos manuales / Reglas
            // aprendidas / Recurrentes. Delegado a AccountingScreen
            // para no engrosar más este archivo.
            showAccountingModule();
            return;
        }
        if ("self-employed".equals(module)) {
            showRetaModule();
            return;
        }
        if ("notifications".equals(module)) {
            showDehuModule();
            return;
        }
        if ("team".equals(module)) {
            // Slice 5C — Módulo EQUIPO / Reparto de clientes:
            // 3 tabs (Empleados, Asignaciones, Delegaciones).
            // Solo OWNER de asesoría puede gestionar (control real
            // en backend ClientAssignmentService).
            showTeamModule();
            return;
        }
        if ("comm".equals(module)) {
            // 2026-06-11 — Comunicación asesoría ↔ cliente. Mismo
            // módulo en empresario y asesor: selector arriba + tabs
            // Mensajes/Documentos.
            showCommModule();
            return;
        }
        // NOTA (2026-06-10 tarde): los dispatchers de "employee-portal",
        // "profile" y "shifts" se retiraron tras la prueba de Benjamin.
        // - employee-portal → futura app móvil/tablet.
        // - profile         → consolidado en Configuración → Sesión.
        // - shifts          → sub-pestaña dentro de Labor (PORT-2 fase
        //                      UI).
        // El código showEmployeePortal/showProfileModule/showShifts queda
        // en el archivo por si se necesita reactivar, pero NO se llama.
        Task<ModuleData> task = new Task<>() {
            @Override
            protected ModuleData call() throws Exception {
                return apiClient.module(module, appMode.apiValue());
            }
        };
        task.setOnSucceeded(event -> setCenterAnimated(scroll(moduleView(task.getValue()))));
        task.setOnFailed(event -> setCenterAnimated(scroll(errorPanel(t("moduleLoadFailed") + " " + moduleTitle(module)))));
        start(task, "module-load-" + module);
    }

    private VBox moduleView(ModuleData data) {
        if ("calendar".equals(data.module())) {
            return calendarView(data);
        }

        VBox content = content();

        Label title = new Label(moduleTitle(data.module()));
        title.getStyleClass().add("module-detail-title");
        Label count = new Label(data.records().size() + t("module.records_count_suffix"));
        count.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, count);

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        StackPane moduleIcon = iconBubble(moduleIcon(data.module()), "module-title-icon");

        TableView<ModuleRow> table = table(data);
        VBox.setVgrow(table, Priority.ALWAYS);

        Button create = new Button(t("new"));
        create.setGraphic(icon("fas-plus"));
        create.setOnAction(event -> showFormDialog(data.module(), null));

        Button edit = new Button(t("edit"));
        edit.setGraphic(icon("fas-user-edit"));
        edit.setOnAction(event -> editSelected(data.module(), table.getSelectionModel().getSelectedItem()));

        HBox header = new HBox(16, titleBox, moduleIcon, spacer, edit, create);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        content.getChildren().addAll(header, moduleInsights(data), table);
        return content;
    }

    private TableView<ModuleRow> table(ModuleData data) {
        TableView<ModuleRow> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setItems(FXCollections.observableArrayList(data.records()));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        if (data.records().isEmpty()) {
            table.setPlaceholder(new Label(t("noRecords")));
            return table;
        }
        for (String field : data.records().getFirst().fields().keySet()) {
            TableColumn<ModuleRow, String> column = new TableColumn<>(columnTitle(field));
            column.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().fields().getOrDefault(field, "")));
            table.getColumns().add(column);
        }
        table.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) {
                editSelected(data.module(), table.getSelectionModel().getSelectedItem());
            }
        });
        return table;
    }

    private HBox moduleInsights(ModuleData data) {
        HBox insights = new HBox(14);
        insights.getStyleClass().add("module-insights");
        insights.getChildren().addAll(moduleSummaryPanel(data), barPanel(data), piePanel(data));
        return insights;
    }

    private VBox moduleSummaryPanel(ModuleData data) {
        String mainLabel = switch (data.module()) {
            case "customers" -> t("module.unit.active_customers");
            case "billing" -> t("module.unit.invoices");
            case "purchases" -> t("module.unit.expenses");
            case "labor" -> t("module.unit.work_logs");
            case "tax" -> t("module.unit.tax_models");
            case "settings" -> t("module.unit.users_employees");
            default -> t("module.unit.records");
        };

        VBox panel = new VBox(12,
                new HBox(10, iconBubble(moduleIcon(data.module()), "panel-icon"), label(t("module.section.summary"), "card-title")),
                label(String.valueOf(data.records().size()), "module-big-number"),
                label(mainLabel, "metric-detail"),
                new Separator(),
                label(summaryLine(data), "module-summary-line")
        );
        panel.getStyleClass().add("insight-panel");
        HBox.setHgrow(panel, Priority.ALWAYS);
        return panel;
    }

    private VBox barPanel(ModuleData data) {
        BarChart<String, Number> chart = barChart(data);
        VBox panel = new VBox(10, label(barTitle(data.module()), "card-title"), chart);
        panel.getStyleClass().add("insight-panel");
        HBox.setHgrow(panel, Priority.ALWAYS);
        return panel;
    }

    private VBox piePanel(ModuleData data) {
        PieChart chart = pieChart(data);
        VBox panel = new VBox(10, label(pieTitle(data.module()), "card-title"), chart);
        panel.getStyleClass().add("insight-panel");
        HBox.setHgrow(panel, Priority.ALWAYS);
        return panel;
    }

    private BarChart<String, Number> barChart(ModuleData data) {
        CategoryAxis xAxis = new CategoryAxis();
        NumberAxis yAxis = new NumberAxis();
        BarChart<String, Number> chart = new BarChart<>(xAxis, yAxis);
        chart.setLegendVisible(false);
        chart.setAnimated(true);
        chart.setHorizontalGridLinesVisible(false);
        chart.setVerticalGridLinesVisible(false);
        chart.getStyleClass().add("mini-chart");

        XYChart.Series<String, Number> series = new XYChart.Series<>();
        groupedCounts(data, barField(data.module())).entrySet().stream().limit(6)
                .forEach(entry -> series.getData().add(new XYChart.Data<>(entry.getKey(), entry.getValue())));
        chart.getData().add(series);
        return chart;
    }

    private PieChart pieChart(ModuleData data) {
        PieChart chart = new PieChart();
        chart.setLegendVisible(false);
        chart.setLabelsVisible(false);
        chart.setClockwise(true);
        chart.setAnimated(true);
        chart.getStyleClass().add("mini-pie");
        groupedCounts(data, pieField(data.module())).entrySet().stream().limit(6)
                .forEach(entry -> chart.getData().add(new PieChart.Data(entry.getKey(), entry.getValue())));
        return chart;
    }

    private Map<String, Integer> groupedCounts(ModuleData data, String field) {
        Map<String, Integer> counts = new TreeMap<>();
        for (ModuleRow row : data.records()) {
            String value = row.fields().getOrDefault(field, "").trim();
            if (value.isBlank()) {
                value = t("module.summary.no_field");
            }
            counts.merge(value, 1, Integer::sum);
        }
        if (counts.isEmpty()) {
            counts.put(t("module.empty.no_data"), 0);
        }
        return counts;
    }

    private String barField(String module) {
        return switch (module) {
            case "billing", "purchases", "labor" -> "fecha";
            case "tax" -> "periodo";
            case "settings" -> "tipo";
            default -> "nif";
        };
    }

    private String pieField(String module) {
        return switch (module) {
            case "billing" -> "cobro";
            case "purchases" -> "pago";
            case "labor", "tax" -> "estado";
            case "settings" -> "acceso";
            default -> "contacto";
        };
    }

    private String barTitle(String module) {
        return switch (module) {
            case "billing", "purchases", "labor" -> t("module.section.activity_by_date");
            case "tax" -> t("module.section.models_by_period");
            case "settings" -> t("module.section.team_by_type");
            default -> t("module.section.main_distribution");
        };
    }

    private String pieTitle(String module) {
        return switch (module) {
            case "billing" -> t("module.section.collection_status");
            case "purchases" -> t("module.section.payment_status");
            case "labor", "tax" -> t("module.section.status");
            case "settings" -> t("module.section.pin_access");
            default -> t("module.section.contacts");
        };
    }

    private String summaryLine(ModuleData data) {
        if (data.records().isEmpty()) {
            return t("module.empty.no_data_loaded");
        }
        ModuleRow first = data.records().getFirst();
        return first.fields().entrySet().stream()
                .limit(2)
                .map(entry -> entry.getKey() + ": " + entry.getValue())
                .reduce((left, right) -> left + " · " + right)
                .orElse(t("module.summary.ready_to_review"));
    }

    /** SM-1 - Instancia del modulo Calendario (vistas + agenda + dialogos). */
    private com.benjagest.ui.screens.CalendarScreen calendarScreen() {
        return new com.benjagest.ui.screens.CalendarScreen(
                apiClient, language, this::t, this,
                new com.benjagest.ui.screens.CalendarScreen.Host() {
                    @Override public void showFormDialog(String module, ModuleRow record) {
                        BenjagestUiApplication.this.showFormDialog(module, record);
                    }
                    @Override public void showFormDialog(String module, ModuleRow record, java.util.Map<String, String> defaults) {
                        BenjagestUiApplication.this.showFormDialog(module, record, defaults);
                    }
                    @Override public String moduleIcon(String module) {
                        return BenjagestUiApplication.this.moduleIcon(module);
                    }
                    @Override public String moduleTitle(String module) {
                        return BenjagestUiApplication.this.moduleTitle(module);
                    }
                });
    }

    private VBox calendarView(ModuleData data) {
        return calendarScreen().calendarView(data);
    }

    /** Locale activo para nombres de mes/dia (usado fuera del calendario, p.ej. ficha cliente). */
    private Locale activeLocale() {
        return language == Language.EN ? Locale.ENGLISH : Locale.forLanguageTag("es-ES");
    }

    /** Normaliza tildes/diacriticos a su letra base para matching tolerante. */
    private static String stripDiacritics(String s) {
        if (s == null) return null;
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
    }


    private void editSelected(String module, ModuleRow selected) {
        if (selected == null) {
            showError(t("selectRecord"), t("selectRecordDetail"));
            return;
        }
        // PORT-4 CLI — para clientes abrimos el editor extendido con
        // pestanas (datos / direccion / facturacion). Para el resto de
        // modulos sigue el form genérico como hasta ahora.
        if ("customers".equals(module)) {
            showCustomerDetailDialog(selected.id());
            return;
        }
        showFormDialog(module, selected);
    }

    private void showFormDialog(String module, ModuleRow record) {
        showFormDialog(module, record, Map.of());
    }

    private void showFormDialog(String module, ModuleRow record, Map<String, String> defaults) {
        boolean editing = record != null;
        Dialog<Map<String, String>> dialog = new Dialog<>();
        dialog.setTitle("BENJAGEST");
        dialog.setHeaderText(null);

        Map<String, TextField> fields = formFields(module);
        if (!editing) {
            defaults.forEach((key, value) -> set(fields, key, value));
        } else {
            fillForm(module, fields, record);
        }

        GridPane grid = new GridPane();
        grid.getStyleClass().add("form-grid");
        grid.setHgap(12);
        grid.setVgap(12);
        int row = 0;
        for (Map.Entry<String, TextField> entry : fields.entrySet()) {
            Label fieldLabel = new Label(labelFor(entry.getKey()));
            fieldLabel.getStyleClass().add("form-label");
            entry.getValue().getStyleClass().add("form-input");
            grid.addRow(row++, fieldLabel, entry.getValue());
        }

        Label title = label(editing ? t("editRecord") : t("newRecord"), "form-title");
        Label subtitle = label(moduleTitle(module) + (editing ? " · " + record.id().substring(0, 8) : ""), "form-subtitle");
        HBox header = new HBox(12, iconBubble(moduleIcon(module), "module-title-icon"), new VBox(3, title, subtitle));
        header.setAlignment(Pos.CENTER_LEFT);
        VBox content = new VBox(18, header, grid);
        content.getStyleClass().add("form-shell");
        installDialog(dialog, content);
        dialog.getDialogPane().getButtonTypes().addAll(
                new ButtonType(editing ? t("update") : t("save"), ButtonBar.ButtonData.OK_DONE),
                ButtonType.CANCEL
        );
        dialog.setResultConverter(button -> button.getButtonData() == ButtonBar.ButtonData.OK_DONE ? values(fields) : null);

        Optional<Map<String, String>> result = dialog.showAndWait();
        result.ifPresent(values -> {
            if (editing) {
                update(module, record.id(), values);
            } else {
                create(module, values);
            }
        });
    }

    private Map<String, TextField> formFields(String module) {
        Map<String, TextField> fields = new LinkedHashMap<>();
        switch (module) {
            case "customers" -> add(fields, "legalName", "Nombre fiscal", "taxIdentifier", "CIF/NIF", "contactName", "Contacto", "email", "Email", "phone", "Telefono");
            case "billing" -> add(fields, "title", "Concepto", "description", "Notas", "amount", "Total/Base", "vatPercent", "IVA %", "status", "DRAFT/VALIDATED", "category", "PENDING/PAID", "date", "Fecha YYYY-MM-DD");
            case "purchases" -> add(fields, "description", "Descripcion", "category", "Categoria", "status", "PENDING/PAID", "amount", "Total/Base", "vatPercent", "IVA %", "date", "Fecha YYYY-MM-DD");
            case "labor" -> add(fields, "description", "Trabajo", "minutes", "Minutos", "amount", "Importe", "status", "PENDING/PAID", "eventType", "IN/OUT/BREAK_START/BREAK_END", "date", "Fecha YYYY-MM-DD");
            case "tax" -> add(fields, "title", "Modelo 303/111", "status", "Estado", "amount", "Importe", "date", "Fecha YYYY-MM-DD");
            case "settings" -> add(fields, "legalName", "Empleado", "taxIdentifier", "DNI/NIE", "email", "Email", "phone", "Telefono", "category", "FULL_TIME/PART_TIME", "pin", "PIN", "minutes", "Minutos maximos");
            case "calendar" -> add(fields, "title", "Evento", "description", "Detalle", "category", "Tipo", "date", "Fecha YYYY-MM-DD");
            default -> add(fields, "title", "Titulo", "description", "Detalle", "category", "Prioridad");
        }
        return fields;
    }

    private void fillForm(String module, Map<String, TextField> fields, ModuleRow record) {
        Map<String, String> values = record.fields();
        switch (module) {
            case "customers" -> {
                set(fields, "legalName", values.get("nombre"));
                set(fields, "taxIdentifier", values.get("nif"));
                set(fields, "contactName", values.get("contacto"));
                set(fields, "email", values.get("email"));
                set(fields, "phone", values.get("telefono"));
            }
            case "billing" -> {
                set(fields, "title", values.get("factura"));
                set(fields, "amount", values.get("total"));
                set(fields, "status", values.get("estado"));
                set(fields, "category", values.get("cobro"));
                set(fields, "date", values.get("fecha"));
            }
            case "purchases" -> {
                set(fields, "description", values.get("factura"));
                set(fields, "category", values.get("categoria"));
                set(fields, "status", values.get("pago"));
                set(fields, "amount", values.get("total"));
                set(fields, "date", values.get("fecha"));
            }
            case "labor" -> {
                set(fields, "description", values.get("trabajo"));
                set(fields, "minutes", values.get("minutos"));
                set(fields, "status", values.get("estado"));
                set(fields, "date", values.get("fecha"));
            }
            case "tax" -> {
                set(fields, "title", values.get("modelo"));
                set(fields, "status", values.get("estado"));
                set(fields, "amount", values.get("importe"));
            }
            case "settings" -> {
                set(fields, "legalName", values.get("empleado"));
                set(fields, "email", values.get("email"));
                set(fields, "phone", values.get("telefono"));
                set(fields, "category", values.get("tipo"));
            }
            case "calendar" -> {
                set(fields, "title", values.get("evento"));
                set(fields, "description", values.get("detalle"));
                set(fields, "category", values.get("tipo"));
                set(fields, "date", values.get("fecha"));
            }
            default -> {
                set(fields, "title", values.get("aviso"));
                set(fields, "description", values.get("detalle"));
                set(fields, "category", values.get("prioridad"));
                set(fields, "status", values.get("estado"));
            }
        }
    }

    private void set(Map<String, TextField> fields, String key, String value) {
        TextField field = fields.get(key);
        if (field != null && value != null) {
            field.setText(value);
        }
    }

    private void create(String module, Map<String, String> fields) {
        Task<ModuleRow> task = new Task<>() {
            @Override
            protected ModuleRow call() throws Exception {
                return apiClient.create(module, fields);
            }
        };
        task.setOnSucceeded(event -> showModule(module));
        task.setOnFailed(event -> showError(t("saveFailed"), t("backendCheck")));
        start(task, "module-create-" + module);
    }

    private void update(String module, String id, Map<String, String> fields) {
        Task<ModuleRow> task = new Task<>() {
            @Override
            protected ModuleRow call() throws Exception {
                return apiClient.update(module, id, fields);
            }
        };
        task.setOnSucceeded(event -> showModule(module));
        task.setOnFailed(event -> showError(t("updateFailed"), t("backendCheck")));
        start(task, "module-update-" + module);
    }

    // ===================================================================
    //  Pantalla Compras con importador PDF (Slice C3)
    // ===================================================================

    private final com.benjagest.ui.service.PdfImportApiClient pdfImportApi =
            new com.benjagest.ui.service.PdfImportApiClient();

    private final com.benjagest.ui.service.CertificateApiClient certificateApi =
            new com.benjagest.ui.service.CertificateApiClient();

    private final com.benjagest.ui.service.PurchaseInvoiceApiClient purchasesApi =
            new com.benjagest.ui.service.PurchaseInvoiceApiClient();

    private final com.benjagest.ui.service.DueDateApiClient dueDateApi =
            new com.benjagest.ui.service.DueDateApiClient();

    private final com.benjagest.ui.service.AdvisoryInvitationApiClient invitationsApi =
            new com.benjagest.ui.service.AdvisoryInvitationApiClient();

    private TableView<com.benjagest.ui.model.AdvisoryInvitationEntry> advisoryInvitationsTable;

    // Modo cliente (asesoría operando sobre un cliente vinculado).
    // Cuando está activo, se muestra un banner amber permanente bajo el
    // header con botón de salida, y el sidebar limpia este estado al
    // navegar para evitar que el asesor se quede atrapado.
    private String actingClientName;
    /** Si venimos de "Abrir" en un aviso de cartera, el tipo de aviso a resolver:
     *  buildClientDetailView selecciona la pestaña que lo resuelve y lo limpia. */
    private String pendingClientBucketType;
    /**
     * Slice 3T — TRUE cuando la asesoría está actuando como un cliente
     * VINCULADO (factura desde BENJAGEST con VeriFactu). FALSE cuando
     * está en una shadow company (cliente sin vínculo donde solo se
     * lleva la contabilidad). Default TRUE para que en modo normal
     * (empresario propio) los recurrentes sigan el flujo legacy.
     * Lo setea {@link #switchToClient(ManagedClientEntry, boolean)} y
     * lo resetea {@link #exitClientMode()}.
     */
    private boolean actingForClientLinked = true;
    // NAV-CLIENT-BACK — referencia al cliente actualmente abierto en
    // modo "actuar como" + sus modulos visibles, para poder reconstruir
    // su pantalla (buildClientDetailView) cuando un editor que reemplaza
    // el centro (Nueva factura, etc.) quiere volver atras. Null cuando
    // no se esta en modo cliente.
    private com.benjagest.ui.model.ManagedClientEntry activeClientEntry;
    private List<String> activeClientModules = List.of("*");
    // GESTOR-CLOSE (2026-07-16) — el gestor-navegador abierto del cliente activo.
    // Lleva EN EL ALMACEN el certificado de ESE cliente, asi que al salir del
    // cliente (exitClientMode) hay que cerrarlo: ni deja la sesion del cliente
    // abierta ni el cert residente. volatile: lo escribe el hilo del Task que
    // lanza el gestor y lo lee/cierra el hilo de UI.
    private volatile Process gestorProcess;
    // Slugs de módulos ACTIVADOS para el cliente actual (no la visibilidad por
    // asignación, que para OWNER es "*"). Lo rellena el loader de la ficha.
    // Se usa para pestañas que solo deben aparecer si el módulo está activo
    // (p.ej. Trabajos/'shifts': solo clientes que lo gestionan), evitando el
    // "módulo no activo" al cargar la pestaña.
    private java.util.Set<String> activeClientModuleSlugs = java.util.Set.of();
    private VBox topContainer;

    // Live polling de invitaciones — evita tener que refrescar la pantalla.
    // El Timeline persiste durante toda la sesión, se arranca tras login
    // y se detiene en logout. Cada ciclo (cada 30s) compara con los IDs
    // ya vistos y notifica si hay nuevas.
    private javafx.animation.Timeline invitationsPoller;
    private final java.util.Set<String> seenInvitationIds = new java.util.HashSet<>();
    private boolean invitationsBootstrapped = false;
    private VBox dashboardInvitationsSlot;

    // Live polling de la cartera de clientes de la asesoría. Refresca
    // tanto vinculaciones nuevas (cliente acepta invitación) como
    // desvinculaciones (cliente desvincula desde su Configuración).
    private javafx.animation.Timeline advisoryClientsPoller;
    // Conjunto de "links activos": guarda los linkedCompanyId que
    // hemos visto vinculados. Cuando uno desaparece detectamos una
    // desvinculación; cuando aparece uno nuevo, detectamos vinculación.
    private final java.util.Set<String> seenLinkedCompanyIds = new java.util.HashSet<>();
    private boolean advisoryClientsBootstrapped = false;

    // Bandeja de notificaciones del asesor. El header (en modo ADVISORY)
    // muestra una campana con badge numérico; el poller refresca el
    // count cada 30s y actualiza la etiqueta del badge.
    private javafx.animation.Timeline advisoryNotificationsPoller;
    private javafx.scene.layout.StackPane advisoryNotificationsBell;
    private Label advisoryNotificationsBadge;
    private int advisoryNotificationsLastCount = 0;

    // Live polling de la bandeja DEHú. Persistente desde el primer
    // acceso al módulo; el tick comprueba `currentModule` y solo
    // refresca la vista si está activa. Las notificaciones DEHú
    // llegan desde el exterior (AEAT/SS) sin aviso, así que esta es
    // la pantalla "live" más obvia del módulo labor.

    // NOTIF-RT — cliente SSE: push del backend en lugar de sondeo. Vivo toda la sesión.
    private com.benjagest.ui.service.RealtimeClient realtimeClient;

    private TableView<com.benjagest.ui.model.PurchaseInvoiceEntry> purchaseInvoicesTable;
    private ComboBox<String> purchaseYearFilter;
    private ComboBox<String> purchaseQuarterFilter;
    private TextField purchaseSupplierFilter;
    /** PAGO-2 — Filtro de estado de pago (todos / PENDING / PAID). */
    private ComboBox<String> purchasePaidFilter;
    /**
     * PAGO-2 — "Intención" con la que se abre Compras: si viene informada, la
     * pantalla aterriza con ese estado de pago ya filtrado y la limpia. Mismo
     * patrón que {@code pendingBillingTab}.
     */
    private String pendingPurchasesPaidFilter;
    /** PAGO-2 — Ídem para Facturación: estado de cobro con el que aterrizar. */
    private String pendingBillingPaymentFilter;

    /** PAGO-2 — Etiqueta traducida del estado de pago de un gasto. */
    private String localizedPurchasePaid(String code) {
        if (code == null) return "";
        return switch (code) {
            case "PENDING" -> t("purchases.paid.filter.pending");
            case "PAID" -> t("purchases.paid.filter.paid");
            default -> code; // "(todos)" ya viene traducido
        };
    }
    // Caché para filtrar localmente sin re-pegar al backend en cada
    // cambio de combo (el endpoint solo soporta year+supplierNif).
    private java.util.List<com.benjagest.ui.model.PurchaseInvoiceEntry> purchaseInvoicesCache = java.util.List.of();
    // LIST-TOTALES — suma de los gastos que se ven en el listado.
    private com.benjagest.ui.support.ListTotalsBar purchaseTotals;

    private void showPurchasesWithImport() {
        setCenterAnimated(purchasesWithImportView());
    }

    /**
     * OPTYPE — diálogo de clasificación fiscal de un gasto. Por defecto los
     * gastos son INTERIOR, 100% de IVA deducible y gasto deducible en IRPF;
     * aquí se afinan las excepciones (IVA no deducible, intracom, bien de
     * inversión…) para que el 303 y el 130 no cuenten lo que no toca.
     */
    private void showPurchaseClassificationDialog(String purchaseId) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Clasificación fiscal del gasto");
        javafx.scene.control.ButtonType saveBt = new javafx.scene.control.ButtonType(
                "Guardar", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, javafx.scene.control.ButtonType.CANCEL);

        ComboBox<String> opType = new ComboBox<>();
        opType.getItems().addAll("INTERIOR", "INTRACOM", "IMPORT", "ISP");
        opType.getSelectionModel().selectFirst();
        TextField dedPct = new TextField("100");
        CheckBox invGood = new CheckBox("Es un bien de inversión (303 casillas 30/31)");
        // IRPF-DED: la deducibilidad en IRPF (130) ya NO se marca aquí a mano —
        // la lleva la CUENTA del gasto (subcuenta de vehículo = no deducible).
        // Conservamos el valor actual para no alterarlo al guardar la parte IVA.
        final boolean[] keepExpDed = {true};
        // DEDUC: % de IRPF deducible explícito de ESTA factura. Vacío =
        // hereda de la cuenta (comportamiento IRPF-DED de siempre).
        TextField irpfPct = new TextField("");
        irpfPct.setPromptText(t("purchases.classification.irpf_inherit"));
        CheckBox saveRule = new CheckBox(t("purchases.classification.save_rule"));
        // DEDUC: plantillas legales que precargan los dos %.
        ComboBox<String> template = new ComboBox<>();
        String tplNone = t("purchases.classification.template.none");
        String tplVehicle = t("purchases.classification.template.vehicle");
        String tplVehicleFull = t("purchases.classification.template.vehicle_exclusive");
        String tplEntertain = t("purchases.classification.template.entertainment");
        template.getItems().addAll(tplNone, tplVehicle, tplVehicleFull, tplEntertain);
        template.getSelectionModel().selectFirst();
        template.valueProperty().addListener((obs, old, val) -> {
            if (tplVehicle.equals(val)) { dedPct.setText("50"); irpfPct.setText("0"); }
            else if (tplVehicleFull.equals(val)) { dedPct.setText("100"); irpfPct.setText("100"); }
            else if (tplEntertain.equals(val)) { dedPct.setText("0"); irpfPct.setText("100"); }
        });

        javafx.concurrent.Task<String[]> load = new javafx.concurrent.Task<>() {
            @Override protected String[] call() throws Exception { return purchasesApi.getClassification(purchaseId); }
        };
        load.setOnSucceeded(ev -> {
            String[] c = load.getValue();
            if (c != null) {
                if (c[0] != null && !c[0].isBlank()) opType.getSelectionModel().select(c[0]);
                dedPct.setText(c[1]);
                keepExpDed[0] = "true".equals(c[2]);
                invGood.setSelected("true".equals(c[3]));
                if (c.length > 4 && c[4] != null) irpfPct.setText(c[4]);
            }
        });
        new Thread(load, "purchase-classification-load").start();

        Label hint = new Label("Tipo de operación a efectos de IVA y qué parte es deducible. "
                + "Ejemplo: una comida de negocios suele ser gasto deducible pero con IVA no deducible (0 %).");
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");
        Label irpfHint = new Label(t("purchases.classification.irpf_hint"));
        irpfHint.setWrapText(true); irpfHint.getStyleClass().add("settings-hint");
        GridPane g = new GridPane();
        g.setHgap(10); g.setVgap(10); g.setPadding(new javafx.geometry.Insets(12));
        g.add(hint, 0, 0, 2, 1);
        g.add(new Label(t("purchases.classification.template")), 0, 1); g.add(template, 1, 1);
        g.add(new Label("Tipo de operación"), 0, 2); g.add(opType, 1, 2);
        g.add(new Label("IVA deducible (%)"), 0, 3); g.add(dedPct, 1, 3);
        g.add(new Label(t("purchases.classification.irpf_pct")), 0, 4); g.add(irpfPct, 1, 4);
        g.add(invGood, 0, 5, 2, 1);
        g.add(saveRule, 0, 6, 2, 1);
        g.add(irpfHint, 0, 7, 2, 1);
        dialog.getDialogPane().setContent(g);
        dialog.initOwner(root.getScene().getWindow());

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            javafx.concurrent.Task<Void> save = new javafx.concurrent.Task<>() {
                @Override protected Void call() throws Exception {
                    purchasesApi.setClassification(purchaseId, opType.getValue(),
                            dedPct.getText().trim(), keepExpDed[0], invGood.isSelected(),
                            irpfPct.getText().trim(), saveRule.isSelected());
                    return null;
                }
            };
            save.setOnSucceeded(ev -> reloadPurchaseInvoices());
            save.setOnFailed(ev -> showError("Clasificación fiscal",
                    save.getException() == null ? "" : save.getException().getMessage()));
            new Thread(save, "purchase-classification-save").start();
        });
    }

    /**
     * DEDUC-2 — diálogo de gestión de las reglas de deducibilidad por
     * proveedor (% IVA / % IRPF que se precargan al crear gastos del NIF).
     * Se crean desde "Clasificación fiscal" (checkbox); aquí se ven y borran.
     */
    private void showDeductibilityRulesDialog() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t("purchases.deduc.rules"));
        dialog.getDialogPane().getButtonTypes().add(
                new ButtonType(t("dialog.close"), ButtonBar.ButtonData.CANCEL_CLOSE));

        TableView<String[]> table = new TableView<>();
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        TableColumn<String[], String> cNif = new TableColumn<>(t("purchases.deduc.col.nif"));
        cNif.setCellValueFactory(c -> new SimpleStringProperty(c.getValue()[1]));
        TableColumn<String[], String> cName = new TableColumn<>(t("purchases.deduc.col.supplier"));
        cName.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue()[2] == null || c.getValue()[2].isBlank() ? "—" : c.getValue()[2]));
        TableColumn<String[], String> cVat = new TableColumn<>(t("purchases.deduc.col.vat"));
        cVat.setCellValueFactory(c -> new SimpleStringProperty(c.getValue()[3] + " %"));
        TableColumn<String[], String> cIrpf = new TableColumn<>(t("purchases.deduc.col.irpf"));
        cIrpf.setCellValueFactory(c -> new SimpleStringProperty(c.getValue()[4] + " %"));
        table.getColumns().addAll(java.util.List.of(cNif, cName, cVat, cIrpf));

        Runnable reload = () -> new Thread(() -> {
            try {
                var rows = purchasesApi.listDeductibilityRules();
                javafx.application.Platform.runLater(() ->
                        table.getItems().setAll(rows));
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() ->
                        showError(t("purchases.deduc.rules"), ex.getMessage()));
            }
        }, "deduc-rules-load").start();

        Button deleteRuleBtn = new Button(t("common.delete"));
        deleteRuleBtn.setOnAction(ev -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            new Thread(() -> {
                try {
                    purchasesApi.deleteDeductibilityRule(sel[0]);
                    reload.run();
                } catch (Exception ex) {
                    javafx.application.Platform.runLater(() ->
                            showError(t("purchases.deduc.rules"), ex.getMessage()));
                }
            }, "deduc-rule-delete").start();
        });
        Label hint = new Label(t("purchases.deduc.rules_hint"));
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");

        VBox box = new VBox(10, hint, new HBox(10, deleteRuleBtn), table);
        VBox.setVgrow(table, Priority.ALWAYS);
        box.setPadding(new javafx.geometry.Insets(12));
        dialog.getDialogPane().setContent(box);
        dialog.getDialogPane().setPrefSize(720, 460);
        dialog.setResizable(true);
        dialog.initOwner(root.getScene().getWindow());
        reload.run();
        dialog.showAndWait();
    }

    /**
     * DEDUC-2 — exporta el libro registro de facturas RECIBIDAS del año a
     * CSV con las tres columnas AEAT (cuota soportada / cuota deducible IVA /
     * gasto deducible IRPF). Pide el año y dónde guardarlo.
     */
    private void exportLibroRecibidasCsv() {
        TextInputDialog yearDlg = new TextInputDialog(
                String.valueOf(java.time.LocalDate.now().getYear()));
        yearDlg.setTitle(t("purchases.deduc.libro"));
        yearDlg.setHeaderText(null);
        yearDlg.setContentText(t("purchases.deduc.libro_year"));
        yearDlg.initOwner(root.getScene().getWindow());
        var res = yearDlg.showAndWait();
        if (res.isEmpty()) return;
        int year;
        try { year = Integer.parseInt(res.get().trim()); }
        catch (NumberFormatException ex) { return; }

        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setInitialFileName("libro-recibidas-" + year + ".csv");
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("CSV", "*.csv"));
        java.io.File file = chooser.showSaveDialog(root.getScene().getWindow());
        if (file == null) return;
        new Thread(() -> {
            try {
                String csv = purchasesApi.getLibroRecibidasCsv(year);
                // BOM UTF-8 para que Excel ES abra las tildes bien.
                java.nio.file.Files.write(file.toPath(),
                        ("﻿" + csv).getBytes(java.nio.charset.StandardCharsets.UTF_8));
                javafx.application.Platform.runLater(() -> {
                    Alert ok = new Alert(Alert.AlertType.INFORMATION,
                            t("purchases.deduc.libro_done") + "\n" + file.getAbsolutePath(),
                            ButtonType.OK);
                    ok.initOwner(root.getScene().getWindow());
                    ok.showAndWait();
                });
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() ->
                        showError(t("purchases.deduc.libro"), ex.getMessage()));
            }
        }, "deduc-libro-export").start();
    }

    /**
     * IRPF-DED — "Crear regla" desde un gasto: manda TODAS las facturas del
     * proveedor a la cuenta elegida (reclasifica este asiento + aprende la
     * regla proveedor→cuenta). Si es una subcuenta de vehículo, dejan de ser
     * deducibles en IRPF. Una factura concreta se rescata luego a la genérica.
     */
    private void showCreateExpenseRuleDialog(String purchaseId, String supplierName) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle("Crear regla de cuenta");
        javafx.scene.control.ButtonType saveBt = new javafx.scene.control.ButtonType(
                "Crear regla", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, javafx.scene.control.ButtonType.CANCEL);

        ComboBox<com.benjagest.ui.model.AccountingModels.AccountSummary> accounts = new ComboBox<>();
        accounts.setMaxWidth(Double.MAX_VALUE);
        accounts.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(com.benjagest.ui.model.AccountingModels.AccountSummary a) {
                return a == null ? "" : a.code() + " — " + a.name();
            }
            @Override public com.benjagest.ui.model.AccountingModels.AccountSummary fromString(String s) { return null; }
        });

        javafx.concurrent.Task<java.util.List<com.benjagest.ui.model.AccountingModels.AccountSummary>> load =
                new javafx.concurrent.Task<>() {
                    @Override protected java.util.List<com.benjagest.ui.model.AccountingModels.AccountSummary> call()
                            throws Exception { return accountingApiClient.listAccounts(null); }
                };
        load.setOnSucceeded(ev -> {
            for (var a : load.getValue()) {
                if (a.code() != null && a.code().startsWith("6")) accounts.getItems().add(a);
            }
        });
        new Thread(load, "expense-rule-accounts-load").start();

        Label hint = new Label("Todas las facturas de «"
                + (supplierName == null || supplierName.isBlank() ? "este proveedor" : supplierName)
                + "» irán a esta cuenta. Si eliges una subcuenta de vehículo, dejarán de ser deducibles "
                + "en IRPF (modelo 130). Esta factura se reclasifica ahora; para rescatar una concreta, "
                + "llévala luego a la cuenta genérica.");
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");

        VBox box = new VBox(10, hint, new Label("Cuenta de gasto"), accounts);
        box.setPadding(new javafx.geometry.Insets(12));
        box.setPrefWidth(480);
        dialog.getDialogPane().setContent(box);
        dialog.initOwner(root.getScene().getWindow());

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            var sel = accounts.getValue();
            if (sel == null) { showError("Crear regla", "Elige una cuenta de destino."); return; }
            javafx.concurrent.Task<Void> save = new javafx.concurrent.Task<>() {
                @Override protected Void call() throws Exception {
                    purchasesApi.createExpenseRule(purchaseId, sel.code());
                    return null;
                }
            };
            save.setOnSucceeded(ev -> {
                reloadPurchaseInvoices();
                com.benjagest.ui.support.RefreshBus.emit(com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
            });
            save.setOnFailed(ev -> showError("Crear regla",
                    save.getException() == null ? "" : save.getException().getMessage()));
            new Thread(save, "expense-rule-save").start();
        });
    }

    /**
     * Pantalla completa de Compras (listado con importar PDF + sub-tab
     * Recurrentes). Devuelve el nodo para poder reutilizarla tanto en el
     * centro (módulo del sidebar) como embebida en "Mi gestión".
     */
    private Node purchasesWithImportView() {
        // Slice 3C — Envolvemos la pantalla de Compras del empresario en
        // un TabPane con un segundo sub-tab "Recurrentes" (kind=PURCHASE)
        // para los gastos que se repiten cada mes/trimestre/año (cuota
        // autónomo, asesoría, alquiler oficina, suministros, etc.).
        // El cron del backend ejecuta las plantillas a las 06:10 cada día.
        Node listing = buildPurchasesListing(true);
        TabPane wrapper = new TabPane();
        wrapper.getStyleClass().add("settings-tabs");
        wrapper.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        Tab expensesTab = new Tab(t("purchases.tab.expenses"), listing);
        expensesTab.setGraphic(icon("fas-receipt"));

        Tab recurringTab = new Tab(t("purchases.tab.recurring"),
                buildRecurringTab("PURCHASE", "purchases.tab.recurring"));
        recurringTab.setGraphic(icon("fas-arrows-rotate"));

        wrapper.getTabs().addAll(expensesTab, recurringTab);
        VBox.setVgrow(wrapper, Priority.ALWAYS);
        return wrapper;
    }

    /**
     * Construye el listado de Compras y Gastos con filtros y acciones.
     * Reutilizable desde:
     *   - El módulo "Compras y Gastos" del sidebar (showWithHeader=true,
     *     que añade título + descripción del módulo).
     *   - La pestaña "Compras y Gastos" de la pantalla del cliente
     *     dentro de la asesoría (showWithHeader=false — el header del
     *     cliente y los tabs ya son contexto suficiente).
     */
    private Node buildPurchasesListing(boolean showWithHeader) {
        // Botón único de importación de PDFs: el FileChooser acepta uno
        // o varios. Reemplaza al antiguo "Importar factura PDF" (single)
        // — ese flujo está cubierto por el de múltiple seleccionando un
        // solo archivo.
        Button importMultiBtn = new Button(t("purchases.action.import_pdfs"));
        importMultiBtn.setGraphic(icon("fas-file-import"));
        importMultiBtn.getStyleClass().add("button-primary");
        importMultiBtn.setOnAction(ev -> importPurchasePdfsMulti());

        // Filtros: año (combo) + trimestre (combo) + proveedor (text).
        purchaseYearFilter = new ComboBox<>();
        purchaseYearFilter.getItems().add(t("list.filter.all"));
        int currentYear = java.time.LocalDate.now().getYear();
        for (int y = currentYear; y >= currentYear - 5; y--) purchaseYearFilter.getItems().add(String.valueOf(y));
        // FILTRO-ANIO — se abre en el año actual; desde el aviso de gastos en
        // borrador, en "todos": pueden ser de años anteriores.
        if ("DRAFT_PURCHASES".equals(pendingClientBucketType)) {
            purchaseYearFilter.getSelectionModel().selectFirst();
        } else {
            purchaseYearFilter.setValue(String.valueOf(currentYear));
        }
        purchaseYearFilter.setOnAction(ev -> reloadPurchaseInvoices());

        purchaseQuarterFilter = new ComboBox<>();
        purchaseQuarterFilter.getItems().addAll(
                t("list.filter.all"), "T1", "T2", "T3", "T4");
        purchaseQuarterFilter.getSelectionModel().selectFirst();
        // El trimestre se aplica EN CLIENTE sobre el caché (no toca el
        // backend) — el endpoint REST solo soporta year+supplierNif.
        purchaseQuarterFilter.setOnAction(ev -> applyClientSideFilters());

        purchaseSupplierFilter = new TextField();
        purchaseSupplierFilter.setPromptText(t("purchases.filter.supplier.prompt"));
        purchaseSupplierFilter.setPrefColumnCount(14);
        purchaseSupplierFilter.textProperty().addListener((o, ov, nv) -> applyClientSideFilters());

        // PAGO-2 — Filtro por estado de pago: es lo que faltaba para poder
        // responder "¿qué facturas me quedan por pagar?". Los items son códigos
        // técnicos y se pintan traducidos, como el filtro de cobro de Ventas.
        purchasePaidFilter = new ComboBox<>();
        purchasePaidFilter.getItems().addAll(t("list.filter.all"), "PENDING", "PAID");
        purchasePaidFilter.getSelectionModel().selectFirst();
        purchasePaidFilter.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedPurchasePaid(item));
            }
        });
        purchasePaidFilter.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedPurchasePaid(item));
            }
        });
        purchasePaidFilter.setOnAction(ev -> applyClientSideFilters());
        // Llegada con intención desde el cuadro de mando ("Pendiente de pago"):
        // aterrizamos con el filtro ya aplicado. Se consume una sola vez.
        if (pendingPurchasesPaidFilter != null) {
            if (purchasePaidFilter.getItems().contains(pendingPurchasesPaidFilter)) {
                purchasePaidFilter.getSelectionModel().select(pendingPurchasesPaidFilter);
            }
            // El importe pendiente es histórico: si dejáramos el año actual, el
            // usuario vería menos facturas de las que suma el KPI.
            purchaseYearFilter.getSelectionModel().selectFirst();
            pendingPurchasesPaidFilter = null;
        }

        Button reloadBtn = new Button(t("purchases.action.refresh"));
        reloadBtn.setGraphic(icon("fas-sync"));
        reloadBtn.setOnAction(ev -> reloadPurchaseInvoices());

        // Spacer que empuja el botón "Importar PDFs" al extremo derecho
        // de la fila de filtros (donde el asesor lo encuentra junto a
        // las acciones de filtro/recarga, sin bajar la vista).
        Region filtersSpacer = new Region();
        HBox.setHgrow(filtersSpacer, Priority.ALWAYS);
        HBox filters = new HBox(8,
                new Label(t("purchases.filter.year")), purchaseYearFilter,
                new Label(t("purchases.filter.quarter")), purchaseQuarterFilter,
                new Label(t("purchases.filter.payment")), purchasePaidFilter,
                new Label(t("purchases.filter.supplier")), purchaseSupplierFilter,
                reloadBtn, filtersSpacer, importMultiBtn);
        filters.setAlignment(Pos.CENTER_LEFT);
        purchaseTotals = new com.benjagest.ui.support.ListTotalsBar(
                "list.totals.expenses", "list.totals.pending_payment", "list.totals.purchases_note");

        purchaseInvoicesTable = new TableView<>();
        purchaseInvoicesTable.getStyleClass().add("data-table");
        purchaseInvoicesTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        purchaseInvoicesTable.setPlaceholder(new Label(t("purchases.placeholder.empty")));

        TableColumn<com.benjagest.ui.model.PurchaseInvoiceEntry, String> colDate =
                new TableColumn<>(t("purchases.col.date"));
        colDate.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().invoiceDate() == null ? "—" : c.getValue().invoiceDate().toString()));
        colDate.setPrefWidth(105);
        colDate.setComparator(ISO_DATE_COMPARATOR);

        TableColumn<com.benjagest.ui.model.PurchaseInvoiceEntry, String> colSupplier =
                new TableColumn<>(t("purchases.col.supplier"));
        colSupplier.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().supplierName() == null ? "—" : c.getValue().supplierName()));
        colSupplier.setPrefWidth(220);

        TableColumn<com.benjagest.ui.model.PurchaseInvoiceEntry, String> colNif =
                new TableColumn<>(t("purchases.col.nif"));
        colNif.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().supplierNif() == null ? "—" : c.getValue().supplierNif()));
        colNif.setPrefWidth(110);

        TableColumn<com.benjagest.ui.model.PurchaseInvoiceEntry, String> colNumber =
                new TableColumn<>(t("purchases.col.number"));
        colNumber.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().invoiceNumber() == null ? "—" : c.getValue().invoiceNumber()));
        colNumber.setPrefWidth(150);

        TableColumn<com.benjagest.ui.model.PurchaseInvoiceEntry, String> colBase =
                new TableColumn<>(t("purchases.col.base"));
        colBase.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().baseAmount() == null ? "—"
                        : c.getValue().baseAmount().toPlainString() + " €"));
        colBase.setPrefWidth(100);
        colBase.setComparator(NUMERIC_STRING_COMPARATOR);

        TableColumn<com.benjagest.ui.model.PurchaseInvoiceEntry, String> colVat =
                new TableColumn<>(t("purchases.col.vat"));
        colVat.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().vatAmount() == null ? "—"
                        : c.getValue().vatAmount().toPlainString() + " €"));
        colVat.setPrefWidth(100);
        colVat.setComparator(NUMERIC_STRING_COMPARATOR);

        TableColumn<com.benjagest.ui.model.PurchaseInvoiceEntry, String> colTotal =
                new TableColumn<>(t("purchases.col.total"));
        colTotal.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().totalAmount() == null ? "—"
                        : c.getValue().totalAmount().toPlainString() + " €"));
        colTotal.setPrefWidth(110);
        colTotal.setComparator(NUMERIC_STRING_COMPARATOR);

        // Columna "Estado": DRAFT/POSTED/VOID. Para multivalidación
        // resulta útil ver qué pendiente queda. Se muestra traducido
        // (Borrador/Validado/Anulado en ES, Draft/Posted/Void en EN).
        TableColumn<com.benjagest.ui.model.PurchaseInvoiceEntry, String> colStatus =
                new TableColumn<>(t("purchases.col.status"));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().status() == null ? "—"
                        : t("accounting.status." + c.getValue().status())));
        colStatus.setPrefWidth(95);

        // Columna "Asiento": indica si se generó apunte contable
        // automático (depende de si la empresa tiene plan contable
        // sembrado con cuentas 600/472/400 + fiscal_year OPEN).
        TableColumn<com.benjagest.ui.model.PurchaseInvoiceEntry, String> colJournal =
                new TableColumn<>(t("purchases.col.journal"));
        colJournal.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().hasJournal() ? "✓" : ""));
        colJournal.setPrefWidth(80);

        // PAGO-2 — Columna "Pagado": el dato ya venía del backend y la UI lo
        // tiraba, así que no se podía saber qué gasto estaba pendiente sin
        // abrir sus vencimientos uno a uno. Muestra la fecha si está pagado.
        TableColumn<com.benjagest.ui.model.PurchaseInvoiceEntry, String> colPaid =
                new TableColumn<>(t("purchases.col.paid"));
        colPaid.setCellValueFactory(c -> new SimpleStringProperty(
                !c.getValue().paid() ? t("purchases.paid.no")
                        : (c.getValue().paidDate() == null ? t("purchases.paid.yes")
                                : c.getValue().paidDate().toString())));
        colPaid.setPrefWidth(110);

        purchaseInvoicesTable.getColumns().setAll(
                colDate, colSupplier, colNif, colNumber, colBase, colVat, colTotal,
                colStatus, colPaid, colJournal);

        // Multiselección para validar lotes de DRAFT.
        purchaseInvoicesTable.getSelectionModel().setSelectionMode(
                javafx.scene.control.SelectionMode.MULTIPLE);

        Button deleteBtn = new Button(t("purchases.action.delete"));
        deleteBtn.setGraphic(icon("fas-trash"));
        deleteBtn.getStyleClass().add("button-danger-outline");
        deleteBtn.setDisable(true);
        deleteBtn.setOnAction(ev -> {
            var sel = purchaseInvoicesTable.getSelectionModel().getSelectedItem();
            if (sel != null) deletePurchaseInvoice(sel);
        });

        // Botón "Validar seleccionados": habilitado solo cuando hay al
        // menos un DRAFT en la selección. Llama al endpoint batch.
        Button validateBatchBtn = new Button(t("purchases.action.validate_batch"));
        validateBatchBtn.setGraphic(icon("fas-check-double"));
        validateBatchBtn.getStyleClass().add("button-primary");
        validateBatchBtn.setDisable(true);
        validateBatchBtn.setOnAction(ev -> validatePurchaseBatch());

        // Slice 3E-2 — Botón "Hacer recurrente" para gastos. Activo
        // solo cuando hay exactamente 1 fila seleccionada y está
        // POSTED (validada). Selecciones múltiples no aplican porque
        // pueden ser de distintos proveedores.
        Button makeRecurringPurchaseBtn = new Button(t("list.action.make_recurring"));
        makeRecurringPurchaseBtn.setGraphic(icon("fas-arrows-rotate"));
        makeRecurringPurchaseBtn.setDisable(true);
        makeRecurringPurchaseBtn.setOnAction(ev -> {
            var sel = purchaseInvoicesTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            openRecurringEditorFromInvoice(
                    "PURCHASE",
                    sel.supplierNif(),
                    sel.supplierName(),
                    sel.baseAmount() != null ? sel.baseAmount() : sel.totalAmount(),
                    sel.invoiceDate());
        });

        // PV-4 — Vencimientos / pago de la factura seleccionada (1 fila).
        Button dueDatesBtn = new Button(t("duedates.action.open"));
        dueDatesBtn.setGraphic(icon("fas-calendar-check"));
        dueDatesBtn.setDisable(true);
        dueDatesBtn.setOnAction(ev -> {
            var sel = purchaseInvoicesTable.getSelectionModel().getSelectedItem();
            if (sel != null) openDueDatesDialog("PURCHASE", sel.id(),
                    sel.supplierName(), sel.totalAmount());
        });

        // GAS-3/4 — Alta manual de gasto/recibo (sin PDF): gasto genérico
        // eligiendo la cuenta, y recibo de autónomo con 642/TGSS prefijados.
        Button newExpenseBtn = new Button(t("purchases.action.new_expense"));
        newExpenseBtn.setGraphic(icon("fas-plus"));
        newExpenseBtn.getStyleClass().add("button-primary");
        newExpenseBtn.setOnAction(ev -> openManualExpenseDialog(false));

        Button newAutonomoBtn = new Button(t("purchases.action.new_autonomo"));
        newAutonomoBtn.setGraphic(icon("fas-user-tie"));
        newAutonomoBtn.setOnAction(ev -> openManualExpenseDialog(true));

        // GAS-5 — Registrar el pago del gasto seleccionado (segundo asiento).
        Button registerPaymentBtn = new Button(t("purchases.action.register_payment"));
        registerPaymentBtn.setGraphic(icon("fas-money-check"));
        registerPaymentBtn.setDisable(true);
        registerPaymentBtn.setOnAction(ev -> {
            var sel = purchaseInvoicesTable.getSelectionModel().getSelectedItem();
            if (sel != null) openRegisterPaymentDialog(sel);
        });

        purchaseInvoicesTable.getSelectionModel().getSelectedItems()
                .addListener((javafx.collections.ListChangeListener<com.benjagest.ui.model.PurchaseInvoiceEntry>)
                        ch -> {
                    var sel = purchaseInvoicesTable.getSelectionModel().getSelectedItems();
                    deleteBtn.setDisable(sel.isEmpty());
                    boolean anyDraft = sel.stream().anyMatch(
                            e -> e != null && "DRAFT".equalsIgnoreCase(e.status()));
                    validateBatchBtn.setDisable(!anyDraft);
                    // Hacer recurrente: solo selección única POSTED.
                    boolean onePosted = sel.size() == 1 && sel.get(0) != null
                            && "POSTED".equalsIgnoreCase(sel.get(0).status());
                    makeRecurringPurchaseBtn.setDisable(!onePosted);
                    // Vencimientos: solo selección única.
                    dueDatesBtn.setDisable(sel.size() != 1);
                    // GAS-5: registrar pago solo con una fila seleccionada.
                    registerPaymentBtn.setDisable(sel.size() != 1);
                });

        // Slice 3V — Acciones SOBRE la tabla, no debajo. Antes vivían
        // bajo el listado y Benjamin tenía que hacer scroll para verlos
        // cuando el listado era largo. Ahora van encima, junto a los
        // filtros, en su propia fila para no recargar la primera.
        // OPTYPE: clasificación fiscal del gasto (tipo de operación + IVA
        // deducible % + gasto deducible IRPF + bien de inversión).
        Button classifyBtn = new Button(t("purchases.action.classify"));
        classifyBtn.setGraphic(icon("fas-tags"));
        classifyBtn.setOnAction(ev -> {
            var sel = purchaseInvoicesTable.getSelectionModel().getSelectedItem();
            if (sel != null) showPurchaseClassificationDialog(sel.id());
        });

        // IRPF-DED: manda todas las facturas del proveedor a una cuenta
        // (p.ej. subcuenta de vehículo no deducible) con una regla aprendida.
        Button createRuleBtn = new Button(t("purchases.action.create_rule"));
        createRuleBtn.setGraphic(icon("fas-tags"));
        createRuleBtn.setOnAction(ev -> {
            var sel = purchaseInvoicesTable.getSelectionModel().getSelectedItem();
            if (sel != null) showCreateExpenseRuleDialog(sel.id(), sel.supplierName());
        });

        // DEDUC-2: gestión de las reglas de deducibilidad por proveedor y
        // export del libro registro de recibidas (3 columnas AEAT).
        MenuButton deducBtn = new MenuButton(t("purchases.deduc.menu"));
        deducBtn.setGraphic(icon("fas-percent"));
        MenuItem rulesItem = new MenuItem(t("purchases.deduc.rules"));
        rulesItem.setOnAction(ev -> showDeductibilityRulesDialog());
        MenuItem libroItem = new MenuItem(t("purchases.deduc.libro"));
        libroItem.setOnAction(ev -> exportLibroRecibidasCsv());
        deducBtn.getItems().addAll(rulesItem, libroItem);

        // Fila de acciones con ENVOLTURA (FlowPane vía actionFlow): 10 botones no
        // caben en el ancho de un portátil y el HBox los encogía cortando el texto
        // con "..." ("Validar selecci…", "Clasificaci…", "Deduc…"). actionFlow fija
        // minWidth=USE_PREF_SIZE (texto entero) y pasa a la línea siguiente lo que
        // no quepa (petición de Benjamin 2026-07-17; mismo patrón que ventas).
        javafx.scene.layout.FlowPane actions = actionFlow(
                newExpenseBtn, newAutonomoBtn, validateBatchBtn,
                makeRecurringPurchaseBtn, dueDatesBtn, registerPaymentBtn, classifyBtn,
                createRuleBtn, deducBtn, deleteBtn);

        VBox body = new VBox(12);
        if (showWithHeader) {
            Label header = label(t("purchases.header"), "settings-section-title");
            Label hint = new Label(t("purchases.hint"));
            hint.setWrapText(true);
            hint.getStyleClass().add("settings-hint");
            body.getChildren().addAll(header, hint);
        }
        // Slice 3D-2 — banner de candidatos a recurrencia (gastos
        // repetidos con mismo proveedor + importe). Si no hay
        // candidatos el banner se oculta solo.
        Node candidatesBanner = buildRecurringCandidatesBanner("PURCHASE");
        // AGR-2: banner si la asesoría actúa-como cliente sin acuerdo (compras).
        // Los botones de alta/validar/borrar quedan cubiertos por el click-guard.
        VBox gateBanner = new VBox();
        gateBanner.setVisible(false);
        gateBanner.setManaged(false);
        applyBillingGate(false, gateBanner);
        body.getChildren().addAll(filters, actions, gateBanner, candidatesBanner, purchaseTotals.node(), purchaseInvoicesTable);
        VBox.setVgrow(purchaseInvoicesTable, Priority.ALWAYS);
        body.setPadding(new Insets(20));

        reloadPurchaseInvoices();
        // Auto-refresh cuando alguien emite PURCHASES (guardar gasto,
        // validar lote, eliminar, etc.). La suscripción se quita sola
        // cuando esta pantalla se desmonte (Node.sceneProperty=null).
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                this::reloadPurchaseInvoices, body);
        return body;
    }

    private void reloadPurchaseInvoices() {
        if (purchaseInvoicesTable == null) return;
        Integer year = parseYearFilter(purchaseYearFilter.getValue());
        Task<java.util.List<com.benjagest.ui.model.PurchaseInvoiceEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.PurchaseInvoiceEntry> call() throws Exception {
                return purchasesApi.list(year, null, null);
            }
        };
        task.setOnSucceeded(e -> {
            purchaseInvoicesCache = task.getValue() == null
                    ? java.util.List.of() : task.getValue();
            applyClientSideFilters();
        });
        task.setOnFailed(e -> showError(t("purchases.list.fail.title"),
                t("purchases.list.fail.body")));
        start(task, "purchases-list");
    }

    /**
     * Aplica los filtros que se calculan en cliente sobre el caché:
     * trimestre (T1-T4) y proveedor (NIF o nombre, sub-string).
     * Llamado en cada cambio de combo/text sin tocar el backend.
     */
    private void applyClientSideFilters() {
        if (purchaseInvoicesTable == null) return;
        String q = purchaseQuarterFilter == null ? null : purchaseQuarterFilter.getValue();
        String supplier = purchaseSupplierFilter == null ? null
                : purchaseSupplierFilter.getText();
        String supplierLower = (supplier == null || supplier.isBlank())
                ? null : supplier.trim().toLowerCase();
        String paidRaw = purchasePaidFilter == null ? null : purchasePaidFilter.getValue();
        String paidFilter = (paidRaw == null || t("list.filter.all").equals(paidRaw)) ? null : paidRaw;
        var filtered = new java.util.ArrayList<com.benjagest.ui.model.PurchaseInvoiceEntry>();
        for (var inv : purchaseInvoicesCache) {
            if (q != null && !q.equals(t("list.filter.all"))
                    && inv.invoiceDate() != null) {
                int month = inv.invoiceDate().getMonthValue();
                int quarter = (month - 1) / 3 + 1;
                if (!("T" + quarter).equals(q)) continue;
            }
            if (supplierLower != null) {
                String nif = inv.supplierNif() == null ? "" : inv.supplierNif().toLowerCase();
                String name = inv.supplierName() == null ? "" : inv.supplierName().toLowerCase();
                if (!nif.contains(supplierLower) && !name.contains(supplierLower)) continue;
            }
            // PAGO-2 — estado de pago (pendiente / pagada).
            if (paidFilter != null) {
                if ("PENDING".equals(paidFilter) && inv.paid()) continue;
                if ("PAID".equals(paidFilter) && !inv.paid()) continue;
            }
            filtered.add(inv);
        }
        purchaseInvoicesTable.getItems().setAll(filtered);
        refreshPurchaseTotals(filtered);
    }

    /** LIST-TOTALES — suma de los gastos filtrados (los anulados no cuentan). */
    private void refreshPurchaseTotals(java.util.List<com.benjagest.ui.model.PurchaseInvoiceEntry> rows) {
        if (purchaseTotals == null) return;
        int n = 0;
        java.math.BigDecimal base = java.math.BigDecimal.ZERO, vat = java.math.BigDecimal.ZERO,
                total = java.math.BigDecimal.ZERO, pending = java.math.BigDecimal.ZERO;
        for (var inv : rows) {
            if ("VOID".equals(inv.status())) continue;
            n++;
            base = base.add(com.benjagest.ui.support.ListTotalsBar.nz(inv.baseAmount()));
            vat = vat.add(com.benjagest.ui.support.ListTotalsBar.nz(inv.vatAmount()));
            java.math.BigDecimal tot = com.benjagest.ui.support.ListTotalsBar.nz(inv.totalAmount());
            total = total.add(tot);
            if (!inv.paid()) pending = pending.add(tot);
        }
        purchaseTotals.update(n, base, vat, total, pending);
    }

    private Integer parseYearFilter(String text) {
        if (text == null || text.equals(t("list.filter.all"))) return null;
        try { return Integer.parseInt(text); } catch (Exception ex) { return null; }
    }

    /**
     * GAS-8 — Arma el JSON de una plantilla recurrente PURCHASE mensual a
     * partir de los datos de un gasto/recibo. El recurrente genera cada mes
     * un gasto en Compras y Gastos con la misma cuenta fija (payload
     * expenseAccountCode). Empieza el mes siguiente a la fecha del gasto para
     * no duplicar el de este mes.
     */
    private String buildMonthlyExpenseRecurringJson(
            String nif, String name, String concept,
            java.math.BigDecimal base, java.math.BigDecimal vatPct,
            java.math.BigDecimal vat, java.math.BigDecimal total,
            String accountCode, java.time.LocalDate date) {
        java.time.LocalDate first = (date == null ? java.time.LocalDate.now() : date).plusMonths(1);
        String tName = (concept != null && !concept.isBlank()) ? concept
                : (name != null && !name.isBlank() ? name : t("expense.dialog.title"));
        StringBuilder b = new StringBuilder();
        b.append('{');
        b.append("\"kind\":\"PURCHASE\"");
        b.append(",\"name\":").append(jsonString(tName));
        b.append(",\"frequency\":\"MONTHLY\"");
        b.append(",\"dayOfMonth\":").append(first.getDayOfMonth());
        b.append(",\"firstRunDate\":\"").append(first).append('"');
        b.append(",\"payload\":{");
        b.append("\"supplierNif\":").append(jsonString(nif));
        b.append(",\"supplierName\":").append(jsonString(name == null ? "" : name));
        if (concept != null && !concept.isBlank())
            b.append(",\"concept\":").append(jsonString(concept));
        b.append(",\"baseAmount\":").append(base.toPlainString());
        b.append(",\"vatPercent\":").append(vatPct.toPlainString());
        b.append(",\"vatAmount\":").append(vat.toPlainString());
        b.append(",\"totalAmount\":").append(total.toPlainString());
        b.append(",\"expenseAccountCode\":").append(jsonString(accountCode));
        b.append("}}");
        return b.toString();
    }

    /** Parsea un importe tecleado por el usuario (admite coma decimal y "€"). */
    private java.math.BigDecimal parseUserAmount(String text) {
        if (text == null) return null;
        String s = text.trim().replace("€", "").replace(" ", "").replace(",", ".");
        if (s.isEmpty()) return null;
        try { return new java.math.BigDecimal(s); } catch (Exception ex) { return null; }
    }

    /**
     * GAS-3/4 — Diálogo de alta manual de un gasto/recibo SIN PDF. Con
     * {@code autonomo=true} viene pre-configurado como recibo de autónomo
     * (cuenta 642, proveedor TGSS, sin IVA). Genera el asiento de devengo
     * (Debe cuenta de gasto / Haber proveedor); el pago se registra luego
     * con "Registrar pago".
     */
    private void openManualExpenseDialog(boolean autonomo) {
        if (!ensureBillingAllowed(false)) return; // AGR-2: compras
        javafx.stage.Stage dlg = new javafx.stage.Stage();
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);
        dlg.setTitle(autonomo ? t("expense.autonomo.title") : t("expense.dialog.title"));

        TextField nifField = new TextField();
        TextField nameField = new TextField();
        DatePicker dateField = new DatePicker(java.time.LocalDate.now());
        TextField conceptField = new TextField();
        TextField amountField = new TextField();
        amountField.setPromptText("0,00");
        CheckBox noVat = new CheckBox(t("expense.field.no_vat"));
        TextField vatPctField = new TextField("21");
        vatPctField.setPrefColumnCount(4);
        // GAS-8: repetir el gasto cada mes (crea plantilla recurrente que lo
        // regenera en Compras y Gastos). Util para la cuota RETA mensual.
        CheckBox recurringChk = new CheckBox(t("expense.recurring"));
        ComboBox<AccountSummary> accountCombo = new ComboBox<>();
        accountCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(AccountSummary a) {
                return a == null ? "" : a.code() + " — " + a.name();
            }
            @Override public AccountSummary fromString(String s) { return null; }
        });
        accountCombo.setMaxWidth(Double.MAX_VALUE);

        noVat.selectedProperty().addListener((o, ov, nv) -> vatPctField.setDisable(nv));
        if (autonomo) {
            nameField.setText("Tesorería General de la Seguridad Social");
            conceptField.setText(t("expense.autonomo.concept"));
            noVat.setSelected(true);
            vatPctField.setDisable(true);
        }

        // Cuentas de gasto: cargar el plan y filtrar por prefijo "6".
        Task<java.util.List<AccountSummary>> loadTask = new Task<>() {
            @Override protected java.util.List<AccountSummary> call() throws Exception {
                return accountingApiClient.listAccounts(null);
            }
        };
        loadTask.setOnSucceeded(e -> {
            java.util.List<AccountSummary> sixxx = new java.util.ArrayList<>();
            for (var a : loadTask.getValue()) {
                if (a.code() != null && a.code().startsWith("6")) sixxx.add(a);
            }
            accountCombo.getItems().setAll(sixxx);
            if (autonomo) {
                for (var a : sixxx) {
                    if (a.code() != null && a.code().startsWith("642")) {
                        accountCombo.getSelectionModel().select(a);
                        break;
                    }
                }
            }
        });
        start(loadTask, "expense-accounts");

        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10); grid.setVgap(10);
        int row = 0;
        grid.add(new Label(t("expense.field.supplier_nif")), 0, row); grid.add(nifField, 1, row++);
        grid.add(new Label(t("expense.field.supplier_name")), 0, row); grid.add(nameField, 1, row++);
        grid.add(new Label(t("expense.field.date")), 0, row); grid.add(dateField, 1, row++);
        grid.add(new Label(t("expense.field.concept")), 0, row); grid.add(conceptField, 1, row++);
        grid.add(new Label(t("expense.field.account")), 0, row); grid.add(accountCombo, 1, row++);
        grid.add(new Label(t("expense.field.amount")), 0, row); grid.add(amountField, 1, row++);
        HBox vatRow = new HBox(8, noVat, new Label(t("expense.field.vat_percent")), vatPctField);
        vatRow.setAlignment(Pos.CENTER_LEFT);
        grid.add(new Label(t("expense.field.vat")), 0, row); grid.add(vatRow, 1, row++);
        grid.add(recurringChk, 1, row++);
        javafx.scene.layout.GridPane.setHgrow(nifField, Priority.ALWAYS);
        javafx.scene.layout.GridPane.setHgrow(accountCombo, Priority.ALWAYS);

        Button saveBtn = new Button(t("common.save"));
        saveBtn.getStyleClass().add("button-primary");
        Button cancelBtn = new Button(t("common.cancel"));
        cancelBtn.setOnAction(ev -> dlg.close());
        HBox buttons = new HBox(10, cancelBtn, saveBtn);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        saveBtn.setOnAction(ev -> {
            String nif = nifField.getText() == null ? "" : nifField.getText().trim();
            if (nif.isEmpty()) { showError(t("expense.err.title"), t("expense.err.supplier")); return; }
            AccountSummary acct = accountCombo.getSelectionModel().getSelectedItem();
            if (acct == null) { showError(t("expense.err.title"), t("expense.err.account")); return; }
            java.math.BigDecimal amount = parseUserAmount(amountField.getText());
            if (amount == null || amount.signum() <= 0) {
                showError(t("expense.err.title"), t("expense.err.amount")); return;
            }
            java.math.BigDecimal pct;
            java.math.BigDecimal vat;
            java.math.BigDecimal total;
            if (noVat.isSelected()) {
                pct = java.math.BigDecimal.ZERO; vat = java.math.BigDecimal.ZERO; total = amount;
            } else {
                java.math.BigDecimal parsed = parseUserAmount(vatPctField.getText());
                pct = parsed == null ? java.math.BigDecimal.ZERO : parsed;
                vat = amount.multiply(pct).divide(new java.math.BigDecimal("100"))
                        .setScale(2, java.math.RoundingMode.HALF_UP);
                total = amount.add(vat);
            }
            PurchaseInvoiceApiClient.SavePayload p = new PurchaseInvoiceApiClient.SavePayload();
            p.supplierNif = nif;
            p.supplierName = nameField.getText() == null || nameField.getText().isBlank()
                    ? null : nameField.getText().trim();
            p.invoiceNumber = null;
            p.invoiceDate = dateField.getValue();
            p.baseAmount = amount;
            p.vatPercent = pct;
            p.vatAmount = vat;
            p.totalAmount = total;
            p.documentSha256 = null;
            p.invoiceIndexInPdf = 0;
            p.concept = conceptField.getText() == null || conceptField.getText().isBlank()
                    ? null : conceptField.getText().trim();
            p.notes = null;
            p.expenseAccountCode = acct.code();
            p.postJournalDirectly = true; // GAS-7: alta manual -> validado directo
            saveBtn.setDisable(true);
            Task<PurchaseInvoiceApiClient.SaveOutcome> saveTask = new Task<>() {
                @Override protected PurchaseInvoiceApiClient.SaveOutcome call() throws Exception {
                    return savePurchaseConfirmingDuplicates(p);
                }
            };
            saveTask.setOnSucceeded(e -> {
                if (saveTask.getValue().possibleDuplicate()) {
                    // DUP-GUARDAR: el usuario dijo "No guardar". Nada que hacer.
                    saveBtn.setDisable(false);
                    return;
                }
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                        com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                if (recurringChk.isSelected()) {
                    // GAS-8: además del gasto de este mes, crear la plantilla
                    // recurrente mensual que lo regenerará en Compras y Gastos.
                    String recJson = buildMonthlyExpenseRecurringJson(
                            nif, p.supplierName, p.concept, amount, pct, vat, total,
                            acct.code(), dateField.getValue());
                    Task<Void> recTask = new Task<>() {
                        @Override protected Void call() throws Exception {
                            accountingApiClient.createRecurring(recJson);
                            return null;
                        }
                    };
                    recTask.setOnSucceeded(ev2 -> {
                        com.benjagest.ui.support.RefreshBus.emit(
                                com.benjagest.ui.support.RefreshBus.TOPIC_RECURRING);
                        dlg.close();
                        showInfo(t("expense.saved.title"), t("expense.saved_recurring.body"));
                    });
                    recTask.setOnFailed(ev2 -> {
                        dlg.close();
                        showInfo(t("expense.saved.title"), t("expense.recurring_fail.body"));
                    });
                    start(recTask, "expense-recurring");
                } else {
                    dlg.close();
                    showInfo(t("expense.saved.title"), t("expense.saved.body"));
                }
            });
            saveTask.setOnFailed(e -> {
                saveBtn.setDisable(false);
                Throwable ex = saveTask.getException();
                showError(t("expense.save_fail.title"),
                        ex == null ? t("expense.save_fail.body") : ex.getMessage());
            });
            start(saveTask, "expense-save");
        });

        VBox root = new VBox(14, grid, buttons);
        root.setPadding(new Insets(18));
        dlg.setScene(new javafx.scene.Scene(root));
        dlg.setResizable(true);
        dlg.setWidth(480);
        dlg.show();
    }

    /**
     * GAS-5 — Diálogo para registrar el PAGO de un gasto (segundo asiento:
     * Debe 400 proveedor / Haber 572 banco). Elige fecha y cuenta de banco.
     */
    private void openRegisterPaymentDialog(com.benjagest.ui.model.PurchaseInvoiceEntry sel) {
        if (!ensureBillingAllowed(false)) return; // AGR-2: compras
        javafx.stage.Stage dlg = new javafx.stage.Stage();
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);
        dlg.setTitle(t("pay.dialog.title"));

        Label info = new Label(t("pay.dialog.info") + "  "
                + (sel.supplierName() == null ? "" : sel.supplierName())
                + (sel.totalAmount() == null ? "" : "  ·  " + sel.totalAmount().toPlainString() + " €"));
        info.setWrapText(true);
        info.getStyleClass().add("settings-hint");

        DatePicker dateField = new DatePicker(java.time.LocalDate.now());
        ComboBox<AccountSummary> bankCombo = new ComboBox<>();
        bankCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(AccountSummary a) {
                return a == null ? "" : a.code() + " — " + a.name();
            }
            @Override public AccountSummary fromString(String s) { return null; }
        });
        bankCombo.setMaxWidth(Double.MAX_VALUE);

        Task<java.util.List<AccountSummary>> loadTask = new Task<>() {
            @Override protected java.util.List<AccountSummary> call() throws Exception {
                return accountingApiClient.listAccounts(null);
            }
        };
        loadTask.setOnSucceeded(e -> {
            java.util.List<AccountSummary> banks = new java.util.ArrayList<>();
            for (var a : loadTask.getValue()) {
                if (a.code() != null && a.code().startsWith("572")) banks.add(a);
            }
            bankCombo.getItems().setAll(banks);
            if (!banks.isEmpty()) bankCombo.getSelectionModel().selectFirst();
        });
        start(loadTask, "pay-accounts");

        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10); grid.setVgap(10);
        // COB-4 — concepto del asiento de pago, editable (mismo criterio que el
        // cuadro de vencimientos). Prerrellenado con EXACTAMENTE el texto que
        // genera el backend (PurchaseJournalEntryService.defaultPaymentConcept):
        // quien no lo toque obtiene el asiento de siempre. Si se cambia el
        // formato alli, cambiarlo aqui.
        String supplierForConcept = sel.supplierName() != null && !sel.supplierName().isBlank()
                ? sel.supplierName()
                : (sel.supplierNif() != null ? sel.supplierNif() : "Proveedor");
        TextField conceptField = new TextField("Pago"
                + (sel.invoiceNumber() != null ? " Fra. " + sel.invoiceNumber() : "")
                + " - " + supplierForConcept);
        conceptField.setMaxWidth(Double.MAX_VALUE);

        // COB-4 — mismas restricciones de columna que el dialogo de vencimientos:
        // la columna de etiquetas no se encoge, la de campos absorbe el sobrante.
        javafx.scene.layout.ColumnConstraints payLabelCol = new javafx.scene.layout.ColumnConstraints();
        payLabelCol.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        payLabelCol.setHgrow(Priority.NEVER);
        javafx.scene.layout.ColumnConstraints payFieldCol = new javafx.scene.layout.ColumnConstraints();
        payFieldCol.setHgrow(Priority.ALWAYS);
        payFieldCol.setFillWidth(true);
        grid.getColumnConstraints().setAll(payLabelCol, payFieldCol);

        int row = 0;
        grid.add(new Label(t("pay.field.date")), 0, row); grid.add(dateField, 1, row++);
        grid.add(new Label(t("pay.field.bank")), 0, row); grid.add(bankCombo, 1, row++);
        grid.add(new Label(t("duedates.pay.concept")), 0, row); grid.add(conceptField, 1, row++);
        Label payConceptHint = new Label(t("duedates.pay.concept.hint"));
        payConceptHint.setWrapText(true);
        payConceptHint.getStyleClass().add("settings-hint");
        payConceptHint.setMaxWidth(320);
        grid.add(payConceptHint, 1, row++);
        javafx.scene.layout.GridPane.setHgrow(bankCombo, Priority.ALWAYS);
        javafx.scene.layout.GridPane.setHgrow(conceptField, Priority.ALWAYS);

        Button payBtn = new Button(t("pay.action.confirm"));
        payBtn.getStyleClass().add("button-primary");
        Button cancelBtn = new Button(t("common.cancel"));
        cancelBtn.setOnAction(ev -> dlg.close());
        HBox buttons = new HBox(10, cancelBtn, payBtn);
        buttons.setAlignment(Pos.CENTER_RIGHT);

        payBtn.setOnAction(ev -> {
            AccountSummary bank = bankCombo.getSelectionModel().getSelectedItem();
            if (bank == null) { showError(t("pay.err.title"), t("pay.err.bank")); return; }
            java.time.LocalDate date = dateField.getValue();
            if (date == null) { showError(t("pay.err.title"), t("pay.err.date")); return; }
            payBtn.setDisable(true);
            Task<Void> payTask = new Task<>() {
                @Override protected Void call() throws Exception {
                    purchasesApi.pay(sel.id(), date, bank.code(), conceptField.getText());
                    return null;
                }
            };
            payTask.setOnSucceeded(e -> {
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                        com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                dlg.close();
                showInfo(t("pay.done.title"), t("pay.done.body"));
            });
            payTask.setOnFailed(e -> {
                payBtn.setDisable(false);
                Throwable ex = payTask.getException();
                showError(t("pay.fail.title"),
                        ex == null ? t("pay.fail.body") : ex.getMessage());
            });
            start(payTask, "purchase-pay");
        });

        VBox root = new VBox(14, info, grid, buttons);
        root.setPadding(new Insets(18));
        dlg.setScene(new javafx.scene.Scene(root));
        dlg.setResizable(true);
        // COB-4: el campo de concepto pide algo mas de ancho que los 440 de antes.
        dlg.setWidth(520);
        dlg.show();
    }

    /**
     * Valida en lote los gastos DRAFT seleccionados llamando al endpoint
     * {@code POST /api/purchases/invoices/validate-batch}. Tras la
     * respuesta refresca el listado y muestra un resumen al usuario.
     */
    private void validatePurchaseBatch() {
        if (!ensureBillingAllowed(false)) return; // AGR-2: compras
        if (purchaseInvoicesTable == null) return;
        var selected = purchaseInvoicesTable.getSelectionModel().getSelectedItems();
        java.util.List<String> ids = new java.util.ArrayList<>();
        for (var e : selected) {
            if (e == null) continue;
            if ("DRAFT".equalsIgnoreCase(e.status())) ids.add(e.id());
        }
        if (ids.isEmpty()) return;

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                t("purchases.confirm.validate_batch")
                        .replace("{n}", String.valueOf(ids.size())),
                ButtonType.YES, ButtonType.NO);
        confirm.setHeaderText(t("purchases.action.validate_batch"));
        confirm.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.YES) return;
            Task<String> task = new Task<>() {
                @Override protected String call() throws Exception {
                    return purchasesApi.validateBatch(ids);
                }
            };
            task.setOnSucceeded(e -> {
                String body = task.getValue();
                int posted = parseIntField(body, "posted");
                int failed = parseIntField(body, "failed");
                Alert info = new Alert(Alert.AlertType.INFORMATION,
                        t("purchases.validate_batch.result")
                                .replace("{p}", String.valueOf(posted))
                                .replace("{f}", String.valueOf(failed)));
                info.setHeaderText(t("purchases.action.validate_batch"));
                info.showAndWait();
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                        com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                // Slice 3D-3 — Si se validó una única factura (no un
                // lote) y se posted correctamente, ofrecer convertirla
                // en gasto recurrente. Para lotes de N>1 facturas no
                // tiene sentido porque pueden ser distintas.
                if (posted == 1 && ids.size() == 1) {
                    var row = selected.stream()
                            .filter(it -> it != null && ids.get(0).equals(it.id()))
                            .findFirst().orElse(null);
                    if (row != null) {
                        final String pid = ids.get(0);
                        final String fnif = row.supplierNif();
                        final String fname = row.supplierName();
                        final java.math.BigDecimal famount =
                                row.baseAmount() != null ? row.baseAmount() : row.totalAmount();
                        final LocalDate fdate = row.invoiceDate();
                        // Mismo doble chequeo que ventas: NO preguntar si el gasto lo
                        // generó una recurrente (determinista) o si ya está cubierto/
                        // silenciado (heurístico + ignore). Antes gastos preguntaba
                        // siempre (bug Benjamin 2026-06-25).
                        new Thread(() -> {
                            boolean fromRecurring;
                            try { fromRecurring = accountingApiClient.isFromRecurring("PURCHASE", pid); }
                            catch (Exception ex) { fromRecurring = false; }
                            if (fromRecurring) return;
                            boolean covered;
                            try {
                                covered = accountingApiClient.recurringAlreadyCovers(
                                        "PURCHASE", fnif, fname, famount);
                            } catch (Exception ex) { covered = false; }
                            if (covered) return;
                            javafx.application.Platform.runLater(() ->
                                    promptMakeRecurringAfterValidation(
                                            "PURCHASE", fnif, fname, famount, fdate));
                        }, "recurring-already-covers-purchase").start();
                    }
                }
            });
            task.setOnFailed(e -> showError(t("purchases.validate_batch.fail.title"),
                    task.getException() == null ? "?" : task.getException().getMessage()));
            start(task, "purchases-validate-batch");
        });
    }

    /** Extrae un valor int del JSON {"posted":N,...} con regex simple. */
    private int parseIntField(String json, String key) {
        if (json == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "\"" + key + "\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    private void deletePurchaseInvoice(com.benjagest.ui.model.PurchaseInvoiceEntry row) {
        if (!ensureBillingAllowed(false)) return; // AGR-2
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                t("purchases.confirm.delete.body") + "\n\n"
                        + (row.supplierName() == null ? "" : row.supplierName() + "  ")
                        + (row.invoiceNumber() == null ? "" : "#" + row.invoiceNumber()),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(t("purchases.confirm.delete.title"));
        confirm.showAndWait().filter(b -> b == ButtonType.OK).ifPresent(b -> {
            Task<Void> task = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    purchasesApi.deleteInvoice(row.id());
                    return null;
                }
            };
            task.setOnSucceeded(e -> com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                    com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL));
            // DUP-VALIDAR: si el borrado normal lo bloquea el guard del
            // periodo presentado, puede ser un DUPLICADO reciente (creado
            // DESPUÉS de presentar) — se ofrece el borrado de duplicado, que
            // el backend solo acepta si existe un gemelo POSTED y este gasto
            // no estaba incluido en la declaración.
            task.setOnFailed(e -> {
                Alert ask = new Alert(Alert.AlertType.CONFIRMATION,
                        t("purchases.delete.try_duplicate"), ButtonType.YES, ButtonType.NO);
                ask.setHeaderText(t("purchases.delete.fail.title"));
                ask.showAndWait().filter(bb -> bb == ButtonType.YES).ifPresentOrElse(bb -> {
                    Task<Void> dupTask = new Task<>() {
                        @Override protected Void call() throws Exception {
                            purchasesApi.deleteDuplicateInvoice(row.id());
                            return null;
                        }
                    };
                    dupTask.setOnSucceeded(e2 -> com.benjagest.ui.support.RefreshBus.emit(
                            com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                            com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL));
                    dupTask.setOnFailed(e2 -> showError(t("purchases.delete.fail.title"),
                            dupTask.getException() == null ? t("purchases.delete.fail.body")
                                    : dupTask.getException().getMessage()));
                    start(dupTask, "purchase-invoice-delete-dup");
                }, () -> showError(t("purchases.delete.fail.title"),
                        t("purchases.delete.fail.body")));
            });
            start(task, "purchase-invoice-delete");
        });
    }

    // ====================================================================
    //  PV-4 — Vencimientos / pago de factura (compras y ventas)
    // ====================================================================

    private static final java.util.List<String> DD_METHODS =
            java.util.List.of("TRANSFER", "CASH", "CARD", "BIZUM", "OTHER");

    private void openDueDatesDialog(String kind, String invoiceId,
                                     String partyName, java.math.BigDecimal total) {
        openDueDatesDialog(kind, invoiceId, partyName, total, false);
    }

    /**
     * COB-PAID — {@code collectLocked}: la factura ya esta COBRADA. El dialogo
     * se abre solo para consultar los cobros y, si hace falta, "Deshacer cobro"
     * (la devolucion). No se puede cobrar de nuevo ni rehacer el cuadro; al
     * deshacer, la factura vuelve a pendiente y el listado (TOPIC_SALES) la
     * reabre al cobro. El backend tiene el mismo guard (requireOutstanding).
     */
    private void openDueDatesDialog(String kind, String invoiceId,
                                     String partyName, java.math.BigDecimal total,
                                     boolean collectLocked) {
        // AGR-2: cobros/pagos (vencimientos) requieren acuerdo de facturación.
        if (!ensureBillingAllowed(!"PURCHASE".equals(kind))) return;
        javafx.scene.control.Dialog<ButtonType> dlg = new javafx.scene.control.Dialog<>();
        dlg.setResizable(true);
        dlg.setTitle(t("duedates.title") + " — " + (partyName == null ? "" : partyName));
        ButtonType closeBt = new ButtonType(t("duedates.close"),
                javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
        dlg.getDialogPane().getButtonTypes().add(closeBt);

        TableView<com.benjagest.ui.model.DueDateEntry> table = new TableView<>();
        table.setPlaceholder(new Label(t("duedates.empty")));
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        TableColumn<com.benjagest.ui.model.DueDateEntry, String> cSeq = new TableColumn<>(t("duedates.col.seq"));
        cSeq.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(String.valueOf(c.getValue().seq())));
        TableColumn<com.benjagest.ui.model.DueDateEntry, String> cDue = new TableColumn<>(t("duedates.col.due"));
        cDue.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue().dueDate() == null ? "" : c.getValue().dueDate().format(DISPLAY_DATE)));
        TableColumn<com.benjagest.ui.model.DueDateEntry, String> cAmt = new TableColumn<>(t("duedates.col.amount"));
        cAmt.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(eur(c.getValue().amount())));
        TableColumn<com.benjagest.ui.model.DueDateEntry, String> cSt = new TableColumn<>(t("duedates.col.status"));
        cSt.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                t("duedates.status." + c.getValue().status())));
        TableColumn<com.benjagest.ui.model.DueDateEntry, String> cPaid = new TableColumn<>(t("duedates.col.paid"));
        cPaid.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue().paidDate() == null ? "" : c.getValue().paidDate().format(DISPLAY_DATE)));
        TableColumn<com.benjagest.ui.model.DueDateEntry, String> cMet = new TableColumn<>(t("duedates.col.method"));
        cMet.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue().paymentMethod() == null ? "" : t("duedates.method." + c.getValue().paymentMethod())));
        table.getColumns().setAll(java.util.List.of(cSeq, cDue, cAmt, cSt, cPaid, cMet));

        Runnable reload = () -> {
            Task<java.util.List<com.benjagest.ui.model.DueDateEntry>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.DueDateEntry> call() throws Exception {
                    return dueDateApi.list(kind, invoiceId);
                }
            };
            tk.setOnSucceeded(e -> table.setItems(FXCollections.observableArrayList(tk.getValue())));
            tk.setOnFailed(e -> showError(t("duedates.fail"), msgOf(tk.getException())));
            start(tk, "due-dates-load");
        };

        Button payBtn = new Button(t("duedates.action.pay"));
        payBtn.getStyleClass().add("button-primary");
        payBtn.setDisable(true);
        payBtn.setOnAction(ev -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel != null && "PENDING".equals(sel.status())) openPayDueDate(sel, reload);
        });
        Button cashBtn = new Button(t("duedates.action.pay_cash"));
        cashBtn.setDisable(true);
        cashBtn.setOnAction(ev -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel != null && "PENDING".equals(sel.status())) {
                payDueDate(sel.id(), "570", LocalDate.now(), "CASH", reload);
            }
        });
        // COB-PAID: el bloqueo es una PROPIEDAD, no un valor fijo de apertura.
        // Al "Deshacer pago" la factura deja de estar cobrada y el dialogo tiene
        // que reabrirse al cobro sin cerrarlo (fallo cazado por Benjamin en el
        // smoke: habia que cerrar y volver a abrir para poder cobrar otra vez).
        javafx.beans.property.BooleanProperty lockedProp =
                new javafx.beans.property.SimpleBooleanProperty(collectLocked);
        Button unpayBtn = new Button(t("duedates.action.unpay"));
        unpayBtn.setDisable(true);
        unpayBtn.setOnAction(ev -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel == null || !"PAID".equals(sel.status())) return;
            Task<com.benjagest.ui.model.DueDateEntry> tk = new Task<>() {
                @Override protected com.benjagest.ui.model.DueDateEntry call() throws Exception {
                    return dueDateApi.unpay(sel.id());
                }
            };
            tk.setOnSucceeded(e -> { lockedProp.set(false); reload.run(); com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                    com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                    com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES); });
            tk.setOnFailed(e -> showError(t("duedates.fail"), msgOf(tk.getException())));
            start(tk, "due-dates-unpay");
        });
        Button editBtn = new Button(t("duedates.action.edit_schedule"));
        editBtn.setOnAction(ev -> openEditSchedule(kind, invoiceId, total, reload));
        Button refreshBtn = new Button(t("duedates.action.refresh"));
        refreshBtn.setOnAction(ev -> reload.run());

        Runnable syncButtons = () -> {
            var b = table.getSelectionModel().getSelectedItem();
            boolean pending = b != null && "PENDING".equals(b.status());
            boolean paid = b != null && "PAID".equals(b.status());
            payBtn.setDisable(!pending || lockedProp.get());
            cashBtn.setDisable(!pending || lockedProp.get());
            unpayBtn.setDisable(!paid);
            editBtn.setDisable(lockedProp.get());
        };
        table.getSelectionModel().selectedItemProperty().addListener((o, a, b) -> syncButtons.run());
        lockedProp.addListener((o, a, b) -> syncButtons.run());
        syncButtons.run();

        Label info = new Label(t("duedates.total") + " " + eur(total));
        info.setStyle("-fx-font-weight: bold;");
        javafx.scene.layout.FlowPane actions = actionFlow(payBtn, cashBtn, unpayBtn, editBtn, refreshBtn);
        Label hint = new Label(t("duedates.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        VBox content = new VBox(10, info, hint, actions, table);
        if (collectLocked) {
            Label locked = new Label(t("SALES".equals(kind)
                    ? "duedates.locked.sales" : "duedates.locked.purchase"));
            locked.setWrapText(true);
            locked.getStyleClass().add("settings-hint");
            locked.setStyle("-fx-font-weight: bold;");
            // El aviso desaparece en cuanto se deshace el cobro.
            locked.visibleProperty().bind(lockedProp);
            locked.managedProperty().bind(lockedProp);
            content.getChildren().add(2, locked);
        }
        content.setPadding(new Insets(12));
        VBox.setVgrow(table, Priority.ALWAYS);
        dlg.getDialogPane().setContent(content);
        dlg.getDialogPane().setPrefSize(780, 540);
        dlg.getDialogPane().setMinWidth(640);
        reload.run();
        dlg.showAndWait();
    }

    /** Sub-diálogo: elegir tesorería + fecha + método y pagar el vencimiento. */
    private void openPayDueDate(com.benjagest.ui.model.DueDateEntry dd, Runnable after) {
        javafx.scene.control.Dialog<ButtonType> dlg = new javafx.scene.control.Dialog<>();
        dlg.setResizable(true);
        dlg.setTitle(t("duedates.pay.title"));
        ButtonType okBt = new ButtonType(t("duedates.action.pay"),
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dlg.getDialogPane().getButtonTypes().addAll(okBt, ButtonType.CANCEL);

        ComboBox<String> treasury = new ComboBox<>(FXCollections.observableArrayList("572", "570"));
        treasury.setValue("572");
        treasury.setButtonCell(treasuryCell());
        treasury.setCellFactory(lv -> treasuryCell());
        treasury.setMaxWidth(Double.MAX_VALUE);
        DatePicker datePicker = new DatePicker(LocalDate.now());
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(datePicker);
        datePicker.setMaxWidth(Double.MAX_VALUE);
        ComboBox<String> method = new ComboBox<>(FXCollections.observableArrayList(DD_METHODS));
        method.setValue("TRANSFER");
        method.setButtonCell(methodCell());
        method.setCellFactory(lv -> methodCell());
        method.setMaxWidth(Double.MAX_VALUE);

        // COB-3 — concepto del asiento de cobro/pago, editable. Hasta ahora lo
        // fijaba el backend y el asesor no podía decir QUÉ estaba cobrando.
        // Se prerrellena con EXACTAMENTE el texto que generaba el backend
        // (PaymentScheduleService.createPaymentEntry), así quien no lo toque
        // obtiene el mismo asiento de siempre. El texto va a BD, por eso está
        // en español como el resto de conceptos contables.
        TextField conceptField = new TextField(
                ("SALES".equals(dd.invoiceKind()) ? "Cobro vto. " : "Pago vto. ") + dd.seq());
        conceptField.setMaxWidth(Double.MAX_VALUE);

        GridPane g = new GridPane();
        g.setHgap(8); g.setVgap(8);
        // COB-3 fix (Benjamin, captura 2026-09-05: "no se leen las cabeceras de
        // las lineas en el cuadro de pago"). Sin restricciones de columna, el
        // texto de ayuda —que es largo y va con wrapText— reclamaba todo el
        // ancho y aplastaba la columna de etiquetas hasta dejarla en "...".
        // Col 0 = etiquetas, NUNCA se encogen por debajo de su tamanio; col 1 =
        // los campos, que son los que absorben el espacio sobrante.
        javafx.scene.layout.ColumnConstraints labelCol = new javafx.scene.layout.ColumnConstraints();
        labelCol.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        labelCol.setHgrow(Priority.NEVER);
        javafx.scene.layout.ColumnConstraints fieldCol = new javafx.scene.layout.ColumnConstraints();
        fieldCol.setHgrow(Priority.ALWAYS);
        fieldCol.setFillWidth(true);
        g.getColumnConstraints().setAll(labelCol, fieldCol);

        g.addRow(0, new Label(t("duedates.col.amount")), new Label(eur(dd.amount())));
        g.addRow(1, new Label(t("duedates.pay.treasury")), treasury);
        g.addRow(2, new Label(t("duedates.pay.date")), datePicker);
        g.addRow(3, new Label(t("duedates.pay.method")), method);
        g.addRow(4, new Label(t("duedates.pay.concept")), conceptField);
        Label conceptHint = new Label(t("duedates.pay.concept.hint"));
        conceptHint.setWrapText(true);
        conceptHint.getStyleClass().add("settings-hint");
        // Tope de ancho: sin el, un Label con wrapText pide de ancho TODO el
        // texto en una linea y vuelve a descuadrar la rejilla.
        conceptHint.setMaxWidth(320);
        g.add(conceptHint, 1, 5);
        for (Node n : java.util.List.of(treasury, datePicker, method, conceptField)) {
            GridPane.setHgrow(n, Priority.ALWAYS);
        }
        g.setPadding(new Insets(10));
        dlg.getDialogPane().setContent(g);
        dlg.getDialogPane().setPrefWidth(520);
        dlg.getDialogPane().setMinWidth(460);

        dlg.showAndWait().ifPresent(bt -> {
            if (bt != okBt) return;
            payDueDate(dd.id(), treasury.getValue(), datePicker.getValue(), method.getValue(),
                    conceptField.getText(), after);
        });
    }

    private void payDueDate(String id, String treasuryCode, LocalDate date, String method, Runnable after) {
        payDueDate(id, treasuryCode, date, method, null, after);
    }

    private void payDueDate(String id, String treasuryCode, LocalDate date, String method,
                            String concept, Runnable after) {
        Task<com.benjagest.ui.model.DueDateEntry> tk = new Task<>() {
            @Override protected com.benjagest.ui.model.DueDateEntry call() throws Exception {
                return dueDateApi.pay(id, treasuryCode, date, method, concept);
            }
        };
        tk.setOnSucceeded(e -> { after.run(); com.benjagest.ui.support.RefreshBus.emit(
                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES); });
        tk.setOnFailed(e -> showError(t("duedates.fail"), msgOf(tk.getException())));
        start(tk, "due-dates-pay");
    }

    /** Editor del cuadro de vencimientos: filas (fecha + importe). */
    private void openEditSchedule(String kind, String invoiceId,
                                   java.math.BigDecimal total, Runnable after) {
        javafx.scene.control.Dialog<ButtonType> dlg = new javafx.scene.control.Dialog<>();
        dlg.setResizable(true);
        dlg.setTitle(t("duedates.edit.title"));
        ButtonType saveBt = new ButtonType(t("duedates.edit.save"),
                javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dlg.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        ObservableList<DueRow> rows = FXCollections.observableArrayList();
        rows.add(new DueRow(LocalDate.now().format(DD_FMT), total == null ? "" : total.toPlainString()));

        TableView<DueRow> tbl = new TableView<>(rows);
        tbl.setEditable(true);
        tbl.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        tbl.setPrefHeight(220);
        TableColumn<DueRow, String> colDate = new TableColumn<>(t("duedates.col.due"));
        colDate.setCellValueFactory(c -> c.getValue().date);
        colDate.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        colDate.setOnEditCommit(ev -> ev.getRowValue().date.set(ev.getNewValue()));
        TableColumn<DueRow, String> colAmt = new TableColumn<>(t("duedates.col.amount"));
        colAmt.setCellValueFactory(c -> c.getValue().amount);
        colAmt.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn());
        colAmt.setOnEditCommit(ev -> ev.getRowValue().amount.set(ev.getNewValue()));
        tbl.getColumns().setAll(java.util.List.of(colDate, colAmt));

        Button add = new Button(t("duedates.edit.add"));
        add.setOnAction(e -> rows.add(new DueRow(LocalDate.now().format(DD_FMT), "")));
        Button rem = new Button(t("duedates.edit.remove"));
        rem.setOnAction(e -> { DueRow s = tbl.getSelectionModel().getSelectedItem(); if (s != null) rows.remove(s); });
        Label hint = new Label(t("duedates.edit.hint").replace("{t}", eur(total)));
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");

        VBox box = new VBox(10, hint, new HBox(8, add, rem), tbl);
        box.setPadding(new Insets(12));
        VBox.setVgrow(tbl, Priority.ALWAYS);
        dlg.getDialogPane().setContent(box);
        dlg.getDialogPane().setPrefSize(540, 420);

        dlg.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            java.util.List<com.benjagest.ui.service.DueDateApiClient.DueDateReq> reqs = new java.util.ArrayList<>();
            for (DueRow r : rows) {
                LocalDate d = com.benjagest.ui.support.EditableCells.parseFlexibleDate(r.date.get());
                java.math.BigDecimal amt;
                try { amt = new java.math.BigDecimal(r.amount.get().replace(',', '.').trim()); }
                catch (Exception ex) { amt = null; }
                reqs.add(new com.benjagest.ui.service.DueDateApiClient.DueDateReq(d, amt, null));
            }
            Task<java.util.List<com.benjagest.ui.model.DueDateEntry>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.DueDateEntry> call() throws Exception {
                    return dueDateApi.replace(kind, invoiceId, reqs);
                }
            };
            tk.setOnSucceeded(e -> after.run());
            tk.setOnFailed(e -> showError(t("duedates.fail"), msgOf(tk.getException())));
            start(tk, "due-dates-replace");
        });
    }

    private static final DateTimeFormatter DD_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    /** Holder editable de una fila del cuadro de vencimientos. */
    private static class DueRow {
        final javafx.beans.property.SimpleStringProperty date;
        final javafx.beans.property.SimpleStringProperty amount;
        DueRow(String d, String a) {
            this.date = new javafx.beans.property.SimpleStringProperty(d);
            this.amount = new javafx.beans.property.SimpleStringProperty(a);
        }
    }

    private javafx.scene.control.ListCell<String> treasuryCell() {
        return new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) { setText(null); return; }
                setText("572".equals(item) ? t("duedates.pay.bank") : t("duedates.pay.cash"));
            }
        };
    }

    private javafx.scene.control.ListCell<String> methodCell() {
        return new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : t("duedates.method." + item));
            }
        };
    }

    private String msgOf(Throwable ex) {
        if (ex == null) return "";
        String m = ex.getMessage() == null ? ex.toString() : ex.getMessage();
        int i = m.indexOf("\"message\":\"");
        if (i >= 0) { int s = i + 11; int e = m.indexOf('"', s); if (e > s) return m.substring(s, e); }
        return m;
    }

    private String eur(java.math.BigDecimal v) {
        return CURRENCY_FORMAT.format(v == null ? java.math.BigDecimal.ZERO : v);
    }

    private void importPurchasePdf() {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(t("purchases.import.select_pdf"));
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("PDF", "*.pdf"));
        java.io.File file = chooser.showOpenDialog(root.getScene().getWindow());
        if (file == null) return;
        processSinglePurchasePdf(file, null);
    }

    /**
     * Multi-importación: FileChooser multi-select → cada PDF se procesa
     * en secuencia mostrando el diálogo de revisión con visor PDF
     * embebido. El asesor revisa/edita y guarda uno tras otro. Esto
     * mismo, hecho a mano con 30 PDFs de un trimestre, son ~15 minutos
     * de clicks; aquí queda en 2-3 minutos.
     */
    /**
     * Slice 2C — Importación con auto-detección venta/gasto.
     *
     * <p>Para cada PDF seleccionado:
     * <ol>
     *   <li>Lo extrae vía {@code pdfImportApi.uploadAndExtract}.</li>
     *   <li>Lee el campo {@code emitterNif} del primer objeto del array
     *       de extracciones.</li>
     *   <li>Si el emisor coincide con {@code selfTaxId} (NIF de la
     *       empresa del cliente actual) → es una VENTA que el cliente
     *       emitió → flujo de venta ({@link #showSalesExtractionDialog}).</li>
     *   <li>Si no coincide → es un GASTO recibido → flujo de gasto
     *       ({@link #processSinglePurchasePdf}).</li>
     * </ol>
     *
     * <p>Si {@code selfTaxId} viene vacío, todos los PDFs se asumen
     * gastos como antes. La normalización descarta espacios y
     * convierte a mayúsculas para que "24259998 N" vs "24259998N"
     * comparen igual.
     */
    private void importPdfsAuto(String selfTaxId) {
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(t("client.action.import_pdfs_auto"));
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("PDF", "*.pdf"));
        java.util.List<java.io.File> files = chooser.showOpenMultipleDialog(
                root.getScene().getWindow());
        if (files == null || files.isEmpty()) return;

        String selfNorm = normalizeNifLite(selfTaxId);
        int total = files.size();
        int salesCount = 0, expensesCount = 0;

        for (int i = 0; i < total; i++) {
            java.io.File f = files.get(i);
            String progress = "  (" + (i + 1) + "/" + total + ")";

            byte[] pdfBytes;
            try {
                pdfBytes = java.nio.file.Files.readAllBytes(f.toPath());
            } catch (Exception ex) {
                showError(t("purchases.import.fail.title"),
                        t("purchases.import.fail.body"));
                continue;
            }
            String json;
            try {
                json = uploadPdfForExtraction(f);
            } catch (Exception ex) {
                showError(t("purchases.import.fail.title"), pdfImportErrorMessage(f, ex));
                continue;
            }
            java.util.List<String> invoices = splitJsonArrayObjects(json);
            if (invoices.isEmpty()) continue;

            // Decisión por PDF (no por factura). Si el PDF tiene varias
            // facturas dentro, asumimos que comparten emisor.
            String first = invoices.get(0);
            String emitterNif = extractField(first, "emitterNif");
            String emitterNorm = normalizeNifLite(emitterNif);
            boolean isSale = !emitterNorm.isEmpty()
                    && emitterNorm.equalsIgnoreCase(selfNorm);

            for (int j = 0; j < invoices.size(); j++) {
                String label = f.getName() + progress
                        + (invoices.size() > 1
                                ? "  [" + (j + 1) + "/" + invoices.size() + "]"
                                : "");
                if (isSale) {
                    showSalesExtractionDialog(invoices.get(j), label, pdfBytes);
                    salesCount++;
                } else {
                    // Reusa el flujo de gasto con visor.
                    showExtractionResultWithViewer(invoices.get(j), label, j, pdfBytes);
                    expensesCount++;
                }
            }
        }

        // Aviso final con balance: cuántas ventas / cuántos gastos
        // se importaron. Útil porque el asesor a veces selecciona en
        // bloque y no recuerda lo que entró cada cubeta.
        if (salesCount + expensesCount > 0) {
            showInfo(t("client.import_auto.done.title"),
                    t("client.import_auto.done.body")
                            .replace("{s}", String.valueOf(salesCount))
                            .replace("{e}", String.valueOf(expensesCount)));
        }
    }

    /**
     * OCR-UPLOAD — sube el PDF al extractor en segundo plano. Antes se hacía
     * en el hilo de la pantalla: con una factura escaneada (OCR de varios
     * segundos) la ventana se quedaba congelada. Muestra una ventanita de
     * "Leyendo..." y espera con un bucle de eventos anidado, así los
     * llamantes siguen siendo secuenciales (un PDF tras otro) sin cambiar.
     */
    private String uploadPdfForExtraction(java.io.File file) throws Exception {
        return runWithWaitWindow(t("purchases.import.reading.title"),
                t("purchases.import.reading.body").replace("{f}", file.getName()),
                () -> pdfImportApi.uploadAndExtract(file));
    }

    /**
     * Ejecuta un trabajo largo en segundo plano mostrando una ventanita de
     * espera, y devuelve su resultado sin congelar la pantalla (bucle de
     * eventos anidado: el llamante sigue siendo secuencial).
     */
    private <T> T runWithWaitWindow(String title, String body,
                                    java.util.concurrent.Callable<T> work) throws Exception {
        Object loopKey = new Object();
        java.util.List<T> result = new java.util.ArrayList<>(1);
        Exception[] error = new Exception[1];
        Stage wait = new Stage();
        if (root != null && root.getScene() != null) {
            wait.initOwner(root.getScene().getWindow());
            wait.initModality(javafx.stage.Modality.WINDOW_MODAL);
        }
        wait.setTitle(title);
        javafx.scene.control.ProgressIndicator spinner = new javafx.scene.control.ProgressIndicator();
        spinner.setPrefSize(48, 48);
        Label msg = new Label(body);
        msg.setWrapText(true);
        VBox box = new VBox(14, spinner, msg);
        box.setAlignment(Pos.CENTER);
        box.setPadding(new Insets(20));
        Scene sc = new Scene(box, 420, 180);
        sc.getStylesheets().add(getClass().getResource("/com/benjagest/ui/app.css").toExternalForm());
        wait.setScene(sc);
        wait.setResizable(false);
        wait.setOnCloseRequest(javafx.event.Event::consume);
        Thread worker = new Thread(() -> {
            try {
                result.add(work.call());
            } catch (Exception ex) {
                error[0] = ex;
            }
            Platform.runLater(() -> {
                wait.close();
                Platform.exitNestedEventLoop(loopKey, null);
            });
        }, "wait-window-work");
        worker.setDaemon(true);
        wait.show();
        worker.start();
        Platform.enterNestedEventLoop(loopKey);
        if (error[0] != null) throw error[0];
        return result.isEmpty() ? null : result.get(0);
    }

    /**
     * OCR-UPLOAD — traduce el fallo de la importación a su causa real. Antes
     * un único aviso ("quizá esté escaneado o el backend caído") tapaba
     * fichero demasiado grande, espera agotada, backend parado, sesión
     * caducada y PDF sin texto, y no había forma de saber cuál era.
     */
    private String pdfImportErrorMessage(java.io.File file, Exception ex) {
        System.err.println("[pdf-import] " + file.getName() + ": " + ex);
        if (ex instanceof java.net.http.HttpTimeoutException) {
            return t("purchases.import.fail.timeout");
        }
        if (ex instanceof java.net.ConnectException) {
            return t("purchases.import.fail.offline");
        }
        String m = ex.getMessage() == null ? "" : ex.getMessage();
        if (m.startsWith("HTTP 413")) {
            long mb = Math.max(1, file.length() / (1024 * 1024));
            return t("purchases.import.fail.too_large").replace("{mb}", String.valueOf(mb));
        }
        if (m.startsWith("HTTP 422")) return t("purchases.import.fail.no_text");
        if (m.startsWith("HTTP 401") || m.startsWith("HTTP 403")) {
            return t("purchases.import.fail.session");
        }
        String detail = m.length() > 300 ? m.substring(0, 300) + "..." : m;
        return t("purchases.import.fail.body") + (detail.isBlank() ? "" : "\n\n" + detail);
    }

    /**
     * SCAN-1 — escanea una factura (una o varias páginas) con el escáner de
     * Windows, la guarda como PDF en Documentos\\BENJAGEST\\Escaneos y sigue
     * el mismo camino que un PDF importado (OCR + revisión + guardar gasto).
     */
    private void scanAndImportPurchase() {
        scanAndImport(f -> processSinglePurchasePdf(f, null));
    }

    /**
     * SCAN-VENTAS — escanear y seguir con el PDF resultante; {@code process}
     * decide si va como gasto (compras) o como factura emitida (ventas).
     */
    private void scanAndImport(java.util.function.Consumer<java.io.File> process) {
        java.nio.file.Path work;
        try {
            work = java.nio.file.Files.createTempDirectory("benjagest-scan-");
        } catch (java.io.IOException ex) {
            showError(t("scan.fail.title"), t("scan.fail.error") + "\n\n" + ex.getMessage());
            return;
        }
        java.util.List<java.nio.file.Path> pages = new java.util.ArrayList<>();
        String[] deviceId = {null};
        try {
            while (true) {
                int n = pages.size() + 1;
                com.benjagest.ui.support.ScannerService.ScanResult r;
                try {
                    r = runWithWaitWindow(t("scan.wait.title"),
                            t("scan.wait.body").replace("{n}", String.valueOf(n)),
                            () -> com.benjagest.ui.support.ScannerService.scanPage(work, deviceId[0]));
                } catch (Exception ex) {
                    r = new com.benjagest.ui.support.ScannerService.ScanResult(
                            com.benjagest.ui.support.ScannerService.Status.ERROR, null, ex.getMessage());
                }
                switch (r.status()) {
                    case OK -> {
                        pages.add(r.image());
                        if (r.deviceId() != null && !r.deviceId().isBlank()) deviceId[0] = r.deviceId();
                    }
                    case NO_SCANNER -> {
                        showError(t("scan.fail.title"), t("scan.fail.no_scanner"));
                        return;
                    }
                    case CANCELLED -> {
                        if (pages.isEmpty()) return;
                        // Canceló una página extra: vuelve a la vista previa.
                    }
                    case ERROR -> {
                        System.err.println("[scan] " + r.detail());
                        showError(t("scan.fail.title"), scanErrorMessage(r.detail()));
                        if (pages.isEmpty()) return;
                    }
                }
                ScanPreviewChoice choice = showScanPreview(pages);
                if (choice == ScanPreviewChoice.CANCEL) return;
                if (choice == ScanPreviewChoice.DONE) break;
            }
            java.nio.file.Path pdf;
            try {
                pdf = com.benjagest.ui.support.ScannerService.imagesToPdf(pages,
                        com.benjagest.ui.support.ScannerService.newScanPdfPath());
            } catch (java.io.IOException ex) {
                showError(t("scan.fail.title"), t("scan.fail.error") + "\n\n" + ex.getMessage());
                return;
            }
            process.accept(pdf.toFile());
        } finally {
            for (java.nio.file.Path pg : pages) {
                try { java.nio.file.Files.deleteIfExists(pg); } catch (java.io.IOException ignored) { }
            }
            try { java.nio.file.Files.deleteIfExists(work); } catch (java.io.IOException ignored) { }
        }
    }

    private enum ScanPreviewChoice { ANOTHER, DONE, CANCEL }

    /**
     * SCAN-2 — vista previa de las páginas escaneadas antes de leerlas, con
     * botones para girarlas (la hoja puede entrar torcida o boca abajo).
     * El giro se aplica a la imagen de verdad, así el PDF y el OCR la ven
     * derecha. Se puede ir a páginas anteriores con las flechas.
     */
    private ScanPreviewChoice showScanPreview(java.util.List<java.nio.file.Path> pages) {
        int[] idx = {pages.size() - 1};
        Dialog<ButtonType> dlg = new Dialog<>();
        dlg.setTitle(t("scan.preview.title"));
        dlg.setHeaderText(null);
        dlg.setResizable(true);
        if (root != null && root.getScene() != null) dlg.initOwner(root.getScene().getWindow());

        javafx.scene.image.ImageView view = new javafx.scene.image.ImageView();
        view.setPreserveRatio(true);
        view.setSmooth(true);
        StackPane imgBox = new StackPane(view);
        imgBox.setStyle("-fx-background-color: #f1f5f9; -fx-border-color: #cbd5e1;");
        imgBox.setMinSize(200, 200);
        view.fitWidthProperty().bind(imgBox.widthProperty().subtract(16));
        view.fitHeightProperty().bind(imgBox.heightProperty().subtract(16));

        Label pageLbl = new Label();
        Label errLbl = new Label();
        errLbl.setStyle("-fx-text-fill: #b91c1c;");
        Button prev = new Button("<");
        Button next = new Button(">");
        Runnable reload = () -> {
            java.nio.file.Path pg = pages.get(idx[0]);
            try (java.io.InputStream in = java.nio.file.Files.newInputStream(pg)) {
                view.setImage(new javafx.scene.image.Image(in));
            } catch (java.io.IOException ex) {
                view.setImage(null);
            }
            pageLbl.setText(t("scan.preview.page")
                    .replace("{n}", String.valueOf(idx[0] + 1))
                    .replace("{total}", String.valueOf(pages.size())));
            prev.setDisable(idx[0] == 0);
            next.setDisable(idx[0] >= pages.size() - 1);
        };
        prev.setOnAction(e -> { if (idx[0] > 0) { idx[0]--; reload.run(); } });
        next.setOnAction(e -> { if (idx[0] < pages.size() - 1) { idx[0]++; reload.run(); } });

        java.util.function.IntConsumer rotate = deg -> {
            try {
                com.benjagest.ui.support.ScannerService.rotateImage(pages.get(idx[0]), deg);
                errLbl.setText("");
            } catch (java.io.IOException ex) {
                errLbl.setText(t("scan.preview.rotate_fail") + " " + ex.getMessage());
            }
            reload.run();
        };
        Button left = new Button(t("scan.preview.rotate_left"));
        Button right = new Button(t("scan.preview.rotate_right"));
        Button flip = new Button(t("scan.preview.rotate_180"));
        left.setOnAction(e -> rotate.accept(270));
        right.setOnAction(e -> rotate.accept(90));
        flip.setOnAction(e -> rotate.accept(180));
        for (Button b : new Button[]{left, right, flip}) b.getStyleClass().add("primary-button");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox controls = new HBox(8, left, right, flip, spacer, prev, pageLbl, next);
        controls.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label(t("scan.preview.hint"));
        hint.getStyleClass().add("settings-hint");
        hint.setWrapText(true);
        VBox content = new VBox(10, hint, controls, errLbl, imgBox);
        VBox.setVgrow(imgBox, Priority.ALWAYS);
        content.setPadding(new Insets(12));
        content.setPrefSize(760, 820);

        ButtonType another = new ButtonType(t("scan.more.another"), ButtonBar.ButtonData.LEFT);
        ButtonType done = new ButtonType(t("scan.more.done"), ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = new ButtonType(t("common.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        dlg.getDialogPane().getButtonTypes().addAll(another, done, cancel);
        dlg.getDialogPane().setContent(content);
        dlg.getDialogPane().setPrefSize(800, 900);
        reload.run();
        ButtonType res = dlg.showAndWait().orElse(cancel);
        if (res == another) return ScanPreviewChoice.ANOTHER;
        if (res == done) return ScanPreviewChoice.DONE;
        return ScanPreviewChoice.CANCEL;
    }

    /**
     * DUP-GUARDAR (2026-12-19) — guarda un gasto y, si el servidor ve uno que
     * parece el mismo, pregunta "¿Guardar igualmente?" (por defecto NO).
     * Se llama desde el hilo de fondo; la pregunta se hace en el de JavaFX.
     * Si el usuario dice que no, devuelve el resultado con possibleDuplicate.
     */
    private com.benjagest.ui.service.PurchaseInvoiceApiClient.SaveOutcome savePurchaseConfirmingDuplicates(
            com.benjagest.ui.service.PurchaseInvoiceApiClient.SavePayload p) throws Exception {
        var outcome = purchasesApi.save(p);
        if (!outcome.possibleDuplicate()) return outcome;
        var existing = outcome.invoice();
        java.util.concurrent.CompletableFuture<Boolean> answer = new java.util.concurrent.CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                answer.complete(confirmPossibleDuplicate(existing));
            } catch (RuntimeException ex) {
                answer.complete(false);
            }
        });
        if (!answer.get()) return outcome;
        p.force = true;
        return purchasesApi.save(p);
    }

    private boolean confirmPossibleDuplicate(com.benjagest.ui.model.PurchaseInvoiceEntry e) {
        String dash = "-";
        String supplier = e == null ? dash
                : (e.supplierName() == null || e.supplierName().isBlank() ? dash : e.supplierName())
                  + (e.supplierNif() == null || e.supplierNif().isBlank() ? "" : " (" + e.supplierNif() + ")");
        String number = e == null || e.invoiceNumber() == null || e.invoiceNumber().isBlank() ? dash : e.invoiceNumber();
        String date = e == null || e.invoiceDate() == null ? dash
                : e.invoiceDate().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy"));
        String total = e == null || e.totalAmount() == null ? dash
                : String.format(java.util.Locale.forLanguageTag("es-ES"), "%,.2f \u20ac", e.totalAmount());
        ButtonType saveAnyway = new ButtonType(t("purchases.possible_dup.save_anyway"), ButtonBar.ButtonData.OK_DONE);
        ButtonType dontSave = new ButtonType(t("purchases.possible_dup.dont_save"), ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert a = new Alert(Alert.AlertType.WARNING,
                t("purchases.possible_dup.body")
                        .replace("{supplier}", supplier)
                        .replace("{number}", number)
                        .replace("{date}", date)
                        .replace("{total}", total),
                dontSave, saveAnyway);
        a.setTitle(t("purchases.possible_dup.title"));
        a.setHeaderText(t("purchases.possible_dup.title"));
        a.getDialogPane().setPrefSize(520, 330);
        ((Button) a.getDialogPane().lookupButton(saveAnyway)).setDefaultButton(false);
        ((Button) a.getDialogPane().lookupButton(dontSave)).setDefaultButton(true);
        javafx.stage.Window owner = javafx.stage.Window.getWindows().stream()
                .filter(javafx.stage.Window::isFocused).findFirst()
                .orElse(root != null && root.getScene() != null ? root.getScene().getWindow() : null);
        if (owner != null) a.initOwner(owner);
        return a.showAndWait().orElse(dontSave) == saveAnyway;
    }

    /** Traduce los errores típicos de WIA a algo que se entienda. */
    private String scanErrorMessage(String detail) {
        String d = detail == null ? "" : detail;
        String up = d.toUpperCase();
        if (up.contains("80210005") || up.contains("80210015") || up.contains("8021000A")) {
            return t("scan.fail.offline");
        }
        if (up.contains("80210006")) return t("scan.fail.busy");
        if (up.contains("80210003")) return t("scan.fail.no_paper");
        return t("scan.fail.error") + (d.isBlank() ? "" : "\n\n" + d);
    }

    /** Quita espacios y pasa a mayúsculas — útil para comparar NIFs. */
    private String normalizeNifLite(String s) {
        if (s == null) return "";
        return s.replaceAll("\\s+", "").toUpperCase();
    }

    private void importPurchasePdfsMulti() {
        // SCAN-1 — elegir de dónde sale la factura: un archivo o el escáner.
        String src = askImportSource();
        if (src == null) return;
        if ("SCAN".equals(src)) {
            scanAndImportPurchase();
            return;
        }
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(t("purchases.action.import_multi"));
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("PDF", "*.pdf"));
        java.util.List<java.io.File> files = chooser.showOpenMultipleDialog(
                root.getScene().getWindow());
        if (files == null || files.isEmpty()) return;
        // Procesado secuencial: extract async → showAndWait del diálogo
        // de revisión por cada archivo. El asesor controla el ritmo.
        int total = files.size();
        for (int i = 0; i < total; i++) {
            java.io.File f = files.get(i);
            String progress = "  (" + (i + 1) + "/" + total + ")";
            processSinglePurchasePdf(f, progress);
        }
    }

    /**
     * Procesa un único PDF: lo sube al backend para extraer, lee los
     * bytes del archivo (para el visor) y muestra el diálogo de revisión.
     * Bloquea (showAndWait) hasta que el usuario cierra el diálogo, lo
     * cual permite encadenar varios PDFs secuencialmente.
     */
    private void processSinglePurchasePdf(java.io.File file, String progressSuffix) {
        byte[] pdfBytes;
        try {
            pdfBytes = java.nio.file.Files.readAllBytes(file.toPath());
        } catch (Exception ex) {
            showError(t("purchases.import.fail.title"),
                    t("purchases.import.fail.body"));
            return;
        }
        // Extract síncrono — bloquea el flujo del multi-import para
        // que el siguiente PDF espere a que el asesor cierre este.
        String json;
        try {
            json = uploadPdfForExtraction(file);
        } catch (Exception ex) {
            showError(t("purchases.import.fail.title"), pdfImportErrorMessage(file, ex));
            return;
        }
        List<String> invoices = splitJsonArrayObjects(json);
        if (invoices.isEmpty()) {
            showError(t("purchases.import.fail.title"), t("purchases.import.fail.no_text"));
            return;
        }
        int n = invoices.size();
        for (int i = 0; i < n; i++) {
            String label = file.getName()
                    + (progressSuffix == null ? "" : progressSuffix)
                    + (n > 1 ? "  [" + (i + 1) + "/" + n + "]" : "");
            showExtractionResultWithViewer(invoices.get(i), label, i, pdfBytes);
        }
    }

    /**
     * Parte un array JSON top-level "[{...},{...}]" en una lista de
     * objetos top-level. Tolera strings con llaves escapadas dentro.
     * No es un parser JSON completo — solo necesitamos separar objetos
     * en el primer nivel del array.
     */
    private List<String> splitJsonArrayObjects(String arrayJson) {
        List<String> out = new ArrayList<>();
        if (arrayJson == null) return out;
        String s = arrayJson.trim();
        if (s.isEmpty()) return out;
        // Si nos pasan un objeto suelto (no array), tratarlo como
        // lista de 1.
        if (s.startsWith("{")) {
            out.add(s);
            return out;
        }
        int depth = 0;
        int start = -1;
        boolean inString = false;
        boolean escape = false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (escape) { escape = false; continue; }
            if (c == '\\') { escape = true; continue; }
            if (c == '"') { inString = !inString; continue; }
            if (inString) continue;
            if (c == '{') {
                if (depth == 0) start = i;
                depth++;
            } else if (c == '}') {
                depth--;
                if (depth == 0 && start >= 0) {
                    out.add(s.substring(start, i + 1));
                    start = -1;
                }
            }
        }
        return out;
    }

    /**
     * Multi-import de PDFs de ventas: el asesor selecciona varios PDFs
     * que el cliente le entregó por trimestre, y para cada uno se crea
     * un asiento contable de venta directo (sin factura legal — el
     * cliente la emitió en otro sistema). El diálogo de revisión por
     * PDF incluye el visor con la imagen del PDF a la izquierda.
     */
    /**
     * SCAN-1 — ¿la factura sale de un archivo o del escáner? Devuelve
     * "FILE", "SCAN" o null (cancelado). Lo usan compras y ventas.
     */
    private String askImportSource() {
        ButtonType fromFile = new ButtonType(t("purchases.import.source.file"), ButtonBar.ButtonData.YES);
        ButtonType fromScanner = new ButtonType(t("purchases.import.source.scan"), ButtonBar.ButtonData.NO);
        ButtonType cancel = new ButtonType(t("common.cancel"), ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert source = new Alert(Alert.AlertType.CONFIRMATION,
                t("purchases.import.source.body"), fromFile, fromScanner, cancel);
        source.setTitle(t("purchases.import.source.title"));
        source.setHeaderText(t("purchases.import.source.title"));
        if (root != null && root.getScene() != null) source.initOwner(root.getScene().getWindow());
        java.util.Optional<ButtonType> picked = source.showAndWait();
        if (picked.isEmpty() || picked.get() == cancel) return null;
        return picked.get() == fromScanner ? "SCAN" : "FILE";
    }

    private void importSalesPdfsMulti() {
        // SCAN-VENTAS — también se puede escanear la factura emitida.
        String src = askImportSource();
        if (src == null) return;
        if ("SCAN".equals(src)) {
            scanAndImport(f -> processSingleSalesPdf(f, ""));
            return;
        }
        javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
        chooser.setTitle(t("sales.action.import_multi"));
        chooser.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("PDF", "*.pdf"));
        java.util.List<java.io.File> files = chooser.showOpenMultipleDialog(
                root.getScene().getWindow());
        if (files == null || files.isEmpty()) return;
        int total = files.size();
        for (int i = 0; i < total; i++) {
            processSingleSalesPdf(files.get(i), "  (" + (i + 1) + "/" + total + ")");
        }
    }

    /** Lee un PDF de factura emitida y abre su revisión (una por factura del PDF). */
    private void processSingleSalesPdf(java.io.File f, String progress) {
        {
            byte[] bytes;
            try {
                bytes = java.nio.file.Files.readAllBytes(f.toPath());
            } catch (Exception ex) {
                showError(t("purchases.import.fail.title"),
                        t("purchases.import.fail.body"));
                return;
            }
            String json;
            try {
                json = uploadPdfForExtraction(f);
            } catch (Exception ex) {
                showError(t("purchases.import.fail.title"), pdfImportErrorMessage(f, ex));
                return;
            }
            // El extractor está enfocado en compras (NIF emisor =
            // proveedor). En ventas reinterpretamos:
            //   emitterNif/supplierName → NIF/nombre del CLIENTE.
            // Los demás campos (fecha, base, IVA, total, nº) valen igual.
            List<String> invoices = splitJsonArrayObjects(json);
            if (invoices.isEmpty()) return;
            for (int j = 0; j < invoices.size(); j++) {
                String label = f.getName() + progress
                        + (invoices.size() > 1
                                ? "  [" + (j + 1) + "/" + invoices.size() + "]"
                                : "");
                showSalesExtractionDialog(invoices.get(j), label, bytes);
            }
        }
    }

    /**
     * Muestra el texto (capa de texto) del PDF en una ventana con un TextArea
     * SELECCIONABLE, para que el usuario copie a mano lo que necesite
     * (descripción, nombre del cliente…) a los campos del formulario cuando la
     * extracción automática no acierte (petición de Benjamin 2026-07-13). NO es
     * OCR: lee la capa de texto del PDF con PDFBox; si el PDF es una imagen
     * escaneada sin texto, avisa.
     */
    private void showPdfTextPopup(byte[] pdfBytes) {
        String text;
        try {
            text = extractPdfText(pdfBytes);
        } catch (Exception ex) {
            text = null;
        }
        if (text == null || text.isBlank()) {
            showInfo(t("sales.import.copy_text"), t("sales.import.copy_text.empty"));
            return;
        }
        javafx.scene.control.TextArea ta = new javafx.scene.control.TextArea(text);
        ta.setEditable(false);
        ta.setWrapText(true);
        javafx.scene.control.Label hint = new javafx.scene.control.Label(t("sales.import.copy_text.hint"));
        hint.setWrapText(true);
        Button close = new Button(t("comp.pdf.close"));
        javafx.stage.Stage st = new javafx.stage.Stage();
        close.setOnAction(ev -> st.close());
        VBox box = new VBox(8, hint, ta, close);
        box.setPadding(new Insets(10));
        VBox.setVgrow(ta, Priority.ALWAYS);
        st.setTitle(t("sales.import.copy_text"));
        javafx.scene.Scene sc = new javafx.scene.Scene(box, 620, 720);
        try {
            sc.getStylesheets().add(getClass().getResource("/styles/app.css").toExternalForm());
        } catch (Exception ignore) {}
        st.setScene(sc);
        st.show();
    }

    /** Extrae el texto (capa de texto) de un PDF con PDFBox. Vacío si es escaneado. */
    private static String extractPdfText(byte[] pdfBytes) throws java.io.IOException {
        if (pdfBytes == null || pdfBytes.length == 0) return null;
        try (org.apache.pdfbox.pdmodel.PDDocument doc =
                     org.apache.pdfbox.Loader.loadPDF(pdfBytes)) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(doc);
        }
    }

    /**
     * Diálogo de revisión para importar 1 PDF de venta → asiento DRAFT.
     * Layout: PdfViewer a la izquierda + formulario a la derecha con
     * NIF cliente, fecha, base, IVA%, IVA, total, concepto. Botón
     * "Crear asiento" llama al backend que persiste el PDF y crea el
     * asiento contable. {@code showAndWait} bloquea para encadenar
     * varios PDFs.
     */
    private void showSalesExtractionDialog(String json, String filename, byte[] pdfBytes) {
        // Mapeo extractor → ventas:
        //   - receiverNif/receiverName = DESTINATARIO de la factura =
        //     CLIENTE en facturas emitidas (el caso normal en ventas).
        // NO caemos al emitterNif/supplierName si el receptor está vacío
        // — el emisor es el propio Benjamin, ponerlo como cliente
        // genera "Fra. X a Benjamin" que no tiene sentido. Mejor dejar
        // el campo vacío y que el usuario rellene a mano.
        // extractField devuelve "—" cuando el campo no existe en el JSON;
        // por eso isBlankOrDash() y no isBlank().
        // VENTAS: el cliente es la CONTRAPARTE (no-propia). El extractor de
        // compras EXCLUYE el NIF propio de ser "emisor" (isOwnNif→null), así que
        // en una factura EMITIDA el emitterNif detectado ES el NIF del CLIENTE.
        // (Antes se usaba receiverNif, que el extractor reserva para el
        // comprador/propio → en ventas salía vacío: bug del NIF sin rellenar,
        // reportado por Benjamin 2026-07-12.)
        String customerNif = extractField(json, "emitterNif");
        String customerName = extractField(json, "supplierName");
        if (isBlankOrDash(customerNif)) customerNif = extractField(json, "receiverNif");
        if (isBlankOrDash(customerName)) customerName = extractField(json, "receiverName");
        if (isBlankOrDash(customerNif)) customerNif = "";
        if (isBlankOrDash(customerName)) customerName = "";
        // Concepto extraído del detalle de líneas de la factura (PDF-EXTRACT-2).
        // Antes el campo se creaba vacío; ahora se pre-rellena.
        String conceptExtracted = extractField(json, "concept");
        if (isBlankOrDash(conceptExtracted)) conceptExtracted = "";
        String number = extractField(json, "invoiceNumber");
        String date = extractField(json, "invoiceDate");
        String base = extractNumber(json, "baseAmount");
        String vatPct = extractNumber(json, "vatPercent");
        String vatAmt = extractNumber(json, "vatAmount");
        String total = extractNumber(json, "totalAmount");
        // Flags rectificativa (los devuelve InvoiceFieldsExtractor):
        //   rectifying = true → el PDF dice "FACTURA RECTIFICATIVA"
        //   rectifiedInvoiceNumber = nº de la factura original que se anula
        boolean rectifying = "true".equalsIgnoreCase(extractBool(json, "rectifying"));
        String rectifiedNumber = extractField(json, "rectifiedInvoiceNumber");
        if (isBlankOrDash(rectifiedNumber)) rectifiedNumber = "";

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t("sales.import.title_prefix") + filename);
        ButtonType cancelBt = new ButtonType(t("purchases.import.action.accept"),
                ButtonBar.ButtonData.CANCEL_CLOSE);
        ButtonType saveBt = new ButtonType(t("sales.import.action.create_entry"),
                ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, cancelBt);

        // Limpiar "—" en los demás campos también para que no entren al
        // TextField como literal de guión.
        if (isBlankOrDash(number)) number = "";
        if (isBlankOrDash(date)) date = "";
        if (isBlankOrDash(base)) base = "";
        if (isBlankOrDash(vatPct)) vatPct = "";
        if (isBlankOrDash(vatAmt)) vatAmt = "";
        if (isBlankOrDash(total)) total = "";

        TextField nifField = new TextField(customerNif);
        TextField nameField = new TextField(customerName);
        TextField numberField = new TextField(number);
        TextField dateField = new TextField(date);
        TextField baseField = new TextField(base);
        TextField vatPctField = new TextField(vatPct);
        TextField vatAmtField = new TextField(vatAmt);
        TextField totalField = new TextField(total);
        TextField conceptField = new TextField(conceptExtracted);
        conceptField.setPromptText(t("purchases.import.field.concept_prompt"));

        // Controles de rectificativa:
        //   - CheckBox: detectado vs no detectado (editable)
        //   - TextField "anula factura nº": editable, prerelleno con
        //     lo que detectó el extractor.
        CheckBox rectifyingChk = new CheckBox(t("sales.import.field.rectifying"));
        rectifyingChk.setSelected(rectifying);
        TextField rectifiedField = new TextField(rectifiedNumber);
        rectifiedField.setPromptText(t("sales.import.field.rectified_prompt"));
        rectifiedField.setDisable(!rectifying);
        rectifyingChk.selectedProperty().addListener(
                (obs, old, val) -> rectifiedField.setDisable(!val));

        // Pre-rellenar concepto: la DESCRIPCIÓN extraída del PDF tiene prioridad
        // (ya está en conceptField). Solo si NO se extrajo concepto se usa un
        // genérico "Fra. {nº} a {cliente}". Antes este bloque SOBRESCRIBÍA
        // siempre el concepto extraído (bug reportado por Benjamin 2026-07-13:
        // salía "Fra. FRA-2026-0009 a C/ HERRERÍA 59" en vez de la descripción).
        //   Rectificativa: "Fra. rectificativa {nº} a {cliente} (anula {original})"
        if (conceptExtracted.isBlank()) {
            StringBuilder pre = new StringBuilder();
            if (rectifying) pre.append("Fra. rectificativa ");
            else pre.append("Fra. ");
            if (!number.isBlank()) pre.append(number);
            if (!customerName.isBlank()) {
                if (pre.length() > "Fra. ".length()) pre.append(" ");
                pre.append("a ").append(customerName);
            }
            if (rectifying && !rectifiedNumber.isBlank()) {
                pre.append(" (anula ").append(rectifiedNumber).append(")");
            }
            if (pre.length() > "Fra. ".length()) conceptField.setText(pre.toString());
        }

        for (TextField tf : new TextField[]{
                nifField, nameField, numberField, dateField, baseField,
                vatPctField, vatAmtField, totalField, conceptField, rectifiedField}) {
            tf.setPrefColumnCount(32);
        }
        GridPane g = new GridPane();
        g.setHgap(12); g.setVgap(8);
        int row = 0;
        g.add(new Label(t("sales.import.field.customer_nif")), 0, row); g.add(nifField, 1, row++);
        g.add(new Label(t("sales.import.field.customer_name")), 0, row); g.add(nameField, 1, row++);
        g.add(new Label(t("purchases.import.field.number")), 0, row); g.add(numberField, 1, row++);
        g.add(new Label(t("purchases.import.field.date")), 0, row); g.add(dateField, 1, row++);
        g.add(new Label(t("purchases.import.field.base")), 0, row); g.add(baseField, 1, row++);
        g.add(new Label(t("purchases.import.field.vat_pct")), 0, row); g.add(vatPctField, 1, row++);
        g.add(new Label(t("purchases.import.field.vat_amount")), 0, row); g.add(vatAmtField, 1, row++);
        g.add(new Label(t("purchases.import.field.total")), 0, row); g.add(totalField, 1, row++);
        g.add(new Label(t("purchases.import.field.concept")), 0, row); g.add(conceptField, 1, row++);
        // Bloque rectificativa al final.
        g.add(rectifyingChk, 0, row, 2, 1); row++;
        g.add(new Label(t("sales.import.field.rectified_label")), 0, row); g.add(rectifiedField, 1, row++);

        // Montaje con visor.
        com.benjagest.ui.support.PdfViewer viewer = new com.benjagest.ui.support.PdfViewer();
        viewer.loadFromBytes(pdfBytes);
        viewer.attachAutoDispose();
        viewer.setPrefWidth(550);
        javafx.scene.control.ScrollPane formScroll =
                new javafx.scene.control.ScrollPane(g);
        formScroll.setFitToWidth(true);
        formScroll.setStyle("-fx-background-color: transparent;");
        // "Copiar texto del PDF": muestra el texto del PDF (capa de texto, vía
        // PDFBox) seleccionable, para copiar a mano la descripción o el nombre
        // del cliente a los campos cuando la extracción no acierte (petición de
        // Benjamin 2026-07-13). Controles arriba (patrón Slice 3V).
        Button copyTextBtn = new Button(t("sales.import.copy_text"));
        copyTextBtn.setOnAction(e -> showPdfTextPopup(pdfBytes));
        VBox formSide = new VBox(8, copyTextBtn, formScroll);
        formSide.setPadding(new Insets(6));
        VBox.setVgrow(formScroll, Priority.ALWAYS);
        javafx.scene.control.SplitPane split =
                new javafx.scene.control.SplitPane(viewer, formSide);
        split.setDividerPositions(0.55);
        // Sin wrap externo: el visor PDF ya tiene su propio ScrollPane y
        // el formulario tiene formScroll. installDialog estándar añadía
        // un tercer ScrollPane que obligaba a scrollear "dos ventanas"
        // para llegar al final de un PDF con zoom alto.
        installDialogNoWrap(dialog, split);
        dialog.getDialogPane().setPrefSize(1200, 720);

        Button saveBtn = (Button) dialog.getDialogPane().lookupButton(saveBt);
        saveBtn.getStyleClass().add("button-primary");
        saveBtn.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            ev.consume();
            java.time.LocalDate invDate = parseDateSafe(dateField.getText());
            if (invDate == null) {
                showError(t("sales.import.fail.title"),
                        t("sales.import.fail.missing.body"));
                return;
            }
            java.math.BigDecimal baseAmt = parseDecimalSafe(baseField.getText());
            java.math.BigDecimal vatPctV = parseDecimalSafe(vatPctField.getText());
            java.math.BigDecimal vatAmtV = parseDecimalSafe(vatAmtField.getText());
            java.math.BigDecimal totalAmt = parseDecimalSafe(totalField.getText());
            if (baseAmt == null || vatAmtV == null || totalAmt == null) {
                showError(t("sales.import.fail.title"),
                        t("sales.import.fail.missing.body"));
                return;
            }
            final String nif = nullIfBlank(nifField.getText());
            final String name = nullIfBlank(nameField.getText());
            final String invoiceNum = nullIfBlank(numberField.getText());
            final String concept = nullIfBlank(conceptField.getText());
            final boolean isRect = rectifyingChk.isSelected();
            final String rectifiedNum = nullIfBlank(rectifiedField.getText());
            Task<com.benjagest.ui.service.AccountingApiClient.SalesImportResult> task = new Task<>() {
                @Override
                protected com.benjagest.ui.service.AccountingApiClient.SalesImportResult call()
                        throws Exception {
                    return accountingApiClient.importSalesFromPdf(
                            nif, name, invDate,
                            baseAmt, vatPctV, vatAmtV,
                            java.math.BigDecimal.ZERO, totalAmt,
                            invoiceNum, concept, pdfBytes,
                            isRect, rectifiedNum);
                }
            };
            task.setOnSucceeded(e -> {
                // Asiento creado → refrescamos Diario y Por validar.
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                        com.benjagest.ui.support.RefreshBus.TOPIC_SALES);
                dialog.setResult(saveBt);
                dialog.close();
            });
            task.setOnFailed(e -> {
                // Mostramos el mensaje real del backend cuando lo hay
                // (p. ej. "No hay ejercicio fiscal OPEN para esa fecha"),
                // no solo un toast genérico. Hace mucho más fácil
                // diagnosticar problemas de configuración del cliente.
                Throwable ex = task.getException();
                String detail = ex == null ? null : ex.getMessage();
                showError(t("sales.import.fail.title"),
                        detail == null || detail.isBlank()
                                ? t("sales.import.fail.body")
                                : detail);
            });
            start(task, "sales-pdf-import");
        });

        dialog.showAndWait();
    }

    /**
     * Wrapper para que la multi-importación pase los bytes del PDF al
     * diálogo. Cuando hay bytes, el diálogo monta un visor PDF a la
     * izquierda del formulario.
     */
    private void showExtractionResultWithViewer(String json, String filename,
                                                  int invoiceIndex, byte[] pdfBytes) {
        currentExtractionPdfBytes = pdfBytes;
        try {
            showExtractionResult(json, filename, invoiceIndex);
        } finally {
            currentExtractionPdfBytes = null;
        }
    }

    /** Bytes del PDF de la factura en curso de revisión (para el visor). */
    private byte[] currentExtractionPdfBytes;

    private void showExtractionResult(String json, String filename, int invoiceIndex) {
        // Diálogo EDITABLE: el usuario corrige los campos que el
        // extractor no acertó y puede guardar la corrección como
        // plantilla para futuras facturas del mismo NIF de proveedor.
        String supplier = extractField(json, "supplierName");
        String emitter = extractField(json, "emitterNif");
        String number = extractField(json, "invoiceNumber");
        String date = extractField(json, "invoiceDate");
        String base = extractNumber(json, "baseAmount");
        String vatPct = extractNumber(json, "vatPercent");
        String vatAmt = extractNumber(json, "vatAmount");
        String total = extractNumber(json, "totalAmount");
        String confidence = extractField(json, "confidence");
        String hash = extractField(json, "documentSha256");

        // Valores originales (para detectar si el usuario modificó)
        String origSupplier = supplier;
        String origVatPct = vatPct;

        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t("purchases.import.result_prefix") + filename);
        ButtonType acceptBt = new ButtonType(t("purchases.import.action.accept"),
                ButtonBar.ButtonData.CANCEL_CLOSE);
        ButtonType saveExpenseBt = new ButtonType(t("purchases.import.action.save_expense"),
                ButtonBar.ButtonData.OK_DONE);
        ButtonType saveTemplateBt = new ButtonType(t("purchases.import.action.save_template"),
                ButtonBar.ButtonData.LEFT);
        dialog.getDialogPane().getButtonTypes().addAll(
                saveTemplateBt, saveExpenseBt, acceptBt);

        TextField supplierField = new TextField(supplier);
        TextField emitterField = new TextField(emitter);
        TextField numberField = new TextField(number);
        TextField dateField = new TextField(date);
        TextField baseField = new TextField(base);
        TextField vatPctField = new TextField(vatPct);
        TextField vatAmtField = new TextField(vatAmt);
        TextField totalField = new TextField(total);
        // Concepto del gasto — el asesor escribe qué fue ese gasto
        // (p. ej. "Material de oficina") y eso aparece en la línea 6xx
        // del asiento contable. Si lo deja vacío, se genera un fallback.
        // PDF-EXTRACT-2: se precarga con el primer concepto del detalle
        // que el extractor haya leído del PDF (editable).
        TextField conceptField = new TextField();
        conceptField.setPromptText(t("purchases.import.field.concept_prompt"));
        String extractedConcept = extractField(json, "concept");
        if (!isBlankOrDash(extractedConcept)) conceptField.setText(extractedConcept);
        for (TextField tf : new TextField[]{
                supplierField, emitterField, numberField, dateField,
                baseField, vatPctField, vatAmtField, totalField,
                conceptField}) {
            tf.setPrefColumnCount(32);
        }

        GridPane g = new GridPane();
        g.setHgap(12); g.setVgap(8);
        int row = 0;
        g.add(new Label(t("purchases.import.field.supplier")), 0, row); g.add(supplierField, 1, row++);
        g.add(new Label(t("purchases.import.field.emitter_nif")), 0, row); g.add(emitterField, 1, row++);
        g.add(new Label(t("purchases.import.field.number")), 0, row); g.add(numberField, 1, row++);
        g.add(new Label(t("purchases.import.field.date")), 0, row); g.add(dateField, 1, row++);
        g.add(new Label(t("purchases.import.field.base")), 0, row); g.add(baseField, 1, row++);
        g.add(new Label(t("purchases.import.field.vat_pct")), 0, row); g.add(vatPctField, 1, row++);
        g.add(new Label(t("purchases.import.field.vat_amount")), 0, row); g.add(vatAmtField, 1, row++);
        g.add(new Label(t("purchases.import.field.total")), 0, row); g.add(totalField, 1, row++);
        g.add(new Label(t("purchases.import.field.concept")), 0, row); g.add(conceptField, 1, row++);
        g.add(new Separator(), 0, row++, 2, 1);
        Label confLabel = new Label(confidenceLabel(confidence));
        confLabel.getStyleClass().add("settings-section-title");
        g.add(new Label(t("purchases.import.field.confidence")), 0, row); g.add(confLabel, 1, row++);

        Label tip = new Label(t("purchases.import.tip.edit"));
        tip.setWrapText(true);
        tip.getStyleClass().add("settings-hint");
        g.add(tip, 0, row++, 2, 1);

        if (hash != null && hash.length() > 16) {
            Label hashShort = new Label(t("purchases.import.field.hash") + " " + hash.substring(0, 16) + "…");
            hashShort.getStyleClass().add("settings-hint");
            g.add(hashShort, 0, row++, 2, 1);
        }

        // Si la multi-importación cargó bytes del PDF, montamos un visor a
        // la izquierda del formulario (SplitPane). Sin bytes, el diálogo
        // sale como hasta ahora — sin cambios.
        if (currentExtractionPdfBytes != null && currentExtractionPdfBytes.length > 0) {
            com.benjagest.ui.support.PdfViewer viewer =
                    new com.benjagest.ui.support.PdfViewer();
            viewer.loadFromBytes(currentExtractionPdfBytes);
            viewer.attachAutoDispose();
            viewer.setPrefWidth(550);
            javafx.scene.control.ScrollPane formScroll =
                    new javafx.scene.control.ScrollPane(g);
            formScroll.setFitToWidth(true);
            formScroll.setStyle("-fx-background-color: transparent;");
            // "Copiar texto del PDF": igual que en el modal de ventas
            // (showSalesExtractionDialog). Muestra la capa de texto del PDF
            // seleccionable para copiar a mano lo que la extracción no acertó
            // (proveedor, concepto, NIF…). Faltaba en compras: el flujo de
            // "Importar PDFs" lo tenía para facturas emitidas pero no para las
            // recibidas (petición de Benjamin 2026-07-17). Reutiliza la misma
            // clave i18n y el mismo popup.
            Button copyTextBtn = new Button(t("sales.import.copy_text"));
            copyTextBtn.setOnAction(e -> showPdfTextPopup(currentExtractionPdfBytes));
            VBox formSide = new VBox(8, copyTextBtn, formScroll);
            formSide.setPadding(new Insets(6));
            VBox.setVgrow(formScroll, Priority.ALWAYS);
            javafx.scene.control.SplitPane split =
                    new javafx.scene.control.SplitPane(viewer, formSide);
            split.setDividerPositions(0.55);
            // Sin wrap externo (mismo motivo que en ventas): evita el
            // doble scroll del visor PDF + formulario dentro de otro
            // ScrollPane mayor.
            installDialogNoWrap(dialog, split);
            dialog.getDialogPane().setPrefSize(1200, 720);
        } else {
            installDialog(dialog, g);
            dialog.getDialogPane().setPrefWidth(620);
        }

        // Botón "Guardar plantilla" deshabilitado si NI el extractor ni el
        // usuario han informado un NIF — sin ningún NIF no hay clave de
        // búsqueda posible.
        final String detectedNif = (emitter == null) ? "" : emitter.trim();
        Button saveBtn = (Button) dialog.getDialogPane().lookupButton(saveTemplateBt);
        Runnable refreshSaveEnabled = () -> {
            String corr = emitterField.getText() == null ? "" : emitterField.getText().trim();
            saveBtn.setDisable(detectedNif.isEmpty() && corr.isEmpty());
        };
        refreshSaveEnabled.run();
        emitterField.textProperty().addListener((o, ov, nv) -> refreshSaveEnabled.run());

        saveBtn.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            ev.consume(); // no cerrar
            // Componer rules JSON con los valores fijos. CLAVE de diseño:
            // la plantilla se busca por el NIF que DETECTA el extractor
            // (aunque sea el equivocado, p. ej. el LU de Amazon en vez del
            // W español). Si el usuario corrige el NIF en el modal, ese
            // NIF corregido se guarda como regla `emitterNif` para que
            // futuras importaciones (que detectarán otra vez lo mismo)
            // muestren el NIF correcto. Así la corrección sobrevive al
            // hecho de que el extractor falle de forma consistente.
            StringBuilder rules = new StringBuilder("{");
            boolean first = true;
            String sName = supplierField.getText();
            if (sName != null && !sName.isBlank()) {
                rules.append("\"supplierName\":\"").append(sName.replace("\"", "\\\"")).append("\"");
                first = false;
            }
            String pct = vatPctField.getText();
            if (pct != null && !pct.isBlank() && !pct.equals("—")) {
                if (!first) rules.append(",");
                rules.append("\"vatPercent\":\"").append(pct.trim()).append("\"");
                first = false;
            }
            String correctedNif = emitterField.getText() == null ? "" : emitterField.getText().trim();
            if (!correctedNif.isEmpty() && !correctedNif.equalsIgnoreCase(detectedNif)) {
                if (!first) rules.append(",");
                rules.append("\"emitterNif\":\"").append(correctedNif.replace("\"", "\\\"")).append("\"");
            }
            rules.append("}");
            // Llave de búsqueda: el detectado si existe; si el extractor no
            // detectó nada, caemos al corregido como llave (caso raro).
            String lookupNif = detectedNif.isEmpty() ? correctedNif : detectedNif;
            Task<Void> task = new Task<>() {
                @Override protected Void call() throws Exception {
                    pdfImportApi.saveTemplate(lookupNif, sName, rules.toString());
                    return null;
                }
            };
            task.setOnSucceeded(e -> showInfo(t("purchases.import.template_saved.title"),
                    t("purchases.import.template_saved.body") + " " + lookupNif));
            task.setOnFailed(e -> showError(t("purchases.import.template_failed.title"),
                    t("purchases.import.template_failed.body")));
            start(task, "pdf-template-save");
        });

        // Botón "Guardar gasto" — persiste la factura como purchase_invoice,
        // intenta crear asiento contable (si la empresa tiene PGC + fiscal
        // year), maneja dedup 409. Cierra el diálogo en éxito.
        Button saveExpense = (Button) dialog.getDialogPane().lookupButton(saveExpenseBt);
        saveExpense.getStyleClass().add("button-primary");
        saveExpense.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            ev.consume();
            if (!ensureBillingAllowed(false)) return; // AGR-2: alta de compra
            var payload = new com.benjagest.ui.service.PurchaseInvoiceApiClient.SavePayload();
            payload.supplierNif = nullIfBlank(emitterField.getText());
            payload.supplierName = nullIfBlank(supplierField.getText());
            payload.invoiceNumber = nullIfBlank(numberField.getText());
            payload.invoiceDate = parseDateSafe(dateField.getText());
            payload.baseAmount = parseDecimalSafe(baseField.getText());
            payload.vatPercent = parseDecimalSafe(vatPctField.getText());
            payload.vatAmount = parseDecimalSafe(vatAmtField.getText());
            payload.totalAmount = parseDecimalSafe(totalField.getText());
            payload.documentSha256 = nullIfBlank(hash);
            payload.invoiceIndexInPdf = invoiceIndex;
            payload.concept = nullIfBlank(conceptField.getText());
            // Validación mínima: necesitamos al menos total o base+iva.
            if (payload.totalAmount == null
                    && (payload.baseAmount == null || payload.vatAmount == null)) {
                showError(t("purchases.save.fail.missing.title"),
                        t("purchases.save.fail.missing.body"));
                return;
            }
            Task<com.benjagest.ui.service.PurchaseInvoiceApiClient.SaveOutcome> task = new Task<>() {
                @Override
                protected com.benjagest.ui.service.PurchaseInvoiceApiClient.SaveOutcome call()
                        throws Exception {
                    return savePurchaseConfirmingDuplicates(payload);
                }
            };
            task.setOnSucceeded(e -> {
                var outcome = task.getValue();
                if (outcome.possibleDuplicate()) {
                    // DUP-GUARDAR: "No guardar" — la revisión sigue abierta.
                    return;
                }
                if (outcome.duplicate()) {
                    showInfo(t("purchases.save.duplicate.title"),
                            t("purchases.save.duplicate.body"));
                } else {
                    showInfo(t("purchases.save.ok.title"),
                            t("purchases.save.ok.body"));
                    // El gasto generó factura + asiento contable. Avisamos
                    // a las pantallas de Compras y Diario.
                    com.benjagest.ui.support.RefreshBus.emit(
                            com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                            com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                }
                dialog.setResult(saveExpenseBt);
                dialog.close();
            });
            task.setOnFailed(e -> {
                // Mensaje real del backend cuando lo hay (p. ej.
                // "No hay ejercicio fiscal OPEN" o
                // "No se pudo crear la sub-cuenta del proveedor").
                Throwable ex = task.getException();
                String detail = ex == null ? null : ex.getMessage();
                showError(t("purchases.save.fail.title"),
                        detail == null || detail.isBlank()
                                ? t("purchases.save.fail.body")
                                : detail);
            });
            start(task, "purchase-invoice-save");
        });

        dialog.showAndWait();
    }

    /** Parser seguro para BigDecimal; admite coma o punto decimal y "—". */
    private java.math.BigDecimal parseDecimalSafe(String text) {
        if (text == null || text.isBlank() || "—".equals(text.trim())) return null;
        try { return new java.math.BigDecimal(text.trim().replace(",", ".")); }
        catch (Exception ex) { return null; }
    }

    private String nullIfBlank(String s) {
        return (s == null || s.isBlank()) ? null : s.trim();
    }

    private String confidenceLabel(String code) {
        if (code == null || code.isBlank()) return "—";
        return switch (code) {
            case "HIGH" -> "✓ " + t("purchases.import.confidence.high");
            case "MEDIUM" -> "⚠ " + t("purchases.import.confidence.medium");
            case "LOW" -> "✗ " + t("purchases.import.confidence.low");
            default -> code;
        };
    }

    private String extractField(String json, String field) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + field + "\"\\s*:\\s*\"([^\"]*)\"")
                .matcher(json);
        return m.find() ? m.group(1) : "—";
    }

    /** "—" o cadena vacía → true. Usado por fallbacks de extractField. */
    private boolean isBlankOrDash(String s) {
        return s == null || s.isBlank() || "—".equals(s.trim());
    }

    /**
     * Extrae un booleano del JSON ({@code "campo": true|false}). Para
     * flags como {@code rectifying} en el resultado del extractor.
     */
    private String extractBool(String json, String field) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + field + "\"\\s*:\\s*(true|false)")
                .matcher(json);
        return m.find() ? m.group(1) : "false";
    }

    private String extractNumber(String json, String field) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + field + "\"\\s*:\\s*([0-9.\\-]+)")
                .matcher(json);
        return m.find() ? m.group(1) : "—";
    }

    // ===================================================================
    //  Pantalla Fichajes (Slice C4 — RD 8/2019)
    // ===================================================================

    private final com.benjagest.ui.service.TimeClockApiClient timeClockApi =
            new com.benjagest.ui.service.TimeClockApiClient();
    private TableView<com.benjagest.ui.model.TimeClockEntry> timeClockTable;
    // FJ-3 — banner + botones del fichaje, para resaltar el que toca segun la jornada.
    private Label timeClockSuggestBanner;
    // FJ — enlace para reactivar los botones cuando se desactivan los no sugeridos.
    private javafx.scene.control.Hyperlink timeClockOverrideLink;
    private final java.util.Map<String, Button> timeClockPunchButtons = new java.util.HashMap<>();

    private void showTimeClock() {
        // EMP-USER-MAP: el employeeId NO es el userId. Buscamos primero
        // la ficha en `employees` por (user_id, company_id). Si el
        // usuario no tiene ficha (típico de OWNERs de empresa que nunca
        // se dieron de alta como empleado), pintamos pantalla amigable
        // con instrucciones en lugar de explotar al primer fichaje.
        Task<com.benjagest.ui.service.TimeClockApiClient.MyEmployee> resolve = new Task<>() {
            @Override
            protected com.benjagest.ui.service.TimeClockApiClient.MyEmployee call() throws Exception {
                return timeClockApi.me();
            }
        };
        resolve.setOnSucceeded(ev -> renderTimeClock(resolve.getValue()));
        resolve.setOnFailed(ev -> {
            Throwable err = resolve.getException();
            if (err instanceof com.benjagest.ui.service.TimeClockApiClient.NotEnrolledException nee) {
                renderTimeClockNotEnrolled(nee.getMessage());
            } else {
                setCenterAnimated(scroll(errorPanel(t("timeclock.fail.title"))));
            }
        });
        start(resolve, "timeclock-resolve-employee");
    }

    /** Pinta una pantalla amigable cuando el usuario no tiene ficha de
     *  empleado en la empresa activa — no puede fichar hasta que el
     *  admin lo dé de alta en Personal > Empleados. */
    private void renderTimeClockNotEnrolled(String backendMsg) {
        Label header = label(t("timeclock.header"), "settings-section-title");
        Label icon = new Label("⚠");
        icon.setStyle("-fx-font-size: 48px;");
        Label title = new Label(t("timeclock.not_enrolled.title"));
        title.getStyleClass().add("settings-section-title");
        Label body = new Label(backendMsg != null && !backendMsg.isBlank()
                ? backendMsg
                : t("timeclock.not_enrolled.body"));
        body.setWrapText(true);
        body.getStyleClass().add("settings-hint");
        VBox notice = new VBox(12, icon, title, body);
        notice.setPadding(new Insets(40));
        notice.setAlignment(Pos.CENTER);
        VBox content = new VBox(16, header, notice);
        content.setPadding(new Insets(20));
        setCenterAnimated(scroll(content));
    }

    private void renderTimeClock(com.benjagest.ui.service.TimeClockApiClient.MyEmployee me) {
        String employeeId = me.employeeId();
        // Header explicativo: contexto legal RD 8/2019 y aclaración de
        // que el CSV emitido al fichar sirve para verificación pública.
        Label header = label(t("timeclock.header"), "settings-section-title");
        Label hint = new Label(t("timeclock.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        // Bloque grande con botones de fichaje. Tamaño visible para
        // que sirva también en kiosko (los empleados fichan rápido).
        Button inBtn = bigPunchButton(t("timeclock.action.in"), "fas-sign-in-alt", "IN", employeeId);
        Button outBtn = bigPunchButton(t("timeclock.action.out"), "fas-sign-out-alt", "OUT", employeeId);
        Button breakStartBtn = bigPunchButton(t("timeclock.action.break_start"), "fas-coffee", "BREAK_START", employeeId);
        Button breakEndBtn = bigPunchButton(t("timeclock.action.break_end"), "fas-utensils", "BREAK_END", employeeId);
        HBox punchRow = new HBox(12, inBtn, outBtn, breakStartBtn, breakEndBtn);

        // FJ-3 — registro de botones para poder resaltar el que toca + banner de sugerencia.
        timeClockPunchButtons.clear();
        timeClockPunchButtons.put("IN", inBtn);
        timeClockPunchButtons.put("OUT", outBtn);
        timeClockPunchButtons.put("BREAK_START", breakStartBtn);
        timeClockPunchButtons.put("BREAK_END", breakEndBtn);
        timeClockSuggestBanner = new Label();
        timeClockSuggestBanner.setWrapText(true);
        timeClockSuggestBanner.setMaxWidth(Double.MAX_VALUE);
        timeClockSuggestBanner.setManaged(false);
        timeClockSuggestBanner.setVisible(false);
        // FJ — "Fichar otra cosa": reactiva los botones desactivados (desviación real).
        timeClockOverrideLink = new javafx.scene.control.Hyperlink(t("timeclock.suggest.override"));
        timeClockOverrideLink.setManaged(false);
        timeClockOverrideLink.setVisible(false);
        timeClockOverrideLink.setOnAction(ev -> {
            timeClockPunchButtons.values().forEach(b -> b.setDisable(false));
            timeClockOverrideLink.setManaged(false);
            timeClockOverrideLink.setVisible(false);
        });

        // Listado últimos N fichajes del empleado.
        timeClockTable = new TableView<>();
        timeClockTable.getStyleClass().add("data-table");
        timeClockTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        timeClockTable.setPlaceholder(new Label(t("timeclock.placeholder.empty")));

        TableColumn<com.benjagest.ui.model.TimeClockEntry, String> colWhen =
                new TableColumn<>(t("timeclock.col.when"));
        colWhen.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().eventTimeIso()));
        colWhen.setPrefWidth(200);
        colWhen.setComparator(ISO_DATE_COMPARATOR);
        TableColumn<com.benjagest.ui.model.TimeClockEntry, String> colType =
                new TableColumn<>(t("timeclock.col.type"));
        colType.setCellValueFactory(c -> new SimpleStringProperty(localizedPunchType(c.getValue().eventType())));
        colType.setPrefWidth(150);
        TableColumn<com.benjagest.ui.model.TimeClockEntry, String> colOrigin =
                new TableColumn<>(t("timeclock.col.origin"));
        colOrigin.setCellValueFactory(c -> new SimpleStringProperty(localizedEnum("timeclock_origin", c.getValue().origin())));
        colOrigin.setPrefWidth(100);
        TableColumn<com.benjagest.ui.model.TimeClockEntry, String> colStatus =
                new TableColumn<>(t("timeclock.col.status"));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(localizedEnum("timeclock_status", c.getValue().status())));
        colStatus.setPrefWidth(110);
        timeClockTable.getColumns().addAll(java.util.List.of(colWhen, colType, colOrigin, colStatus));

        Button refresh = new Button(t("timeclock.action.refresh"));
        refresh.setGraphic(icon("fas-sync"));
        refresh.setOnAction(ev -> reloadTimeClock(employeeId));

        // Bloque de exportación para Inspección de Trabajo / Hacienda.
        // Defaults: trimestre actual completo (lo más habitual).
        Label exportTitle = label(t("timeclock.export.title"), "settings-section-title");
        Label exportHint = new Label(t("timeclock.export.hint"));
        exportHint.setWrapText(true);
        exportHint.getStyleClass().add("settings-hint");
        java.time.LocalDate today = java.time.LocalDate.now();
        int quarter = (today.getMonthValue() - 1) / 3;
        java.time.LocalDate quarterStart = java.time.LocalDate.of(today.getYear(), quarter * 3 + 1, 1);
        java.time.LocalDate quarterEnd = quarterStart.plusMonths(3).minusDays(1);
        DatePicker fromPicker = new DatePicker(quarterStart);
        DatePicker toPicker = new DatePicker(quarterEnd);
        Label fromLbl = new Label(t("timeclock.export.from"));
        Label toLbl = new Label(t("timeclock.export.to"));
        Button exportPdfBtn = new Button(t("timeclock.export.pdf"));
        exportPdfBtn.setGraphic(icon("fas-file-pdf"));
        exportPdfBtn.getStyleClass().add("button-primary");
        exportPdfBtn.setOnAction(ev -> downloadTimeClockExport("pdf",
                fromPicker.getValue(), toPicker.getValue(), employeeId));
        Button exportCsvBtn = new Button(t("timeclock.export.csv"));
        exportCsvBtn.setGraphic(icon("fas-file-csv"));
        exportCsvBtn.setOnAction(ev -> downloadTimeClockExport("csv",
                fromPicker.getValue(), toPicker.getValue(), employeeId));
        HBox exportRow = new HBox(8, fromLbl, fromPicker, toLbl, toPicker,
                exportPdfBtn, exportCsvBtn);
        exportRow.setAlignment(Pos.CENTER_LEFT);
        VBox exportBlock = new VBox(8, exportTitle, exportHint, exportRow);

        VBox body = new VBox(16, header, hint, timeClockSuggestBanner, punchRow, timeClockOverrideLink,
                refresh, timeClockTable,
                new Separator(), exportBlock);
        body.setPadding(new Insets(20));

        setCenterAnimated(scroll(body));
        reloadTimeClock(employeeId);
        refreshTimeClockSuggestion();
        // NOTIF-RT — refresco en vivo de la lista + sugerencia cuando llega un fichaje.
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_TIMECLOCK,
                () -> { reloadTimeClock(employeeId); refreshTimeClockSuggestion(); },
                timeClockTable);
    }

    /**
     * FJ-3 — Pide la sugerencia de "que toca fichar ahora" segun la jornada
     * asignada y, si estamos en ventana (+/-15 min), resalta ese boton y muestra
     * un banner. Fuera de ventana o jornada completa: banner suave. Sin jornada
     * hoy: no muestra nada (todos los botones normales). Nunca bloquea ni rompe
     * el fichaje si la sugerencia falla.
     */
    private void refreshTimeClockSuggestion() {
        if (timeClockSuggestBanner == null) return;
        Task<com.benjagest.ui.service.TimeClockApiClient.Suggestion> task = new Task<>() {
            @Override protected com.benjagest.ui.service.TimeClockApiClient.Suggestion call() throws Exception {
                return timeClockApi.suggestion();
            }
        };
        task.setOnSucceeded(ev -> applyTimeClockSuggestion(task.getValue()));
        task.setOnFailed(ev -> applyTimeClockSuggestion(null)); // silencioso
        start(task, "timeclock-suggestion");
    }

    private void applyTimeClockSuggestion(com.benjagest.ui.service.TimeClockApiClient.Suggestion s) {
        // Reset: limpia resaltado y reactiva todos los botones; oculta el override.
        timeClockPunchButtons.values().forEach(b -> {
            b.getStyleClass().remove("punch-suggested");
            b.setDisable(false);
        });
        if (timeClockOverrideLink != null) {
            timeClockOverrideLink.setManaged(false);
            timeClockOverrideLink.setVisible(false);
        }
        Label banner = timeClockSuggestBanner;
        banner.getStyleClass().removeAll("suggest-banner", "suggest-banner-soft");
        if (s == null || !s.hasSchedule()) {
            banner.setManaged(false);
            banner.setVisible(false);
            return;
        }
        banner.setManaged(true);
        banner.setVisible(true);
        if (!s.hasAction()) { // jornada completa
            banner.getStyleClass().addAll("suggest-banner", "suggest-banner-soft");
            banner.setText(t("timeclock.suggest.completed"));
            return;
        }
        String actionLabel = localizedPunchType(s.action());
        if (s.inWindow()) {
            banner.getStyleClass().add("suggest-banner");
            banner.setText(t("timeclock.suggest.now").replace("{action}", actionLabel)
                    + "  " + t("timeclock.suggest.scheduled")
                            .replace("{time}", nz(s.scheduledTime()))
                            .replace("{from}", nz(s.windowFrom()))
                            .replace("{to}", nz(s.windowTo())));
            Button b = timeClockPunchButtons.get(s.action());
            if (b != null && !b.getStyleClass().contains("punch-suggested")) {
                b.getStyleClass().add("punch-suggested");
            }
            // CONTENDO: solo el botón que toca. Desactiva los demás para no confundir;
            // "Fichar otra cosa" los reactiva (desviación real, RD 8/2019).
            timeClockPunchButtons.forEach((code, btn) -> btn.setDisable(!code.equals(s.action())));
            if (timeClockOverrideLink != null) {
                timeClockOverrideLink.setManaged(true);
                timeClockOverrideLink.setVisible(true);
            }
        } else {
            banner.getStyleClass().addAll("suggest-banner", "suggest-banner-soft");
            banner.setText(t("timeclock.suggest.next").replace("{action}", actionLabel)
                            .replace("{time}", nz(s.scheduledTime()))
                    + "  " + t("timeclock.suggest.next_hint").replace("{from}", nz(s.windowFrom())));
        }
    }

    private static String nz(String s) { return s == null ? "" : s; }

    /** Descarga el export de fichajes y ofrece guardarlo. */
    private void downloadTimeClockExport(String format,
                                          java.time.LocalDate from, java.time.LocalDate to,
                                          String employeeId) {
        if (from == null || to == null || from.isAfter(to)) {
            showError(t("timeclock.export.fail.range.title"),
                    t("timeclock.export.fail.range.body"));
            return;
        }
        Task<byte[]> task = new Task<>() {
            @Override protected byte[] call() throws Exception {
                return "pdf".equals(format)
                        ? timeClockApi.exportPdf(from.toString(), to.toString(), employeeId)
                        : timeClockApi.exportCsv(from.toString(), to.toString(), employeeId);
            }
        };
        task.setOnSucceeded(ev -> {
            byte[] body = task.getValue();
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setInitialFileName("fichajes-" + from + "_" + to + "." + format);
            fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter(
                    format.toUpperCase(), "*." + format));
            java.io.File target = fc.showSaveDialog(root.getScene().getWindow());
            if (target == null) return;
            try {
                java.nio.file.Files.write(target.toPath(), body);
                showInfo(t("timeclock.export.ok.title"),
                        t("timeclock.export.ok.body") + "\n" + target.getAbsolutePath());
            } catch (java.io.IOException ex) {
                showError(t("timeclock.export.fail.write.title"), ex.getMessage());
            }
        });
        task.setOnFailed(ev -> showError(t("timeclock.export.fail.title"),
                t("timeclock.export.fail.body")));
        start(task, "timeclock-export-" + format);
    }

    private Button bigPunchButton(String text, String iconName, String eventType, String employeeId) {
        Button btn = new Button(text);
        btn.setGraphic(icon(iconName));
        btn.getStyleClass().add("invoice-validate-action");
        btn.setMinHeight(50);
        btn.setMinWidth(160);
        btn.setOnAction(ev -> punch(employeeId, eventType));
        return btn;
    }

    private void punch(String employeeId, String eventType) {
        Task<com.benjagest.ui.service.TimeClockApiClient.PunchOutcome> task = new Task<>() {
            @Override
            protected com.benjagest.ui.service.TimeClockApiClient.PunchOutcome call() throws Exception {
                return timeClockApi.punch(employeeId, eventType);
            }
        };
        task.setOnSucceeded(ev -> {
            var outcome = task.getValue();
            // Mostramos el CSV en un dialog con TextField copiable para
            // que el trabajador lo guarde si lo necesita (justificante).
            javafx.scene.control.TextField field = new javafx.scene.control.TextField(outcome.csv());
            field.setEditable(false);
            field.setPrefColumnCount(20);
            Alert ok = new Alert(Alert.AlertType.INFORMATION);
            ok.setHeaderText(t("timeclock.success.title"));
            VBox content = new VBox(8,
                    new Label(t("timeclock.success.csv_label")),
                    field);
            // TC-CAL (Benjamin 2026-06-10): si el backend devolvio
            // holidayWarning, anadir tarjeta amarilla con icono y
            // nombre del festivo. No bloquea — solo informa.
            if (outcome.hasHolidayWarning()) {
                Label warnTitle = new Label(t("timeclock.holiday_warning.title"));
                warnTitle.getStyleClass().add("holiday-warning-title");
                String typeLabel = humanizeHolidayType(outcome.holidayType());
                Label warnBody = new Label(t("timeclock.holiday_warning.body")
                        .replace("{type}", typeLabel)
                        .replace("{name}", outcome.holidayName()));
                warnBody.setWrapText(true);
                warnBody.getStyleClass().add("holiday-warning-body");
                VBox warnBox = new VBox(4, warnTitle, warnBody);
                warnBox.getStyleClass().add("holiday-warning-card");
                warnBox.setPadding(new Insets(10));
                content.getChildren().add(warnBox);
            }
            content.setPadding(new Insets(8));
            ok.getDialogPane().setContent(content);
            ok.showAndWait();
            reloadTimeClock(employeeId);
            refreshTimeClockSuggestion();
        });
        task.setOnFailed(ev -> showError(t("timeclock.fail.title"), t("timeclock.fail.body")));
        start(task, "timeclock-punch");
    }

    /** TC-CAL — humaniza el code de holiday_type para el warning. */
    private String humanizeHolidayType(String raw) {
        if (raw == null || raw.isBlank()) return "";
        return switch (raw.trim().toUpperCase(java.util.Locale.ROOT)) {
            case "FESTIVO" -> t("holiday.type.festivo");
            case "AJUSTE" -> t("holiday.type.ajuste");
            case "CIERRE" -> t("holiday.type.cierre");
            default -> raw;
        };
    }

    private void reloadTimeClock(String employeeId) {
        Task<java.util.List<com.benjagest.ui.model.TimeClockEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.TimeClockEntry> call() throws Exception {
                return timeClockApi.recent(employeeId, 50);
            }
        };
        task.setOnSucceeded(ev -> {
            if (timeClockTable != null) {
                timeClockTable.setItems(FXCollections.observableArrayList(task.getValue()));
            }
        });
        task.setOnFailed(ev -> {
            if (timeClockTable != null) timeClockTable.getItems().clear();
        });
        start(task, "timeclock-reload");
    }

    private String localizedPunchType(String code) {
        if (code == null) return "";
        // Para los 4 tipos estándar usamos las keys legacy que ya existían.
        // Para tipos custom (creados por el OWNER) caemos a humanizeFromKey
        // con prefix labor.cfg_timeclock.code.* (mismo prefix que el listado
        // de configuración). Así una cláusula "COMIDA" muestra "Comida"
        // si hay key, y "COMIDA" como último recurso — pero NUNCA debería
        // salir el código en bruto si el i18n está completo.
        return switch (code) {
            case "IN" -> t("timeclock.type.in");
            case "OUT" -> t("timeclock.type.out");
            case "BREAK_START" -> t("timeclock.type.break_start");
            case "BREAK_END" -> t("timeclock.type.break_end");
            default -> humanizeFromKey("labor.cfg_timeclock.code." + code,
                    humanizeCodeSafe(code));
        };
    }

    /** Última red de seguridad: COMIDA_LIBRE → "Comida libre". */
    private static String humanizeCodeSafe(String code) {
        if (code == null || code.isEmpty()) return "";
        String low = code.replace('_', ' ').toLowerCase(java.util.Locale.ROOT);
        return Character.toUpperCase(low.charAt(0)) + low.substring(1);
    }

    // ===================================================================
    //  Pantalla Configuracion (Slice C3): TabPane con 3 pestanas
    // ===================================================================

    private void showSettings() {
        settingsScreen().showSettings();
    }

    /** Estilo del salvapantallas del bloqueo (lo escribe enterApp al entrar; SM-2 lo actualiza via Host). */
    private String screensaverStyle = "clock";


    /** SM-2a — wrapper para callers externos del tab Certificado (p.ej. ficha de cliente). */
    private javafx.scene.Node settingsCertificateTab() {
        return settingsScreen().settingsCertificateTab();
    }

    /**
     * SM-2 - Instancia de la pantalla de Configuracion. En SM-2a el nucleo
     * (empresa/correo+Google/modulos/certificados/sesion/about) vive ya en
     * SettingsScreen; las pestanas pesadas (owners/credenciales/auditoria/
     * backup/mi-asesoria/mi-tpb/boe) siguen aqui en el shell y se puentean por
     * Host hasta SM-2b.
     */
    private com.benjagest.ui.screens.SettingsScreen settingsScreen() {
        return new com.benjagest.ui.screens.SettingsScreen(
                settingsApiClient, authApiClient, certificateApi, altaApiClient,
                appMode, language, this::t, this, invitationsApi,
                new com.benjagest.ui.screens.SettingsScreen.Host() {
                    @Override public void bringToFront() { BenjagestUiApplication.this.bringToFront(); }
                    @Override public javafx.stage.Window ownerWindow() { return root.getScene().getWindow(); }
                    @Override public void checkForUpdates(boolean manual) { BenjagestUiApplication.this.checkForUpdates(manual); }
                    @Override public void showInternalPdfViewer(byte[] bytes, java.nio.file.Path tempPath) { BenjagestUiApplication.this.showInternalPdfViewer(bytes, tempPath); }
                    @Override public void refreshLockTimeout(int min) { BenjagestUiApplication.this.refreshLockTimeout(min); }
                    @Override public void setScreensaverStyle(String style) { screensaverStyle = style; }
                    @Override public String sessionCompanyName() { return session.companyName(); }
                    @Override public void onCompanyRenamed(String legalName) {
                        com.benjagest.ui.service.AuthSession.get().updateActiveCompanyLegalName(legalName);
                        session = session.withCompanyName(legalName);
                        showShell();
                        select("settings");
                    }
                    @Override public void onModulesSaved(java.util.List<com.benjagest.ui.model.CompanyModuleEntry> catalog) {
                        activeModulesCache = mapToModuleLinks(catalog);
                        showShell();
                        select("settings");
                    }
                    @Override public void pollPendingInvitations() { BenjagestUiApplication.this.pollPendingInvitations(); }
                    @Override public void refreshActiveModulesAndRender() { BenjagestUiApplication.this.refreshActiveModulesAndRender(); }
                    // MODE-UP: tras subir a asesoria hay que reabrir la app.
                    @Override public void logoutAndExit() { BenjagestUiApplication.this.logoutAndExit(); }
                    @Override public void showTpbSignWithPinDialog(com.benjagest.ui.model.TpbAgreementEntry a, javafx.scene.layout.VBox parentSlot) { BenjagestUiApplication.this.showTpbSignWithPinDialog(a, parentSlot); }
                    @Override public void tpbDownloadSignedPdfAction(String id) { BenjagestUiApplication.this.tpbDownloadSignedPdfAction(id); }
                    @Override public void tpbRevokeAction(String id, Runnable onDone) { BenjagestUiApplication.this.tpbRevokeAction(id, onDone); }
                    @Override public String humanizeTpbStatus(String s) { return BenjagestUiApplication.this.humanizeTpbStatus(s); }
                    @Override public String humanizeTpbMethod(String m) { return BenjagestUiApplication.this.humanizeTpbMethod(m); }
                    @Override public String humanizeTpbScope(com.benjagest.ui.model.TpbAgreementEntry a) { return BenjagestUiApplication.this.humanizeTpbScope(a); }
                });
    }


    /** SM-COMM - modulo Comunicacion (extraido a CommScreen). */
    private void showCommModule() {
        commScreen().showCommModule();
    }

    private com.benjagest.ui.screens.CommScreen commScreen() {
        return new com.benjagest.ui.screens.CommScreen(altaApiClient, invitationsApi, appMode, this::t, this);
    }



    /**
     * TPB — Pestaña "Mi acuerdo de facturación" en Configuración del
     * empresario. Muestra el estado del acuerdo con la asesoría
     * vinculada, permite descargar el PDF firmado, firmar (si
     * pendiente) y revocar.
     */
    private String shortIso(String iso) {
        if (iso == null || iso.length() < 19) {
            return iso == null ? "" : iso;
        }
        // Si la fecha trae ZONA (sufijo Z u offset +02:00), es un instante
        // UTC/zonado -> convertir a la hora LOCAL antes de mostrar. Sin esto
        // los backups salían 2h por debajo en España (se mostraba el UTC).
        try {
            if (iso.endsWith("Z") || iso.matches(".*[+-]\\d\\d:?\\d\\d$")) {
                return java.time.OffsetDateTime.parse(iso)
                        .atZoneSameInstant(java.time.ZoneId.systemDefault())
                        .format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
            }
        } catch (Exception ignored) {
            // formato inesperado -> caemos al recorte simple de abajo
        }
        // "2026-06-01T19:30:00..." (sin zona) -> "2026-06-01 19:30:00"
        return iso.substring(0, 10) + " " + iso.substring(11, 19);
    }

    private String shortId(String id) {
        if (id == null || id.length() < 8) {
            return id == null ? "" : id;
        }
        return id.substring(0, 8);
    }

    // ===================================================================
    //  ALTA — Pestana Titulares (Configuracion -> Titulares)
    //
    //  Modelo 200 (Impuesto Sociedades) y SS exigen identificar a los
    //  administradores y socios con su rol y % participacion. Esta pestana
    //  es CRUD sobre /api/settings/owners y resuelve esa pata de los
    //  modelos AEAT que dependen de quien es quien en la empresa.
    // ===================================================================

    private final AltaApiClient altaApiClient = new AltaApiClient();


    private String blankToNullOrSelf(String v) {
        return v == null || v.isBlank() ? null : v.trim();
    }


    // ===================================================================
    //  Pantalla Facturacion (Slice F2/F3/F5): sub-tabs Dashboard / Facturas
    //  / Configuracion. Mismo patron CSS que la pantalla de Configuracion
    //  (settings-tabs + settings-tab-body), siguiendo la regla guardada:
    //  no se inventan paletas; se reutilizan las clases de Pablo.
    // ===================================================================

    // BUG-NAV-1 — Refresco contextual de Facturación. Las acciones que hoy
    // recargan toda la pantalla (CRUD de series → showBilling()) llaman a
    // billingRefresh.run(): standalone reemplaza el centro; embebido en
    // "Mi gestión" recarga su holder en su sitio sin destruir las pestañas
    // de la ficha. El listado de facturas ya refresca en sitio
    // (reloadInvoices), así que solo el CRUD de series necesitaba esto.
    private Runnable billingRefresh = this::showBilling;

    private void showBilling() {
        billingRefresh = this::showBilling;
        Task<BillingBundle> task = new Task<>() {
            @Override
            protected BillingBundle call() throws Exception {
                List<SalesInvoiceSummary> invoices = currentYearInvoices();
                List<SeriesEntry> series = billingApiClient.listSeries();
                VerifactuConfig vfConfig = billingApiClient.getVerifactuConfig();
                InvoiceTexts texts = billingApiClient.getInvoiceTexts();
                List<CertificateOption> certificates;
                try {
                    certificates = billingApiClient.listCertificateOptions();
                } catch (Exception ignored) {
                    // El modulo "documents" puede no estar activo; en ese caso
                    // la lista queda vacia y el ComboBox aparece deshabilitado.
                    certificates = List.of();
                }
                return new BillingBundle(invoices, series, vfConfig, texts, certificates);
            }
        };
        task.setOnSucceeded(event -> setCenterAnimated(billingView(task.getValue())));
        task.setOnFailed(event -> setCenterAnimated(scroll(errorPanel(
                t("billing.shell.load_failed")))));
        start(task, "billing-load");
    }

    /** FILTRO-ANIO — la lista de Ventas se abre en el año actual. */
    private List<SalesInvoiceSummary> currentYearInvoices() throws Exception {
        int year = LocalDate.now().getYear();
        return billingApiClient.listInvoices(null, null, null, 500,
                LocalDate.of(year, 1, 1), LocalDate.of(year, 12, 31), null);
    }

    private record BillingBundle(List<SalesInvoiceSummary> invoices,
                                 List<SeriesEntry> series,
                                 VerifactuConfig verifactuConfig,
                                 InvoiceTexts invoiceTexts,
                                 List<CertificateOption> certificates) {
    }

    private VBox billingView(BillingBundle bundle) {
        return billingView(bundle, true);
    }

    /**
     * @param showHeader cabecera (hero card) del módulo. {@code false} cuando va
     *   EMBEBIDO en una ficha (Mi gestión): la ficha ya tiene su cabecera de
     *   cliente, así que la del módulo es redundante y se come alto en el portátil;
     *   solo se deja una barra slim con "Nueva factura".
     */
    private VBox billingView(BillingBundle bundle, boolean showHeader) {
        VBox content = content();

        Label title = new Label(t("billing.shell.title"));
        title.getStyleClass().add("module-detail-title");
        Label subtitle = new Label(t("billing.shell.subtitle"));
        subtitle.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, subtitle);

        StackPane moduleIcon = iconBubble("fas-file-invoice-dollar", "module-title-icon");

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        Button newInvoice = new Button(t("billing.shell.new_invoice"));
        newInvoice.setGraphic(icon("fas-plus"));
        newInvoice.setOnAction(event -> showInvoiceEditor(null));

        HBox header = new HBox(16, titleBox, moduleIcon, spacer, newInvoice);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        TabPane tabs = new TabPane();
        tabs.getStyleClass().add("settings-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        Tab dashboardTab = new Tab(t("billing.tab.dashboard"), billingDashboardTab(bundle));
        dashboardTab.setGraphic(icon("fas-chart-bar"));

        Tab invoicesTab = new Tab(t("billing.tab.invoices"), billingInvoicesTab(bundle.invoices()));
        invoicesTab.setGraphic(icon("fas-file-invoice"));

        Tab configTab = new Tab(t("billing.tab.config"), billingConfigTab(bundle.verifactuConfig(), bundle.series(), bundle.certificates(), bundle.invoiceTexts()));
        configTab.setGraphic(icon("fas-cog"));

        // Slice 3C — Ventas recurrentes (kind=SALES_INVOICE). Plantillas
        // que el cron del backend ejecuta cada día a las 06:10. Pensado
        // para igualas mensuales, mantenimientos trimestrales, etc.
        Tab recurringTab = new Tab(t("billing.tab.recurring"),
                buildRecurringTab("SALES_INVOICE", "billing.tab.recurring"));
        recurringTab.setGraphic(icon("fas-arrows-rotate"));

        tabs.getTabs().addAll(dashboardTab, invoicesTab, recurringTab, configTab);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        // Aterrizamos en la pestaña que indique el intent (lo fija quien
        // navega aqui — p.ej. tras CRUD de series queremos volver a
        // Configuracion, no a Facturas). Por defecto: Facturas.
        Tab landingTab = switch (pendingBillingTab == null ? "" : pendingBillingTab) {
            case "config" -> configTab;
            case "dashboard" -> dashboardTab;
            default -> invoicesTab;
        };
        tabs.getSelectionModel().select(landingTab);
        pendingBillingTab = null;

        // AGR-2: banner + deshabilitar "Nueva factura" si la asesoría actúa-como
        // un cliente sin acuerdo de facturación ACTIVE (ventas).
        VBox gateBanner = new VBox();
        gateBanner.setVisible(false);
        gateBanner.setManaged(false);
        applyBillingGate(true, gateBanner, newInvoice);

        if (showHeader) {
            content.getChildren().addAll(header, gateBanner, tabs);
        } else {
            // Embebido en ficha (Mi gestión): sin hero card del módulo (la ficha ya
            // tiene la cabecera del cliente). Solo "Nueva factura" en una barra slim.
            Region s2 = new Region();
            HBox.setHgrow(s2, Priority.ALWAYS);
            HBox slim = new HBox(s2, newInvoice);
            slim.setAlignment(Pos.CENTER_RIGHT);
            content.getChildren().addAll(slim, gateBanner, tabs);
        }
        return content;
    }

    // ----- Sub-tab Cuadro de mando (DASH-E3) -----

    /**
     * DASH-E3 (2026-11-20) — cuadro de mando de Facturacion.
     *
     * <p>Benjamin: <i>"el dashboard de facturacion en el modo empresario lo veo
     * vacio, me gustaria que se viera como en contabilidad el cuadro de mando,
     * incluso con los filtros"</i>. Lo que habia era el placeholder del "slice
     * F6": cuatro CONTADORES de facturas, sin importes, sin fechas y sin
     * filtros, calculados en la UI sobre un listado cortado a 200 facturas (una
     * empresa con mas facturas veia cifras simplemente falsas).
     *
     * <p>Se calca la estructura de {@code AccountingScreen.buildFinancialsTab}:
     * filtro Desde/Hasta arriba, aviso contextual, tarjetas KPI y tabla de
     * evolucion mensual; las tarjetas usan la MISMA
     * {@code UiBuilders.kpiCard} que el cuadro de Contabilidad, no una copia.
     * Los controles van ARRIBA del listado (patron "Slice 3V" de CLAUDE.md §4).
     */
    private DatePicker billingDashFrom;
    private DatePicker billingDashTo;
    private javafx.scene.layout.FlowPane billingDashCards;
    private Label billingDashDraftWarn;
    private HBox billingDashDraftWarnBox;
    private TableView<com.benjagest.ui.model.BillingMonthPoint> billingDashMonthly;

    private Node billingDashboardTab(BillingBundle bundle) {
        int year = LocalDate.now().getYear();
        billingDashFrom = new DatePicker(LocalDate.of(year, 1, 1));
        billingDashTo = new DatePicker(LocalDate.now());
        billingDashFrom.setPrefWidth(130);
        billingDashTo.setPrefWidth(130);

        Button refresh = new Button(t("billing.dash.refresh"));
        refresh.setGraphic(icon("fas-sync"));
        refresh.setOnAction(e -> loadBillingDashboard());

        // Atajos de periodo: el caso real es "quiero ver el trimestre" y
        // teclear dos fechas a mano cada vez es friccion pura.
        Button thisYear = new Button(t("billing.dash.range.year"));
        thisYear.setOnAction(e -> setBillingDashRange(
                LocalDate.of(LocalDate.now().getYear(), 1, 1), LocalDate.now()));
        Button thisQuarter = new Button(t("billing.dash.range.quarter"));
        thisQuarter.setOnAction(e -> {
            LocalDate now = LocalDate.now();
            int firstMonthOfQuarter = ((now.getMonthValue() - 1) / 3) * 3 + 1;
            LocalDate qFrom = LocalDate.of(now.getYear(), firstMonthOfQuarter, 1);
            setBillingDashRange(qFrom, qFrom.plusMonths(3).minusDays(1));
        });
        Button thisMonth = new Button(t("billing.dash.range.month"));
        thisMonth.setOnAction(e -> {
            LocalDate now = LocalDate.now();
            LocalDate mFrom = now.withDayOfMonth(1);
            setBillingDashRange(mFrom, mFrom.plusMonths(1).minusDays(1));
        });

        HBox controls = new HBox(8,
                new Label(t("billing.dash.from")), billingDashFrom,
                new Label(t("billing.dash.to")), billingDashTo,
                refresh, new Separator(javafx.geometry.Orientation.VERTICAL),
                thisYear, thisQuarter, thisMonth);
        controls.setAlignment(Pos.CENTER_LEFT);

        Label hint = new Label(t("billing.dash.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        // Aviso de borradores: no son facturacion (sin numero ni huella SIF)
        // pero si son lo que al usuario se le ha quedado a medias.
        billingDashDraftWarn = new Label();
        billingDashDraftWarn.setStyle("-fx-text-fill: #b8860b;");
        billingDashDraftWarn.setWrapText(true);
        HBox.setHgrow(billingDashDraftWarn, Priority.ALWAYS);
        Button goInvoices = new Button(t("billing.dash.go_invoices"));
        goInvoices.setOnAction(e -> {
            pendingBillingTab = "invoices";
            navigateTo("billing", "ALL");
        });
        billingDashDraftWarnBox = new HBox(8, billingDashDraftWarn, goInvoices);
        billingDashDraftWarnBox.setAlignment(Pos.CENTER_LEFT);
        billingDashDraftWarnBox.setVisible(false);
        billingDashDraftWarnBox.setManaged(false);

        billingDashCards = new javafx.scene.layout.FlowPane(14, 14);
        billingDashCards.setPadding(new Insets(6, 0, 0, 0));

        Label evoTitle = label(t("billing.dash.evolution"), "settings-section-title");
        billingDashMonthly = new TableView<>();
        billingDashMonthly.setPlaceholder(new Label(t("billing.dash.no_data")));
        billingDashMonthly.setPrefHeight(360);
        // Tabla ancha dentro de un tab: columnas repartidas para que no se
        // corten fuera de la ventana (CLAUDE.md §4).
        billingDashMonthly.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        billingDashMonthly.getColumns().addAll(java.util.List.of(
                billingMonthCol(t("billing.dash.month"), m -> monthNameEs(m.month())),
                billingMonthCol(t("billing.dash.count"), m -> String.valueOf(m.count())),
                billingMonthCol(t("billing.dash.base"), m -> money(m.base())),
                billingMonthCol(t("billing.dash.vat"), m -> money(m.vat())),
                billingMonthCol(t("billing.dash.total"), m -> money(m.total()))
        ));

        VBox body = new VBox(12,
                hint, controls, billingDashDraftWarnBox,
                billingDashCards, new Separator(),
                evoTitle, billingDashMonthly);

        // DASH-2 (se conserva) — los KPIs se recalculan solos cuando alguien
        // emite SALES (validar, cobrar, anular, borrar). El usuario nunca
        // pulsa "Refrescar" para ver el resultado de su accion (CLAUDE.md §4).
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                this::loadBillingDashboard, billingDashCards);

        loadBillingDashboard();
        return tabLayout(label(t("billing.dash.tab_title"), "settings-section-title"), body, new HBox());
    }

    /** Fija el rango y recarga de una sola vez (los atajos de periodo). */
    private void setBillingDashRange(LocalDate from, LocalDate to) {
        billingDashFrom.setValue(from);
        billingDashTo.setValue(to);
        loadBillingDashboard();
    }

    private TableColumn<com.benjagest.ui.model.BillingMonthPoint, String> billingMonthCol(
            String title,
            java.util.function.Function<com.benjagest.ui.model.BillingMonthPoint, String> mapper) {
        TableColumn<com.benjagest.ui.model.BillingMonthPoint, String> col = new TableColumn<>(title);
        col.setCellValueFactory(cd ->
                new javafx.beans.property.SimpleStringProperty(mapper.apply(cd.getValue())));
        return col;
    }

    private String monthNameEs(int m) {
        if (m < 1 || m > 12) return String.valueOf(m);
        return java.time.Month.of(m).getDisplayName(
                java.time.format.TextStyle.FULL,
                language == Language.EN
                        ? java.util.Locale.ENGLISH
                        : java.util.Locale.forLanguageTag("es-ES"));
    }

    /**
     * Carga KPIs + serie mensual. Si una de las dos llamadas falla se dejan
     * los datos anteriores en pantalla: mejor un dato viejo que un panel
     * roto (mismo criterio que tenia reloadBillingMetrics).
     */
    private void loadBillingDashboard() {
        if (billingDashFrom == null || billingDashTo == null) return;
        LocalDate from = billingDashFrom.getValue();
        LocalDate to = billingDashTo.getValue();
        if (from == null || to == null) return;
        if (from.isAfter(to)) {
            // El backend devolveria 400; se avisa en el sitio en vez de
            // ensenar un error tecnico por una fecha mal puesta.
            billingDashDraftWarn.setText(t("billing.dash.bad_range"));
            billingDashDraftWarnBox.setVisible(true);
            billingDashDraftWarnBox.setManaged(true);
            return;
        }

        Task<com.benjagest.ui.model.BillingKpis> kpiTask = new Task<>() {
            @Override
            protected com.benjagest.ui.model.BillingKpis call() throws Exception {
                return billingApiClient.billingKpis(from, to);
            }
        };
        kpiTask.setOnSucceeded(ev -> renderBillingDashboard(kpiTask.getValue()));
        start(kpiTask, "billing-dash-kpis");

        int year = to.getYear();
        Task<java.util.List<com.benjagest.ui.model.BillingMonthPoint>> monthlyTask = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.BillingMonthPoint> call() throws Exception {
                return billingApiClient.billingKpisMonthly(year);
            }
        };
        monthlyTask.setOnSucceeded(ev -> billingDashMonthly.setItems(
                javafx.collections.FXCollections.observableArrayList(monthlyTask.getValue())));
        start(monthlyTask, "billing-dash-monthly");
    }

    /** Pinta las tarjetas del cuadro de mando de Facturacion. */
    private void renderBillingDashboard(com.benjagest.ui.model.BillingKpis k) {
        if (k == null) return;
        boolean overdue = k.overdueCount() > 0;

        java.util.List<Node> cards = new java.util.ArrayList<>();
        cards.add(kpiCard(t("billing.dash.kpi.base"), money(k.billedBase()),
                t("billing.dash.kpi.base.detail").replace("{n}", String.valueOf(k.issuedCount())),
                "#2e7d32"));
        cards.add(kpiCard(t("billing.dash.kpi.vat"), money(k.vatCharged()), null, "#6e6e6e"));
        // La retencion solo la practican algunos sectores; si es 0 la tarjeta
        // seria ruido y se omite.
        if (k.retention() != null && k.retention().signum() != 0) {
            cards.add(kpiCard(t("billing.dash.kpi.retention"), money(k.retention()), null, "#6e6e6e"));
        }
        cards.add(kpiCard(t("billing.dash.kpi.total"), money(k.billedTotal()),
                t("billing.dash.kpi.total.detail"), "#1565c0"));
        cards.add(kpiCard(t("billing.dash.kpi.avg_ticket"), money(k.avgTicket()), null, "#6e6e6e"));
        cards.add(kpiCard(t("billing.dash.kpi.collected"), money(k.collected()), null, "#2e7d32"));

        // Pendiente de cobro: clicable, lleva al listado filtrado por Cobro =
        // Pendiente. Mismo gesto que la tarjeta homonima de Contabilidad.
        VBox pendingCard = kpiCard(t("billing.dash.kpi.pending"), money(k.pendingCollections()),
                overdue
                        ? t("billing.dash.kpi.pending.overdue").replace("{n}", String.valueOf(k.overdueCount()))
                        : t("billing.dash.kpi.pending.unpaid").replace("{n}", String.valueOf(k.pendingCount())),
                overdue ? "#c62828" : "#1565c0");
        pendingCard.setCursor(javafx.scene.Cursor.HAND);
        pendingCard.setOnMouseClicked(e -> navigateTo("billing", "PENDING"));
        cards.add(pendingCard);

        cards.add(kpiCard(t("billing.dash.kpi.customers"), String.valueOf(k.customersBilled()),
                null, "#6e6e6e"));
        // Cliente top: sin facturas en el rango no hay nada que decir, asi que
        // la tarjeta no se pinta en vez de ensenar un "-".
        if (k.topCustomerName() != null && !k.topCustomerName().isBlank()) {
            cards.add(kpiCard(t("billing.dash.kpi.top_customer"), money(k.topCustomerBase()),
                    k.topCustomerName(), "#6e6e6e"));
        }
        if (k.voidedCount() > 0) {
            cards.add(kpiCard(t("billing.dash.kpi.voided"), String.valueOf(k.voidedCount()),
                    t("billing.dash.kpi.voided.detail"), "#b8860b"));
        }
        billingDashCards.getChildren().setAll(cards);

        if (k.draftCount() > 0) {
            billingDashDraftWarn.setText(t("billing.dash.drafts_warn")
                    .replace("{n}", String.valueOf(k.draftCount()))
                    .replace("{amt}", money(k.draftBase())));
            billingDashDraftWarnBox.setVisible(true);
            billingDashDraftWarnBox.setManaged(true);
        } else {
            billingDashDraftWarnBox.setVisible(false);
            billingDashDraftWarnBox.setManaged(false);
        }
    }

    /** Atajo a la tarjeta KPI compartida con el cuadro de mando de Contabilidad. */
    private VBox kpiCard(String title, String value, String subtitle, String accent) {
        return com.benjagest.ui.support.UiBuilders.kpiCard(title, value, subtitle, accent);
    }

    // ----- Sub-tab Facturas (listado con filtros) -----

    /**
     * Tab a seleccionar la proxima vez que se pinte billingView. Lo fijan
     * los flujos que vuelven a Facturacion despues de tocar algo de una
     * pestaña concreta (p.ej. crear una serie debe dejarte en
     * Configuracion). Se consume una sola vez.
     */
    private String pendingBillingTab;


    /**
     * FAC-4b — La pestaña de Facturas (listado) se extrajo a
     * {@link com.benjagest.ui.screens.BillingInvoicesScreen}. El shell conserva este
     * wrapper (1 call site: {@link #billingView}) y provee el {@code Host} con las
     * acciones compartidas / diálogos grandes que siguen aquí.
     */
    private Node billingInvoicesTab(List<SalesInvoiceSummary> initialList) {
        com.benjagest.ui.screens.BillingInvoicesScreen screen = new com.benjagest.ui.screens.BillingInvoicesScreen(
                billingApiClient, this::t, this,
                new com.benjagest.ui.screens.BillingInvoicesScreen.Host() {
                    @Override public void showInvoiceEditor(String invoiceId) {
                        BenjagestUiApplication.this.showInvoiceEditor(invoiceId);
                    }
                    @Override public void validateInvoiceFromList(SalesInvoiceSummary sel) {
                        BenjagestUiApplication.this.validateInvoiceFromList(sel);
                    }
                    @Override public boolean ensureBillingAllowed(boolean sales) {
                        return BenjagestUiApplication.this.ensureBillingAllowed(sales);
                    }
                    @Override public void showMultiAllocationDialog() {
                        BenjagestUiApplication.this.showMultiAllocationDialog();
                    }
                    @Override public void showBankReconciliationDialog() {
                        BenjagestUiApplication.this.showBankReconciliationDialog();
                    }
                    @Override public void openDueDatesDialog(String kind, String invoiceId,
                            String partyName, java.math.BigDecimal total) {
                        BenjagestUiApplication.this.openDueDatesDialog(kind, invoiceId, partyName, total);
                    }
                    @Override public void openDueDatesDialog(String kind, String invoiceId,
                            String partyName, java.math.BigDecimal total, boolean collectLocked) {
                        BenjagestUiApplication.this.openDueDatesDialog(kind, invoiceId, partyName, total, collectLocked);
                    }
                    @Override public void openRecurringEditorFromInvoice(String kind, String partyNif,
                            String partyName, java.math.BigDecimal total, java.time.LocalDate invoiceDate) {
                        BenjagestUiApplication.this.openRecurringEditorFromInvoice(kind, partyNif, partyName, total, invoiceDate);
                    }
                    @Override public Node buildRecurringCandidatesBanner(String kind) {
                        return BenjagestUiApplication.this.buildRecurringCandidatesBanner(kind);
                    }
                    @Override public void importSalesPdfsMulti() {
                        BenjagestUiApplication.this.importSalesPdfsMulti();
                    }
                    @Override public boolean showImportSalesButton() {
                        return appMode == AppMode.ADVISORY && AuthSession.get().isActingForClient();
                    }
                    @Override public void showSalesClassificationDialog(String invoiceId) {
                        BenjagestUiApplication.this.showSalesClassificationDialog(invoiceId);
                    }
                });
        // PAGO-2 — intención de llegada desde el KPI "Pendiente de cobro".
        screen.setPaymentFilterIntent(pendingBillingPaymentFilter);
        pendingBillingPaymentFilter = null;
        return screen.buildTab(initialList);
    }

    /**
     * OPTYPE-3 — clasifica el tipo de operación de una factura EMITIDA (para
     * marcar una entrega intracomunitaria → clave E del modelo 349). Espejo del
     * de compras, sin deducibilidad (las ventas repercuten, no soportan).
     */
    private void showSalesClassificationDialog(String invoiceId) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dialog = new javafx.scene.control.Dialog<>();
        dialog.setTitle(t("list.action.classify"));
        javafx.scene.control.ButtonType saveBt = new javafx.scene.control.ButtonType(
                "Guardar", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, javafx.scene.control.ButtonType.CANCEL);

        ComboBox<String> opType = new ComboBox<>();
        opType.getItems().addAll("INTERIOR", "INTRACOM", "IMPORT", "ISP");
        opType.getSelectionModel().selectFirst();

        javafx.concurrent.Task<String> load = new javafx.concurrent.Task<>() {
            @Override protected String call() throws Exception { return billingApiClient.getSalesClassification(invoiceId); }
        };
        load.setOnSucceeded(ev -> {
            String c = load.getValue();
            if (c != null && !c.isBlank()) opType.getSelectionModel().select(c);
        });
        new Thread(load, "sales-classification-load").start();

        Label hint = new Label("Tipo de operación a efectos de IVA. Marca INTRACOM en una "
                + "entrega intracomunitaria (cliente de otro país de la UE) para que entre en el modelo 349.");
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");
        GridPane g = new GridPane();
        g.setHgap(10); g.setVgap(10); g.setPadding(new javafx.geometry.Insets(12));
        g.add(hint, 0, 0, 2, 1);
        g.add(new Label("Tipo de operación"), 0, 1); g.add(opType, 1, 1);
        dialog.getDialogPane().setContent(g);
        dialog.initOwner(root.getScene().getWindow());

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            javafx.concurrent.Task<Void> save = new javafx.concurrent.Task<>() {
                @Override protected Void call() throws Exception {
                    billingApiClient.setSalesClassification(invoiceId, opType.getValue());
                    return null;
                }
            };
            save.setOnFailed(ev -> showError(t("list.action.classify"),
                    save.getException() == null ? "" : save.getException().getMessage()));
            new Thread(save, "sales-classification-save").start();
        });
    }

    private void validateInvoiceFromList(SalesInvoiceSummary sel) {
        if (!ensureBillingAllowed(true)) return; // AGR-2
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                t("list.dialog.validate.body"),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(t("list.dialog.validate.title"));
        Optional<ButtonType> ans = confirm.showAndWait();
        if (ans.isEmpty() || ans.get() != ButtonType.OK) return;

        Task<SalesInvoiceSummary> task = new Task<>() {
            @Override
            protected SalesInvoiceSummary call() throws Exception {
                return billingApiClient.validateInvoice(sel.id());
            }
        };
        task.setOnSucceeded(ev -> {
            SalesInvoiceSummary v = task.getValue();
            Alert ok = new Alert(Alert.AlertType.INFORMATION,
                    t("list.dialog.validate.success_prefix") + v.invoiceNumber(), ButtonType.OK);
            ok.setHeaderText(null);
            ok.showAndWait();
            // Validar venta crea asiento contable + cambia status.
            com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                    com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
            // Slice 3D-3 + 3P — ofrecer convertir la factura recién
            // validada en plantilla recurrente. Solo para tipo NORMAL
            // (sin sentido en proformas ni en rectificativas) Y solo
            // si NO hay ya una recurrente activa que la cubra (de lo
            // contrario el asesor crearía duplicados al validar las
            // facturas que el propio cron generó).
            if ("NORMAL".equalsIgnoreCase(v.invoiceType()) || v.invoiceType() == null) {
                LocalDate invDate = null;
                try {
                    if (v.invoiceDate() != null && !v.invoiceDate().isBlank()) {
                        invDate = LocalDate.parse(v.invoiceDate());
                    }
                } catch (Exception ignored) { /* fecha en formato inesperado */ }
                final LocalDate finalInvDate = invDate;
                // Consultar al backend en hilo aparte para no bloquear
                // el JavaFX thread; el prompt se muestra siempre en
                // Platform.runLater.
                new Thread(() -> {
                    // Slice 3S-3 — Check determinista PRIMERO: si la
                    // factura la generó el cron de recurrentes, NUNCA
                    // preguntar (es 100% fiable, mira generated_id).
                    boolean fromRecurring;
                    try {
                        fromRecurring = accountingApiClient.isFromRecurring(
                                "SALES_INVOICE", v.id());
                    } catch (Exception ex) { fromRecurring = false; }
                    if (fromRecurring) return;
                    // Heurístico de respaldo (3P): por cliente+importe.
                    boolean covered;
                    try {
                        covered = accountingApiClient.recurringAlreadyCovers(
                                "SALES_INVOICE", v.customerLegalName(), v.total());
                    } catch (Exception ex) { covered = false; }
                    if (covered) return;
                    javafx.application.Platform.runLater(() ->
                            promptMakeRecurringAfterValidation(
                                    "SALES_INVOICE",
                                    null,
                                    v.customerLegalName(),
                                    v.total(),
                                    finalInvDate));
                }, "recurring-already-covers").start();
            }
        });
        task.setOnFailed(ev -> {
            // AGR-3: mostrar el motivo REAL del backend (humanizado) en vez del
            // genérico de "serie/líneas", que ocultaba la causa (p.ej. falta el
            // acuerdo de facturación, o un error de la cadena VeriFactu).
            String raw = task.getException() == null
                    ? null : task.getException().getMessage();
            String real = com.benjagest.ui.support.BackendErrors.humanize(raw);
            String body = (real == null || real.isBlank() || real.equals(raw))
                    ? t("list.dialog.validate.failure_body")
                    : real;
            showError(t("editor.error.validate_failed.title"), body);
        });
        start(task, "billing-invoice-validate-from-list");
    }

    // ----- Sub-tab Configuracion (modo VeriFactu + cert + pie + series) -----


    /**
     * FAC-4a — La pestaña de Configuración de facturación se extrajo a
     * {@link com.benjagest.ui.screens.BillingConfigScreen}. El shell conserva este
     * wrapper (2 call sites: {@link #billingView} y {@link #buildClientBillingConfigTab})
     * e implementa {@link com.benjagest.ui.screens.BillingConfigScreen.Host}.
     */
    private Node billingConfigTab(VerifactuConfig config, List<SeriesEntry> series,
                                  List<CertificateOption> certificates, InvoiceTexts texts) {
        return new com.benjagest.ui.screens.BillingConfigScreen(
                billingApiClient, this::t, this, this).buildTab(config, series, certificates, texts);
    }

    /** Host de BillingConfigScreen: reconstruye Facturación aterrizando en Configuración. */
    @Override
    public void refreshBillingConfig() {
        pendingBillingTab = "config";
        billingRefresh.run();
    }

    /** MIG-3 — Diálogo con las migraciones (baselines) guardadas (FAC-1 → BillingDialogsScreen). */
    public void showMigrationBaselines() {
        new com.benjagest.ui.screens.BillingDialogsScreen(billingApiClient, this::t, this, this)
                .showMigrationBaselines();
    }


    /**
     * MULTI-ALLOCATION — dialog para registrar un pago real que se
     * reparte entre 1..N facturas VALIDATED pendientes del mismo cliente.
     */
    private void showMultiAllocationDialog() {
        if (!ensureBillingAllowed(true)) return; // AGR-2: cobro de ventas
        Stage dlg = new Stage();
        dlg.setTitle(t("multi_alloc.title"));
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        Label hint = new Label(t("multi_alloc.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        Label clientLbl = label(t("multi_alloc.field.client"), "form-label");
        javafx.scene.control.ComboBox<String> clientCombo = new javafx.scene.control.ComboBox<>();
        clientCombo.getStyleClass().add("form-input");
        clientCombo.setPrefWidth(300);

        TableView<MultiAllocRow> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setEditable(true);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("multi_alloc.empty")));
        table.setPrefHeight(260);

        TableColumn<MultiAllocRow, Boolean> colSel = new TableColumn<>(t("multi_alloc.col.pay"));
        colSel.setCellValueFactory(c -> c.getValue().selectedProperty);
        colSel.setCellFactory(javafx.scene.control.cell.CheckBoxTableCell.forTableColumn(colSel));
        colSel.setEditable(true);
        colSel.setPrefWidth(60);

        TableColumn<MultiAllocRow, String> colNum = new TableColumn<>(t("multi_alloc.col.invoice"));
        colNum.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().invoiceNumber));
        colNum.setPrefWidth(130);

        TableColumn<MultiAllocRow, String> colDate = new TableColumn<>(t("multi_alloc.col.date"));
        colDate.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().invoiceDate));
        colDate.setComparator(ISO_DATE_COMPARATOR);
        colDate.setPrefWidth(110);

        TableColumn<MultiAllocRow, String> colTotal = new TableColumn<>(t("multi_alloc.col.total"));
        colTotal.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().total.toPlainString())));
        colTotal.setPrefWidth(120);
        colTotal.setComparator(NUMERIC_STRING_COMPARATOR);

        TableColumn<MultiAllocRow, String> colPending = new TableColumn<>(t("multi_alloc.col.pending"));
        colPending.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().pending.toPlainString())));
        colPending.setPrefWidth(120);
        colPending.setComparator(NUMERIC_STRING_COMPARATOR);

        // Columna de reparto: SOLO LECTURA. El importe asignado a cada factura lo
        // calcula el dialogo a partir del importe del pago + la factura elegida
        // para completar (no se teclea a mano, evita cuadres manuales).
        TableColumn<MultiAllocRow, String> colAmount = new TableColumn<>(t("multi_alloc.col.allocate"));
        colAmount.setCellValueFactory(c -> c.getValue().amountTextProperty);
        colAmount.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
            @Override
            protected void updateItem(String v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || v == null) { setText(null); return; }
                try { setText(money(new BigDecimal(v.replace(",", ".")).toPlainString())); }
                catch (NumberFormatException e) { setText(v); }
            }
        });
        colAmount.setComparator(NUMERIC_STRING_COMPARATOR);
        colAmount.setPrefWidth(140);

        table.getColumns().addAll(List.of(colSel, colNum, colDate, colTotal, colPending, colAmount));

        Label totalLbl = label(t("multi_alloc.field.total"), "form-label");
        TextField totalField = new TextField();
        totalField.getStyleClass().add("form-input");
        totalField.setPromptText("0,00");

        Label dateLbl = label(t("multi_alloc.field.date"), "form-label");
        javafx.scene.control.DatePicker datePicker = new javafx.scene.control.DatePicker(LocalDate.now());

        Label methodLbl = label(t("multi_alloc.field.method"), "form-label");
        javafx.scene.control.ComboBox<String> methodCombo = new javafx.scene.control.ComboBox<>();
        methodCombo.getItems().addAll("BANK_TRANSFER", "CASH", "CARD", "CHECK", "DIRECT_DEBIT", "OTHER");
        localizeEnumCombo(methodCombo, "payment_method");
        methodCombo.getSelectionModel().selectFirst();
        methodCombo.getStyleClass().add("form-input");

        Label refLbl = label(t("multi_alloc.field.reference"), "form-label");
        TextField refField = new TextField();
        refField.getStyleClass().add("form-input");

        Label notesLbl = label(t("multi_alloc.field.notes"), "form-label");
        TextField notesField = new TextField();
        notesField.getStyleClass().add("form-input");

        Label sumLbl = new Label("");
        sumLbl.getStyleClass().add("settings-hint");

        Runnable recalcSum = () -> {
            BigDecimal sum = BigDecimal.ZERO;
            for (MultiAllocRow r : table.getItems()) {
                if (!r.selectedProperty.get()) continue;
                try {
                    sum = sum.add(new BigDecimal(
                            r.amountTextProperty.get().replace(",", ".")));
                } catch (NumberFormatException ignored) { /* skip */ }
            }
            sumLbl.setText(t("multi_alloc.field.selected_sum") + " "
                    + money(sum.toPlainString()));
        };
        table.itemsProperty().addListener((obs, o, n) -> recalcSum.run());

        // Cargar facturas pendientes
        Task<List<SalesInvoiceSummary>> load = new Task<>() {
            @Override
            protected List<SalesInvoiceSummary> call() throws Exception {
                List<SalesInvoiceSummary> a = billingApiClient.listInvoices(
                        "VALIDATED", "PENDING", null, 500);
                List<SalesInvoiceSummary> b = billingApiClient.listInvoices(
                        "VALIDATED", "PARTIAL", null, 500);
                List<SalesInvoiceSummary> out = new ArrayList<>();
                out.addAll(a); out.addAll(b);
                return out;
            }
        };
        load.setOnSucceeded(ev -> {
            List<SalesInvoiceSummary> all = load.getValue();
            java.util.TreeSet<String> clients = new java.util.TreeSet<>();
            for (SalesInvoiceSummary inv : all) {
                // Solo clientes con algo que COBRAR de verdad: una rectificativa en
                // negativo sale como "pendiente" pero no se cobra.
                BigDecimal t0 = inv.total() == null ? BigDecimal.ZERO : inv.total();
                BigDecimal p0 = inv.paidAmount() == null ? BigDecimal.ZERO : inv.paidAmount();
                if (inv.customerLegalName() != null && t0.subtract(p0).signum() > 0) {
                    clients.add(inv.customerLegalName());
                }
            }
            clientCombo.getItems().setAll(clients);
            // COB-PAID: sin nada pendiente el combo salia vacio sin explicacion y
            // parecia roto (Benjamin: "el listado de clientes aparece en blanco").
            if (clients.isEmpty()) {
                clientCombo.setPromptText(t("multi_alloc.no_pending"));
                clientCombo.setDisable(true);
                table.setPlaceholder(new Label(t("multi_alloc.no_pending")));
            }
            clientCombo.setOnAction(av -> {
                String sel = clientCombo.getValue();
                if (sel == null) return;
                List<MultiAllocRow> rows = new ArrayList<>();
                for (SalesInvoiceSummary inv : all) {
                    if (!sel.equals(inv.customerLegalName())) continue;
                    BigDecimal total = inv.total() == null ? BigDecimal.ZERO : inv.total();
                    BigDecimal paid = inv.paidAmount() == null ? BigDecimal.ZERO : inv.paidAmount();
                    BigDecimal pending = total.subtract(paid);
                    if (pending.signum() <= 0) continue;
                    MultiAllocRow r = new MultiAllocRow();
                    r.invoiceId = inv.id();
                    r.invoiceNumber = inv.invoiceNumber();
                    r.invoiceDate = inv.invoiceDate();
                    r.total = total;
                    r.pending = pending;
                    r.amountTextProperty.set(pending.toPlainString());
                    r.selectedProperty.addListener((o2, oV, nV) -> recalcSum.run());
                    r.amountTextProperty.addListener((o2, oV, nV) -> recalcSum.run());
                    rows.add(r);
                }
                table.setItems(FXCollections.observableArrayList(rows));
                recalcSum.run();
            });
            if (!clients.isEmpty()) {
                clientCombo.getSelectionModel().selectFirst();
                clientCombo.fireEvent(new javafx.event.ActionEvent());
            }
        });
        load.setOnFailed(ev -> showError(t("multi_alloc.load.fail"),
                load.getException() == null ? "" : load.getException().getMessage()));
        start(load, "multi-alloc-load");

        Button confirm = new Button(t("multi_alloc.btn.confirm"));
        confirm.setGraphic(icon("fas-check"));
        confirm.getStyleClass().add("primary-button");
        confirm.setOnAction(ev -> {
            BigDecimal payment;
            try {
                payment = new BigDecimal(totalField.getText().replace(",", "."));
                if (payment.signum() <= 0) throw new NumberFormatException();
            } catch (Exception ex) {
                showError(t("multi_alloc.error.title"), t("multi_alloc.error.total")); return;
            }
            final BigDecimal fPayment = payment.setScale(2, java.math.RoundingMode.HALF_UP);
            final LocalDate date = datePicker.getValue();
            if (date == null) {
                showError(t("multi_alloc.error.title"), t("multi_alloc.error.date")); return;
            }
            // Facturas marcadas (las que entran en el pago).
            List<MultiAllocRow> checked = new ArrayList<>();
            for (MultiAllocRow r : table.getItems()) {
                if (r.selectedProperty.get()) checked.add(r);
            }
            if (checked.isEmpty()) {
                showError(t("multi_alloc.error.title"), t("multi_alloc.error.no_rows")); return;
            }
            BigDecimal pendingSum = BigDecimal.ZERO;
            for (MultiAllocRow r : checked) pendingSum = pendingSum.add(r.pending);
            pendingSum = pendingSum.setScale(2, java.math.RoundingMode.HALF_UP);

            // No se puede cobrar mas de lo que se debe.
            if (fPayment.compareTo(pendingSum) > 0) {
                showError(t("multi_alloc.error.title"),
                        t("multi_alloc.error.exceeds_selected")
                        + " (" + money(fPayment.toPlainString()) + " > "
                        + money(pendingSum.toPlainString()) + ")");
                return;
            }

            // Helper: envia un reparto concreto al backend.
            java.util.function.Consumer<List<com.benjagest.ui.service.BillingApiClient.AllocationDraft>> doSave = allocs -> {
                if (allocs.isEmpty()) {
                    showError(t("multi_alloc.error.title"), t("multi_alloc.error.no_rows")); return;
                }
                Task<String> save = new Task<>() {
                    @Override
                    protected String call() throws Exception {
                        return billingApiClient.registerMultiAllocation(
                                date.toString(), fPayment,
                                methodCombo.getValue(), refField.getText(), notesField.getText(),
                                allocs);
                    }
                };
                save.setOnSucceeded(s -> {
                    showInfo(t("multi_alloc.ok.title"),
                            t("multi_alloc.ok.body") + " " + allocs.size());
                    // COB-MULTI: el cobro ya genera asiento 572/430 -> Contabilidad también.
                    com.benjagest.ui.support.RefreshBus.emit(
                            com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                            com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
                    dlg.close();
                });
                save.setOnFailed(s -> showError(t("multi_alloc.save.fail"),
                        save.getException() == null ? "" : save.getException().getMessage()));
                start(save, "multi-alloc-save");
            };

            if (fPayment.compareTo(pendingSum) == 0) {
                // El pago cubre exactamente el pendiente de TODAS: se pagan enteras.
                List<com.benjagest.ui.service.BillingApiClient.AllocationDraft> allocs = new ArrayList<>();
                for (MultiAllocRow r : checked) {
                    allocs.add(new com.benjagest.ui.service.BillingApiClient.AllocationDraft(
                            r.invoiceId, r.pending.setScale(2, java.math.RoundingMode.HALF_UP)));
                }
                doSave.accept(allocs);
                return;
            }

            // payment < pendingSum -> el pago no llega a todas: preguntar cuales completar.
            askWhichInvoicesToComplete(checked, fPayment, toComplete -> {
                List<com.benjagest.ui.service.BillingApiClient.AllocationDraft> allocs =
                        distributePayment(checked, toComplete, fPayment);
                // Reflejar el reparto en la tabla antes de enviar (transparencia).
                java.util.Map<String, BigDecimal> byId = new java.util.HashMap<>();
                for (var a : allocs) byId.put(a.invoiceId(), a.amount());
                for (MultiAllocRow r : table.getItems()) {
                    BigDecimal a = byId.get(r.invoiceId);
                    if (a == null) {
                        r.selectedProperty.set(false);
                        r.amountTextProperty.set("0");
                    } else {
                        r.selectedProperty.set(true);
                        r.amountTextProperty.set(a.toPlainString());
                    }
                }
                recalcSum.run();
                doSave.accept(allocs);
            });
        });

        Button cancel = new Button(t("dialog.cancel"));
        cancel.setOnAction(ev -> dlg.close());

        HBox btns = new HBox(10, cancel, confirm);
        btns.setAlignment(Pos.CENTER_RIGHT);

        javafx.scene.layout.GridPane grid = new javafx.scene.layout.GridPane();
        grid.setHgap(10); grid.setVgap(8);
        grid.add(clientLbl, 0, 0); grid.add(clientCombo, 1, 0);
        grid.add(dateLbl, 0, 1); grid.add(datePicker, 1, 1);
        grid.add(totalLbl, 0, 2); grid.add(totalField, 1, 2);
        grid.add(methodLbl, 0, 3); grid.add(methodCombo, 1, 3);
        grid.add(refLbl, 0, 4); grid.add(refField, 1, 4);
        grid.add(notesLbl, 0, 5); grid.add(notesField, 1, 5);

        VBox root = new VBox(12, hint, grid, table, sumLbl, btns);
        root.setPadding(new javafx.geometry.Insets(16));
        root.setPrefWidth(900);
        Scene scene = new Scene(root);
        scene.getStylesheets().add(
                getClass().getResource("/com/benjagest/ui/app.css").toExternalForm());
        com.benjagest.ui.support.EditableCells.enableDateMaskOnFocus(scene);
        dlg.setScene(scene);
        dlg.showAndWait();
    }

    /**
     * MULTI-ALLOCATION — cuando el importe del pago no cubre el pendiente de
     * todas las facturas marcadas, pregunta CUALES se quieren COMPLETAR (pagar
     * enteras). Se pueden marcar varias mientras su suma no supere el pago; el
     * resto del importe se reparte luego en {@link #distributePayment} de mas
     * antigua a mas nueva, y lo que falte queda pendiente (PARTIAL).
     */
    private void askWhichInvoicesToComplete(
            List<MultiAllocRow> checked,
            BigDecimal payment,
            java.util.function.Consumer<List<MultiAllocRow>> onConfirm) {
        Stage dlg = new Stage();
        dlg.setTitle(t("multi_alloc.complete.title"));
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        Label hint = new Label(t("multi_alloc.complete.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        // Mas antigua primero (coherente con el reparto del resto).
        List<MultiAllocRow> ordered = new ArrayList<>(checked);
        ordered.sort(java.util.Comparator.comparing(r -> r.invoiceDate == null ? "" : r.invoiceDate));

        java.util.List<javafx.scene.control.CheckBox> boxes = new ArrayList<>();
        VBox options = new VBox(8);
        // Preseleccion greedy: marca las mas antiguas mientras quepan en el pago.
        BigDecimal acc = BigDecimal.ZERO;
        for (MultiAllocRow r : ordered) {
            javafx.scene.control.CheckBox cb = new javafx.scene.control.CheckBox(
                    r.invoiceNumber + "   ·   " + t("multi_alloc.col.pending") + " "
                    + money(r.pending.toPlainString()));
            cb.setUserData(r);
            if (acc.add(r.pending).compareTo(payment) <= 0) {
                cb.setSelected(true);
                acc = acc.add(r.pending);
            }
            boxes.add(cb);
            options.getChildren().add(cb);
        }

        Label tally = new Label();
        tally.getStyleClass().add("settings-hint");
        Runnable refreshTally = () -> {
            BigDecimal sum = BigDecimal.ZERO;
            for (var cb : boxes) if (cb.isSelected())
                sum = sum.add(((MultiAllocRow) cb.getUserData()).pending);
            BigDecimal rest = payment.subtract(sum);
            tally.setText(t("multi_alloc.complete.tally")
                    .replace("{done}", money(sum.toPlainString()))
                    .replace("{pay}", money(payment.toPlainString()))
                    .replace("{rest}", money(rest.max(BigDecimal.ZERO).toPlainString())));
            // Rojo si lo marcado para completar supera el importe del pago.
            tally.setStyle(sum.compareTo(payment) > 0 ? "-fx-text-fill: #c0392b;" : "");
        };
        for (var cb : boxes) cb.selectedProperty().addListener((o, ov, nv) -> refreshTally.run());
        refreshTally.run();

        Button ok = new Button(t("multi_alloc.complete.btn"));
        ok.setGraphic(icon("fas-check"));
        ok.getStyleClass().add("primary-button");
        ok.setOnAction(e -> {
            List<MultiAllocRow> toComplete = new ArrayList<>();
            BigDecimal sum = BigDecimal.ZERO;
            for (var cb : boxes) if (cb.isSelected()) {
                MultiAllocRow r = (MultiAllocRow) cb.getUserData();
                toComplete.add(r);
                sum = sum.add(r.pending);
            }
            if (sum.compareTo(payment) > 0) {
                showError(t("multi_alloc.error.title"),
                        t("multi_alloc.complete.too_much")
                        + " (" + money(sum.toPlainString()) + " > " + money(payment.toPlainString()) + ")");
                return;
            }
            dlg.close();
            onConfirm.accept(toComplete);
        });
        Button cancel = new Button(t("dialog.cancel"));
        cancel.setOnAction(e -> dlg.close());
        HBox btns = new HBox(10, cancel, ok);
        btns.setAlignment(Pos.CENTER_RIGHT);

        VBox root = new VBox(12, hint, options, tally, btns);
        root.setPadding(new javafx.geometry.Insets(16));
        root.setPrefWidth(560);
        Scene scene = new Scene(root);
        scene.getStylesheets().add(
                getClass().getResource("/com/benjagest/ui/app.css").toExternalForm());
        dlg.setScene(scene);
        dlg.showAndWait();
    }

    /**
     * Reparte {@code payment} entre las facturas seleccionadas: primero las
     * marcadas para COMPLETAR (enteras; su suma ya se validó &le; payment), luego
     * el resto del importe a las demas de mas antigua a mas nueva. Lo que no
     * llegue queda con menos de su pendiente (PARTIAL) o sin pago (sigue pendiente).
     */
    private static List<com.benjagest.ui.service.BillingApiClient.AllocationDraft> distributePayment(
            List<MultiAllocRow> selected, List<MultiAllocRow> toComplete, BigDecimal payment) {
        java.util.Comparator<MultiAllocRow> byDate =
                java.util.Comparator.comparing(r -> r.invoiceDate == null ? "" : r.invoiceDate);
        java.util.Set<MultiAllocRow> completeSet = new java.util.HashSet<>(toComplete);
        List<com.benjagest.ui.service.BillingApiClient.AllocationDraft> allocs = new ArrayList<>();
        BigDecimal remaining = payment;
        // 1) Las marcadas para completar: enteras (de mas antigua a mas nueva).
        List<MultiAllocRow> completeOrdered = new ArrayList<>(toComplete);
        completeOrdered.sort(byDate);
        for (MultiAllocRow r : completeOrdered) {
            BigDecimal a = r.pending.min(remaining);
            if (a.signum() <= 0) continue;
            allocs.add(new com.benjagest.ui.service.BillingApiClient.AllocationDraft(
                    r.invoiceId, a.setScale(2, java.math.RoundingMode.HALF_UP)));
            remaining = remaining.subtract(a);
        }
        // 2) El resto del importe, a las NO completadas, de mas antigua a mas nueva.
        List<MultiAllocRow> others = new ArrayList<>();
        for (MultiAllocRow r : selected) if (!completeSet.contains(r)) others.add(r);
        others.sort(byDate);
        for (MultiAllocRow r : others) {
            if (remaining.signum() <= 0) break;
            BigDecimal a = r.pending.min(remaining);
            if (a.signum() <= 0) continue;
            allocs.add(new com.benjagest.ui.service.BillingApiClient.AllocationDraft(
                    r.invoiceId, a.setScale(2, java.math.RoundingMode.HALF_UP)));
            remaining = remaining.subtract(a);
        }
        return allocs;
    }

    private static class MultiAllocRow {
        String invoiceId, invoiceNumber, invoiceDate;
        BigDecimal total = BigDecimal.ZERO;
        BigDecimal pending = BigDecimal.ZERO;
        // Las facturas arrancan DESMARCADAS — el asesor elige cuales
        // entran en el pago. Si fuera por defecto true, el usuario
        // tendria que desmarcar las que no quiere y se llevaria la
        // sensacion de "no me deja marcar varias" al pulsar la 1ª
        // (que en realidad se estaria desmarcando).
        final javafx.beans.property.SimpleBooleanProperty selectedProperty =
                new javafx.beans.property.SimpleBooleanProperty(false);
        final javafx.beans.property.SimpleStringProperty amountTextProperty =
                new javafx.beans.property.SimpleStringProperty("0");
    }

    /**
     * REC-BANCARIA — dialogo con sugerencias de match entre
     * movimientos bancarios no conciliados y facturas pendientes.
     */
    private void showBankReconciliationDialog() {
        Stage dlg = new Stage();
        dlg.setTitle(t("bank_rec.title"));
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        Label hint = new Label(t("bank_rec.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        TableView<com.benjagest.ui.service.AltaApiClient.BankSuggestionEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("bank_rec.empty")));
        VBox.setVgrow(table, Priority.ALWAYS);

        TableColumn<com.benjagest.ui.service.AltaApiClient.BankSuggestionEntry, String> colDate =
                new TableColumn<>(t("bank_rec.col.date"));
        colDate.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().operationDate()));
        colDate.setPrefWidth(110);
        colDate.setComparator(ISO_DATE_COMPARATOR);

        TableColumn<com.benjagest.ui.service.AltaApiClient.BankSuggestionEntry, String> colDesc =
                new TableColumn<>(t("bank_rec.col.movement"));
        colDesc.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().description()));
        colDesc.setPrefWidth(260);

        TableColumn<com.benjagest.ui.service.AltaApiClient.BankSuggestionEntry, String> colAmount =
                new TableColumn<>(t("bank_rec.col.amount"));
        colAmount.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().amount().toPlainString())));
        colAmount.setPrefWidth(110);
        colAmount.setComparator(NUMERIC_STRING_COMPARATOR);

        TableColumn<com.benjagest.ui.service.AltaApiClient.BankSuggestionEntry, String> colInv =
                new TableColumn<>(t("bank_rec.col.invoice"));
        colInv.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().invoiceNumber()));
        colInv.setPrefWidth(120);

        TableColumn<com.benjagest.ui.service.AltaApiClient.BankSuggestionEntry, String> colCust =
                new TableColumn<>(t("bank_rec.col.customer"));
        colCust.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().customerLegalName()));
        colCust.setPrefWidth(220);

        TableColumn<com.benjagest.ui.service.AltaApiClient.BankSuggestionEntry, String> colScore =
                new TableColumn<>(t("bank_rec.col.score"));
        colScore.setCellValueFactory(c -> new SimpleStringProperty(
                String.format("%.0f%%", c.getValue().score() * 100)));
        colScore.setPrefWidth(80);
        colScore.setComparator(NUMERIC_STRING_COMPARATOR);

        table.getColumns().addAll(List.of(colDate, colDesc, colAmount, colInv, colCust, colScore));

        Runnable load = () -> {
            Task<List<com.benjagest.ui.service.AltaApiClient.BankSuggestionEntry>> task = new Task<>() {
                @Override
                protected List<com.benjagest.ui.service.AltaApiClient.BankSuggestionEntry> call() throws Exception {
                    return altaApiClient.listBankSuggestions();
                }
            };
            task.setOnSucceeded(ev -> table.setItems(FXCollections.observableArrayList(task.getValue())));
            task.setOnFailed(ev -> showError(t("bank_rec.load.fail"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "bank-rec-load");
        };

        Button refresh = new Button(t("bank_rec.btn.refresh"));
        refresh.setGraphic(icon("fas-sync-alt"));
        refresh.setOnAction(ev -> load.run());

        Button accept = new Button(t("bank_rec.btn.accept"));
        accept.setGraphic(icon("fas-check"));
        accept.getStyleClass().add("primary-button");
        accept.setDisable(true);
        accept.setOnAction(ev -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            Task<Void> task = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    altaApiClient.linkBankMovement(sel.movementId(), sel.invoiceId());
                    return null;
                }
            };
            task.setOnSucceeded(s -> {
                load.run();
                // REFRESH-AUDIT — conciliar crea asiento (journal_entries) y marca
                // la factura cobrada: avisar a Contabilidad, bancos y facturas.
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                        com.benjagest.ui.support.RefreshBus.TOPIC_BANK_ACCOUNTS,
                        com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                        com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES);
            });
            task.setOnFailed(s -> showError(t("bank_rec.accept.fail"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "bank-rec-link");
        });

        Button ignoreBtn = new Button(t("bank_rec.btn.ignore"));
        ignoreBtn.setGraphic(icon("fas-times"));
        ignoreBtn.setDisable(true);
        ignoreBtn.setOnAction(ev -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            Task<Void> task = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    altaApiClient.ignoreBankMovement(sel.movementId(), "user-ignored-from-rec-ui");
                    return null;
                }
            };
            task.setOnSucceeded(s -> {
                load.run();
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_BANK_ACCOUNTS);
            });
            task.setOnFailed(s -> showError(t("bank_rec.ignore.fail"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "bank-rec-ignore");
        });

        table.getSelectionModel().selectedItemProperty().addListener((obs, o, n) -> {
            accept.setDisable(n == null);
            ignoreBtn.setDisable(n == null);
        });

        Button close = new Button(t("dialog.close"));
        close.setOnAction(ev -> dlg.close());

        HBox btns = new HBox(10, refresh, accept, ignoreBtn);
        btns.setAlignment(Pos.CENTER_LEFT);
        HBox closeRow = new HBox(close);
        closeRow.setAlignment(Pos.CENTER_RIGHT);

        load.run();

        VBox root = new VBox(12, hint, btns, table, closeRow);
        root.setPadding(new javafx.geometry.Insets(16));
        root.setPrefSize(1000, 600);
        Scene scene = new Scene(root);
        scene.getStylesheets().add(
                getClass().getResource("/com/benjagest/ui/app.css").toExternalForm());
        com.benjagest.ui.support.EditableCells.enableDateMaskOnFocus(scene);
        dlg.setScene(scene);
        dlg.showAndWait();
    }

    // ===================================================================
    //  Editor de factura (FAC-2): el cuerpo vive en InvoiceEditorScreen.
    //  El shell mantiene este wrapper (recordNav + show) para que los
    //  callers de showInvoiceEditor no cambien, e implementa Host con los
    //  callbacks que el editor necesita del shell.
    //  - showInvoiceEditor(null)  => crear desde cero (DRAFT vacio).
    //  - showInvoiceEditor(id)    => cargar DRAFT existente y editar.
    // ===================================================================
    private void showInvoiceEditor(String existingInvoiceId) {
        // AGR-2: la asesoría no puede crear/editar facturas de un cliente sin
        // acuerdo de facturación ACTIVE. El backend lo enforce (AGR-1); aquí
        // evitamos siquiera abrir el editor y explicamos por qué.
        if (!ensureBillingAllowed(true)) return;
        recordNav(() -> showInvoiceEditor(existingInvoiceId));
        new com.benjagest.ui.screens.InvoiceEditorScreen(
                billingApiClient, customerApiClient, altaApiClient, this::t, this, this)
                .show(existingInvoiceId);
    }

    // ===================================================================
    //  AGR-2 — Gate de facturación en la UI. Cuando la asesoría actúa-como
    //  un cliente sin acuerdo TPB ACTIVE que cubra el ámbito, los botones de
    //  facturar/cobrar se deshabilitan y, al intentar la acción, salta un
    //  aviso. La contabilidad (asientos) NO se toca. El backend lo enforce
    //  igualmente (AGR-1, 403); esto es la capa de UX. Se cachea por empresa
    //  actuada (una sola consulta al acuerdo).
    // ===================================================================
    private String billingGateCompanyId;     // empresa actuada para la que vale la cache
    private boolean billingGateActive;        // hay acuerdo ACTIVE
    private boolean billingGateScopeSales;
    private boolean billingGateScopePurchases;

    /** Refresca (async) el estado del acuerdo para la empresa actuada actual. */
    private void refreshBillingGate(Runnable onLoaded) {
        if (!AuthSession.get().isActingForClient()) {
            billingGateCompanyId = null; // empresa propia → nunca bloqueado
            if (onLoaded != null) onLoaded.run();
            return;
        }
        String acting = AuthSession.get().getActingForCompanyId();
        if (acting == null) {
            billingGateCompanyId = null;
            if (onLoaded != null) onLoaded.run();
            return;
        }
        // Mi gestión: la asesoría actúa sobre su propia empresa → nunca necesita acuerdo TPB consigo misma.
        if (acting.equals(AuthSession.get().activeCompanyId())) {
            billingGateCompanyId = null;
            if (onLoaded != null) onLoaded.run();
            return;
        }
        Task<com.benjagest.ui.model.TpbAgreementEntry> task = new Task<>() {
            @Override protected com.benjagest.ui.model.TpbAgreementEntry call() throws Exception {
                return altaApiClient.tpbFindCurrent(acting);
            }
        };
        task.setOnSucceeded(ev -> {
            com.benjagest.ui.model.TpbAgreementEntry a = task.getValue();
            billingGateCompanyId = acting;
            billingGateActive = a != null && a.isActive();
            billingGateScopeSales = a != null && a.scopeSales();
            billingGateScopePurchases = a != null && a.scopePurchases();
            if (onLoaded != null) onLoaded.run();
        });
        task.setOnFailed(ev -> {
            // No se pudo comprobar: no bloqueamos en UI (el backend enforce).
            billingGateCompanyId = null;
            if (onLoaded != null) onLoaded.run();
        });
        start(task, "billing-gate-load");
    }

    /** ¿Bloqueada la facturación del ámbito (true=ventas, false=compras) del cliente actuado? */
    private boolean billingBlocked(boolean sales) {
        if (!AuthSession.get().isActingForClient()) return false;
        String acting = AuthSession.get().getActingForCompanyId();
        if (acting == null || !acting.equals(billingGateCompanyId)) return false; // cache no válida → fail-open
        if (!billingGateActive) return true;
        return sales ? !billingGateScopeSales : !billingGateScopePurchases;
    }

    /** Si está bloqueado, muestra el aviso accionable y devuelve false; si no, true. */
    private boolean ensureBillingAllowed(boolean sales) {
        if (billingBlocked(sales)) {
            showError(t("tpb.gate.title"), t("tpb.gate.body"));
            return false;
        }
        return true;
    }

    /**
     * Aplica el gate a una pantalla: refresca el acuerdo y, al cargar,
     * muestra/oculta el banner y deshabilita los botones primarios indicados
     * (los selectivos por selección se cubren con el click-guard).
     */
    private void applyBillingGate(boolean sales, VBox bannerHolder,
                                  javafx.scene.control.ButtonBase... toDisable) {
        refreshBillingGate(() -> {
            boolean blocked = billingBlocked(sales);
            if (bannerHolder != null) {
                bannerHolder.getChildren().clear();
                bannerHolder.setVisible(blocked);
                bannerHolder.setManaged(blocked);
                if (blocked) {
                    Label msg = new Label(t("tpb.gate.banner"));
                    msg.setWrapText(true);
                    msg.getStyleClass().add("settings-hint");
                    HBox row = new HBox(10, iconBubble("fas-file-signature", "module-title-icon"), msg);
                    row.setAlignment(Pos.CENTER_LEFT);
                    HBox.setHgrow(msg, Priority.ALWAYS);
                    row.getStyleClass().add("settings-section");
                    bannerHolder.getChildren().add(row);
                }
            }
            for (javafx.scene.control.ButtonBase b : toDisable) {
                if (b != null && blocked) b.setDisable(true);
            }
        });
    }

    @Override
    public void onEditorClose() {
        returnToClientOrBilling();
    }

    @Override
    public void openNewCustomer(Runnable onSaved) {
        openNewCustomerDialog(onSaved);
    }

    @Override
    public void openCustomerEditor(String customerId, Runnable onSaved) {
        // FAC-CLIVAL: reutiliza el modal existente (carga el cliente por id y lo
        // abre prerelleno; al guardar dispara onSaved).
        showCustomerDetailDialog(customerId, onSaved);
    }

    @Override
    public void reopenEditor(String existingInvoiceId) {
        showInvoiceEditor(existingInvoiceId);
    }

    /**
     * Comparator para columnas que muestran un decimal formateado
     * ("1.234,56 €", "10,50 %"…). Sin él, JavaFX ordena por string
     * (alfabéticamente), lo cual coloca "10" antes de "9". Limpia
     * separadores de miles, sustituye coma decimal por punto y
     * extrae el primer número de la cadena. Filas vacías o no
     * numéricas se mandan al final.
     */
    private static final java.util.Comparator<String> NUMERIC_STRING_COMPARATOR = (a, b) -> {
        java.math.BigDecimal va = parseDecimal(a);
        java.math.BigDecimal vb = parseDecimal(b);
        if (va == null && vb == null) return 0;
        if (va == null) return 1;
        if (vb == null) return -1;
        return va.compareTo(vb);
    };

    /**
     * Comparator para fechas en formato ISO ("yyyy-MM-dd"). Para
     * fechas ISO, el orden alfabético YA es cronológico, así que en
     * realidad el comparator por defecto bastaría — pero
     * explicitarlo lo blinda contra cambios de formato futuros y
     * coloca null/vacíos al final.
     */
    private static final java.util.Comparator<String> ISO_DATE_COMPARATOR = (a, b) -> {
        boolean ea = a == null || a.isBlank();
        boolean eb = b == null || b.isBlank();
        if (ea && eb) return 0;
        if (ea) return 1;
        if (eb) return -1;
        return a.compareTo(b);
    };

    private static java.math.BigDecimal parseDecimal(String raw) {
        if (raw == null || raw.isBlank()) return null;
        // Extraer el primer "número" (con coma o punto). Ignora € %
        // espacios, etc.
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("-?\\d{1,3}(?:[.,]\\d{3})*(?:[.,]\\d+)?|-?\\d+(?:[.,]\\d+)?")
                .matcher(raw);
        if (!m.find()) return null;
        String token = m.group();
        // Si hay coma Y punto, asumimos formato europeo "1.234,56" → quitar puntos, coma→punto.
        // Si solo hay coma, asumimos decimal europeo "10,50" → coma→punto.
        // Si solo hay punto, asumimos decimal anglo "10.50" → tal cual.
        if (token.contains(",") && token.contains(".")) {
            token = token.replace(".", "").replace(",", ".");
        } else if (token.contains(",")) {
            token = token.replace(",", ".");
        }
        try {
            return new java.math.BigDecimal(token);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /**
     * Diálogo informativo con la declaración responsable del fabricante
     * del SIF (RD 1007/2023 + Orden HAC/1177/2024 art. 15). Carga el
     * JSON del endpoint y lo formatea como texto plano dentro de un
     * Alert con TextArea — el contenido es largo (varias líneas) y un
     * label tipo "header" no lo renderizaría bien.
     */
    public void showManufacturerDeclaration() {
        new com.benjagest.ui.screens.BillingDialogsScreen(billingApiClient, this::t, this, this)
                .showManufacturerDeclaration();
    }

    private String extract(String json, String field) {
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\"" + field + "\"\\s*:\\s*\"((?:\\\\.|[^\"])*)\"")
                .matcher(json);
        if (!m.find()) return "";
        return m.group(1).replace("\\\"", "\"").replace("\\n", "\n").replace("\\\\", "\\");
    }

    /**
     * Patron compartido por los tabs de FORMULARIO: cabecera arriba, cuerpo
     * DESPLAZABLE en el centro (scroll vertical si no entra) y acciones ancladas
     * al pie siempre visibles aunque el portatil tenga pantalla pequena.
     *
     * <p>Para tabs cuyo cuerpo es una TABLA/listado usa {@link #tabLayoutFill}:
     * ahi la tabla debe LLENAR el alto y scrollear por dentro, no quedar fija a
     * su alto preferido dentro de un ScrollPane (lo que en portatil dejaba el
     * listado en una franja diminuta con doble scroll).
     */
    private Node tabLayout(Node header, Node body, Node footerActions) {
        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("settings-inner-scroll");

        VBox bottom = new VBox(12, new Separator(), footerActions);
        BorderPane layout = new BorderPane();
        layout.setTop(header);
        layout.setCenter(scroll);
        layout.setBottom(bottom);
        layout.getStyleClass().add("settings-tab-body");
        BorderPane.setMargin(scroll, new Insets(12, 0, 12, 0));
        return layout;
    }

    /**
     * LAYOUT-FILL (fix pantalla portatil 2026-06-22) — variante de
     * {@link #tabLayout} para tabs cuyo cuerpo es una TABLA/listado. El cuerpo va
     * DIRECTO al centro del BorderPane (sin ScrollPane), de modo que el centro lo
     * redimensiona al alto disponible y la tabla (con
     * {@code VBox.setVgrow(tabla, ALWAYS)}) se ADAPTA a ese alto y scrollea por
     * DENTRO (un solo scroll). Asi en portatil el listado ocupa todo el hueco en
     * vez de quedar fijo a ~400px atrapado en un ScrollPane. Mismo enfoque que ya
     * usan los listados sanos (p.ej. buildPurchasesListing).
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

    /**
     * DOBLE PANTALLA — barra de acciones que ENVUELVE (FlowPane) en vez de hacer
     * overflow horizontal sin scroll. Si los botones no caben en el ancho de la
     * ventana (portátil), pasan a la línea siguiente y se ven todos. Mantiene el
     * minWidth de cada botón (texto entero, sin "..."). Reutilizable en cualquier
     * pantalla con muchos botones de acción.
     */
    private javafx.scene.layout.FlowPane actionFlow(javafx.scene.Node... children) {
        javafx.scene.layout.FlowPane fp = new javafx.scene.layout.FlowPane(6, 6, children);
        fp.getStyleClass().add("settings-actions");
        for (javafx.scene.Node n : children) {
            if (n instanceof Region r) r.setMinWidth(Region.USE_PREF_SIZE);
        }
        return fp;
    }

    /** Grupo etiqueta+control que se mantiene junto al envolver un {@link #actionFlow}. */
    private HBox filterGroup(String labelText, javafx.scene.Node control) {
        HBox g = new HBox(6, label(labelText, "form-label"), control);
        g.setAlignment(Pos.CENTER_LEFT);
        return g;
    }


    // ----- helpers de formularios -----

    private TextField textInput(String value, String prompt) {
        TextField field = new TextField(value == null ? "" : value);
        field.setPromptText(prompt);
        return field;
    }

    private GridPane formGrid() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.getStyleClass().add("form-grid");
        return grid;
    }

    private void addFormRow(GridPane grid, int row, String labelText, javafx.scene.control.Control input) {
        Label fieldLabel = new Label(labelText);
        fieldLabel.getStyleClass().add("form-label");
        input.getStyleClass().add("form-input");
        grid.add(fieldLabel, 0, row);
        grid.add(input, 1, row);
        GridPane.setHgrow(input, Priority.ALWAYS);
    }

    /**
     * Overload para celdas compuestas (TextField + botón en HBox, p.ej.
     * el selector de ruta de almacenamiento). No fuerza el style class
     * "form-input" sobre el Node — cada hijo se estiló desde fuera.
     */
    private void addFormRow(GridPane grid, int row, String labelText, javafx.scene.Node input) {
        Label fieldLabel = new Label(labelText);
        fieldLabel.getStyleClass().add("form-label");
        grid.add(fieldLabel, 0, row);
        grid.add(input, 1, row);
        GridPane.setHgrow(input, Priority.ALWAYS);
    }

    private VBox errorPanel(String message) {
        VBox panel = content();
        Label title = new Label(message);
        title.getStyleClass().add("section-title");
        Button retry = new Button(t("common.btn.retry"));
        retry.setGraphic(icon("fas-sync-alt"));
        retry.setOnAction(event -> showDashboard());
        panel.getChildren().addAll(title, retry);
        return panel;
    }

    /**
     * Panel "blocker" que se muestra cuando falta una precondicion (ej.
     * no hay clientes, no hay series). Mensaje accionable + boton para
     * volver a Facturacion.
     */
    @Override
    public VBox prerequisitePanel(String title, String details) {
        return prerequisitePanel(title, details, null, null, null);
    }

    /**
     * Variante con un boton de accion primario (p.ej. "Crear cliente"
     * cuando faltan receptores para facturar). Si actionLabel es null,
     * solo muestra el boton de volver.
     */
    @Override
    public VBox prerequisitePanel(String title, String details,
                                     String actionLabel, String actionIcon,
                                     Runnable action) {
        VBox panel = content();
        Label titleLabel = new Label(title);
        titleLabel.getStyleClass().add("module-detail-title");
        Label detailsLabel = new Label(details);
        detailsLabel.setWrapText(true);
        detailsLabel.getStyleClass().add("module-detail-description");
        Button back = new Button(t("common.btn.back_to_billing"));
        back.setGraphic(icon("fas-arrow-left"));
        back.setOnAction(event -> returnToClientOrBilling());
        HBox buttons = new HBox(10, back);
        if (actionLabel != null && action != null) {
            Button act = new Button(actionLabel);
            if (actionIcon != null) act.setGraphic(icon(actionIcon));
            act.getStyleClass().add("primary-button");
            act.setOnAction(e -> action.run());
            buttons.getChildren().add(act);
        }
        VBox card = new VBox(12, titleLabel, detailsLabel, buttons);
        card.getStyleClass().add("module-detail-header");
        panel.getChildren().add(card);
        return panel;
    }

    private VBox content() {
        VBox content = new VBox(22);
        content.getStyleClass().add("content");
        return content;
    }

    private ScrollPane scroll(VBox content) {
        return com.benjagest.ui.support.UiBuilders.scroll(content);
    }

    /**
     * Wrapper retro-compatible (v1). Solo envuelve en ScrollPane el
     * contenido, sin tocar el Stage del Dialog — útil para sitios que
     * no son diálogos. Para diálogos prefiero {@link #installDialog}.
     */
    private Node dialogScroll(Node content) {
        return com.benjagest.ui.layout.ResponsiveLayout.dialog(content);
    }

    /**
     * Configura un Dialog responsivo: ScrollPane interno + cap en
     * DialogPane + cap en Stage al mostrar. Garantiza que los botones
     * (Aceptar / Cancelar / Guardar) son SIEMPRE visibles, incluso en
     * portátil 13" maximizado. Reemplaza
     * {@code dialog.getDialogPane().setContent(X)}.
     */
    private void installDialog(javafx.scene.control.Dialog<?> dialog, Node content) {
        com.benjagest.ui.layout.ResponsiveLayout.installDialog(dialog, content);
    }

    /**
     * Variante para diálogos cuyo contenido ya gestiona su propio scroll
     * (visor PDF + formulario en SplitPane). Evita el doble scroll en
     * que el usuario tiene que mover dos barras para llegar al final.
     */
    private void installDialogNoWrap(javafx.scene.control.Dialog<?> dialog, Node content) {
        com.benjagest.ui.layout.ResponsiveLayout.installDialog(dialog, content, false);
    }

    /**
     * Wrap reactivo para pantallas (tabs) que no usan tabLayout y
     * pueden crecer más alto que la ventana en portátil. Delega en
     * ResponsiveLayout.
     */
    private Node screenScroll(Node content) {
        return com.benjagest.ui.layout.ResponsiveLayout.screen(content);
    }

    private void setCenterAnimated(Node node) {
        node.setOpacity(0);
        node.setTranslateY(12);
        // Garantia ultima de scroll: si el contenido no es ya un
        // ScrollPane, lo envolvemos. Las pantallas que ya envuelven con
        // tabLayout/screenScroll vuelven por el corto-circuito
        // idempotente de ResponsiveLayout.screen.
        Node centerNode = (node instanceof ScrollPane) ? node
                : com.benjagest.ui.layout.ResponsiveLayout.screen(node);
        root.setCenter(centerNode);

        FadeTransition fade = new FadeTransition(Duration.millis(180), node);
        fade.setFromValue(0);
        fade.setToValue(1);
        TranslateTransition slide = new TranslateTransition(Duration.millis(180), node);
        slide.setFromY(12);
        slide.setToY(0);
        ParallelTransition transition = new ParallelTransition(fade, slide);
        transition.setInterpolator(Interpolator.EASE_OUT);
        transition.play();
    }

    /**
     * Reemplazo silencioso del contenido central, sin animación de
     * entrada. Pensado para tickers de polling que refrescan la misma
     * pantalla cada N segundos — usar la versión animada haría
     * parpadear toda la vista en cada tick.
     */
    @Override public void setCenterSilent(Node node) {
        Node centerNode = (node instanceof ScrollPane) ? node
                : com.benjagest.ui.layout.ResponsiveLayout.screen(node);
        root.setCenter(centerNode);
    }

    private HBox sectionHeader(String title, String subtitle) {
        Label titleLabel = label(title, "section-title");
        Label subtitleLabel = label(subtitle, "section-subtitle");
        VBox copy = new VBox(2, titleLabel, subtitleLabel);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(12, copy, spacer);
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private VBox activityPanel(String title, String iconLiteral, List<DashboardItem> items) {
        HBox header = new HBox(10, iconBubble(iconLiteral, "panel-icon"), label(title, "card-title"));
        header.setAlignment(Pos.CENTER_LEFT);
        VBox panel = new VBox(12, header);
        panel.getStyleClass().add("activity-panel");
        HBox.setHgrow(panel, Priority.ALWAYS);

        if (items.isEmpty()) {
            panel.getChildren().add(label("Sin movimientos", "status-detail"));
            return panel;
        }

        for (DashboardItem item : items.stream().limit(4).toList()) {
            panel.getChildren().add(activityLine(item));
        }
        return panel;
    }

    private HBox activityLine(DashboardItem item) {
        VBox copy = new VBox(2, label(item.title(), "activity-title"), label(item.subtitle(), "activity-subtitle"));
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label value = label(displayValue(item.value()), "activity-value");
        HBox line = new HBox(10, copy, spacer, value);
        line.getStyleClass().add("activity-line");
        line.setAlignment(Pos.CENTER_LEFT);
        return line;
    }

    private VBox metric(String title, String value, String detail, String iconLiteral, String colorClass) {
        HBox header = new HBox(10, iconBubble(iconLiteral, "metric-icon", colorClass), label(title, "metric-label"));
        header.setAlignment(Pos.CENTER_LEFT);
        VBox box = new VBox(10, header, label(value, "metric-value"), label(detail, "metric-detail"));
        box.getStyleClass().add("metric-card");
        return box;
    }

    private VBox actionTile(String text, String iconLiteral, Runnable action) {
        VBox tile = new VBox(8, iconBubble(iconLiteral, "quick-action-icon"), label(text, "action-title"));
        tile.setAlignment(Pos.CENTER);
        tile.getStyleClass().add("action-tile");
        tile.setOnMouseClicked(event -> action.run());
        return tile;
    }

    private StackPane iconBubble(String iconLiteral, String... styleClasses) {
        StackPane bubble = new StackPane(icon(iconLiteral));
        bubble.getStyleClass().addAll(styleClasses);
        return bubble;
    }

    private HBox footer() {
        Label left = label("BENJAGEST", "footer-text");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label right = label("Backend Java + MariaDB", "footer-text");
        HBox footer = new HBox(12, left, spacer, right);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("footer");
        return footer;
    }

    /**
     * Coloca el pie SOLO en entorno de PRUEBA (dev). En PRODUCCIÓN el pie va
     * limpio del todo (sin "BENJAGEST" ni "Backend Java + MariaDB"): setBottom(null).
     * Por defecto, hasta que SYS-INFO confirme que es dev, se trata como producción
     * (no aparece nada) — así en producción no parpadea el pie.
     */
    private void applyFooter() {
        if (root == null) return;
        root.setBottom(envKnownDev ? footer() : null);
    }

    /**
     * Icono coloreado para cabeceras de Tab del TabPane. El styleClass
     * "font-icon" deja el icono sin color explícito y queda invisible
     * sobre el fondo claro/blanco de los tabs activos. Forzamos un
     * gris oscuro neutro que contrasta sobre fondo claro.
     */
    private Node darkTabIcon(String literal) {
        Node n = icon(literal);
        // app.css fuerza `.font-icon { -fx-icon-color: #ffffff }` con
        // especificidad mayor que setIconColor() programático. Quitamos
        // la styleClass para que el CSS no lo machaque y forzamos el
        // color por inline style (máxima prioridad en JavaFX).
        n.getStyleClass().remove("font-icon");
        n.setStyle("-fx-icon-color: #1e293b; -fx-icon-size: 16px;");
        if (n instanceof FontIcon fi) {
            fi.setIconColor(javafx.scene.paint.Color.web("#1e293b"));
            fi.setIconSize(16);
        }
        return n;
    }

    private Node icon(String literal) {
        return com.benjagest.ui.support.Icons.icon(literal);
    }

    private String moduleIcon(String module) {
        return activeModules().stream()
                .filter(link -> link.id().equals(module))
                .map(ModuleLink::icon)
                .findFirst()
                .orElse("fas-briefcase");
    }

    private String moduleTitle(String module) {
        if (appMode == AppMode.ADVISORY) {
            String key = "module.advisory." + module;
            String translated = t(key);
            if (!key.equals(translated)) {
                return translated;
            }
        }
        return t("module." + module);
    }

    private void toggleLanguage() {
        language = language == Language.ES ? Language.EN : Language.ES;
        com.benjagest.ui.i18n.I18n.setCurrent(language);
        showShell();
        if ("dashboard".equals(currentModule)) {
            showDashboard();
        } else {
            showModule(currentModule);
        }
    }

    private String columnTitle(String field) {
        return t("column." + field);
    }
    /** i18n — delegado a {@link com.benjagest.ui.i18n.I18n}; las tablas de
     *  traduccion ES/EN viven en esa clase (UIR-1). */
    private String t(String key) {
        return com.benjagest.ui.i18n.I18n.t(language, key);
    }

    private Label label(String text, String styleClass) {
        return com.benjagest.ui.support.UiBuilders.label(text, styleClass);
    }

    /**
     * Etiqueta de formulario que NUNCA se trunca a "...": fija
     * {@code minWidth} al ancho de su texto, así en un HBox apretado el
     * texto se lee entero (el resto de controles ceden el espacio). Es el
     * patrón que ya se usa en partes del código (p. ej. formulario IRPF).
     */
    private Label formLabel(String key) {
        Label l = new Label(t(key));
        l.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
        return l;
    }

    private void add(Map<String, TextField> fields, String... namesAndPrompts) {
        for (int index = 0; index < namesAndPrompts.length; index += 2) {
            TextField field = new TextField();
            field.setPromptText(namesAndPrompts[index + 1]);
            fields.put(namesAndPrompts[index], field);
        }
    }

    private Map<String, String> values(Map<String, TextField> fields) {
        Map<String, String> values = new LinkedHashMap<>();
        fields.forEach((key, field) -> values.put(key, field.getText()));
        return values;
    }

    private String labelFor(String key) {
        return switch (key) {
            case "legalName" -> t("field.name");
            case "taxIdentifier" -> t("field.taxId");
            case "contactName" -> t("field.contact");
            case "vatPercent" -> t("field.vat");
            case "eventType" -> t("field.clockEvent");
            case "category" -> t("field.categoryType");
            case "status" -> t("field.status");
            case "title" -> t("field.title");
            case "description" -> t("field.description");
            case "amount" -> t("field.amount");
            case "date" -> t("field.date");
            case "email" -> t("field.email");
            case "phone" -> t("field.phone");
            case "pin" -> t("field.pin");
            case "minutes" -> t("field.minutes");
            default -> key;
        };
    }

    private String money(BigDecimal value) {
        return com.benjagest.ui.support.Formatters.money(value);
    }

    private String money(String value) {
        return com.benjagest.ui.support.Formatters.money(value);
    }

    private String displayValue(String value) {
        return com.benjagest.ui.support.Formatters.displayValue(value);
    }

    /**
     * Tareas en vuelo, por clave. ANTI DOBLE-EJECUCIÓN: si el usuario pulsa
     * "Guardar" (u otra acción) dos veces seguidas, se lanzaban dos tareas
     * concurrentes que chocaban entre sí (p. ej. Lock wait timeout en la
     * cadena de auditoría). Como TODAS las tareas pasan por {@link #start},
     * con cada clave única por acción (355 call-sites, prácticamente todas
     * distintas), basta con ignorar aquí una segunda tarea con la misma clave
     * mientras la primera siga viva. Cubre todos los botones de una vez.
     */
    private final java.util.Set<String> inFlightTasks =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    private void start(Task<?> task, String name) {
        if (name != null && !inFlightTasks.add(name)) {
            // Ya hay una tarea con esta clave en curso → ignoramos el doble clic.
            return;
        }
        if (name != null) {
            task.stateProperty().addListener((obs, old, st) -> {
                if (st == javafx.concurrent.Worker.State.SUCCEEDED
                        || st == javafx.concurrent.Worker.State.FAILED
                        || st == javafx.concurrent.Worker.State.CANCELLED) {
                    inFlightTasks.remove(name);
                }
            });
        }
        Thread thread = new Thread(task, name == null ? "task" : name);
        thread.setDaemon(true);
        thread.start();
    }

    private void showError(String title, String message) {
        // Humanizamos AQUÍ para que TODO error que pase por showError
        // se limpie automáticamente — no hay que recordar llamar al
        // helper en cada call-site. Es la frontera natural entre
        // "mensajes técnicos del backend" y "mensajes para el usuario".
        com.benjagest.ui.support.Dialogs.error(title, humanizeBackendError(message));
    }

    /**
     * BUG-UX-2 — Globo de notificación NO modal (toast) reutilizable.
     * Aparece arriba-centro de la ventana indicada y se desvanece solo a
     * los ~3 s. A diferencia de {@link #showError}, no bloquea ni
     * interrumpe el flujo: es para avisos del tipo "te falta un campo",
     * que no son errores reales. Patrón global pensado para reusar en
     * cualquier diálogo (empezamos por el de calcular nómina).
     */
    private void toast(javafx.stage.Window owner, String message) {
        com.benjagest.ui.support.Dialogs.toast(owner, message);
    }

    /** Toast sobre la ventana activa (sin tener que pasarla explícitamente). */
    private void toast(String message) {
        com.benjagest.ui.support.Dialogs.toast(message);
    }

    /**
     * BUG-UX-2 — Resalta un control obligatorio que falta (borde rojo) y
     * le da el foco. El resaltado se quita solo cuando el usuario lo
     * rellena (ver {@link #clearMissingOnChange}).
     */
    private void highlightMissing(javafx.scene.control.Control field) {
        if (field == null) return;
        if (!field.getStyleClass().contains("field-error")) {
            field.getStyleClass().add("field-error");
        }
        field.requestFocus();
    }

    /**
     * BUG-UX-2 — Engancha a un ComboBox para quitar el resaltado de
     * "campo que falta" en cuanto el usuario selecciona un valor.
     */
    private void clearMissingOnChange(javafx.scene.control.ComboBox<?> combo) {
        if (combo == null) return;
        combo.valueProperty().addListener((o, ov, nv) -> {
            if (nv != null) combo.getStyleClass().remove("field-error");
        });
    }

    /**
     * Convierte mensajes técnicos del backend en texto humano:
     *
     * <p>Entrada típica de AltaApiClient/LaborApiClient/etc:
     * <pre>HTTP 409: {"timestamp":"...","status":409,"error":"Conflict",
     *               "message":"Otro empleado ya tiene ese PIN...","path":"..."}</pre>
     *
     * <p>Sale: {@code "Otro empleado ya tiene ese PIN..."}.
     *
     * <p>Reglas:
     * <ul>
     *   <li>Si el mensaje contiene un JSON con campo {@code "message"},
     *       extrae solo ese campo.</li>
     *   <li>Si no, devuelve el mensaje tal cual (o "" si era null).</li>
     *   <li>Maneja escapes JSON básicos (\", \n, \\) para que el texto
     *       final no lleve barras invertidas raras.</li>
     * </ul>
     */
    private static String humanizeBackendError(String raw) {
        return com.benjagest.ui.support.BackendErrors.humanize(raw);
    }

    public static void main(String[] args) {
        launch(args);
    }

    // ===================================================================
    //  L1 — Modulo Laboral: empleados + contratos
    // ===================================================================

    private final LaborApiClient laborApiClient = new LaborApiClient();

    /**
     * Modulo Personal unificado con 4 sub-tabs: Empleados, Contratos,
     * Fichajes, Nominas. Carga los datos comunes en paralelo y pinta
     * el TabPane.
     */
    /**
     * Muestra el módulo Contabilidad — delegado a {@link AccountingScreen}
     * para mantener este archivo gestionable. La pantalla incluye:
     * <ul>
     *   <li>Por validar — asientos auto-propuestos con badge confianza</li>
     *   <li>Diario — Libro Diario filtrable</li>
     *   <li>Asientos manuales — botón crear + editor con líneas editables</li>
     *   <li>Reglas aprendidas — listado del feedback contable</li>
     *   <li>Recurrentes — tareas cron contables</li>
     * </ul>
     */
    private void showAccountingModule() {
        com.benjagest.ui.screens.AccountingScreen screen =
                new com.benjagest.ui.screens.AccountingScreen(accountingApiClient, this::t)
                        .withRouter(this);
        // El módulo es responsivo internamente con TabPane; no necesita
        // scroll externo (es preferible que cada tab maneje su propio
        // scroll en el contenido si lo necesita).
        setCenterAnimated((javafx.scene.Node) screen.buildView());
    }

    // Categoría + sub-pestaña activas de Labor (RR.HH.-CAT): se recuerdan para
    // que, tras cualquier acción que recargue el módulo (calcular nómina, marcar
    // pagada, borrar…), se vuelva a la misma sección en vez de saltar al inicio.
    private int laborCatIndex = 0;
    private int laborSubIndex = 0;

    /** RR.HH.-CAT — TabPane interno de una categoría con sus sub-pestañas. */
    private TabPane laborSubPane(Tab... leaves) {
        TabPane inner = new TabPane();
        inner.getStyleClass().add("settings-tabs");
        inner.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        inner.getTabs().addAll(leaves);
        VBox.setVgrow(inner, Priority.ALWAYS);
        return inner;
    }

    /** RR.HH.-CAT — Pestaña de categoría (nivel superior) que contiene un TabPane. */
    private Tab laborCategoryTab(String titleKey, String iconCode, TabPane inner) {
        Tab cat = new Tab(t(titleKey), inner);
        cat.setGraphic(icon(iconCode));
        cat.setClosable(false);
        return cat;
    }

    // BUG-NAV-1 — Refresco contextual de Labor. Las ~14 acciones de los
    // sub-tabs (calcular nómina, marcar pagada, borrar…) llaman a
    // laborRefresh.run() en vez de a showLaborModule() directamente:
    //   - Standalone (módulo del sidebar): apunta a showLaborModule(), que
    //     reemplaza el centro. Es lo correcto, no hay pestañas de ficha.
    //   - Embebido (Mi gestión / ficha de cliente): buildClientLaborTab()
    //     lo reapunta a recargar SU holder en su sitio, sin destruir la
    //     vista con pestañas. Mismo patrón que reloadRetaProfiles para RETA.
    private Runnable laborRefresh = this::showLaborModule;
    private static final int ALL_YEARS = com.benjagest.ui.screens.PayslipsScreen.ALL_YEARS;
    /** Año elegido en la lista de nóminas: se conserva al refrescar, no al volver a entrar. */
    private volatile int payslipsYear = java.time.LocalDate.now().getYear();

    /**
     * REFRESH-AUDIT (2026-06-17) — Refresca Labor Y avisa a Contabilidad. Las
     * acciones de nómina que crean/revierten asientos (calcular, marcar pagada,
     * borrar, generar mes, finiquito/despido) tienen un EFECTO CROSS-MÓDULO: el
     * backend escribe en journal_entries vía PayslipJournalEntryService. Sin
     * emitir TOPIC_JOURNAL, la Contabilidad embebida en la ficha (suscrita a ese
     * topic) quedaba obsoleta hasta refrescar a mano (bug reportado por Benjamin).
     */
    private void refreshLaborAndJournal() {
        laborRefresh.run();
        com.benjagest.ui.support.RefreshBus.emit(
                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL);
    }

    /** NOM-10 — Host de ContractsScreen: refresca el módulo Laboral tras guardar contrato. */
    @Override public void refreshLabor() { laborRefresh.run(); }

    /** NOM-10 — Instancia de la pantalla de Contratos (wizard + editor + docs). */
    private com.benjagest.ui.screens.ContractsScreen contractsScreen() {
        return new com.benjagest.ui.screens.ContractsScreen(laborApiClient, altaApiClient, this::t, this, this);
    }

    private void showLaborModule() { showLaborModule(java.time.LocalDate.now().getYear()); }

    private void showLaborModule(int payrollYear) {
        // Al entrar al módulo standalone, el refresco vuelve a ser standalone.
        laborRefresh = this::loadLaborModule;
        payslipsYear = payrollYear;
        loadLaborModule();
    }

    private void loadLaborModule() {
        Task<LaborBundle> task = new Task<>() {
            @Override
            protected LaborBundle call() throws Exception {
                var employees = laborApiClient.listEmployees(true);
                var contracts = laborApiClient.listContracts(null);
                int year = payslipsYear;
                var payslips = laborApiClient.listPayslips(year, null, null);
                java.util.List<com.benjagest.ui.model.TimeClockEventTypeEntry> evTypes;
                try {
                    evTypes = laborApiClient.listTimeClockEventTypes(true);
                } catch (Exception ex) {
                    // Si el modulo timeclock no esta activo o el endpoint
                    // falla, dejamos lista vacia y la UI cae al hardcode.
                    evTypes = java.util.List.of();
                }
                return new LaborBundle(employees, contracts, payslips, evTypes, year);
            }
        };
        task.setOnSucceeded(ev -> setCenterAnimated(scroll(laborView(task.getValue()))));
        task.setOnFailed(ev -> setCenterAnimated(scroll(errorPanel(t("labor.load_failed")))));
        start(task, "labor-load");
    }

    private record LaborBundle(
            java.util.List<com.benjagest.ui.model.EmployeeEntry> employees,
            java.util.List<com.benjagest.ui.model.ContractEntry> contracts,
            java.util.List<com.benjagest.ui.model.PayslipEntry> payslips,
            java.util.List<com.benjagest.ui.model.TimeClockEventTypeEntry> eventTypes,
            int currentYear) {}

    private VBox laborView(LaborBundle bundle) {
        VBox content = content();
        Label title = new Label(t("labor.title"));
        title.getStyleClass().add("module-detail-title");
        Label subtitle = new Label(t("labor.subtitle"));
        subtitle.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, subtitle);
        StackPane moduleIcon = iconBubble("fas-users", "module-title-icon");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        HBox header = new HBox(16, titleBox, moduleIcon, spacer);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        // CTR-6 — banner de alertas activas: prueba próxima, fin de contrato
        // y cumpleaños del día. Si no hay alertas se oculta.
        Node alertsBanner = buildContractAlertsBanner();

        TabPane tabs = new TabPane();
        tabs.getStyleClass().add("settings-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        Tab empTab = new Tab(t("labor.tab.employees"), buildEmployeesTab(bundle.employees()));
        empTab.setGraphic(icon("fas-user"));
        Tab contractsTab = new Tab(t("labor.tab.contracts"), buildContractsGlobalTab(bundle));
        contractsTab.setGraphic(icon("fas-file-contract"));
        Tab clockTab = new Tab(t("labor.tab.timeclock"), buildTimeClockTab(bundle.employees(), bundle.eventTypes()));
        clockTab.setGraphic(icon("fas-clock"));
        Tab auditTab = new Tab(t("labor.tab.audit"), buildTimeClockAuditTab(bundle.employees()));
        auditTab.setGraphic(icon("fas-shield-alt"));
        Tab payslipsTab = new Tab(t("labor.tab.payslips"), buildPayslipsTab(bundle));
        payslipsTab.setGraphic(icon("fas-file-invoice-dollar"));
        // CTR-3 — Plantillas y anexos custom (gestión OWNER).
        Tab templatesTab = new Tab(t("labor.tab.templates"), buildContractTemplatesTab());
        templatesTab.setGraphic(icon("fas-clone"));
        Tab clausesTab = new Tab(t("labor.tab.clauses"), buildCustomClausesTab());
        clausesTab.setGraphic(icon("fas-paragraph"));
        Tab cfgTab = new Tab(t("labor.tab.cfg_timeclock"), buildEventTypeConfigTab(bundle.eventTypes()));
        cfgTab.setGraphic(icon("fas-cog"));
        // L3-4 — Calendario laboral (festivos nacionales + autonómicos
        // + locales). Carga lazy en buildWorkCalendarTab para no penalizar
        // la apertura de Labor en empresas sin calendario configurado.
        Tab calendarTab = new Tab(t("labor.tab.work_calendar"), buildWorkCalendarTab());
        calendarTab.setGraphic(icon("fas-calendar-day"));
        // Bajas (IT) — backend cerrado 2026-06-09, UI pendiente.
        Tab leavesTab = new Tab(t("labor.tab.medical_leaves"),
                buildMedicalLeavesTab(bundle.employees()));
        leavesTab.setGraphic(icon("fas-user-injured"));
        // Vacaciones (CV-VAC) — registro de días disfrutados por empleado.
        Tab vacationsTab = new Tab(t("labor.tab.vacations"),
                buildVacationsTab(bundle.employees()));
        vacationsTab.setGraphic(icon("fas-umbrella-beach"));
        // MEMP-4 — Solicitudes de ausencia pedidas por el empleado (PWA): aprobar/rechazar.
        Tab leaveReqTab = new Tab(t("labor.tab.leave_requests"),
                buildLeaveRequestsTab(bundle.employees()));
        leaveReqTab.setGraphic(icon("fas-inbox"));
        // Cotizaciones SS (TC1/RED) — backend cerrado 2026-06-09, UI
        // pendiente. Solo lectura por ahora — las cuotas se calculan
        // desde las nóminas; el editor manual queda para futuro.
        Tab ssTab = new Tab(t("labor.tab.ss_contributions"),
                buildSsContributionsTab(bundle.employees()));
        ssTab.setGraphic(icon("fas-percent"));
        // Reporte de coste de empresa por empleado (bloque NOM).
        Tab costTab = new Tab(t("labor.tab.employer_cost"), buildEmployerCostTab());
        costTab.setGraphic(icon("fas-coins"));
        // Tipos de cotización SS por año (PARAM-YEAR).
        Tab ratesTab = new Tab(t("labor.tab.ss_rates"), buildSsRatesTab());
        ratesTab.setGraphic(icon("fas-table"));
        // Bases de cotización por GRUPO (1-11) y año (V121, no-code).
        Tab groupBasesTab = new Tab(t("labor.tab.ss_group_bases"), buildSsGroupBasesTab());
        groupBasesTab.setGraphic(icon("fas-layer-group"));
        // Parámetros IRPF por año (escala).
        Tab irpfParamsTab = new Tab(t("labor.tab.irpf_params"), buildIrpfParamsTab());
        irpfParamsTab.setGraphic(icon("fas-percent"));
        // N3(b) — Topes de indemnización por despido y año (V127, no-code).
        Tab severanceTab = new Tab(t("labor.tab.severance"), buildSeveranceParamsTab());
        severanceTab.setGraphic(icon("fas-hand-holding-usd"));
        // RETA-0/RETA-3 — Tramos y Revisión viven ahora en la pestaña "Autónomos
        // (RETA)" de la ficha (consolidado 2026-06-15), NO aquí en Laboral.
        // PORT-2 (2026-06-10 tarde) — Partes/Jornadas como sub-pestaña
        // de Labor (no como módulo de raíz, decisión Benjamin). Lee de
        // /api/work-logs. Cuando llegue la versión tablet/móvil del
        // empleado, esta pestaña visualiza lo que reporta.
        Tab shiftsTab = new Tab(t("labor.tab.shifts"),
                buildShiftsTab(bundle.employees()));
        shiftsTab.setGraphic(icon("fas-business-time"));
        // Centros de trabajo (port CONTENDO centros_trabajo_180, V89).
        Tab centersTab = new Tab(t("labor.tab.work_centers"), buildWorkCentersTab());
        centersTab.setGraphic(icon("fas-map-marker-alt"));
        // FM — Kioscos/PDA de fichaje (alta + QR de activación + empleados).
        Tab kioskTab = new Tab(t("labor.tab.kiosk"), buildKioskDevicesTab(bundle.employees()));
        kioskTab.setGraphic(icon("fas-tablet-alt"));
        // JOR-2 — Planificacion de jornada (plantillas de horario).
        Tab scheduleTab = new Tab(t("labor.tab.schedule"), buildScheduleTemplatesTab(bundle.employees()));
        scheduleTab.setGraphic(icon("fas-calendar-week"));

        // RR.HH.-CAT (2026-06-17) — Los 19 sub-tabs se agrupan en 5 categorías
        // (pestañas anidadas) para no tener una fila ilegible: operativa diaria
        // separada de las tablas de parámetros legales (set-and-forget).
        TabPane personalPane = laborSubPane(empTab, contractsTab, templatesTab, clausesTab);
        TabPane payrollPane = laborSubPane(payslipsTab, costTab, ssTab);
        // Calendario laboral PRIMERO en "Tiempo": es lo que se configura antes de
        // fichar (define festivos/jornada) y Benjamin no lo encontraba enterrado.
        TabPane timePane = laborSubPane(calendarTab, clockTab, auditTab, shiftsTab, scheduleTab, centersTab, kioskTab, cfgTab);
        TabPane absencePane = laborSubPane(leaveReqTab, leavesTab, vacationsTab);
        TabPane paramsPane = laborSubPane(ratesTab, groupBasesTab, irpfParamsTab, severanceTab);
        final TabPane[] panes = {personalPane, payrollPane, timePane, absencePane, paramsPane};

        tabs.getTabs().addAll(
                laborCategoryTab("labor.cat.personal", "fas-users", personalPane),
                laborCategoryTab("labor.cat.payroll", "fas-file-invoice-dollar", payrollPane),
                laborCategoryTab("labor.cat.time", "fas-clock", timePane),
                laborCategoryTab("labor.cat.absences", "fas-user-injured", absencePane),
                laborCategoryTab("labor.cat.params", "fas-sliders-h", paramsPane));
        VBox.setVgrow(tabs, Priority.ALWAYS);

        // Restaurar categoría + sub-pestaña activas (no perder contexto al
        // recargar tras una acción). laborCatIndex/laborSubIndex se recuerdan.
        if (laborCatIndex < 0 || laborCatIndex >= panes.length) laborCatIndex = 0;
        tabs.getSelectionModel().select(laborCatIndex);
        TabPane activePane = panes[laborCatIndex];
        if (laborSubIndex >= 0 && laborSubIndex < activePane.getTabs().size()) {
            activePane.getSelectionModel().select(laborSubIndex);
        }
        tabs.getSelectionModel().selectedIndexProperty().addListener((o, ov, nv) -> {
            laborCatIndex = nv.intValue();
            laborSubIndex = (laborCatIndex >= 0 && laborCatIndex < panes.length)
                    ? panes[laborCatIndex].getSelectionModel().getSelectedIndex() : 0;
        });
        for (TabPane p : panes) {
            p.getSelectionModel().selectedIndexProperty().addListener((o, ov, nv) -> {
                if (laborCatIndex >= 0 && laborCatIndex < panes.length && panes[laborCatIndex] == p) {
                    laborSubIndex = nv.intValue();
                }
            });
        }

        content.getChildren().addAll(header, alertsBanner, tabs);
        return content;
    }

    /**
     * CTR-6 — Banner colapsable con las alertas pendientes del tenant
     * (prueba próxima, contratos a 30/60d, cumpleaños). El asesor puede
     * descartar cada una. Se carga en hilo de fondo; si falla, el banner
     * queda vacío (no rompe el módulo).
     */
    private Node buildContractAlertsBanner() {
        VBox box = new VBox(6);
        box.setPadding(new Insets(6, 0, 6, 0));
        box.setManaged(false);
        box.setVisible(false);

        Task<java.util.List<com.benjagest.ui.model.ContractAlert>> task = new Task<>() {
            @Override protected java.util.List<com.benjagest.ui.model.ContractAlert> call() throws Exception {
                return altaApiClient.listContractAlerts();
            }
        };
        task.setOnSucceeded(ev -> {
            var alerts = task.getValue();
            if (alerts == null || alerts.isEmpty()) return;
            Label hdr = new Label(t("labor.alerts.title") + " (" + alerts.size() + ")");
            hdr.getStyleClass().add("settings-section-title");
            box.getChildren().add(hdr);
            for (var alert : alerts) {
                box.getChildren().add(renderAlertRow(alert, box));
            }
            box.setManaged(true);
            box.setVisible(true);
        });
        // No mostrar error si falla — banner opcional.
        start(task, "contract-alerts");
        return box;
    }

    private Node renderAlertRow(com.benjagest.ui.model.ContractAlert a, VBox container) {
        HBox row = new HBox(8);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setPadding(new Insets(6, 8, 6, 8));
        String style = switch (a.severity() == null ? "INFO" : a.severity()) {
            case "CRITICAL" -> "-fx-background-color: #fff1f0; -fx-border-color: #ffa39e; -fx-border-radius: 6; -fx-background-radius: 6;";
            case "WARNING" -> "-fx-background-color: #fffbe6; -fx-border-color: #ffe58f; -fx-border-radius: 6; -fx-background-radius: 6;";
            default -> "-fx-background-color: #f0f7ff; -fx-border-color: #91d5ff; -fx-border-radius: 6; -fx-background-radius: 6;";
        };
        row.setStyle(style);

        Label icon = new Label("BIRTHDAY".equals(a.kind()) ? "🎂"
                : "PROBATION_ENDING".equals(a.kind()) ? "⏳"
                : "⚠");
        Label title = new Label(a.title());
        title.getStyleClass().add("settings-section-title");
        Label sub = new Label(a.message() + (a.firesAt() == null ? "" : " — " + a.firesAt()));
        sub.setWrapText(true);
        VBox text = new VBox(2, title, sub);
        HBox.setHgrow(text, Priority.ALWAYS);

        Button dismiss = new Button(t("labor.alerts.dismiss"));
        dismiss.setOnAction(ev -> {
            Task<Void> t = new Task<>() {
                @Override protected Void call() throws Exception {
                    altaApiClient.dismissContractAlert(a.id());
                    return null;
                }
            };
            t.setOnSucceeded(e2 -> container.getChildren().remove(row));
            start(t, "alert-dismiss");
        });

        row.getChildren().addAll(icon, text, dismiss);
        return row;
    }

    // ===================================================================
    //  CTR-3 — Sub-tab "Plantillas" del módulo Laboral
    // ===================================================================

    /**
     * Listado simple de plantillas de contrato del tenant. El OWNER
     * crea/edita/elimina; al lanzar un nuevo contrato desde el wizard
     * puede "Cargar plantilla" para pre-rellenar el state.
     */
    /** NOM-9 — Instancia de la pantalla de Plantillas de contrato + Cláusulas. */
    private com.benjagest.ui.screens.ContractTemplatesScreen contractTemplatesScreen() {
        return new com.benjagest.ui.screens.ContractTemplatesScreen(altaApiClient, this::t, this);
    }

    private Node buildContractTemplatesTab() {
        return contractTemplatesScreen().buildContractTemplatesTab();
    }

    // ===================================================================
    //  CTR-7 — Sub-tab "Cláusulas custom" del módulo Laboral
    // ===================================================================

    /**
     * Listado de cláusulas/anexos custom de la asesoría. Las built-in
     * salen pero marcadas y no son editables. Cuando llamamos al
     * endpoint /clauses, el backend ya filtra built-in + custom del
     * tenant; aquí solo distinguimos visualmente.
     */
    private Node buildCustomClausesTab() {
        return contractTemplatesScreen().buildCustomClausesTab();
    }

    // ----- Sub-tab Empleados -----

    /** NOM-11 - Instancia de la pantalla de Empleados (ficha + finiquito + suspensiones/atrasos + cese). */
    private com.benjagest.ui.screens.EmployeesScreen employeesScreen() {
        return new com.benjagest.ui.screens.EmployeesScreen(
                laborApiClient, altaApiClient, this::t, this,
                () -> laborRefresh.run(), this::refreshLaborAndJournal,
                e -> contractsScreen().showEmployeeContracts(e));
    }

    private Node buildEmployeesTab(java.util.List<com.benjagest.ui.model.EmployeeEntry> employees) {
        return employeesScreen().buildEmployeesTab(employees);
    }

    // ----- Sub-tab Contratos globales -----

    private Node buildContractsGlobalTab(LaborBundle bundle) {
        return contractsScreen().buildContractsGlobalTab(bundle.employees(), bundle.contracts());
    }

    // ----- Sub-tab Fichajes (embebido, con lookup employee↔user) -----

    private Node buildTimeClockTab(java.util.List<com.benjagest.ui.model.EmployeeEntry> allEmployees,
                                    java.util.List<com.benjagest.ui.model.TimeClockEventTypeEntry> eventTypes) {
        // ComboBox de empleados (para admin: poder fichar otros). Por
        // defecto preselecciona el resuelto del usuario actual.
        ComboBox<com.benjagest.ui.model.EmployeeEntry> empCombo = new ComboBox<>();
        empCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(com.benjagest.ui.model.EmployeeEntry e) {
                return e == null ? "" : e.fullName()
                        + (e.taxIdentifier() == null || e.taxIdentifier().isBlank() ? ""
                            : " · " + e.taxIdentifier());
            }
            @Override public com.benjagest.ui.model.EmployeeEntry fromString(String s) { return null; }
        });
        empCombo.getItems().addAll(allEmployees.stream().filter(com.benjagest.ui.model.EmployeeEntry::active).toList());

        Label hint = new Label(t("timeclock.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        // Botones DINAMICOS segun los tipos activos configurados por la
        // empresa (TC-CFG). Si la lista esta vacia, fallback a IN/OUT/
        // BREAK_START/BREAK_END.
        java.util.List<com.benjagest.ui.model.TimeClockEventTypeEntry> activeTypes = eventTypes.stream()
                .filter(com.benjagest.ui.model.TimeClockEventTypeEntry::active)
                .sorted(java.util.Comparator.comparingInt(com.benjagest.ui.model.TimeClockEventTypeEntry::displayOrder))
                .toList();
        if (activeTypes.isEmpty()) {
            // Fallback: tipos hardcoded para no dejar al usuario sin botones
            activeTypes = java.util.List.of(
                    new com.benjagest.ui.model.TimeClockEventTypeEntry(null, "IN", "Entrada", "Clock in", "fas-sign-in-alt", 1, true, false, true),
                    new com.benjagest.ui.model.TimeClockEventTypeEntry(null, "OUT", "Salida", "Clock out", "fas-sign-out-alt", 2, false, false, true),
                    new com.benjagest.ui.model.TimeClockEventTypeEntry(null, "BREAK_START", "Inicio pausa", "Break start", "fas-coffee", 3, false, true, true),
                    new com.benjagest.ui.model.TimeClockEventTypeEntry(null, "BREAK_END", "Fin pausa", "Break end", "fas-utensils", 4, true, true, true)
            );
        }

        TableView<com.benjagest.ui.model.TimeClockEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("timeclock.placeholder.empty")));
        TableColumn<com.benjagest.ui.model.TimeClockEntry, String> colWhen =
                new TableColumn<>(t("timeclock.col.when"));
        colWhen.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().eventTimeIso()));
        colWhen.setPrefWidth(180);
        colWhen.setComparator(ISO_DATE_COMPARATOR);
        TableColumn<com.benjagest.ui.model.TimeClockEntry, String> colType =
                new TableColumn<>(t("timeclock.col.type"));
        colType.setCellValueFactory(c -> new SimpleStringProperty(localizedPunchType(c.getValue().eventType())));
        colType.setPrefWidth(140);
        TableColumn<com.benjagest.ui.model.TimeClockEntry, String> colOrigin =
                new TableColumn<>(t("timeclock.col.origin"));
        colOrigin.setCellValueFactory(c -> new SimpleStringProperty(localizedEnum("timeclock_origin", c.getValue().origin())));
        colOrigin.setPrefWidth(100);
        TableColumn<com.benjagest.ui.model.TimeClockEntry, String> colStatus =
                new TableColumn<>(t("timeclock.col.status"));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(localizedEnum("timeclock_status", c.getValue().status())));
        colStatus.setPrefWidth(110);
        table.getColumns().addAll(java.util.List.of(colWhen, colType, colOrigin, colStatus));
        timeClockTable = table;

        Runnable reload = () -> {
            var sel = empCombo.getValue();
            if (sel == null) {
                table.getItems().clear();
                return;
            }
            reloadTimeClock(sel.id());
        };

        java.util.function.Consumer<String> doPunch = (eventType) -> {
            var sel = empCombo.getValue();
            if (sel == null) {
                showError(t("timeclock.error.no_employee.title"),
                        t("timeclock.error.no_employee.body"));
                return;
            }
            punch(sel.id(), eventType);
            // refresh tras un pequeño delay para que aparezca el nuevo
            Task<Void> delayed = new Task<>() {
                @Override protected Void call() throws Exception { Thread.sleep(500); return null; }
            };
            delayed.setOnSucceeded(ev -> reload.run());
            start(delayed, "tc-reload-after-punch");
        };

        // (los onAction de los botones dinamicos se enganchan abajo)

        Button refresh = new Button(t("timeclock.action.refresh"));
        refresh.setGraphic(icon("fas-sync"));
        refresh.setOnAction(ev -> reload.run());

        empCombo.setOnAction(ev -> reload.run());

        // Resolver el empleado del usuario actual (lookup automático)
        Task<String> resolveTask = new Task<>() {
            @Override
            protected String call() throws Exception {
                return laborApiClient.resolveEmployeeIdForCurrentUser(AuthSession.get().userId());
            }
        };
        resolveTask.setOnSucceeded(ev -> {
            String resolved = resolveTask.getValue();
            if (resolved != null) {
                for (var e : empCombo.getItems()) {
                    if (resolved.equals(e.id())) { empCombo.setValue(e); break; }
                }
            }
            if (empCombo.getValue() == null && !empCombo.getItems().isEmpty()) {
                empCombo.setValue(empCombo.getItems().get(0));
            }
        });
        start(resolveTask, "tc-resolve-employee");

        HBox punchRow = new HBox(12);
        punchRow.setAlignment(Pos.CENTER_LEFT);
        for (var type : activeTypes) {
            Button b = new Button(language == Language.ES ? type.labelEs() : type.labelEn());
            if (type.icon() != null && !type.icon().isBlank()) {
                b.setGraphic(icon(type.icon()));
            }
            // Resaltado para los tipos que abren tiempo de trabajo (IN, fin
            // pausa) — visualmente diferencia los "verdes" de los demas.
            if (type.isWorkTime()) {
                b.getStyleClass().add("invoice-validate-action");
            }
            b.setMinHeight(48); b.setMinWidth(140);
            final String code = type.code();
            b.setOnAction(ev -> doPunch.accept(code));
            punchRow.getChildren().add(b);
        }
        HBox empRow = new HBox(8, new Label(t("timeclock.employee.label")), empCombo, refresh);
        empRow.setAlignment(Pos.CENTER_LEFT);

        VBox body = new VBox(12, hint, empRow, punchRow, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        body.setPadding(new Insets(12));
        return screenScroll(body);
    }

    // ----- Sub-tab Nominas -----


    /** NOM-7 — Instancia de la pantalla de Nómina. */
    private com.benjagest.ui.screens.PayslipsScreen payslipsScreen() {
        return new com.benjagest.ui.screens.PayslipsScreen(laborApiClient, this::t, this,
                this::refreshLaborAndJournal, () -> laborRefresh.run());
    }

    private Node buildPayslipsTab(LaborBundle bundle) {
        return payslipsScreen().buildPayslipsTab(new com.benjagest.ui.screens.PayslipsScreen.PayrollData(
                bundle.employees(), bundle.contracts(), bundle.payslips(), bundle.currentYear(),
                y -> payslipsYear = y));
    }

    /** StringConverter que traduce un código de enum con prefijo i18n ({@code prefix.CODE}). */
    private javafx.util.StringConverter<String> localizedConverter(String prefix) {
        return new javafx.util.StringConverter<>() {
            @Override public String toString(String code) {
                return code == null ? "" : t(prefix + "." + code);
            }
            @Override public String fromString(String s) { return s; }
        };
    }


    private void showInfo(String title, String body) {
        com.benjagest.ui.support.Dialogs.info(title, body);
    }

    // ----- Sub-tab Auditoría fichajes (TC-AUDIT) -----

    /** NOM-5 — Instancia de la pantalla de Fichajes admin (auditoría + config tipos). */
    private com.benjagest.ui.screens.TimeClockAdminScreen timeClockAdminScreen() {
        return new com.benjagest.ui.screens.TimeClockAdminScreen(
                laborApiClient, language, this::t, this, () -> laborRefresh.run());
    }

    private Node buildTimeClockAuditTab(java.util.List<com.benjagest.ui.model.EmployeeEntry> allEmployees) {
        return timeClockAdminScreen().buildTimeClockAuditTab(allEmployees);
    }

    // ----- MEMP-4: sub-tab Solicitudes de ausencia (aprobar/rechazar) -----

    /** NOM-4 — Instancia de la pantalla de Ausencias (solicitudes + bajas IT + vacaciones). */
    private com.benjagest.ui.screens.AbsencesScreen absencesScreen() {
        return new com.benjagest.ui.screens.AbsencesScreen(laborApiClient, altaApiClient, this::t, this);
    }

    private Node buildLeaveRequestsTab(java.util.List<com.benjagest.ui.model.EmployeeEntry> allEmployees) {
        return absencesScreen().buildLeaveRequestsTab(allEmployees);
    }

    // ----- Sub-tab Config Fichajes (TC-CFG) -----

    private Node buildEventTypeConfigTab(java.util.List<com.benjagest.ui.model.TimeClockEventTypeEntry> types) {
        return timeClockAdminScreen().buildEventTypeConfigTab(types);
    }

    /**
     * Abre el visor PDF INTERNO (PDFBox) en una ventana con barra superior
     * de acciones: Guardar como…, Imprimir, Cerrar. No requiere visor del
     * SO. Si el visor falla por algún motivo, cae al diálogo de ruta.
     */
    @Override
    public void showInternalPdfViewer(byte[] bytes, java.nio.file.Path tempPath) {
        try {
            com.benjagest.ui.support.PdfViewer viewer = new com.benjagest.ui.support.PdfViewer();
            viewer.loadFromBytes(bytes);

            Stage st = new Stage();
            st.setTitle(t("labor.contract.viewer.title") + " — " + tempPath.getFileName());

            // Toolbar con acciones útiles
            Button saveBtn = new Button(t("labor.contract.viewer.save_as"));
            saveBtn.setGraphic(icon("fas-download"));
            saveBtn.setOnAction(ev -> savePdfAs(bytes, tempPath, st));

            Button printBtn = new Button(t("labor.contract.viewer.print"));
            printBtn.setGraphic(icon("fas-print"));
            printBtn.setOnAction(ev -> printPdf(bytes));

            Button closeBtn = new Button(t("labor.contract.viewer.close"));
            closeBtn.setGraphic(icon("fas-times"));
            closeBtn.setOnAction(ev -> st.close());

            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox toolbar = new HBox(8, saveBtn, printBtn, spacer, closeBtn);
            toolbar.setPadding(new Insets(8));
            toolbar.setAlignment(Pos.CENTER_LEFT);
            toolbar.getStyleClass().add("settings-section");

            VBox container = new VBox(toolbar, viewer);
            VBox.setVgrow(viewer, Priority.ALWAYS);
            Scene sc = new Scene(container, 950, 760);
            try {
                sc.getStylesheets().add(
                        getClass().getResource("/styles/app.css").toExternalForm());
            } catch (Exception ignore) {}
            st.setScene(sc);
            st.show();
        } catch (Exception e) {
            // Fallback final: mostrar la ruta para que abra a mano.
            showXmlSavedDialog(tempPath);
        }
    }

    /** "Guardar como…" — FileChooser estándar JavaFX, copia los bytes al destino. */
    private void savePdfAs(byte[] bytes, java.nio.file.Path suggestedName, Stage parent) {
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle(t("labor.contract.viewer.save_as"));
        fc.setInitialFileName(suggestedName == null ? "contrato.pdf"
                : suggestedName.getFileName().toString());
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("PDF", "*.pdf"));
        java.io.File dest = fc.showSaveDialog(parent);
        if (dest == null) return;
        Task<Void> task = new Task<>() {
            @Override protected Void call() throws Exception {
                java.nio.file.Files.write(dest.toPath(), bytes);
                return null;
            }
        };
        task.setOnSucceeded(ev -> showInfo(t("labor.contract.viewer.save_as"), dest.getAbsolutePath()));
        task.setOnFailed(ev -> showError(t("labor.contract.docs.fail.title"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "pdf-save-as");
    }

    /**
     * Imprime el PDF directamente usando PDFBox PDFPrintable. Si el sistema
     * no tiene impresoras instaladas (ej. servidor headless), muestra error
     * legible en lugar de stack trace.
     */
    private void printPdf(byte[] bytes) {
        Task<Boolean> task = new Task<>() {
            @Override protected Boolean call() throws Exception {
                try (org.apache.pdfbox.pdmodel.PDDocument doc =
                             org.apache.pdfbox.Loader.loadPDF(bytes)) {
                    java.awt.print.PrinterJob job = java.awt.print.PrinterJob.getPrinterJob();
                    job.setPageable(new org.apache.pdfbox.printing.PDFPageable(doc));
                    if (!job.printDialog()) return false;
                    job.print();
                    return true;
                }
            }
        };
        task.setOnSucceeded(ev -> {
            if (Boolean.TRUE.equals(task.getValue())) {
                showInfo(t("labor.contract.viewer.print"), t("labor.contract.viewer.printed"));
            }
        });
        task.setOnFailed(ev -> showError(t("labor.contract.viewer.print_fail"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "pdf-print");
    }

    /** Dialogo de "archivo guardado en…" con botón copiar al portapapeles. */
    @Override public void showXmlSavedDialog(java.nio.file.Path path) {
        Alert a = new Alert(Alert.AlertType.INFORMATION);
        a.setTitle(t("labor.contract.docs.downloaded"));
        a.setHeaderText(t("labor.contract.viewer.xml_saved"));
        a.setContentText(path.toString());
        ButtonType copy = new ButtonType(t("labor.contract.viewer.copy_path"));
        a.getButtonTypes().add(copy);
        a.showAndWait().ifPresent(bt -> {
            if (bt == copy) {
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(
                        java.util.Map.of(javafx.scene.input.DataFormat.PLAIN_TEXT, path.toString()));
                showInfo(t("labor.contract.viewer.path_copied"), path.toString());
            }
        });
    }

    // ===================================================================
    //  L2 — Modulo RETA: perfiles + cambios de base
    // ===================================================================


    private void showRetaModule() {
        // Vista consolidada (Perfiles · Tramos · Revisión), igual que en la ficha.
        setCenterAnimated(buildClientRetaTab());
    }

    // ====================================================================
    //  AVISOS — Centro de "Tareas pendientes"
    // ====================================================================

    private boolean pendingPortfolioMode = false;

    /** Panel de tareas pendientes. En la asesoría (cockpit propio) ofrece toggle
     *  "Esta empresa / Cartera"; en empresario o dentro de un cliente, su empresa. */
    private void showPendingTasksPanel() {
        recordNav(this::showPendingTasksPanel);
        currentModule = "pending-tasks";
        select("pending-tasks");
        boolean advisoryCockpit = appMode == AppMode.ADVISORY
                && !com.benjagest.ui.service.AuthSession.get().isActingForClient();
        // Por defecto: cartera para la asesoría, empresa para el resto.
        pendingPortfolioMode = advisoryCockpit;
        renderPendingTasks(advisoryCockpit);
    }

    private void renderPendingTasks(boolean advisoryCockpit) {
        VBox content = content();
        Label title = new Label(t("pending.title"));
        title.getStyleClass().add("module-detail-title");
        // El subtítulo indica DE QUIÉN son las tareas mostradas (Benjamin
        // 2026-06-16): entrando desde el sidebar uno puede confundir las
        // tareas de la asesoría con las del cliente que estaba viendo.
        Label subtitle = new Label(pendingScopeText());
        subtitle.setId("pending-scope-label");
        subtitle.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, subtitle);
        StackPane moduleIcon = iconBubble("fas-clipboard-list", "module-title-icon");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(16, titleBox, moduleIcon, spacer);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        if (advisoryCockpit) {
            javafx.scene.control.ToggleGroup tg = new javafx.scene.control.ToggleGroup();
            javafx.scene.control.ToggleButton own = new javafx.scene.control.ToggleButton(t("pending.scope.company"));
            javafx.scene.control.ToggleButton port = new javafx.scene.control.ToggleButton(t("pending.scope.portfolio"));
            own.setToggleGroup(tg); port.setToggleGroup(tg);
            (pendingPortfolioMode ? port : own).setSelected(true);
            own.setOnAction(e -> { pendingPortfolioMode = false; loadPendingInto(content); });
            port.setOnAction(e -> { pendingPortfolioMode = true; loadPendingInto(content); });
            HBox seg = new HBox(0, own, port);
            seg.setAlignment(Pos.CENTER_LEFT);
            header.getChildren().add(seg);
        }

        VBox listBox = new VBox(8);
        listBox.setId("pending-list");
        Label loading = new Label(t("panorama.loading"));
        loading.getStyleClass().add("settings-hint");
        listBox.getChildren().add(loading);

        content.getChildren().addAll(header, listBox);
        setCenterAnimated(scroll(content));
        loadPendingInto(content);
    }

    /** Texto "de quién son" las tareas que se están mostrando. */
    private String pendingScopeText() {
        if (pendingPortfolioMode) return t("pending.scope.portfolio.label");
        var s = com.benjagest.ui.service.AuthSession.get();
        String name = s.isActingForClient() && actingClientName != null && !actingClientName.isBlank()
                ? actingClientName : session.companyName();
        return t("pending.scope.company.label") + " " + (name == null ? "" : name);
    }

    private void loadPendingInto(VBox content) {
        VBox listBox = (VBox) content.lookup("#pending-list");
        if (listBox == null) return;
        Label scope = (Label) content.lookup("#pending-scope-label");
        if (scope != null) scope.setText(pendingScopeText());
        boolean portfolio = pendingPortfolioMode;
        if (portfolio) {
            loadPendingDetailedInto(listBox);
            return;
        }
        Task<java.util.List<com.benjagest.ui.model.PendingTaskBucket>> task = new Task<>() {
            @Override protected java.util.List<com.benjagest.ui.model.PendingTaskBucket> call() throws Exception {
                return laborApiClient.pendingTasks(portfolio);
            }
        };
        task.setOnSucceeded(ev -> {
            var buckets = task.getValue().stream()
                    .filter(b -> bucketVisible(b.type())).toList();
            listBox.getChildren().clear();
            if (buckets.isEmpty()) {
                Label ok = new Label(t("pending.empty"));
                ok.getStyleClass().add("settings-hint");
                listBox.getChildren().add(ok);
                return;
            }
            for (var b : buckets) listBox.getChildren().add(pendingTaskCard(b, portfolio));
        });
        task.setOnFailed(ev -> {
            listBox.getChildren().clear();
            listBox.getChildren().add(errorPanel(t("pending.failed")));
        });
        start(task, "pending-tasks-load");
    }

    /**
     * Vista cartera DESGLOSADA por cliente: cada aviso dice de QUÉ empresa es y
     * lleva botón "Abrir" que entra directo a ese cliente (antes había que ir
     * cliente por cliente adivinando). Carga avisos + lista de clientes para
     * resolver el {@link com.benjagest.ui.model.ManagedClientEntry} al navegar.
     */
    private void loadPendingDetailedInto(VBox listBox) {
        Task<Object[]> task = new Task<>() {
            @Override protected Object[] call() throws Exception {
                var buckets = laborApiClient.pendingTasksDetailed();
                var clients = altaApiClient.listManagedClients();
                return new Object[]{buckets, clients};
            }
        };
        task.setOnSucceeded(ev -> {
            @SuppressWarnings("unchecked")
            var buckets = (java.util.List<com.benjagest.ui.model.PendingCompanyBucket>) task.getValue()[0];
            @SuppressWarnings("unchecked")
            var clients = (java.util.List<com.benjagest.ui.model.ManagedClientEntry>) task.getValue()[1];
            java.util.Map<String, com.benjagest.ui.model.ManagedClientEntry> byId = new java.util.HashMap<>();
            for (var c : clients) byId.put(c.id(), c);
            var visible = buckets.stream().filter(b -> bucketVisible(b.type())).toList();
            listBox.getChildren().clear();
            if (visible.isEmpty()) {
                Label ok = new Label(t("pending.empty"));
                ok.getStyleClass().add("settings-hint");
                listBox.getChildren().add(ok);
                return;
            }
            for (var b : visible) listBox.getChildren().add(pendingCompanyCard(b, byId));
        });
        task.setOnFailed(ev -> {
            listBox.getChildren().clear();
            listBox.getChildren().add(errorPanel(t("pending.failed")));
        });
        start(task, "pending-tasks-detailed");
    }

    /** Tarjeta de aviso de cartera: empresa + tipo + nº + botón "Abrir" que entra al cliente. */
    private Node pendingCompanyCard(com.benjagest.ui.model.PendingCompanyBucket b,
                                    java.util.Map<String, com.benjagest.ui.model.ManagedClientEntry> byId) {
        String color = switch (b.severity() == null ? "INFO" : b.severity()) {
            case "URGENT" -> "#e53935";
            case "WARNING" -> "#fb8c00";
            default -> "#90a4ae";
        };
        Label dot = new Label("●");
        dot.setStyle("-fx-text-fill: " + color + "; -fx-font-size: 14px;");
        Label count = new Label(String.valueOf(b.count()));
        count.setStyle("-fx-font-weight: bold; -fx-font-size: 16px; -fx-text-fill: #1e293b;");
        count.setMinWidth(40);
        Label client = new Label(b.companyName() == null ? "" : b.companyName());
        client.setStyle("-fx-font-weight: bold; -fx-text-fill: #1e293b;");
        Label label = new Label(t("pending.type." + b.type()));
        label.setStyle("-fx-text-fill: #475569;");
        VBox texts = new VBox(1, client, label);
        HBox.setHgrow(texts, Priority.ALWAYS);
        HBox row = new HBox(12, dot, count, texts);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setStyle("-fx-padding: 10 14; -fx-background-color: #ffffff; "
                + "-fx-background-radius: 8; -fx-border-color: #e0e0e0; -fx-border-radius: 8;");
        // Botón "Abrir": entra al cliente (o vuelve a Mi gestión si es la asesoría).
        Button go = new Button(t("pending.open_client"));
        go.getStyleClass().add("button-secondary");
        go.setOnAction(e -> {
            // Salto directo a la pestaña que resuelve el aviso dentro de la ficha.
            pendingClientBucketType = b.type();
            String ownId = com.benjagest.ui.service.AuthSession.get().activeCompanyId();
            var entry = byId.get(b.companyId());
            if (b.companyId() != null && b.companyId().equals(ownId)) {
                // La propia asesoría → abrir "Mi gestión" como FICHA (mismo estilo
                // que los clientes), no el módulo standalone. Antes abría la pantalla
                // de Contabilidad suelta, con estilo distinto (bug Benjamin 2026-06-25).
                goToMyCompany();
            } else if (entry != null) {
                boolean linked = "CLIENT".equalsIgnoreCase(entry.companyType());
                switchToClient(entry, linked);
            } else {
                // No debería ocurrir; por seguridad abrimos Mi gestión.
                goToMyCompany();
            }
        });
        row.getChildren().add(go);
        return row;
    }

    private Node pendingTaskCard(com.benjagest.ui.model.PendingTaskBucket b, boolean portfolio) {
        String color = switch (b.severity() == null ? "INFO" : b.severity()) {
            case "URGENT" -> "#e53935";
            case "WARNING" -> "#fb8c00";
            default -> "#90a4ae";
        };
        Label dot = new Label("●");
        dot.setStyle("-fx-text-fill: " + color + "; -fx-font-size: 14px;");
        Label count = new Label(String.valueOf(b.count()));
        count.setStyle("-fx-font-weight: bold; -fx-font-size: 16px; -fx-text-fill: #1e293b;");
        count.setMinWidth(40);
        Label label = new Label(t("pending.type." + b.type()));
        label.setWrapText(true);
        label.setStyle("-fx-text-fill: #1e293b;");
        HBox.setHgrow(label, Priority.ALWAYS);
        HBox row = new HBox(12, dot, count, label);
        row.setAlignment(Pos.CENTER_LEFT);
        row.setStyle("-fx-padding: 10 14; -fx-background-color: #ffffff; "
                + "-fx-background-radius: 8; -fx-border-color: #e0e0e0; -fx-border-radius: 8;");
        // Navegación (best-effort) solo en vista de empresa actual.
        if (!portfolio) {
            Runnable nav = pendingNav(b.type());
            if (nav != null) {
                Button go = new Button(t("pending.go"));
                go.getStyleClass().add("button-secondary");
                go.setOnAction(e -> nav.run());
                row.getChildren().add(go);
            }
        }
        return row;
    }

    private static boolean isFilingBucket(String type) {
        return "OVERDUE_FILINGS".equals(type) || "UPCOMING_FILINGS".equals(type);
    }

    /**
     * ¿Se muestra este tipo de aviso en el modo actual? El empresario NO lleva
     * contabilidad, así que NO ve "asientos por validar" (DRAFT_JOURNAL) — eso es
     * trabajo de la gestoría. La asesoría (cockpit o actuando como cliente) lo ve.
     * El resto de avisos se muestran siempre.
     */
    private boolean bucketVisible(String type) {
        // Los modelos de Hacienda tampoco: no tiene el módulo (2026-06-26).
        if (("DRAFT_JOURNAL".equals(type) || isFilingBucket(type))
                && appMode != AppMode.ADVISORY) return false;
        return true;
    }

    /**
     * Mapea el tipo de aviso a la(s) pestaña(s) de la ficha del cliente donde se
     * resuelve, en orden de preferencia (la primera que exista se selecciona).
     * Usado por el salto directo desde un aviso de cartera (REFLEJO/avisos).
     */
    private java.util.List<String> clientTabKeysFor(String bucketType) {
        return switch (bucketType == null ? "" : bucketType) {
            case "DRAFT_JOURNAL", "UNRECONCILED_BANK" ->
                    java.util.List.of("advisory.client.tab.accounting");
            case "DRAFT_PURCHASES", "SUPPLIERS_NO_NIF" ->
                    java.util.List.of("advisory.client.tab.purchases",
                            "advisory.client.tab.sales_and_expenses");
            case "DRAFT_SALES", "OVERDUE_INVOICES" ->
                    java.util.List.of("advisory.client.tab.billing",
                            "advisory.client.tab.sales_and_expenses");
            case "DRAFT_PAYSLIPS", "UNDELIVERED_PAYSLIPS", "LEAVE_REQUESTS" ->
                    java.util.List.of("advisory.client.tab.labor");
            case "OVERDUE_FILINGS", "UPCOMING_FILINGS" -> java.util.List.of("advisory.client.tab.tax_models");
            default -> java.util.List.of();
        };
    }

    /** Mapea el tipo de aviso al módulo donde resolverlo (vista empresa actual). */
    private Runnable pendingNav(String type) {
        return switch (type) {
            case "DRAFT_JOURNAL", "UNRECONCILED_BANK" -> this::showAccountingModule;
            case "OVERDUE_INVOICES", "VERIFACTU_ERROR", "DRAFT_SALES" -> () -> navigateTo("billing", "ALL");
            case "DRAFT_PURCHASES" -> () -> navigateTo("purchases", "ALL");
            case "SUPPLIERS_NO_NIF" -> () -> showModule("purchases");
            case "DRAFT_PAYSLIPS", "UNDELIVERED_PAYSLIPS" -> () -> showLaborModule(ALL_YEARS);
            case "LEAVE_REQUESTS" -> this::showLaborModule;
            case "OVERDUE_FILINGS", "UPCOMING_FILINGS" -> this::showTaxCalendar;
            default -> null;
        };
    }

    /**
     * Refresca SOLO la tabla de perfiles RETA en su sitio (tras guardar/borrar/
     * cambios de base), sin reconstruir el centro. Antes se llamaba a
     * showRetaModule(), que reemplazaba el centro y, dentro de la ficha de un
     * cliente, escondía las pestañas de la ficha (bug 2026-06-15).
     */
    private com.benjagest.ui.screens.RetaProfilesScreen retaScreen;

    private void reloadRetaProfiles() {
        if (retaScreen != null) retaScreen.reloadRetaProfiles();
    }

    private com.benjagest.ui.screens.DehuScreen dehuScreen;

    /** Autocompletado/filtro de un combo editable (compartido; RetaProfilesScreen tiene su copia). */
    private void installComboFilter(ComboBox<String> combo, java.util.List<String> all) {
        final java.util.List<String> master = new java.util.ArrayList<>(all);
        combo.getItems().setAll(master);
        final boolean[] guard = {false};
        combo.getEditor().textProperty().addListener((obs, ov, nv) -> {
            if (guard[0]) return;
            guard[0] = true;
            try {
                String q = nv == null ? "" : stripDiacritics(nv.toLowerCase()).trim();
                if (q.isEmpty()) {
                    combo.getItems().setAll(master);
                } else {
                    java.util.List<String> f = new java.util.ArrayList<>();
                    for (String it : master) {
                        if (stripDiacritics(it.toLowerCase()).contains(q)) f.add(it);
                    }
                    combo.getItems().setAll(f);
                    if (!combo.isShowing()) combo.show();
                }
                combo.getEditor().setText(nv);
                combo.getEditor().positionCaret(nv == null ? 0 : nv.length());
            } finally {
                guard[0] = false;
            }
        });
    }

    private void showDehuModule() {
        currentModule = "dehu";
        if (dehuScreen == null) {
            dehuScreen = new com.benjagest.ui.screens.DehuScreen(laborApiClient, this::t, this);
        }
        dehuScreen.show();
    }

    private void stopDehuPolling() {
        if (dehuScreen != null) dehuScreen.stopDehuPolling();
    }

    //  Slice 5C — Módulo EQUIPO / Reparto de clientes
    //  3 tabs: Empleados / Asignaciones / Delegaciones.
    //  Solo OWNER (validado en backend; en UI mostramos error si 403).
    // ===================================================================

    // ============================================================
    //  PORT-1 — Portal del empleado
    //  ----------------------------------------------------------
    //  Modulo con 4 tabs (Calendario / Nominas / Notificaciones /
    //  Trabajos) que el empleado consulta para ver SUS datos. Read-only.
    //  Backend EmployeePortalService resuelve el employee_id desde el
    //  user_id; si el usuario no es empleado de la empresa activa
    //  (OWNER puro), las tabs muestran "sin datos" en vez de petar.
    //
    //  CONTENDO equivalente: app/empleado/{calendario,nominas,
    //  notificaciones,trabajos}/page.tsx. Portado en sesion 2026-06-10
    //  como modulo unico con TabPane (en JavaFX no necesitamos
    //  re-autenticar por ruta — el rol ya esta resuelto).
    // ============================================================
    private void showEmployeePortal() {
        currentModule = "employee-portal";
        recordNav(() -> showEmployeePortal());
        select("employee-portal");
        setCenterAnimated(new com.benjagest.ui.screens.EmployeePortalScreen(altaApiClient, this::t, this).buildView());
    }

    private void showCustomerDetailDialog(String customerId) {
        showCustomerDetailDialog(customerId, null);
    }

    private void showCustomerDetailDialog(String customerId, Runnable onSaved) {
        Task<com.benjagest.ui.model.CustomerExtendedEntry> load = new Task<>() {
            @Override protected com.benjagest.ui.model.CustomerExtendedEntry call() throws Exception {
                return altaApiClient.getCustomerExtended(customerId);
            }
        };
        load.setOnSucceeded(ev -> openCustomerDetailDialog(load.getValue(), false, onSaved));
        load.setOnFailed(ev -> showError(t("cli.editor.fail.title"),
                load.getException() == null ? "" : load.getException().getMessage()));
        start(load, "customer-detail-load");
    }

    private void openCustomerDetailDialog(com.benjagest.ui.model.CustomerExtendedEntry c) {
        openCustomerDetailDialog(c, false, null);
    }

    /**
     * TPB-CLIENT-SETUP F1 — Abre la ficha vacia para dar de alta un
     * cliente-receptor nuevo bajo el tenant actual. onSaved se ejecuta
     * tras crear (p.ej. recargar el combo del editor de factura).
     */
    /** Formatea un % para tabla: "21%" o "—" si no está fijado. */
    private static String pctOrDash(java.math.BigDecimal v) {
        return v == null ? "—" : v.stripTrailingZeros().toPlainString() + "%";
    }

    /** Parsea un % escrito por el usuario (admite coma y "%"). Vacío/ inválido → null. */
    private static java.math.BigDecimal parsePercentOrNull(String s) {
        if (s == null) return null;
        String v = s.trim().replace("%", "").replace(',', '.').trim();
        if (v.isEmpty()) return null;
        try {
            return new java.math.BigDecimal(v);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void openNewCustomerDialog(Runnable onSaved) {
        com.benjagest.ui.model.CustomerExtendedEntry empty =
                new com.benjagest.ui.model.CustomerExtendedEntry(
                        null, "", "", "", "COMPANY", "", "", "",
                        java.math.BigDecimal.valueOf(21), java.math.BigDecimal.ZERO, false,
                        "", "", "", "", "", "", "España", "", "", "", "", "", "");
        openCustomerDetailDialog(empty, true, onSaved);
    }

    private void openCustomerDetailDialog(com.benjagest.ui.model.CustomerExtendedEntry c,
                                            boolean isNew, Runnable onSaved) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(isNew ? t("cli.editor.title.new") : t("cli.editor.title"));
        dialog.setHeaderText(isNew ? t("cli.editor.header.new")
                : (c.legalName() == null || c.legalName().isBlank() ? "—" : c.legalName()));

        // PORT-4 CLI v3 (2026-06-10 tarde tras feedback): editor con
        // datos basicos + DIRECCION POSTAL (necesaria para PDF de
        // factura). Sigue siendo 1 seccion sin TabPane. Combo Tipo
        // traducido. Labels con ColumnConstraints para no truncarse.
        TextField fLegal = new TextField(safe(c.legalName()));
        TextField fTrade = new TextField(safe(c.tradeName()));
        TextField fNif = new TextField(safe(c.taxIdentifier()));
        ComboBox<String> fType = new ComboBox<>(FXCollections.observableArrayList(
                "COMPANY", "SELF_EMPLOYED", "PUBLIC_ENTITY", "OTHER"));
        fType.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String code) {
                if (code == null) return "";
                return switch (code) {
                    case "COMPANY" -> t("cli.type.company");
                    case "SELF_EMPLOYED" -> t("cli.type.self_employed");
                    case "PUBLIC_ENTITY" -> t("cli.type.public_entity");
                    case "OTHER" -> t("cli.type.other");
                    default -> code;
                };
            }
            @Override public String fromString(String s) { return s; }
        });
        fType.setValue(c.customerType() == null || c.customerType().isBlank()
                ? "COMPANY" : c.customerType());
        TextField fPhone = new TextField(safe(c.phone()));
        TextField fEmail = new TextField(safe(c.email()));
        TextField fWebsite = new TextField(safe(c.website()));

        // Direccion postal — NECESARIA para que el PDF de factura
        // pueda pintar el bloque del cliente con NIF + direccion.
        TextField fAddress = new TextField(safe(c.address()));
        TextField fCity = new TextField(safe(c.city()));
        TextField fProvince = new TextField(safe(c.province()));
        TextField fCp = new TextField(safe(c.postalCode()));
        TextField fCountry = new TextField(
                c.country() == null || c.country().isBlank() ? "España" : c.country());

        TextArea fNotes = new TextArea(safe(c.notes()));
        fNotes.setPrefRowCount(3);
        fNotes.setWrapText(true);

        // TIPO-IVA-CLIENTE: IVA y retención por defecto del cliente. El editor de
        // factura los aplica al elegir cliente (líneas nuevas + las no tocadas).
        // Vacío = no fijado → la factura usa el general (21 IVA / 0 retención).
        ComboBox<String> fVat = new ComboBox<>(FXCollections.observableArrayList("21", "10", "4", "0"));
        fVat.setEditable(true);
        fVat.setValue(c.defaultVatPercent() == null ? "" : c.defaultVatPercent().stripTrailingZeros().toPlainString());
        ComboBox<String> fRetention = new ComboBox<>(FXCollections.observableArrayList("0", "7", "15", "19"));
        fRetention.setEditable(true);
        fRetention.setValue(c.defaultRetentionPercent() == null ? "" : c.defaultRetentionPercent().stripTrailingZeros().toPlainString());

        VBox root = new VBox(16);
        root.setPadding(new Insets(8));

        VBox sectionBasic = new VBox(8);
        sectionBasic.getStyleClass().add("settings-section");
        Label basicTitle = new Label(t("cli.section.main"));
        basicTitle.getStyleClass().add("settings-section-title");
        Label basicHint = new Label(t("cli.section.main.hint"));
        basicHint.getStyleClass().add("settings-hint");
        basicHint.setWrapText(true);
        GridPane basicGrid = formGrid(
                t("cli.field.legalName"), fLegal,
                t("cli.field.tradeName"), fTrade,
                t("cli.field.taxId"), fNif,
                t("cli.field.type"), fType,
                t("cli.field.phone"), fPhone,
                t("cli.field.email"), fEmail,
                t("cli.field.website"), fWebsite);
        sectionBasic.getChildren().addAll(basicTitle, basicHint, basicGrid);

        VBox sectionBilling = new VBox(8);
        sectionBilling.getStyleClass().add("settings-section");
        Label billTitle = new Label(t("cli.section.billing"));
        billTitle.getStyleClass().add("settings-section-title");
        Label billHint = new Label(t("cli.section.billing.hint"));
        billHint.getStyleClass().add("settings-hint");
        billHint.setWrapText(true);
        GridPane billGrid = formGrid(
                t("cli.field.defaultVat"), fVat,
                t("cli.field.defaultRetention"), fRetention);
        sectionBilling.getChildren().addAll(billTitle, billHint, billGrid);

        VBox sectionAddr = new VBox(8);
        sectionAddr.getStyleClass().add("settings-section");
        Label addrTitle = new Label(t("cli.section.address"));
        addrTitle.getStyleClass().add("settings-section-title");
        Label addrHint = new Label(t("cli.section.address.hint"));
        addrHint.getStyleClass().add("settings-hint");
        addrHint.setWrapText(true);
        GridPane addrGrid = formGrid(
                t("cli.field.address"), fAddress,
                t("cli.field.city"), fCity,
                t("cli.field.province"), fProvince,
                t("cli.field.postalCode"), fCp,
                t("cli.field.country"), fCountry);
        sectionAddr.getChildren().addAll(addrTitle, addrHint, addrGrid);

        VBox sectionNotes = new VBox(8);
        sectionNotes.getStyleClass().add("settings-section");
        Label notesTitle = new Label(t("cli.field.notes"));
        notesTitle.getStyleClass().add("settings-section-title");
        sectionNotes.getChildren().addAll(notesTitle, fNotes);

        root.getChildren().addAll(sectionBasic, sectionBilling, sectionAddr, sectionNotes);
        root.setPrefWidth(620);

        ScrollPane scroll = new ScrollPane(root);
        scroll.setFitToWidth(true);
        scroll.setPrefViewportHeight(520);
        scroll.getStyleClass().add("content-scroll");

        dialog.getDialogPane().setContent(scroll);
        dialog.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.CANCEL, javafx.scene.control.ButtonType.OK);
        javafx.scene.control.Button okBtn = (javafx.scene.control.Button)
                dialog.getDialogPane().lookupButton(javafx.scene.control.ButtonType.OK);
        okBtn.setText(t("cli.editor.save"));

        dialog.setResultConverter(bt -> {
            if (bt == javafx.scene.control.ButtonType.OK) {
                // Preservamos los campos de facturacion que aun no se
                // editan aqui (fiscalType, billingEmail, IBAN, etc.) —
                // no queremos pisarlos con vacios. Direccion SI la
                // pisamos porque ahora es editable.
                com.benjagest.ui.model.CustomerExtendedEntry upd =
                        new com.benjagest.ui.model.CustomerExtendedEntry(
                                c.id(),
                                fLegal.getText(), fTrade.getText(), fNif.getText(),
                                fType.getValue(),
                                c.fiscalType(),
                                c.billingEmail(), c.billingPhone(),
                                parsePercentOrNull(fVat.getValue()),
                                parsePercentOrNull(fRetention.getValue()),
                                c.vatExempt(),
                                c.paymentMethod(), c.iban(),
                                fAddress.getText(), fCity.getText(), fProvince.getText(),
                                fCp.getText(), fCountry.getText(),
                                c.internalCode(), c.defaultMode(),
                                fPhone.getText(), fEmail.getText(), fWebsite.getText(),
                                fNotes.getText());
                // Validacion minima en alta: nombre + NIF obligatorios
                // (el backend tambien valida, pero damos feedback claro).
                if (isNew && (fLegal.getText() == null || fLegal.getText().isBlank()
                        || fNif.getText() == null || fNif.getText().isBlank())) {
                    showError(t("cli.editor.fail.title"), t("cli.editor.required.body"));
                    return null;
                }
                Task<Void> save = new Task<>() {
                    @Override protected Void call() throws Exception {
                        if (isNew) {
                            altaApiClient.createCustomerExtended(upd);
                        } else {
                            altaApiClient.updateCustomerExtended(upd);
                        }
                        return null;
                    }
                };
                save.setOnSucceeded(s -> { if (onSaved != null) onSaved.run(); });
                save.setOnFailed(s -> showError(t("cli.editor.fail.title"),
                        save.getException() == null ? "" : save.getException().getMessage()));
                start(save, "customer-detail-save");
            }
            return null;
        });
        dialog.showAndWait();
    }

    private GridPane formGrid(Object... pairs) {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(10);
        grid.setPadding(new Insets(16));
        // Fix 2026-06-10 tarde: sin ColumnConstraints, JavaFX truncaba
        // los Labels y dejaba "Nombr...". Damos a la columna de etiquetas
        // un minWidth holgado y a la columna de inputs que se estire.
        javafx.scene.layout.ColumnConstraints labelCol = new javafx.scene.layout.ColumnConstraints();
        labelCol.setMinWidth(140);
        labelCol.setPrefWidth(140);
        labelCol.setHalignment(javafx.geometry.HPos.LEFT);
        javafx.scene.layout.ColumnConstraints inputCol = new javafx.scene.layout.ColumnConstraints();
        inputCol.setHgrow(Priority.ALWAYS);
        inputCol.setFillWidth(true);
        grid.getColumnConstraints().addAll(labelCol, inputCol);
        int row = 0;
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            Label lab = new Label((String) pairs[i]);
            lab.getStyleClass().add("form-label");
            lab.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            lab.setWrapText(true);
            Node input = (Node) pairs[i + 1];
            if (input instanceof javafx.scene.layout.Region r) {
                r.setMaxWidth(Double.MAX_VALUE);
            }
            grid.addRow(row++, lab, input);
        }
        return grid;
    }

    private static String safe(String s) { return s == null ? "" : s; }

    // ============================================================
    //  PORT-3 PERFIL — Modulo Mi perfil
    //  ----------------------------------------------------------
    //  Preferencias personales del usuario logueado: idioma, bloqueo
    //  por inactividad (timeout PIN), estilo de salvapantallas, AI
    //  Copilot (reservado), avatar, plantilla jornada (reservado).
    //
    //  La fila vive en user_settings (V84). El servicio crea defaults
    //  on-the-fly si no existe.
    // ============================================================
    private void showProfileModule() {
        currentModule = "profile";
        recordNav(() -> showProfileModule());
        select("profile");

        profileScreen().show();
    }

    private com.benjagest.ui.screens.ProfileScreen profileScreen() {
        return new com.benjagest.ui.screens.ProfileScreen(altaApiClient, this::t, this,
                new com.benjagest.ui.screens.ProfileScreen.Host() {
                    @Override public void applyLanguage(String lang) {
                        if ("en".equalsIgnoreCase(lang) && language != Language.EN) {
                            language = Language.EN;
                        } else if ("es".equalsIgnoreCase(lang) && language != Language.ES) {
                            language = Language.ES;
                        }
                        com.benjagest.ui.i18n.I18n.setCurrent(language);
                    }
                    @Override public void refreshLockTimeout(int min) { BenjagestUiApplication.this.refreshLockTimeout(min); }
                });
    }

    private VBox settingsSection(String title, String hint) {
        VBox box = new VBox(8);
        box.getStyleClass().add("settings-section");
        Label t = new Label(title);
        t.getStyleClass().add("settings-section-title");
        Label h = new Label(hint);
        h.setWrapText(true);
        h.getStyleClass().add("settings-hint");
        box.getChildren().addAll(t, h);
        return box;
    }

    // ============================================================
    //  PORT-3 LOCK — Bloqueo por inactividad
    //  ----------------------------------------------------------
    //  Cuando el usuario lleva N minutos sin tocar el raton ni el
    //  teclado (configurado en user_settings.pin_timeout_min, 0 =
    //  desactivado), aparece una Stage modal UNDECORATED que pide el
    //  PIN del dispositivo. Solo se cierra cuando el PIN se valida
    //  con pinLogin.
    //
    //  Implementacion minimalista: un Timeline que tick cada 30s y
    //  compara now contra lastInputAt. lastInputAt se actualiza con
    //  event filters globales en la Scene.
    // ============================================================
    private long lastInputAt = System.currentTimeMillis();
    private int lockTimeoutMin = 0;
    private javafx.animation.Timeline lockChecker = null;
    private boolean lockShowing = false;

    /** Actualiza el timeout activo y arranca/detiene el checker. */
    private void refreshLockTimeout(int newTimeoutMin) {
        this.lockTimeoutMin = Math.max(0, newTimeoutMin);
        if (lockChecker != null) lockChecker.stop();
        if (this.lockTimeoutMin <= 0) {
            // LOCK-BG: desarmar también un bloqueo en silencio pendiente (salir,
            // o desactivar el bloqueo en Configuración mientras estaba detrás).
            if (silentLockWatcher != null) {
                endSilentLock();
                lockShowing = false;
            }
            return;
        }
        installLockInputTracker();
        lockChecker = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(
                        javafx.util.Duration.seconds(30),
                        ev -> checkLock()));
        lockChecker.setCycleCount(javafx.animation.Timeline.INDEFINITE);
        lockChecker.play();
    }

    private boolean lockTrackerInstalled = false;
    /**
     * LOCK-ALLWIN (2026-10-25, Benjamin): antes solo escuchaba la Scene de la
     * ventana PRINCIPAL. Lo que se hacía en cualquier otra ventana de
     * BENJAGEST (el "Copiar texto del PDF", la importación de compras/gastos
     * con su PDF, diálogos...) no contaba como actividad, y el salvapantallas
     * saltaba "aunque estés moviendo el ratón". Ahora el filtro va en TODAS las
     * ventanas de la app, también en las que se abran después.
     */
    private void installLockInputTracker() {
        if (lockTrackerInstalled) return;
        for (javafx.stage.Window w : javafx.stage.Window.getWindows()) {
            trackLockInput(w);
        }
        javafx.stage.Window.getWindows().addListener(
                (javafx.collections.ListChangeListener<javafx.stage.Window>) change -> {
                    while (change.next()) {
                        for (javafx.stage.Window w : change.getAddedSubList()) {
                            trackLockInput(w);
                        }
                    }
                });
        lockTrackerInstalled = true;
    }

    /** Ventanas que ya tienen el filtro (débil: no retiene las cerradas). */
    private final java.util.Set<javafx.stage.Window> lockTrackedWindows =
            java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());

    private void trackLockInput(javafx.stage.Window w) {
        if (w == null || !lockTrackedWindows.add(w)) return;
        w.addEventFilter(javafx.scene.input.MouseEvent.ANY,
                ev -> lastInputAt = System.currentTimeMillis());
        w.addEventFilter(javafx.scene.input.KeyEvent.ANY,
                ev -> lastInputAt = System.currentTimeMillis());
        w.addEventFilter(javafx.scene.input.ScrollEvent.ANY,
                ev -> lastInputAt = System.currentTimeMillis());
    }

    private void checkLock() {
        if (lockShowing || lockTimeoutMin <= 0) return;
        long elapsedMin = (System.currentTimeMillis() - lastInputAt) / 60000L;
        if (elapsedMin >= lockTimeoutMin) {
            // El checker corre dentro del pulso del Timeline; showAndWait() NO se
            // permite durante animación/layout → se difiere con runLater. Marcamos
            // lockShowing ya para no reentrar en el siguiente tick.
            lockShowing = true;
            javafx.application.Platform.runLater(this::lockNowOrSilently);
        }
    }

    // ------------------------------------------------------------
    //  LOCK-BG (2026-10-23, Benjamin): "si estoy con otra aplicación y
    //  benjagest está detrás, al llegar al tiempo de la inactividad, salta el
    //  salvapantallas" — y puede estar en una segunda pantalla. El contador
    //  solo ve el ratón/teclado DENTRO de BENJAGEST, así que trabajando en otro
    //  programa se cumple igual y el bloqueo (always-on-top) tapaba ese otro
    //  programa. Decisión de Benjamin: bloquear SIN saltar delante.
    //  - BENJAGEST delante (alguna de sus ventanas con foco): como siempre.
    //  - BENJAGEST detrás: bloqueo en silencio — no se abre ninguna ventana ni
    //    se roba el foco; solo se oculta el contenido de la ventana principal
    //    (para que no se vean datos en la otra pantalla). En cuanto el usuario
    //    vuelve a cualquier ventana de BENJAGEST, sale la pantalla del PIN.
    // ------------------------------------------------------------
    private javafx.animation.Timeline silentLockWatcher = null;
    /** Cortina con reloj que tapa los datos durante el bloqueo en silencio. */
    private StackPane lockCurtain = null;

    /** true si alguna ventana de BENJAGEST (principal o diálogo) tiene el foco. */
    private static boolean anyAppWindowFocused() {
        for (javafx.stage.Window w : javafx.stage.Window.getWindows()) {
            if (w.isShowing() && w.isFocused()) return true;
        }
        return false;
    }

    /**
     * LOCK-ALLWIN: al bloquear se ocultaban solo los datos de la ventana
     * principal; una ventana secundaria abierta (p. ej. "Campos detectados" de
     * la importación de un PDF) quedaba a la vista con los datos. Se hacen
     * transparentes (no se cierran: un diálogo en showAndWait volvería y se
     * perdería lo que se estaba rellenando) y se restauran al validar el PIN.
     */
    private final java.util.Map<javafx.stage.Window, Double> lockHiddenWindows = new java.util.HashMap<>();

    private void hideSecondaryWindowsForLock() {
        for (javafx.stage.Window w : new java.util.ArrayList<>(javafx.stage.Window.getWindows())) {
            if (w == primaryStage || !w.isShowing() || lockHiddenWindows.containsKey(w)) continue;
            lockHiddenWindows.put(w, w.getOpacity());
            w.setOpacity(0);
        }
    }

    private void restoreSecondaryWindowsAfterLock() {
        lockHiddenWindows.forEach((w, opacity) -> w.setOpacity(opacity));
        lockHiddenWindows.clear();
    }

    private void lockNowOrSilently() {
        hideSecondaryWindowsForLock();
        if (anyAppWindowFocused()) {
            showLockStage();
            return;
        }
        // Bloqueo en silencio: ocultar el contenido y esperar a que vuelva.
        if (windowStack != null) {
            root.setVisible(false);
            lockCurtain = com.benjagest.ui.support.LockScreenView.curtain(this::t, this::activeLocale);
            windowStack.getChildren().add(lockCurtain);
        }
        if (silentLockWatcher != null) silentLockWatcher.stop();
        silentLockWatcher = new javafx.animation.Timeline(
                new javafx.animation.KeyFrame(javafx.util.Duration.millis(400), ev -> {
                    if (!anyAppWindowFocused()) return;
                    stopSilentLockWatcher();
                    // Fuera del pulso de la animación: showAndWait no se permite dentro.
                    // El contenido sigue oculto hasta que se valide el PIN.
                    javafx.application.Platform.runLater(this::showLockStage);
                }));
        silentLockWatcher.setCycleCount(javafx.animation.Timeline.INDEFINITE);
        silentLockWatcher.play();
    }

    private void stopSilentLockWatcher() {
        if (silentLockWatcher != null) {
            silentLockWatcher.stop();
            silentLockWatcher = null;
        }
    }

    /** Vuelve a mostrar el contenido ocultado por el bloqueo en silencio (si lo hubo). */
    private void endSilentLock() {
        stopSilentLockWatcher();
        restoreSecondaryWindowsAfterLock();
        if (lockCurtain != null) {
            windowStack.getChildren().remove(lockCurtain);
            lockCurtain = null;
        }
        if (root != null) root.setVisible(true);
    }

    /** Muestra una Stage UNDECORATED modal pidiendo el PIN.
     *  PORT-4 SESSION (2026-06-10): verifica contra session_pin_hash
     *  via /api/settings/session/pin/verify (no contra el PIN de
     *  vinculación del dispositivo). Fondo varía según
     *  {@link #screensaverStyle}. */
    private void showLockStage() {
        lockShowing = true;
        javafx.stage.Stage stage = new javafx.stage.Stage();
        stage.initStyle(javafx.stage.StageStyle.UNDECORATED);
        stage.initModality(javafx.stage.Modality.APPLICATION_MODAL);
        stage.setTitle("BENJAGEST — " + t("lock.title"));

        Label title = new Label(t("lock.title"));
        title.setStyle("-fx-text-fill: white; -fx-font-size: 22px; -fx-font-weight: 800;");
        Label sub = new Label(t("lock.subtitle"));
        sub.setStyle("-fx-text-fill: #d7deea;");
        sub.setWrapText(true);

        PasswordField pin = new PasswordField();
        pin.setPromptText("PIN");
        pin.setMaxWidth(220);
        Label err = new Label("");
        err.setStyle("-fx-text-fill: #fca5a5; -fx-font-weight: 700;");

        Button unlock = new Button(t("lock.btn.unlock"));
        unlock.getStyleClass().add("button-primary");
        Button logoutBtn = new Button(t("lock.btn.logout"));

        Runnable tryUnlock = () -> {
            if (pin.getText() == null || pin.getText().isBlank()) return;
            Task<Boolean> task = new Task<>() {
                @Override protected Boolean call() throws Exception {
                    return altaApiClient.verifySessionPin(pin.getText().trim());
                }
            };
            task.setOnSucceeded(s -> {
                if (Boolean.TRUE.equals(task.getValue())) {
                    lastInputAt = System.currentTimeMillis();
                    lockShowing = false;
                    endSilentLock(); // LOCK-BG: vuelve a mostrar el contenido
                    stage.close();
                    // Si había una actualización detectada mientras estaba bloqueado,
                    // ahora (ya desbloqueado) sí se puede mostrar el diálogo.
                    if (pendingUpdateInfo != null) {
                        var info = pendingUpdateInfo;
                        pendingUpdateInfo = null;
                        javafx.application.Platform.runLater(() -> promptUpdate(info));
                    }
                } else {
                    err.setText(t("lock.fail"));
                    pin.clear();
                }
            });
            task.setOnFailed(s -> {
                err.setText(t("lock.fail"));
                pin.clear();
            });
            start(task, "lock-verify");
        };
        unlock.setOnAction(ev -> tryUnlock.run());
        pin.setOnAction(ev -> tryUnlock.run());
        logoutBtn.setOnAction(ev -> {
            // FIX Benjamin 2026-07-10 (mismo caso que el Salir de cabecera):
            // volver al login desde el bloqueo dejaba la pantalla de acceso
            // con la BD embebida apagándose → ni contraseña ni PIN entraban.
            // Salir desde el bloqueo = CERRAR BENJAGEST por completo.
            lockShowing = false;
            stage.close();
            try { authApiClient.logout(); } catch (Exception ignore) {}
            AuthSession.get().clear();
            com.benjagest.ui.support.WindowGeometry.save(primaryStage); // MULTIMON: antes de morir la JVM
            javafx.application.Platform.exit();
            System.exit(0);
        });

        // Pantalla donde está la app (multi-monitor): detectada por el CENTRO de la
        // ventana de la app. El salvapantallas cubre ESA pantalla entera. Se calcula
        // ANTES del fondo para poder dimensionar el logo respecto a la pantalla.
        javafx.geometry.Rectangle2D area = javafx.stage.Screen.getPrimary().getBounds();
        try {
            javafx.stage.Window owner = primaryStage != null ? primaryStage
                    : (root != null && root.getScene() != null ? root.getScene().getWindow() : null);
            if (owner != null && owner.getWidth() > 0 && owner.getHeight() > 0) {
                double cx = owner.getX() + owner.getWidth() / 2;
                double cy = owner.getY() + owner.getHeight() / 2;
                // Buscar la pantalla que CONTIENE el centro (bounds directos, sin
                // getScreensForRectangle, que con escalados distintos mapea mal).
                for (javafx.stage.Screen s : javafx.stage.Screen.getScreens()) {
                    if (s.getBounds().contains(cx, cy)) { area = s.getBounds(); break; }
                }
            }
        } catch (Exception ignored) {
        }

        // ---- Fondo según salvapantallas ----
        StackPane background = new StackPane();
        background.setStyle(com.benjagest.ui.support.LockScreenView.BACKGROUND_STYLE);
        // Mismo aspecto que la cortina del bloqueo en silencio, sin imágenes (el
        // logo/carrusel se retiró por crash nativo D3D en Windows).
        VBox lockClock = com.benjagest.ui.support.LockScreenView.clock(this::activeLocale);

        // Teclado numérico OCULTO (por si falla el teclado físico). Se muestra con
        // el enlace "Teclado" y escribe en el campo del PIN. Mismo estilo 3D que
        // el teclado del login (.pin-key de app.css) — pedido de Benjamin
        // 2026-07-09: "el mismo estilo al teclado oculto que el del login".
        GridPane keypad = new GridPane();
        keypad.setHgap(8); keypad.setVgap(8); keypad.setAlignment(Pos.CENTER);
        keypad.setVisible(false); keypad.setManaged(false);
        // Con el teclado abierto el panel crece: el reloj le deja el sitio.
        lockClock.visibleProperty().bind(keypad.visibleProperty().not());
        lockClock.managedProperty().bind(lockClock.visibleProperty());
        java.util.Map<String, Button> lockKeys = new java.util.HashMap<>();
        String[] keys = {"1", "2", "3", "4", "5", "6", "7", "8", "9", "C", "0", "⌫"};
        for (int i = 0; i < keys.length; i++) {
            String k = keys[i];
            Button kb = new Button(k);
            // Tamaño compacto original (58x48) — el panel del bloqueo es más
            // pequeño que el del login; el estilo 3D es el mismo (.pin-key).
            kb.setMinSize(58, 48);
            kb.setPrefSize(58, 48);
            kb.setFocusTraversable(false);
            kb.getStyleClass().add("pin-key"); // relieve 3D + :pressed (app.css)
            kb.setOnAction(ev -> {
                String cur = pin.getText() == null ? "" : pin.getText();
                if ("C".equals(k)) pin.setText("");
                else if ("⌫".equals(k)) pin.setText(cur.isEmpty() ? "" : cur.substring(0, cur.length() - 1));
                else pin.setText(cur + k);
            });
            lockKeys.put(k, kb);
            keypad.add(kb, i % 3, i / 3);
        }
        // Feedback vivo con el teclado FÍSICO: si el teclado en pantalla está
        // visible, la tecla virtual correspondiente se "hunde" ~120ms al teclear
        // (solo visual — el PasswordField sigue recibiendo la tecla normal).
        pin.addEventFilter(javafx.scene.input.KeyEvent.KEY_PRESSED, ke -> {
            if (!keypad.isVisible()) return;
            String txt = ke.getText();
            Button target = null;
            if (txt != null && txt.length() == 1 && txt.charAt(0) >= '0' && txt.charAt(0) <= '9') {
                target = lockKeys.get(txt);
            } else if (ke.getCode() == javafx.scene.input.KeyCode.BACK_SPACE) {
                target = lockKeys.get("⌫");
            }
            if (target != null && !target.getStyleClass().contains("pin-key-flash")) {
                final Button b = target;
                b.getStyleClass().add("pin-key-flash");
                javafx.animation.PauseTransition p =
                        new javafx.animation.PauseTransition(javafx.util.Duration.millis(120));
                p.setOnFinished(e2 -> b.getStyleClass().remove("pin-key-flash"));
                p.play();
            }
        });
        javafx.scene.control.Hyperlink toggleKeypad = new javafx.scene.control.Hyperlink(t("lock.keypad.show"));
        toggleKeypad.setStyle("-fx-text-fill: #93c5fd;");
        toggleKeypad.setOnAction(ev -> {
            boolean show = !keypad.isVisible();
            keypad.setVisible(show); keypad.setManaged(show);
            toggleKeypad.setText(show ? t("lock.keypad.hide") : t("lock.keypad.show"));
        });

        VBox pinBox = new VBox(14, title, sub, pin, err, toggleKeypad, keypad, unlock, logoutBtn);
        pinBox.setAlignment(Pos.CENTER);
        pinBox.setMaxWidth(360);
        // Sin tope de alto el panel ocupaba toda la pantalla y tapaba el reloj.
        pinBox.setMaxHeight(Region.USE_PREF_SIZE);
        pinBox.setStyle("-fx-background-color: rgba(8, 20, 40, 0.55);"
                + " -fx-background-radius: 18; -fx-padding: 28;"
                + " -fx-border-color: rgba(255,255,255,0.18); -fx-border-radius: 18;");
        VBox lockColumn = new VBox(30, lockClock, pinBox);
        lockColumn.setAlignment(Pos.CENTER);
        background.getChildren().add(lockColumn);

        // La Scene se crea CON el tamaño de la pantalla y el StackPane raíz la
        // rellena entera (antes, sin tamaño, quedaba del ancho del contenido → la
        // franja central que se veía). setFill oscuro como red de seguridad.
        background.setMinSize(area.getWidth(), area.getHeight());
        background.setPrefSize(area.getWidth(), area.getHeight());
        Scene scene = new Scene(background, area.getWidth(), area.getHeight());
        // Sin la hoja de estilos los botones y el teclado salían grises.
        scene.getStylesheets().add(getClass().getResource("/com/benjagest/ui/app.css").toExternalForm());
        scene.setFill(javafx.scene.paint.Color.web("#0a0f1a"));
        stage.setScene(scene);
        stage.setOnCloseRequest(ev -> ev.consume());  // no se cierra por X
        stage.setFullScreenExitHint("");
        stage.setFullScreenExitKeyCombination(javafx.scene.input.KeyCombination.NO_MATCH);
        stage.setX(area.getMinX());
        stage.setY(area.getMinY());
        stage.setWidth(area.getWidth());
        stage.setHeight(area.getHeight());
        stage.setAlwaysOnTop(true);
        javafx.application.Platform.runLater(pin::requestFocus);
        stage.showAndWait();
    }

    private void showTeamModule() {
        currentModule = "team";
        new com.benjagest.ui.screens.TeamScreen(altaApiClient, settingsApiClient, this::t, this).show();
    }

    // ===================================================================
    //  Helpers comunes para L1/L2/N1
    // ===================================================================

    private LocalDate parseDateSafe(String s) {
        if (s == null || s.isBlank()) return null;
        try { return LocalDate.parse(s.trim()); }
        catch (Exception ex) { return null; }
    }

    private java.math.BigDecimal parseDecSafe(String s) {
        if (s == null || s.isBlank()) return null;
        try { return new java.math.BigDecimal(s.trim().replace(",", ".")); }
        catch (NumberFormatException ex) { return null; }
    }

    private Integer parseIntSafe(String s) {
        if (s == null || s.isBlank()) return null;
        try { return Integer.parseInt(s.trim()); }
        catch (NumberFormatException ex) { return null; }
    }

    private String humanizeFromKey(String key, String fallback) {
        if (key == null || key.isBlank()) return fallback == null ? "" : fallback;
        String translated = t(key);
        return key.equals(translated) ? (fallback == null ? "" : fallback) : translated;
    }

    private String humanizeMemberRole(String code) {
        if (code == null || code.isBlank()) return "";
        String key = "team.member_role." + code;
        String translated = t(key);
        return key.equals(translated) ? code : translated;
    }

    private void showAdvisoryClients() {
        Task<java.util.List<com.benjagest.ui.model.CustomerPortfolioEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.CustomerPortfolioEntry> call() throws Exception {
                return altaApiClient.listAdvisoryPortfolio();
            }
        };
        task.setOnSucceeded(ev -> setCenterAnimated(scroll(advisoryPortfolioView(task.getValue()))));
        task.setOnFailed(ev -> setCenterAnimated(scroll(errorPanel(t("advisory.load_failed")))));
        start(task, "advisory-clients-load");
    }

    private TableView<com.benjagest.ui.model.CustomerPortfolioEntry> advisoryPortfolioTable;

    private VBox advisoryPortfolioView(java.util.List<com.benjagest.ui.model.CustomerPortfolioEntry> portfolio) {
        VBox content = content();
        Label title = new Label(t("advisory.title"));
        title.getStyleClass().add("module-detail-title");
        Label subtitle = new Label(t("advisory.portfolio.subtitle"));
        subtitle.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, subtitle);
        StackPane moduleIcon = iconBubble("fas-briefcase", "module-title-icon");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(16, titleBox, moduleIcon, spacer);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        advisoryPortfolioTable = new TableView<>();
        advisoryPortfolioTable.getStyleClass().add("data-table");
        advisoryPortfolioTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        advisoryPortfolioTable.setPlaceholder(new Label(t("advisory.placeholder.empty")));

        TableColumn<com.benjagest.ui.model.CustomerPortfolioEntry, String> colName =
                new TableColumn<>(t("advisory.col.legal_name"));
        colName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().legalName()));
        TableColumn<com.benjagest.ui.model.CustomerPortfolioEntry, String> colNif =
                new TableColumn<>(t("advisory.col.nif"));
        colNif.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().taxIdentifier()));
        colNif.setPrefWidth(120);
        TableColumn<com.benjagest.ui.model.CustomerPortfolioEntry, String> colCity =
                new TableColumn<>(t("advisory.col.city"));
        colCity.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().city() == null ? "" : c.getValue().city()));
        colCity.setPrefWidth(130);
        TableColumn<com.benjagest.ui.model.CustomerPortfolioEntry, String> colEmail =
                new TableColumn<>(t("advisory.col.email"));
        colEmail.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().email() == null ? "" : c.getValue().email()));
        TableColumn<com.benjagest.ui.model.CustomerPortfolioEntry, String> colLinked =
                new TableColumn<>(t("advisory.col.link_status"));
        colLinked.setCellValueFactory(c -> {
            var entry = c.getValue();
            String label;
            // Badge basado en VINCULACIÓN REAL (invitación aceptada),
            // no en "tiene shadow company". Antes, entrar a un cliente
            // NO vinculado le creaba shadow → el badge cambiaba a
            // "vinculado" sin que el cliente hubiera aceptado nada.
            if (entry.fullyLinked())               label = "✓ " + t("advisory.link.linked");
            else if (entry.hasPendingInvitation()) label = "📩 " + t("advisory.link.pending");
            else if (entry.wasUnlinked())          label = "⚠ " + t("advisory.link.unlinked");
            else if (entry.hasCompany())           label = "📁 " + t("advisory.link.shadow_managed");
            else                                   label = "✗ " + t("advisory.link.not_linked");
            return new SimpleStringProperty(label);
        });
        colLinked.setPrefWidth(160);
        advisoryPortfolioTable.getColumns().addAll(java.util.List.of(
                colName, colNif, colCity, colEmail, colLinked));
        // EMP-SCOPE-DEEP: defensa en profundidad. El backend ya filtra
        // listPortfolio() por asignaciones para empleados, pero si por
        // alguna razón llegan filas no permitidas (caché, race con scope
        // no cargado, etc.), las descartamos aquí también. OWNER/ADMIN
        // tiene isFullAccess=true y canSeeCustomer devuelve TRUE para
        // cualquier id.
        java.util.List<com.benjagest.ui.model.CustomerPortfolioEntry> filtered =
                portfolio.stream()
                        .filter(c -> c.linkedCompanyId() == null
                                || AuthSession.get().canSeeCustomer(c.linkedCompanyId()))
                        .toList();
        advisoryPortfolioTable.setItems(FXCollections.observableArrayList(filtered));

        // Doble click → abre el cliente, esté vinculado o no.
        // Si no está vinculado, el backend crea (o devuelve) la shadow
        // company gestionada por la asesoría para que pueda llevarle la
        // contabilidad igual que a un vinculado.
        advisoryPortfolioTable.setOnMouseClicked(ev -> {
            if (ev.getClickCount() == 2) {
                var sel = advisoryPortfolioTable.getSelectionModel().getSelectedItem();
                if (sel == null) return;
                openPortfolioClient(sel);
            }
        });

        Label hint = new Label(t("advisory.portfolio.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        Button openClientBtn = new Button(t("advisory.action.open_client"));
        openClientBtn.setGraphic(icon("fas-folder-open"));
        openClientBtn.getStyleClass().add("button-primary");
        openClientBtn.setDisable(true);
        Button inviteSelectedBtn = new Button(t("advisory.action.invite_selected"));
        inviteSelectedBtn.setGraphic(icon("fas-paper-plane"));
        inviteSelectedBtn.setDisable(true);
        // Tooltip contextual: explica el caso "vinculado" (pérdida de datos
        // del empresario) para que la asesoría sepa por qué se le permite
        // emitir un token nuevo a un cliente ya vinculado.
        Tooltip inviteSelectedTip = new Tooltip();
        Tooltip.install(inviteSelectedBtn, inviteSelectedTip);
        advisoryPortfolioTable.getSelectionModel().selectedItemProperty()
                .addListener((o, ov, nv) -> {
                    // El botón "Abrir cliente" se habilita SIEMPRE que haya
                    // selección: si está vinculado entra directo; si no,
                    // primero se inicia gestión (shadow company).
                    openClientBtn.setDisable(nv == null);
                    // Solo se bloquea si ya hay una invitación PENDING para
                    // ese cliente — en ese caso el botón a usar es "Copiar
                    // token" del listado de invitaciones.
                    inviteSelectedBtn.setDisable(nv == null || nv.hasPendingInvitation());
                    // Texto + tooltip dependen del estado del cliente:
                    //   vinculado    → "Reenviar invitación" (pérdida de datos)
                    //   desvinculado → "Reinvitar"
                    //   ninguno      → "Invitar cliente seleccionado"
                    if (nv != null) {
                        // "Reenviar invitación" solo aplica si el cliente
                        // está realmente vinculado (no si solo tiene shadow).
                        if (nv.fullyLinked()) {
                            inviteSelectedBtn.setText(t("advisory.action.resend_invitation"));
                            inviteSelectedTip.setText(t("advisory.action.resend_invitation.tip"));
                        } else if (nv.wasUnlinked()) {
                            inviteSelectedBtn.setText(t("advisory.action.reinvite"));
                            inviteSelectedTip.setText(t("advisory.action.reinvite.tip"));
                        } else {
                            inviteSelectedBtn.setText(t("advisory.action.invite_selected"));
                            inviteSelectedTip.setText(t("advisory.action.invite_selected.tip"));
                        }
                    } else {
                        inviteSelectedBtn.setText(t("advisory.action.invite_selected"));
                    }
                });
        openClientBtn.setOnAction(ev -> {
            var sel = advisoryPortfolioTable.getSelectionModel().getSelectedItem();
            if (sel != null) openPortfolioClient(sel);
        });
        inviteSelectedBtn.setOnAction(ev -> {
            var sel = advisoryPortfolioTable.getSelectionModel().getSelectedItem();
            if (sel != null) showCreateInvitationDialogPrefilled(sel);
        });

        Button inviteBtn = new Button(t("advisory.action.invite"));
        inviteBtn.setGraphic(icon("fas-paper-plane"));
        inviteBtn.getStyleClass().add("button-primary");
        inviteBtn.setOnAction(ev -> showCreateInvitationDialog());

        // Alta directa de ficha de cliente (cliente gestionado sin necesidad de
        // invitarlo). Crea un customer en la cartera de la asesoría; al hacer
        // doble click luego se inicia su gestión (shadow company). Es lo que
        // faltaba: dar de alta un cliente sin obligarle a registrarse.
        Button newClientBtn = new Button(t("advisory.action.new_client"));
        newClientBtn.setGraphic(icon("fas-user-plus"));
        newClientBtn.getStyleClass().add("button-primary");
        Tooltip.install(newClientBtn, new Tooltip(t("advisory.action.new_client.tip")));
        newClientBtn.setOnAction(ev -> openNewCustomerDialog(this::showAdvisoryClients));

        javafx.scene.layout.FlowPane actions = actionFlow(newClientBtn, openClientBtn, inviteSelectedBtn, inviteBtn);
        actions.getStyleClass().add("settings-actions");

        // Bloque de invitaciones — listado bajo la tabla de clientes
        Label invTitle = new Label(t("advisory.invitations.section"));
        invTitle.getStyleClass().add("settings-section-title");
        Label invHint = new Label(t("advisory.invitations.hint"));
        invHint.setWrapText(true);
        invHint.getStyleClass().add("settings-hint");

        advisoryInvitationsTable = buildAdvisoryInvitationsTable();
        Button reloadInvBtn = new Button(t("advisory.invitations.action.refresh"));
        reloadInvBtn.setOnAction(ev -> reloadAdvisoryInvitations());
        Button revokeBtn = new Button(t("advisory.invitations.action.revoke"));
        revokeBtn.setGraphic(icon("fas-ban"));
        revokeBtn.getStyleClass().add("button-danger-outline");
        revokeBtn.setDisable(true);
        revokeBtn.setOnAction(ev -> {
            var sel = advisoryInvitationsTable.getSelectionModel().getSelectedItem();
            if (sel != null) revokeInvitation(sel);
        });
        advisoryInvitationsTable.getSelectionModel().selectedItemProperty()
                .addListener((o, ov, nv) -> revokeBtn.setDisable(nv == null || !nv.isPending()));

        Button copyTokenBtn = new Button(t("advisory.invitations.action.copy_link"));
        copyTokenBtn.setGraphic(icon("fas-copy"));
        copyTokenBtn.setDisable(true);
        copyTokenBtn.setOnAction(ev -> {
            var sel = advisoryInvitationsTable.getSelectionModel().getSelectedItem();
            if (sel != null && sel.token() != null) {
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(
                        java.util.Map.of(javafx.scene.input.DataFormat.PLAIN_TEXT, sel.token()));
                showInfo(t("advisory.invitations.copied.title"),
                        t("advisory.invitations.copied.body"));
            }
        });
        advisoryInvitationsTable.getSelectionModel().selectedItemProperty()
                .addListener((o, ov, nv) -> copyTokenBtn.setDisable(nv == null || nv.token() == null));

        HBox invActions = new HBox(8, reloadInvBtn, copyTokenBtn, revokeBtn);

        VBox invitationsBlock = new VBox(8, invTitle, invHint,
                advisoryInvitationsTable, invActions);
        VBox.setVgrow(advisoryInvitationsTable, Priority.ALWAYS);

        VBox body = new VBox(16, hint, advisoryPortfolioTable, new Separator(), invitationsBlock);
        VBox.setVgrow(advisoryPortfolioTable, Priority.ALWAYS);

        reloadAdvisoryInvitations();
        content.getChildren().addAll(header, body, actions);
        return content;
    }

    /**
     * Abre el modal de invitación con datos pre-rellenados desde una
     * entrada existente del portfolio. Útil cuando el asesor ya tiene
     * al cliente en cartera pero aún no lo ha vinculado.
     */
    private void showCreateInvitationDialogPrefilled(com.benjagest.ui.model.CustomerPortfolioEntry prefill) {
        // Reutilizamos el diálogo estándar; los campos se llenan
        // automáticamente con email/NIF/nombre del cliente.
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t("advisory.invitations.create.title"));
        ButtonType saveBt = new ButtonType(t("advisory.invitations.create.save"),
                ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        TextField emailField = new TextField(prefill.email() == null ? "" : prefill.email());
        TextField nifField = new TextField(prefill.taxIdentifier() == null ? "" : prefill.taxIdentifier());
        TextField nameField = new TextField(prefill.legalName() == null ? "" : prefill.legalName());
        TextArea notesArea = new TextArea();
        notesArea.setPrefRowCount(3);
        for (TextField tf : new TextField[]{emailField, nifField, nameField}) tf.setPrefColumnCount(28);
        Label hint = new Label(t("advisory.invitations.create.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        GridPane g = new GridPane();
        g.setHgap(12); g.setVgap(8);
        int r = 0;
        g.add(new Label(t("advisory.invitations.create.email")), 0, r); g.add(emailField, 1, r++);
        g.add(new Label(t("advisory.invitations.create.nif")), 0, r); g.add(nifField, 1, r++);
        g.add(new Label(t("advisory.invitations.create.company_name")), 0, r); g.add(nameField, 1, r++);
        g.add(new Label(t("advisory.invitations.create.notes")), 0, r); g.add(notesArea, 1, r++);
        g.add(hint, 0, r++, 2, 1);
        installDialog(dialog, g);

        Button save = (Button) dialog.getDialogPane().lookupButton(saveBt);
        save.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            ev.consume();
            String email = nullIfBlank(emailField.getText());
            String nif = nullIfBlank(nifField.getText());
            if (email == null && nif == null) {
                showError(t("advisory.invitations.create.fail.missing.title"),
                        t("advisory.invitations.create.fail.missing.body"));
                return;
            }
            Task<com.benjagest.ui.model.AdvisoryInvitationEntry> task = new Task<>() {
                @Override
                protected com.benjagest.ui.model.AdvisoryInvitationEntry call() throws Exception {
                    return invitationsApi.create(email, nif, nullIfBlank(nameField.getText()),
                            nullIfBlank(notesArea.getText()));
                }
            };
            task.setOnSucceeded(e -> {
                var inv = task.getValue();
                if (inv.token() != null) {
                    javafx.scene.input.Clipboard.getSystemClipboard().setContent(
                            java.util.Map.of(javafx.scene.input.DataFormat.PLAIN_TEXT, inv.token()));
                }
                showInfo(t("advisory.invitations.create.ok.title"),
                        t("advisory.invitations.create.ok.body") + "\n\n"
                                + t("advisory.invitations.token_label") + " " + inv.token());
                dialog.setResult(saveBt);
                dialog.close();
                showAdvisoryClients(); // refresca el portfolio para mostrar el badge "📩 Pendiente"
            });
            task.setOnFailed(e -> showError(t("advisory.invitations.create.fail.title"),
                    t("advisory.invitations.create.fail.body")));
            start(task, "advisory-invitations-create");
        });

        dialog.showAndWait();
    }

    private VBox advisoryView(java.util.List<com.benjagest.ui.model.ManagedClientEntry> clients) {
        VBox content = content();
        Label title = new Label(t("advisory.title"));
        title.getStyleClass().add("module-detail-title");
        Label subtitle = new Label(t("advisory.subtitle"));
        subtitle.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, subtitle);
        StackPane moduleIcon = iconBubble("fas-briefcase", "module-title-icon");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(16, titleBox, moduleIcon, spacer);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        TableView<com.benjagest.ui.model.ManagedClientEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("advisory.placeholder.empty")));
        TableColumn<com.benjagest.ui.model.ManagedClientEntry, String> colName =
                new TableColumn<>(t("advisory.col.legal_name"));
        colName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().legalName()));
        TableColumn<com.benjagest.ui.model.ManagedClientEntry, String> colNif =
                new TableColumn<>(t("advisory.col.nif"));
        colNif.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().taxIdentifier()));
        colNif.setPrefWidth(120);
        TableColumn<com.benjagest.ui.model.ManagedClientEntry, String> colType =
                new TableColumn<>(t("advisory.col.type"));
        colType.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().companyType()));
        colType.setPrefWidth(100);
        TableColumn<com.benjagest.ui.model.ManagedClientEntry, String> colCity =
                new TableColumn<>(t("advisory.col.city"));
        colCity.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().city()));
        colCity.setPrefWidth(140);
        TableColumn<com.benjagest.ui.model.ManagedClientEntry, String> colEmail =
                new TableColumn<>(t("advisory.col.email"));
        colEmail.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().email()));
        table.getColumns().addAll(java.util.List.of(colName, colNif, colType, colCity, colEmail));
        table.setItems(FXCollections.observableArrayList(clients));
        // Legacy advisoryView — ya no se usa como pantalla principal;
        // se mantiene solo por compatibilidad. El polling apunta a
        // advisoryPortfolioTable (el nuevo portfolio unificado).

        Label hint = new Label(t("advisory.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        // Doble click sobre cliente → abre la pantalla de gestión del
        // cliente sin tocar el activeCompanyId real de la asesoría.
        table.setOnMouseClicked(ev -> {
            if (ev.getClickCount() == 2) {
                var sel = table.getSelectionModel().getSelectedItem();
                if (sel != null) switchToClient(sel);
            }
        });

        Button openClientBtn = new Button(t("advisory.action.open_client"));
        openClientBtn.setGraphic(icon("fas-folder-open"));
        openClientBtn.getStyleClass().add("button-primary");
        openClientBtn.setDisable(true);
        table.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> openClientBtn.setDisable(nv == null));
        openClientBtn.setOnAction(ev -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel != null) switchToClient(sel);
        });

        Button inviteBtn = new Button(t("advisory.action.invite"));
        inviteBtn.setGraphic(icon("fas-paper-plane"));
        inviteBtn.getStyleClass().add("button-primary");
        inviteBtn.setOnAction(ev -> showCreateInvitationDialog());

        HBox actions = new HBox(8, openClientBtn, inviteBtn);
        actions.getStyleClass().add("settings-actions");

        // Bloque de invitaciones — listado bajo la tabla de clientes
        Label invTitle = new Label(t("advisory.invitations.section"));
        invTitle.getStyleClass().add("settings-section-title");
        Label invHint = new Label(t("advisory.invitations.hint"));
        invHint.setWrapText(true);
        invHint.getStyleClass().add("settings-hint");

        advisoryInvitationsTable = buildAdvisoryInvitationsTable();
        Button reloadInvBtn = new Button(t("advisory.invitations.action.refresh"));
        reloadInvBtn.setOnAction(ev -> reloadAdvisoryInvitations());
        Button revokeBtn = new Button(t("advisory.invitations.action.revoke"));
        revokeBtn.setGraphic(icon("fas-ban"));
        revokeBtn.getStyleClass().add("button-danger-outline");
        revokeBtn.setDisable(true);
        revokeBtn.setOnAction(ev -> {
            var sel = advisoryInvitationsTable.getSelectionModel().getSelectedItem();
            if (sel != null) revokeInvitation(sel);
        });
        advisoryInvitationsTable.getSelectionModel().selectedItemProperty()
                .addListener((o, ov, nv) -> revokeBtn.setDisable(nv == null || !nv.isPending()));

        Button copyTokenBtn = new Button(t("advisory.invitations.action.copy_link"));
        copyTokenBtn.setGraphic(icon("fas-copy"));
        copyTokenBtn.setDisable(true);
        copyTokenBtn.setOnAction(ev -> {
            var sel = advisoryInvitationsTable.getSelectionModel().getSelectedItem();
            if (sel != null && sel.token() != null) {
                javafx.scene.input.Clipboard.getSystemClipboard().setContent(
                        java.util.Map.of(javafx.scene.input.DataFormat.PLAIN_TEXT, sel.token()));
                showInfo(t("advisory.invitations.copied.title"),
                        t("advisory.invitations.copied.body"));
            }
        });
        advisoryInvitationsTable.getSelectionModel().selectedItemProperty()
                .addListener((o, ov, nv) -> copyTokenBtn.setDisable(nv == null || nv.token() == null));

        HBox invActions = new HBox(8, reloadInvBtn, copyTokenBtn, revokeBtn);

        VBox invitationsBlock = new VBox(8, invTitle, invHint,
                advisoryInvitationsTable, invActions);
        VBox.setVgrow(advisoryInvitationsTable, Priority.ALWAYS);

        VBox body = new VBox(16, hint, table, new Separator(), invitationsBlock);
        VBox.setVgrow(table, Priority.ALWAYS);

        reloadAdvisoryInvitations();
        content.getChildren().addAll(header, body, actions);
        return content;
    }

    private TableView<com.benjagest.ui.model.AdvisoryInvitationEntry> buildAdvisoryInvitationsTable() {
        TableView<com.benjagest.ui.model.AdvisoryInvitationEntry> tbl = new TableView<>();
        tbl.getStyleClass().add("data-table");
        tbl.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tbl.setPlaceholder(new Label(t("advisory.invitations.placeholder.empty")));
        tbl.setPrefHeight(200);

        TableColumn<com.benjagest.ui.model.AdvisoryInvitationEntry, String> colDate =
                new TableColumn<>(t("advisory.invitations.col.date"));
        colDate.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().createdAt() == null ? "—"
                        : c.getValue().createdAt().atZone(java.time.ZoneId.systemDefault())
                                .toLocalDate().toString()));
        colDate.setComparator(ISO_DATE_COMPARATOR);
        colDate.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.AdvisoryInvitationEntry, String> colEmail =
                new TableColumn<>(t("advisory.invitations.col.email"));
        colEmail.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().invitedEmail() == null ? "—" : c.getValue().invitedEmail()));
        TableColumn<com.benjagest.ui.model.AdvisoryInvitationEntry, String> colNif =
                new TableColumn<>(t("advisory.invitations.col.nif"));
        colNif.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().invitedNif() == null ? "—" : c.getValue().invitedNif()));
        colNif.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.AdvisoryInvitationEntry, String> colCompany =
                new TableColumn<>(t("advisory.invitations.col.company"));
        colCompany.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().invitedCompanyName() == null ? "—" : c.getValue().invitedCompanyName()));
        TableColumn<com.benjagest.ui.model.AdvisoryInvitationEntry, String> colStatus =
                new TableColumn<>(t("advisory.invitations.col.status"));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(
                t("advisory.invitations.status." + c.getValue().status())));
        colStatus.setPrefWidth(110);
        tbl.getColumns().setAll(colDate, colEmail, colNif, colCompany, colStatus);
        return tbl;
    }

    private void reloadAdvisoryInvitations() {
        if (advisoryInvitationsTable == null) return;
        Task<java.util.List<com.benjagest.ui.model.AdvisoryInvitationEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.AdvisoryInvitationEntry> call() throws Exception {
                return invitationsApi.listMine();
            }
        };
        task.setOnSucceeded(e -> advisoryInvitationsTable.getItems().setAll(task.getValue()));
        task.setOnFailed(e -> showError(t("advisory.invitations.fail.list.title"),
                t("advisory.invitations.fail.list.body")));
        start(task, "advisory-invitations-list");
    }

    private void showCreateInvitationDialog() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t("advisory.invitations.create.title"));
        ButtonType saveBt = new ButtonType(t("advisory.invitations.create.save"),
                ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        TextField emailField = new TextField();
        TextField nifField = new TextField();
        TextField nameField = new TextField();
        TextArea notesArea = new TextArea();
        notesArea.setPrefRowCount(3);
        for (TextField tf : new TextField[]{emailField, nifField, nameField}) {
            tf.setPrefColumnCount(28);
        }
        Label hint = new Label(t("advisory.invitations.create.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        GridPane g = new GridPane();
        g.setHgap(12); g.setVgap(8);
        int r = 0;
        g.add(new Label(t("advisory.invitations.create.email")), 0, r); g.add(emailField, 1, r++);
        g.add(new Label(t("advisory.invitations.create.nif")), 0, r); g.add(nifField, 1, r++);
        g.add(new Label(t("advisory.invitations.create.company_name")), 0, r); g.add(nameField, 1, r++);
        g.add(new Label(t("advisory.invitations.create.notes")), 0, r); g.add(notesArea, 1, r++);
        g.add(hint, 0, r++, 2, 1);
        installDialog(dialog, g);

        Button save = (Button) dialog.getDialogPane().lookupButton(saveBt);
        save.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            ev.consume();
            String email = nullIfBlank(emailField.getText());
            String nif = nullIfBlank(nifField.getText());
            if (email == null && nif == null) {
                showError(t("advisory.invitations.create.fail.missing.title"),
                        t("advisory.invitations.create.fail.missing.body"));
                return;
            }
            Task<com.benjagest.ui.model.AdvisoryInvitationEntry> task = new Task<>() {
                @Override
                protected com.benjagest.ui.model.AdvisoryInvitationEntry call() throws Exception {
                    return invitationsApi.create(email, nif,
                            nullIfBlank(nameField.getText()),
                            nullIfBlank(notesArea.getText()));
                }
            };
            task.setOnSucceeded(e -> {
                var inv = task.getValue();
                // Copiar el token al portapapeles automáticamente
                if (inv.token() != null) {
                    javafx.scene.input.Clipboard.getSystemClipboard().setContent(
                            java.util.Map.of(javafx.scene.input.DataFormat.PLAIN_TEXT, inv.token()));
                }
                showInfo(t("advisory.invitations.create.ok.title"),
                        t("advisory.invitations.create.ok.body") + "\n\n"
                                + t("advisory.invitations.token_label") + " " + inv.token());
                dialog.setResult(saveBt);
                dialog.close();
                // Refresco local inmediato: la nueva invitación PENDING
                // aparece YA en el listado + el badge de la fila del
                // cliente en el portfolio pasa a "📩 Invitación
                // pendiente" sin esperar al tick de 5s.
                reloadAdvisoryInvitations();
                pollAdvisoryClients();
            });
            task.setOnFailed(e -> showError(t("advisory.invitations.create.fail.title"),
                    t("advisory.invitations.create.fail.body")));
            start(task, "advisory-invitations-create");
        });

        dialog.showAndWait();
    }

    private void revokeInvitation(com.benjagest.ui.model.AdvisoryInvitationEntry row) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                t("advisory.invitations.revoke.confirm.body"),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(t("advisory.invitations.revoke.confirm.title"));
        confirm.showAndWait().filter(b -> b == ButtonType.OK).ifPresent(b -> {
            Task<Void> task = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    invitationsApi.revoke(row.id());
                    return null;
                }
            };
            task.setOnSucceeded(e -> {
                // Refresco local inmediato: el listado de invitaciones
                // muestra YA la fila como REVOKED + el portfolio se
                // actualiza para que el botón "Invitar cliente
                // seleccionado" vuelva a habilitarse sin esperar a 5s.
                reloadAdvisoryInvitations();
                pollAdvisoryClients();
            });
            task.setOnFailed(e -> showError(t("advisory.invitations.revoke.fail.title"),
                    t("advisory.invitations.revoke.fail.body")));
            start(task, "advisory-invitations-revoke");
        });
    }

    /**
     * Abre la pantalla de gestión del cliente desde la asesoría.
     *
     * <p>NO cambia el activeCompanyId (la asesoría sigue siendo la
     * empresa activa de la sesión, el sidebar es el suyo, el header
     * conserva la marca de la asesoría). Solo activa el override
     * "acting for" en AuthSession para que las llamadas de esta
     * pantalla viajen con {@code X-Company-Id = cliente.id}.
     *
     * <p>Cuando el usuario pulsa "Volver" se limpia el override y se
     * regresa al listado de clientes — recuperando el contexto puro
     * de asesoría.
     */
    private void switchToClient(com.benjagest.ui.model.ManagedClientEntry client) {
        switchToClient(client, true);
    }

    /**
     * Slice 3G-2 — La asesoría entra a su propia gestión reutilizando
     * el flujo de "cliente vinculado". Crea un ManagedClientEntry
     * sintético con los datos del activeCompany (la asesoría está en
     * SU propio tenant cuando hace click) y arranca el switch al modo
     * cliente apuntando a SU MISMO company_id. Como
     * actingForCompanyId pasa a ser igual al activeCompanyId, todas
     * las llamadas API siguen golpeando el mismo tenant — solo cambia
     * la PANTALLA que se le muestra al asesor (entra al detalle del
     * cliente con todos los tabs: Diario, Mayor, Recurrentes, AEAT, …).
     */
    private void goToMyCompany() {
        var session = com.benjagest.ui.service.AuthSession.get();
        String id = session.activeCompanyId();
        if (id == null || id.isBlank()) return;
        String legalName = session.activeCompanyLegalName() == null
                ? t("sidebar.my_company") : session.activeCompanyLegalName();
        // Slice 3H-6 — Garantiza la self-link de la asesoría ANTES de
        // entrar. Si la migración V64 no se aplicó o la asesoría es
        // anterior a esa migración, el backend creará la fila en
        // advisory_invitations en este momento. Llamada best-effort:
        // si falla por cualquier motivo (red, permisos), entramos
        // igual al modo cliente — la peor consecuencia es que el
        // banner de cliente vinculado no muestre el sello.
        new Thread(() -> {
            try {
                altaApiClient.ensureAdvisorySelfLink();
            } catch (Exception ignored) { /* defensivo */ }
            // "Mi gestión" mostraba NIF/email/ciudad vacíos porque el entry
            // sintético solo llevaba id+legalName de la sesión. Traemos los datos
            // de la propia empresa (Configuración) para que el Resumen los pinte
            // (fix 2026-06-30). Best-effort: si falla, entramos igual.
            String taxId = null, email = null, city = null, province = null;
            try {
                var company = settingsApiClient.getCompany();
                if (company != null) {
                    taxId = company.taxIdentifier();
                    email = company.email();
                    city = company.city();
                    province = company.province();
                }
            } catch (Exception ignored) { /* defensivo */ }
            final var synthetic = new com.benjagest.ui.model.ManagedClientEntry(
                    id, legalName, null, taxId, "ADVISORY", email, null, city, province);
            javafx.application.Platform.runLater(() ->
                    switchToClient(synthetic, true));
        }, "ensure-self-link").start();
    }

    /**
     * Variante con flag de vinculación: si {@code isLinked=false} la
     * pantalla del cliente unifica Ventas y Gastos en un solo tab
     * (modelo A3/Contasol: el asesor SOLO archiva las facturas que el
     * cliente emitió en otro sistema, no las emite él).
     */
    private void switchToClient(com.benjagest.ui.model.ManagedClientEntry client,
                                  boolean isLinked) {
        AuthSession.get().setActingForCompanyId(client.id());
        actingClientName = client.legalName();
        // Slice 3T — Persistir el flag para que botones contextuales
        // (p.ej. "Hacer recurrente" en listados) sepan si están en
        // shadow company y abran el editor contable apropiado.
        actingForClientLinked = isLinked;
        refreshClientModeBanner();
        // Slice 5D — Consultamos qué módulos puede ver este usuario en
        // este cliente antes de construir el TabPane. Si la respuesta
        // incluye "*" (OWNER o asignación abierta), se muestran todos
        // los tabs. En caso contrario solo los que estén en la lista.
        // La llamada es defensiva: ante cualquier error caemos a ["*"]
        // (ver myModulesInClient) — preferimos mostrar de más a romper
        // el flujo de acceso al cliente.
        Task<List<String>> task = new Task<>() {
            @Override protected List<String> call() throws Exception {
                // CLIENT-CONFIG (2026-06-15): auto-activar los módulos operativos
                // del cliente ANTES de cargar las pestañas (evita "módulo no
                // activo" en no vinculados). Best-effort: si falla, seguimos.
                try { altaApiClient.ensureOperativaModules(); } catch (Exception ignored) { }
                // Slugs ACTIVOS del cliente (best-effort): pestañas como Trabajos
                // ('shifts', que NO está en la operativa auto-activada) solo deben
                // mostrarse si el módulo está activo, para no dar "módulo no activo".
                try {
                    activeClientModuleSlugs = settingsApiClient.listActiveCatalog().stream()
                            .filter(com.benjagest.ui.model.CompanyModuleEntry::active)
                            .map(com.benjagest.ui.model.CompanyModuleEntry::slug)
                            .collect(java.util.stream.Collectors.toSet());
                } catch (Exception ignored) { activeClientModuleSlugs = java.util.Set.of(); }
                return altaApiClient.myModulesInClient(client.id());
            }
        };
        task.setOnSucceeded(ev -> {
            activeClientEntry = client;
            activeClientModules = task.getValue();
            setCenterAnimated(buildClientDetailView(client, isLinked, task.getValue()));
        });
        task.setOnFailed(ev -> {
            activeClientEntry = client;
            activeClientModules = List.of("*");
            setCenterAnimated(buildClientDetailView(client, isLinked, List.of("*")));
        });
        start(task, "team-my-modules");
    }

    /**
     * NAV-CLIENT-BACK — "Volver" inteligente: si la asesoria esta
     * actuando-como un cliente, reconstruye la pantalla de detalle de
     * ESE cliente (con sus tabs). Si no, vuelve a la facturacion normal
     * de la asesoria/empresa. Lo usan los editores que reemplazan el
     * centro (Nueva factura, etc.) para no dejar al asesor atrapado.
     */
    private void returnToClientOrBilling() {
        if (com.benjagest.ui.service.AuthSession.get().isActingForClient()
                && activeClientEntry != null) {
            setCenterAnimated(buildClientDetailView(
                    activeClientEntry, actingForClientLinked, activeClientModules));
        } else {
            showBilling();
        }
    }

    /**
     * GESTOR-NAVEGADOR (Fase 1b) — Lanza el navegador embebido (módulo
     * `gestor-navegador`, Chromium/JCEF) como PROCESO/ventana aparte, con el
     * título = nombre del cliente y pestañas a las sedes (AEAT/DEHú/SS RED). Usa
     * el mismo JRE que la app y el almacén de certificados del sistema.
     */
    private void launchGestorNavegador(String clientName) {
        java.io.File jar = locateGestorJar();
        if (jar == null) {
            showError(t("advisory.client.gestor_navegador"), t("gestor.jar.notfound"));
            return;
        }
        String javaBin = System.getProperty("java.home") + java.io.File.separator
                + "bin" + java.io.File.separator + "java";
        java.util.List<String> cmd = new java.util.ArrayList<>();
        cmd.add(javaBin);
        cmd.add("-jar");
        cmd.add(jar.getAbsolutePath());
        cmd.add("--title=" + (clientName == null || clientName.isBlank() ? "Cliente" : clientName));
        // GESTOR-MONITOR: pasar el centro de la ventana de la app para que el gestor
        // (proceso aparte) abra en el MISMO monitor, no siempre en el principal.
        if (primaryStage != null && primaryStage.getWidth() > 0 && primaryStage.getHeight() > 0) {
            int ax = (int) Math.round(primaryStage.getX() + primaryStage.getWidth() / 2);
            int ay = (int) Math.round(primaryStage.getY() + primaryStage.getHeight() / 2);
            cmd.add("--anchor=" + ax + "," + ay);
        }
        cmd.add("AEAT=https://sede.agenciatributaria.gob.es");
        cmd.add("DEHú=https://dehu.redsara.es/");
        cmd.add("Import@ss=https://portal.seg-social.gob.es/");
        Task<Void> task = new Task<>() {
            @Override protected Void call() throws Exception {
                // Fase 2 + BROWSER-CERT-STORE-FIX (2026-07-16): importar el .p12 del
                // cliente activo al almacen de Windows para que Chromium lo ofrezca
                // en su dialogo nativo. La importacion la hace ESTA UI (que corre
                // como el usuario interactivo), NO el backend: como servicio corre
                // como LocalSystem y metia el cert en un almacen que el navegador —
                // que tambien corre como el usuario— no ve. Best-effort: si falla,
                // el navegador abre igual.
                String thumbprint = null;
                try {
                    com.benjagest.ui.service.AltaApiClient.BrowserCertMaterial mat =
                            altaApiClient.fetchBrowserCertMaterial();
                    if (mat != null) {
                        byte[] p12 = java.util.Base64.getDecoder().decode(mat.p12Base64());
                        thumbprint = com.benjagest.ui.service.WindowsCertImporter
                                .importToUserStore(p12, mat.password());
                    }
                } catch (Throwable ex) {
                    // Throwable, no Exception: preparar el certificado es
                    // best-effort y NADA (ni un Error tipo StackOverflowError del
                    // parser) puede impedir que el navegador abra. El bug que
                    // esto cierra: en modo cliente el .p12 en base64 reventaba el
                    // parser y el gestor no abria.
                    System.err.println("[gestor] No se pudo preparar el certificado del cliente: "
                            + ex);
                }
                Process proc = new ProcessBuilder(cmd).inheritIO().start();
                gestorProcess = proc; // GESTOR-CLOSE: para poder cerrarlo al salir del cliente
                // Esperar al cierre del gestor (lo cierre el usuario o lo mate
                // exitClientMode) para luego quitar la huella del almacen — no
                // dejamos la clave del cliente residente.
                proc.waitFor();
                if (gestorProcess == proc) {
                    gestorProcess = null;
                }
                if (thumbprint != null) {
                    com.benjagest.ui.service.WindowsCertImporter.removeFromUserStore(thumbprint);
                }
                return null;
            }
        };
        task.setOnFailed(ev -> showError(t("advisory.client.gestor_navegador"), t("gestor.launch.fail")));
        start(task, "gestor-navegador-launch");
    }

    /** Localiza el fat-jar del gestor-navegador (instalable: raíz del app-image; dev: relativo al repo; override por -D). */
    private java.io.File locateGestorJar() {
        String override = System.getProperty("benjagest.gestor.jar");
        if (override != null && !override.isBlank()) {
            java.io.File f = new java.io.File(override);
            if (f.isFile()) return f;
        }
        // Instalable (jpackage): el .jar viaja por --app-content y queda en la
        // raíz del app-image, junto a backend.jar. Se resuelve por la ubicación
        // del propio código (igual que Launcher localiza backend.jar), no por
        // user.dir, que en una instalación no apunta al directorio de la app.
        try {
            java.nio.file.Path appDir = java.nio.file.Paths.get(
                    BenjagestUiApplication.class.getProtectionDomain()
                            .getCodeSource().getLocation().toURI()).getParent();
            if (appDir != null && appDir.getParent() != null) {
                java.io.File f = appDir.getParent().resolve("gestor-navegador.jar").toFile();
                if (f.isFile()) return f;
            }
        } catch (Exception ignored) {
            // codeSource no resoluble (dev desde classes) — caemos a las rutas de repo.
        }
        String[] candidates = {
                "gestor-navegador/target/gestor-navegador.jar",
                "../gestor-navegador/target/gestor-navegador.jar",
        };
        for (String c : candidates) {
            java.io.File f = new java.io.File(System.getProperty("user.dir"), c);
            if (f.isFile()) return f;
        }
        return null;
    }

    /**
     * Entrada unificada para abrir un cliente desde la cartera:
     * <ul>
     *   <li>Si el cliente está vinculado → {@link #switchToClient} directo
     *       con la company existente.</li>
     *   <li>Si NO está vinculado → llama al backend para crear (o recuperar)
     *       la shadow company gestionada por la asesoría con su NIF,
     *       después hace el switch a esa company.</li>
     * </ul>
     * Así la asesoría puede llevar la contabilidad/facturación/AEAT de
     * un cliente que aún no ha aceptado invitación, igual que de uno
     * vinculado. La fusión cuando el cliente acepte la invitación
     * después queda para un slice futuro.
     */
    private void openPortfolioClient(com.benjagest.ui.model.CustomerPortfolioEntry sel) {
        // Distinción REAL de vinculación:
        //   - fullyLinked = el cliente aceptó la invitación
        //     (advisory_invitations.status='ACCEPTED'). Tiene su propia
        //     company, emite facturas con VeriFactu desde BENJAGEST.
        //     → UI con tabs Facturación + Compras y Gastos.
        //   - hasCompany() && !fullyLinked = solo hay shadow company
        //     (MANAGED_CLIENT). El asesor archiva facturas que el
        //     cliente emitió en otro sistema.
        //     → UI con tab unificado Ventas y Gastos.
        if (sel.hasCompany()) {
            switchToClient(sel.asManagedClient(), sel.fullyLinked());
            return;
        }
        Task<String> task = new Task<>() {
            @Override
            protected String call() throws Exception {
                return altaApiClient.startClientManagement(sel.customerId());
            }
        };
        task.setOnSucceeded(ev -> {
            String companyId = task.getValue();
            // Construir un ManagedClientEntry "sintético" con la company
            // shadow recién obtenida y los datos del customer.
            var synthetic = new com.benjagest.ui.model.ManagedClientEntry(
                    companyId,
                    sel.legalName(),
                    sel.tradeName(),
                    sel.taxIdentifier(),
                    sel.customerType(),
                    sel.email(),
                    sel.phone(),
                    sel.city(),
                    null);
            // Cliente NO vinculado: la pantalla unifica Ventas y Gastos
            // (no hay Facturación porque el asesor no emite, solo archiva).
            switchToClient(synthetic, false);
            // El portfolio cambia (ahora el cliente aparece como vinculado
            // virtualmente). Refrescamos para que el badge se actualice.
            com.benjagest.ui.support.RefreshBus.emit(
                    com.benjagest.ui.support.RefreshBus.TOPIC_PORTFOLIO);
        });
        task.setOnFailed(ev -> showError(
                t("advisory.portfolio.start_management.fail.title"),
                t("advisory.portfolio.start_management.fail.body")));
        start(task, "advisory-start-client-management");
    }

    private Node buildClientDetailView(com.benjagest.ui.model.ManagedClientEntry client) {
        return buildClientDetailView(client, true, List.of("*"));
    }

    /**
     * Slice 5D — Compatibilidad: cuando el llamador no necesita filtrar
     * por asignación (p.ej. flujos internos previos al reparto), se
     * comporta como antes y muestra todos los tabs.
     */
    private Node buildClientDetailView(com.benjagest.ui.model.ManagedClientEntry client,
                                         boolean isLinked) {
        return buildClientDetailView(client, isLinked, List.of("*"));
    }

    /**
     * Construye la vista de detalle de un cliente desde la asesoría.
     *
     * <p>Estructura de pestañas según {@code isLinked}:
     * <ul>
     *   <li><b>Cliente vinculado</b>: Facturación (emisión propia con
     *       VeriFactu) + Compras y Gastos + Contabilidad + …</li>
     *   <li><b>Cliente NO vinculado</b>: Ventas y Gastos unificado
     *       (modelo A3/Contasol — el asesor solo archiva, no emite)
     *       + Contabilidad + …</li>
     * </ul>
     */
    private Node buildClientDetailView(com.benjagest.ui.model.ManagedClientEntry client,
                                         boolean isLinked,
                                         List<String> visibleModules) {
        // Slice 5D — Helper local: true si el slug se ve para el user actual
        // en este cliente. visibleModules es lo que devuelve
        // /api/advisory/team/assignments/mine/modules/{clientId}.
        //   - Si contiene "*" → OWNER o asignación abierta → todo visible.
        //   - Si no, solo se muestran los slugs presentes.
        // Los tabs "estructurales" (Resumen, Certificado) son siempre
        // visibles porque pertenecen a la identidad fiscal del cliente,
        // no a un módulo concreto del catálogo — un asesor sin "billing"
        // sigue necesitando ver quién es el cliente y su certificado.
        final boolean seeAll = visibleModules == null || visibleModules.contains("*");
        java.util.function.Predicate<String> canSee = slug ->
                seeAll || visibleModules.contains(slug);

        // ¿Es "Mi gestión" (la propia empresa de la asesoría) y no un cliente
        // real? En ese caso las pestañas operativas (Facturación, Compras,
        // Fiscal) usan las PANTALLAS COMPLETAS del módulo (las mismas que el
        // sidebar), no las versiones reducidas de cliente. Decisión Benjamin
        // 2026-06-15: sidebar = administración; "Mi gestión" = operativa completa.
        final String ownCompanyId = com.benjagest.ui.service.AuthSession.get().activeCompanyId();
        final boolean isOwn = client.id() != null && client.id().equals(ownCompanyId);

        Button backBtn = new Button(t("advisory.client.back"));
        backBtn.setGraphic(icon("fas-arrow-left"));
        backBtn.setOnAction(ev -> {
            exitClientMode();
            showAdvisoryClients();
        });

        Label clientNameLabel = new Label(client.legalName());
        clientNameLabel.getStyleClass().add("module-detail-title");
        Label clientMeta = new Label(
                (client.taxIdentifier() == null ? "" : client.taxIdentifier())
                        + (client.city() == null || client.city().isBlank()
                                ? "" : "  ·  " + client.city()));
        clientMeta.getStyleClass().add("module-detail-description");
        VBox clientTitle = new VBox(2, clientNameLabel, clientMeta);

        StackPane clientIcon = iconBubble("fas-building", "module-title-icon");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        // GESTOR-NAVEGADOR — abre el navegador embebido (proceso aparte) con las sedes
        // (AEAT/DEHú/SS RED) y el certificado del cliente. Título = nombre del cliente.
        Button gestorBtn = new Button(t("advisory.client.gestor_navegador"));
        gestorBtn.setGraphic(icon("fas-globe"));
        gestorBtn.getStyleClass().add("button-secondary");
        gestorBtn.setOnAction(ev -> launchGestorNavegador(client.legalName()));
        HBox header = new HBox(16, backBtn, clientIcon, clientTitle, spacer, gestorBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        Label hint = new Label(t("advisory.client.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        // TabPane: cada sección hace queries con X-Company-Id=cliente
        // gracias al actingForCompanyId activo en AuthSession.
        TabPane tabs = new TabPane();
        tabs.getStyleClass().add("settings-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // KPIs en el Resumen solo para vinculados — en el no vinculado
        // viven dentro de "Ventas y Gastos" para no duplicarse.
        Tab summaryTab = new Tab(t("advisory.client.tab.summary"),
                buildClientSummaryTab(client, isLinked));
        summaryTab.setGraphic(icon("fas-chart-line"));

        // Tabs de facturas según vinculación del cliente:
        //
        //   - Vinculado: dos tabs (Facturación + Compras y Gastos)
        //     porque el cliente sí emite facturas desde BENJAGEST
        //     (con VeriFactu, series, PDF generado por nosotros).
        //
        //   - No vinculado: un solo tab unificado "Ventas y Gastos"
        //     que muestra TODAS las facturas archivadas por el asesor
        //     (sub-tabs Ventas | Gastos | Todo, filtrados por
        //     source_type). Estilo A3/Contasol — no hay emisión.
        Tab billingTab = null;
        Tab purchasesTab = null;
        Tab salesAndExpensesTab = null;
        if (isLinked) {
            // Slice 3Q — Pestañas Facturación y Compras del cliente
            // vinculado envueltas con sub-tab "Recurrentes" para que
            // la asesoría pueda crear plantillas DENTRO del tenant
            // del cliente (recurring_tasks.company_id = cliente). El
            // cliente las ve también en su propia app.
            // "Mi gestión" (empresa propia): pantalla COMPLETA del módulo
            // (incluye su propio sub-tab Recurrentes). Cliente real: vista de
            // cliente envuelta con el sub-tab Recurrentes del tenant del cliente.
            billingTab = new Tab(t("advisory.client.tab.billing"),
                    isOwn ? buildOwnBillingTab()
                          : wrapWithRecurringSubTab(
                            buildClientBillingTab(),
                            "SALES_INVOICE",
                            t("advisory.client.tab.billing")));
            billingTab.setGraphic(icon("fas-file-invoice-dollar"));
            purchasesTab = new Tab(t("advisory.client.tab.purchases"),
                    isOwn ? buildOwnPurchasesTab()
                          : wrapWithRecurringSubTab(
                            buildClientPurchasesTab(),
                            "PURCHASE",
                            t("advisory.client.tab.purchases")));
            purchasesTab.setGraphic(icon("fas-receipt"));
        } else {
            salesAndExpensesTab = new Tab(
                    t("advisory.client.tab.sales_and_expenses"),
                    buildClientSalesAndExpensesTab(client.taxIdentifier()));
            salesAndExpensesTab.setGraphic(icon("fas-receipt"));
        }

        // Contabilidad del cliente — reutiliza AccountingScreen. Las
        // llamadas API llevan el X-Company-Id del cliente porque
        // AuthSession.actingForCompanyId ya está activo. El asesor revisa
        // asientos auto-propuestos, valida, edita reglas aprendidas y
        // ejecuta recurrentes desde aquí, sin salir del contexto del
        // cliente.
        com.benjagest.ui.screens.AccountingScreen accountingScreen =
                new com.benjagest.ui.screens.AccountingScreen(accountingApiClient, this::t)
                        .withRouter(this);
        // FICHA-TABS (2026-06-15): Contabilidad se agrupa (Diario/Validar, Bancos,
        // Préstamos, Inmovilizado) como sub-tabs — ver el bloque de añadido.
        com.benjagest.ui.screens.ClientFinancialsScreen financials =
                new com.benjagest.ui.screens.ClientFinancialsScreen(accountingApiClient, this::t);

        Tab laborTab = new Tab(t("advisory.client.tab.labor"),
                buildClientLaborTab());
        laborTab.setGraphic(icon("fas-users"));

        // La asesoría genera/edita los modelos de SUS clientes (vinculados o no) desde
        // su ficha, igual que en "Mi gestión": el editor completo opera sobre la empresa
        // activa (X-Company-Id del cliente). Antes el cliente solo tenía un listado.
        Tab taxTab = new Tab(t("advisory.client.tab.tax_models"), buildOwnTaxTab());
        taxTab.setGraphic(icon("fas-landmark"));

        Tab certificateTab = new Tab(t("advisory.client.tab.certificate"),
                settingsCertificateTab());
        certificateTab.setGraphic(icon("fas-certificate"));

        // Slice 5D — Resumen siempre visible (es identidad del cliente,
        // no un módulo del catálogo). Equivalente al "perfil" del cliente
        // que todo empleado autorizado puede consultar.
        tabs.getTabs().add(summaryTab);
        // CLIENT-CONFIG (2026-06-15) — "Configuración" en 2º lugar, para TODOS los
        // clientes (vinculados o no): datos fiscales, cifras manuales sin
        // contabilidad, contacto y notas internas.
        Tab clientConfigTab = new Tab(t("advisory.client.tab.config"), buildClientConfigTab(client.companyType()));
        clientConfigTab.setGraphic(icon("fas-sliders-h"));
        tabs.getTabs().add(clientConfigTab);
        if (isLinked) {
            if (canSee.test("billing")) tabs.getTabs().add(billingTab);
            if (canSee.test("purchases")) tabs.getTabs().add(purchasesTab);
            // TPB-CLIENT-SETUP F2 — tab "Clientes" del titular (sus
            // receptores). Para vinculados siempre; para sin-vinculo se
            // anade dinamicamente al activar TPB (onTpbActivated).
            if (canSee.test("billing")) {
                Tab linkedCustomersTab = new Tab(t("advisory.client.tab.customers"),
                        buildClientCustomersTab());
                linkedCustomersTab.setGraphic(icon("fas-address-book"));
                tabs.getTabs().add(linkedCustomersTab);
                // F3 — config de facturacion del titular (Verifactu, series).
                Tab linkedBillingCfgTab = new Tab(t("advisory.client.tab.billing_config"),
                        buildClientBillingConfigTab());
                linkedBillingCfgTab.setGraphic(icon("fas-cog"));
                tabs.getTabs().add(linkedBillingCfgTab);
            }
        } else {
            // En no vinculado, el tab unificado contiene Ventas y Gastos —
            // por seguridad lo enseñamos si tiene billing O purchases.
            if (canSee.test("billing") || canSee.test("purchases")) {
                tabs.getTabs().add(salesAndExpensesTab);
            }
        }
        if (canSee.test("accounting")) {
            // FICHA-TABS: una sola pestaña "Contabilidad" con sub-tabs.
            TabPane accSub = new TabPane();
            accSub.getStyleClass().add("settings-tabs");
            accSub.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
            Tab subDiary = new Tab(t("advisory.client.tab.accounting_diary"), accountingScreen.buildView());
            subDiary.setGraphic(icon("fas-book"));
            Tab subBanks = new Tab(t("advisory.client.tab.banks"), financials.buildBanksTab());
            subBanks.setGraphic(icon("fas-university"));
            Tab subLoans = new Tab(t("advisory.client.tab.loans"), financials.buildLoansTab());
            subLoans.setGraphic(icon("fas-hand-holding-usd"));
            Tab subAssets = new Tab(t("advisory.client.tab.assets"), financials.buildAssetsTab());
            subAssets.setGraphic(icon("fas-cubes"));
            Tab subCompensations = new Tab(t("advisory.client.tab.compensations"),
                    financials.buildCompensationsTab());
            subCompensations.setGraphic(icon("fas-balance-scale"));
            accSub.getTabs().addAll(subDiary, subBanks, subLoans, subAssets, subCompensations);
            Tab contabGroup = new Tab(t("advisory.client.tab.accounting"), accSub);
            contabGroup.setGraphic(icon("fas-book"));
            tabs.getTabs().add(contabGroup);
        }
        if (canSee.test("labor")) tabs.getTabs().add(laborTab);
        // Autónomos (RETA) — operativa por-tenant. Decisión 2026-06-15: la
        // operativa RETA vive en la ficha (no como módulo suelto del sidebar).
        if (canSee.test("self-employed") || canSee.test("labor")) {
            Tab retaTab = new Tab(t("advisory.client.tab.reta"), buildClientRetaTab());
            retaTab.setGraphic(icon("fas-user-tie"));
            tabs.getTabs().add(retaTab);
        }
        // Módulo Trabajos dentro de la ficha (Mi gestión y clientes con "shifts"):
        // opera sobre la empresa activa (X-Company-Id). Antes solo estaba en el
        // sidebar — petición Benjamin de tenerlo también como pestaña.
        // 'shifts' NO está en la operativa auto-activada, así que solo mostramos
        // la pestaña si el módulo está ACTIVO para el cliente — si no, al cargarla
        // el backend daría "módulo 'shifts' no activo" (bug 2026-06-30). Visible
        // por asignación (canSee) no basta: para OWNER es siempre "*".
        if (canSee.test("shifts") && activeClientModuleSlugs.contains("shifts")) {
            Tab trabajosTab = new Tab(t("advisory.client.tab.trabajos"), buildWorkLogsModule());
            trabajosTab.setGraphic(icon("fas-briefcase"));
            tabs.getTabs().add(trabajosTab);
        }
        if (canSee.test("tax")) tabs.getTabs().add(taxTab);
        // Certificado: identidad fiscal del cliente. Lo mantenemos siempre
        // visible para que cualquier empleado pueda consultar/subir el
        // certificado vigente cuando trabaje con cualquiera de sus tabs.
        tabs.getTabs().add(certificateTab);
        // TPB-1 — Acuerdo previo de facturación por tercero (RD 1619/2012
        // art. 5). Siempre visible: es prerrequisito legal antes de
        // emitir facturas en nombre del cliente.
        //
        // El callback onTpbActivated se invoca cuando el polling del tab
        // acuerdo detecta que el cliente acaba de firmar via magic link.
        // Aprovechamos para anadir el tab "Facturacion" al cliente no
        // vinculado en caliente (sin tener que cerrar y reabrir).
        final TabPane finalTabs = tabs;
        final boolean finalIsLinked = isLinked;
        final java.util.function.Predicate<String> finalCanSee = canSee;
        // Referencia mutable al tab Resumen para poder reconstruirlo
        // dinamicamente cuando el TPB se active/revoque (caso cliente
        // no vinculado: con TPB ACTIVE pasa a tener KPIs como cualquier
        // vinculado; al revocar, vuelve a la version sin KPIs).
        final Tab summaryTabRef = summaryTab;
        final com.benjagest.ui.model.ManagedClientEntry finalClient = client;

        Runnable onTpbActivated = () -> {
            if (finalIsLinked) return;
            // 1) Reconstruir el Resumen mostrando KPIs (el TPB activo
            //    equivale funcionalmente al vinculado para facturacion).
            summaryTabRef.setContent(buildClientSummaryTab(finalClient, true));
            // 2) Anadir tab Facturacion si procede.
            if (!finalCanSee.test("billing")) return;
            // Idempotente: si ya hay tab "Facturacion" no anadimos otro.
            for (Tab existing : finalTabs.getTabs()) {
                if (existing.getText() != null
                        && existing.getText().equals(t("advisory.client.tab.billing"))) {
                    return;
                }
            }
            Tab newBillingTab = new Tab(t("advisory.client.tab.billing"),
                    wrapWithRecurringSubTab(
                            buildClientBillingTab(),
                            "SALES_INVOICE",
                            t("advisory.client.tab.billing")));
            newBillingTab.setGraphic(icon("fas-file-invoice-dollar"));
            // Insertar tras Resumen (indice 1).
            int insertAt = Math.min(1, finalTabs.getTabs().size());
            finalTabs.getTabs().add(insertAt, newBillingTab);
            // TPB-CLIENT-SETUP F2 — tab "Clientes" del titular junto a
            // Facturacion (para dar de alta sus receptores). Idempotente.
            String custLabel = t("advisory.client.tab.customers");
            boolean hasCust = finalTabs.getTabs().stream().anyMatch(tab ->
                    custLabel.equals(tab.getText()));
            if (!hasCust) {
                Tab custTab = new Tab(custLabel, buildClientCustomersTab());
                custTab.setGraphic(icon("fas-address-book"));
                finalTabs.getTabs().add(insertAt + 1, custTab);
            }
            // F3 — config facturacion del titular junto a Clientes.
            String cfgLabel = t("advisory.client.tab.billing_config");
            boolean hasCfg = finalTabs.getTabs().stream().anyMatch(tab ->
                    cfgLabel.equals(tab.getText()));
            if (!hasCfg) {
                Tab cfgTab = new Tab(cfgLabel, buildClientBillingConfigTab());
                cfgTab.setGraphic(icon("fas-cog"));
                finalTabs.getTabs().add(insertAt + 2, cfgTab);
            }
        };

        // V105 — Si el cliente revoca el acuerdo (via magic link de
        // revocacion), el polling lo detecta y dispara este callback
        // para quitar el tab Facturacion del cliente no vinculado y
        // volver el Resumen a la version sin KPIs.
        Runnable onTpbRevoked = () -> {
            if (finalIsLinked) return;
            summaryTabRef.setContent(buildClientSummaryTab(finalClient, false));
            String billingLabel = t("advisory.client.tab.billing");
            String customersLabel = t("advisory.client.tab.customers");
            String cfgLabel = t("advisory.client.tab.billing_config");
            finalTabs.getTabs().removeIf(tab -> tab.getText() != null
                    && (tab.getText().equals(billingLabel)
                        || tab.getText().equals(customersLabel)
                        || tab.getText().equals(cfgLabel)));
        };

        Tab tpbTab = new Tab(t("advisory.client.tab.tpb_agreement"),
                buildClientTpbAgreementTab(client, isLinked, onTpbActivated, onTpbRevoked));
        tpbTab.setGraphic(icon("fas-file-signature"));
        tabs.getTabs().add(tpbTab);
        VBox.setVgrow(tabs, Priority.ALWAYS);

        // Cliente NO vinculado: comprobar al entrar si ya hay TPB activo
        // (caso en que el asesor abre el cliente despues de que el
        // empresario haya firmado por magic link en un evento anterior).
        // Si lo hay, anadir el tab Facturacion inmediatamente.
        if (!isLinked) {
            Task<com.benjagest.ui.model.TpbAgreementEntry> initialCheck = new Task<>() {
                @Override
                protected com.benjagest.ui.model.TpbAgreementEntry call() throws Exception {
                    return altaApiClient.tpbFindCurrent(client.id());
                }
            };
            initialCheck.setOnSucceeded(ev -> {
                var a = initialCheck.getValue();
                if (a != null && a.isActive() && a.scopeSales()) {
                    onTpbActivated.run();
                }
            });
            initialCheck.setOnFailed(ev -> { /* silencio */ });
            start(initialCheck, "tpb-initial-tab-check");
        }

        // Salto directo desde un aviso de cartera: si venimos de "Abrir" en un
        // aviso, seleccionamos la pestaña que lo resuelve (asientos por validar →
        // Contabilidad, que abre en "Por validar"; gastos → Compras y Gastos;
        // facturas → Facturación; etc.). Antes el aviso solo abría la ficha.
        if (pendingClientBucketType != null) {
            java.util.List<String> candidates = clientTabKeysFor(pendingClientBucketType);
            pendingClientBucketType = null;
            outer:
            for (String key : candidates) {
                String label = t(key);
                for (Tab tb : tabs.getTabs()) {
                    if (label.equals(tb.getText())) {
                        tabs.getSelectionModel().select(tb);
                        break outer;
                    }
                }
            }
        }

        VBox body = new VBox(12, header, hint, tabs);
        body.setPadding(new Insets(20));
        // DOBLE PANTALLA — la ficha de asesoría apila mucho chrome (cabecera de
        // cliente + 2 filas de pestañas + filtros + acciones). En un portátil eso
        // supera el alto y el listado quedaba INACCESIBLE (sin scroll). Envolvemos
        // SOLO esta ficha en un scroll de página: si no cabe, se baja hasta el
        // listado (la tabla mantiene su alto y scrollea por dentro = doble scroll).
        // El empresario standalone NO pasa por aquí (su chrome es ligero y la tabla
        // sigue rellenando con tabLayoutFill).
        ScrollPane fichaScroll = new ScrollPane(body);
        fichaScroll.setFitToWidth(true);
        fichaScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        fichaScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        fichaScroll.getStyleClass().add("content-scroll");
        return fichaScroll;
    }

    private Node buildClientSummaryTab(com.benjagest.ui.model.ManagedClientEntry client) {
        return buildClientSummaryTab(client, true);
    }

    /**
     * TPB-1 — Pestaña "Acuerdo de facturación por tercero" en la pantalla
     * del cliente activo (modo asesoría).
     *
     * @param onActivated callback que se invoca cuando el polling detecta
     *                    que el acuerdo acaba de pasar a ACTIVE (caso
     *                    tipico: cliente sin vinculo firma via magic link
     *                    desde su navegador). El parent lo usa para
     *                    anadir el tab "Facturacion" en caliente.
     * @param onRevoked   callback simetrico para REVOKED (cliente revoca
     *                    via magic link). El parent quita el tab
     *                    "Facturacion".
     */
    /**
     * AS-5 — La pestaña "Acuerdo TPB" se extrajo a
     * {@link com.benjagest.ui.screens.ClientTpbAgreementScreen}. El shell conserva este
     * wrapper (1 caller); los callbacks onActivated/onRevoked se pasan tal cual.
     */
    private Node buildClientTpbAgreementTab(
            com.benjagest.ui.model.ManagedClientEntry client, boolean isLinked,
            Runnable onActivated, Runnable onRevoked) {
        return new com.benjagest.ui.screens.ClientTpbAgreementScreen(
                altaApiClient, this::t, this).buildTab(client, isLinked, onActivated, onRevoked);
    }

    // Compartidos con la vista TPB del cliente (renderMyTpbState): siguen en el
    // shell aunque ClientTpbAgreementScreen (AS-5) tenga sus propias copias.
    private void tpbDownloadSignedPdfAction(String agreementId) {
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle(t("tpb.signed.download"));
        fc.setInitialFileName("acuerdo-firmado.pdf");
        fc.getExtensionFilters().add(
                new javafx.stage.FileChooser.ExtensionFilter("PDF", "*.pdf"));
        java.io.File target = fc.showSaveDialog(root.getScene().getWindow());
        if (target == null) return;
        Task<byte[]> dl = new Task<>() {
            @Override protected byte[] call() throws Exception {
                return altaApiClient.tpbDownloadSignedPdf(agreementId);
            }
        };
        dl.setOnSucceeded(s -> {
            try { java.nio.file.Files.write(target.toPath(), dl.getValue());
                showInfo(t("tpb.signed.download.ok"), target.getAbsolutePath());
            } catch (java.io.IOException ex) {
                showError(t("tpb.fail.io"), ex.getMessage());
            }
        });
        dl.setOnFailed(s -> showError(t("tpb.fail.io"),
                dl.getException() == null ? "" : dl.getException().getMessage()));
        start(dl, "tpb-dl-signed");
    }

    private void tpbRevokeAction(String agreementId, Runnable onDone) {
        javafx.scene.control.TextInputDialog td = new javafx.scene.control.TextInputDialog();
        td.setTitle(t("tpb.revoke"));
        td.setHeaderText(t("tpb.revoke.prompt"));
        String reason = td.showAndWait().orElse(null);
        if (reason == null) return;
        Task<Void> task = new Task<>() {
            @Override protected Void call() throws Exception {
                altaApiClient.tpbRevoke(agreementId, reason);
                return null;
            }
        };
        task.setOnSucceeded(s -> onDone.run());
        task.setOnFailed(s -> showError(t("tpb.fail.revoke"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "tpb-revoke");
    }

    private String humanizeTpbStatus(String s) {
        if (s == null) return "";
        return switch (s) {
            case "PROPOSED" -> t("tpb.status.proposed");
            case "ACTIVE"   -> t("tpb.status.active");
            case "REVOKED"  -> t("tpb.status.revoked");
            default         -> s;
        };
    }

    private String humanizeTpbMethod(String m) {
        if (m == null) return "";
        return switch (m) {
            case "PIN_SESSION"    -> t("tpb.method.pin_session");
            case "OFFLINE_PDF"    -> t("tpb.method.offline_pdf");
            case "MAGIC_LINK_OTP" -> t("tpb.method.magic_link_otp");
            default               -> m;
        };
    }

    /**
     * I18N-ENUMS — Traduce un valor enum/codigo de BD a su etiqueta
     * localizada. Construye la clave {@code enum.<prefix>.<CODIGO>} y la
     * pasa por {@link #t}. Si el valor es null/blank devuelve "". Si la
     * clave no existe en el switch de t() se devuelve el codigo en bruto
     * (fallback del propio t()), nunca rompe.
     *
     * <p>Centraliza la traduccion de los muchos enums que antes se
     * pintaban en crudo (COMPANY, RETA, MONTHLY, BANK_TRANSFER, ...).
     */
    private String localizedEnum(String prefix, String code) {
        if (code == null || code.isBlank()) return "";
        return t("enum." + prefix + "." + code);
    }

    /**
     * Humaniza un código sin etiqueta i18n específica (LOGIN_OK → "Login ok"): quita
     * guiones bajos y capitaliza. Para conjuntos de valores grandes/abiertos (p.ej.
     * tipos de evento de auditoría) donde mantener un catálogo completo no compensa.
     */
    private String humanizeCode(String code) {
        if (code == null || code.isBlank()) return "";
        String s = code.replace('_', ' ').trim().toLowerCase();
        return s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    /**
     * I18N-ENUMS — Configura un ComboBox&lt;String&gt; cuyos items son
     * codigos enum para que muestre la etiqueta traducida (via
     * {@link #localizedEnum}) sin cambiar el valor interno. El usuario
     * ve "Transferencia" pero el combo sigue devolviendo "BANK_TRANSFER".
     */
    private void localizeEnumCombo(ComboBox<String> combo, String prefix) {
        combo.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedEnum(prefix, item));
            }
        });
        combo.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedEnum(prefix, item));
            }
        });
    }

    private String humanizeTpbScope(com.benjagest.ui.model.TpbAgreementEntry a) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (a.scopeSales()) parts.add(t("tpb.scope.sales"));
        if (a.scopePurchases()) parts.add(t("tpb.scope.purchases"));
        if (a.scopeTaxModels()) parts.add(t("tpb.scope.tax_models"));
        return String.join(" · ", parts);
    }

    /**
     * Resumen del cliente. Si {@code showKpis=true}, incluye el bloque
     * de KPIs (Ventas, Gastos, IVA, Modelo 303). En el cliente NO
     * vinculado los KPIs viven en la pestaña "Ventas y Gastos" para
     * estar junto a los listados, así que no se duplican aquí.
     */
    /**
     * AS-3 — El "Resumen" del cliente se extrajo a
     * {@link com.benjagest.ui.screens.ClientSummaryScreen}. El shell conserva este
     * wrapper y provee el bloque de KPIs (compartido) vía {@code this::buildClientKpisBlock}.
     */
    private Node buildClientSummaryTab(com.benjagest.ui.model.ManagedClientEntry client,
                                         boolean showKpis) {
        return new com.benjagest.ui.screens.ClientSummaryScreen(
                laborApiClient, this::t, this, this::buildClientKpisBlock).buildTab(client, showKpis);
    }

    /**
     * Pestaña Compras y Gastos dentro de la pantalla del cliente.
     * Renderiza el listado COMPLETO de gastos directamente dentro del
     * tab (no navega fuera). Gracias al actingForCompanyId activo en
     * AuthSession, las queries van al tenant del cliente — los gastos
     * que se ven son los de SU empresa, no los de la asesoría.
     *
     * El asesor puede importar PDF, filtrar por año / trimestre /
     * proveedor y eliminar gastos sin salir del contexto del cliente.
     */
    /**
     * Pestaña Facturación dentro de la pantalla del cliente. Listado
     * compacto de facturas emitidas (sales_invoices) con estado y total.
     * Usa el {@link BillingApiClient} existente — las llamadas heredan
     * el actingForCompanyId del cliente.
     */
    /**
     * Pestaña UNIFICADA "Ventas y Gastos" para clientes NO vinculados.
     * El asesor solo archiva facturas que el cliente emitió/recibió en
     * otro sistema — no las emite BENJAGEST. Modelo A3/Contasol.
     *
     * <p>Estructura: 3 sub-tabs reutilizando los listados existentes
     * (ya están suscritos al RefreshBus y traen el visor PDF):
     * <ul>
     *   <li><b>Ventas</b>: ingresos importados por PDF
     *       ({@code source_type=SALES_PDF_IMPORT}).</li>
     *   <li><b>Gastos</b>: facturas recibidas y archivadas como
     *       {@code purchase_invoices}.</li>
     *   <li><b>Todo</b>: futuro slice — vista mezclada por fecha con
     *       filtros. Hoy redirige al Diario contable que ya hace eso.</li>
     * </ul>
     *
     * <p>NO tiene tab Facturación porque emitir facturas legales
     * (con VeriFactu) requiere que el cliente esté vinculado y
     * configurado como emisor SIF. Sin vínculo, lo único que tiene
     * sentido es archivar lo que el cliente emitió por su cuenta.
     */
    private Node buildClientSalesAndExpensesTab() {
        return buildClientSalesAndExpensesTab(null);
    }

    /**
     * Overload con NIF del cliente actual. Habilita el botón
     * "Importar PDFs" con auto-detección venta/gasto (Slice 2C):
     * comparando el NIF emisor del PDF con el del cliente se decide
     * si el PDF entra como venta (emisor=yo) o como gasto.
     */
    private Node buildClientSalesAndExpensesTab(String selfTaxId) {
        // Periodo (trimestre + año) COMPARTIDO entre el bloque KPIs y
        // la tabla Ventas. El selector vive arriba con los KPIs; al
        // cambiar, los KPIs y la tabla se recargan juntos.
        LocalDate today = LocalDate.now();
        int currentQuarter = (today.getMonthValue() - 1) / 3 + 1;
        LocalDate initFrom = LocalDate.of(today.getYear(),
                (currentQuarter - 1) * 3 + 1, 1);
        LocalDate initTo = initFrom.plusMonths(3).minusDays(1);
        javafx.beans.property.ObjectProperty<LocalDate> fromProp =
                new javafx.beans.property.SimpleObjectProperty<>(initFrom);
        javafx.beans.property.ObjectProperty<LocalDate> toProp =
                new javafx.beans.property.SimpleObjectProperty<>(initTo);

        TabPane sub = new TabPane();
        sub.getStyleClass().add("inner-tabs");
        sub.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        // En cliente NO vinculado las "ventas" NO viven en sales_invoices
        // (esa tabla solo guarda las que el cliente emite con VeriFactu).
        // Las ventas importadas por PDF son ASIENTOS contables con
        // source_type=SALES_PDF_IMPORT. Por eso el sub-tab Ventas aquí
        // muestra el diario filtrado, no sales_invoices.
        Tab salesTab = new Tab(t("client.tab.sales"),
                buildClientSalesArchivedTab(fromProp, toProp, selfTaxId));
        salesTab.setGraphic(icon("fas-file-invoice"));

        // Slice 3S — En cliente NO vinculado (shadow company) los
        // recurrentes usan los kinds ACCOUNTING_INCOME / ACCOUNTING_EXPENSE
        // que generan asiento contable directo con base/IVA/retención.
        // No tiene sentido SALES_INVOICE aquí porque la shadow no tiene
        // serie de facturación ni VeriFactu — el asesor lleva la
        // contabilidad, no factura por el cliente.
        Tab salesRecurringTab = new Tab(t("client.tab.sales_recurring"),
                buildRecurringTab("ACCOUNTING_INCOME", "client.tab.sales_recurring"));
        salesRecurringTab.setGraphic(icon("fas-arrows-rotate"));

        Tab expensesTab = new Tab(t("client.tab.expenses"), buildClientPurchasesTab());
        expensesTab.setGraphic(icon("fas-receipt"));

        Tab expensesRecurringTab = new Tab(t("client.tab.expenses_recurring"),
                buildRecurringTab("ACCOUNTING_EXPENSE", "client.tab.expenses_recurring"));
        expensesRecurringTab.setGraphic(icon("fas-arrows-rotate"));

        sub.getTabs().addAll(salesTab, salesRecurringTab,
                expensesTab, expensesRecurringTab);

        // Sincronizar el periodo Año/Trimestre de los KPIs con el
        // sub-tab Gastos. buildClientPurchasesTab usa sus propios
        // comboboxes (purchaseYearFilter / purchaseQuarterFilter); aquí
        // cuando cambia el periodo compartido, los actualizamos.
        Runnable syncPurchasesFilters = () -> {
            if (purchaseYearFilter == null || purchaseQuarterFilter == null) return;
            LocalDate f = fromProp.get();
            if (f == null) return;
            int y = f.getYear();
            int q = (f.getMonthValue() - 1) / 3 + 1;
            String yStr = String.valueOf(y);
            if (purchaseYearFilter.getItems().contains(yStr)
                    && !yStr.equals(purchaseYearFilter.getValue())) {
                purchaseYearFilter.setValue(yStr);
            }
            String qStr = "T" + q;
            if (purchaseQuarterFilter.getItems().contains(qStr)
                    && !qStr.equals(purchaseQuarterFilter.getValue())) {
                purchaseQuarterFilter.setValue(qStr);
            }
        };
        fromProp.addListener((o, a, b) -> syncPurchasesFilters.run());
        // Sincronización inicial diferida — el tab Gastos se construye
        // perezosamente; los comboboxes pueden no existir todavía
        // cuando entramos en la pestaña. Reintentamos al seleccionar.
        sub.getSelectionModel().selectedItemProperty().addListener(
                (o, a, b) -> syncPurchasesFilters.run());

        // KPIs en cards arriba: ventas, gastos, IVA repercutido,
        // IVA soportado, Modelo 303 estimado, asientos pendientes.
        // Selector de trimestre/año arriba de las cards. Auto-refresh
        // suscrito al RefreshBus.
        Node kpisBlock = buildClientKpisBlock(fromProp, toProp);

        // Banner informativo: explica al asesor por qué la pantalla es
        // distinta de un cliente vinculado.
        Label hint = new Label(t("client.sales_expenses.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        VBox box = new VBox(10, hint, kpisBlock, sub);
        VBox.setVgrow(sub, Priority.ALWAYS);
        box.setPadding(new Insets(8));
        return box;
    }

    /**
     * Cabecera de KPIs del cliente NO vinculado: selector de
     * trimestre/año + cards con totales. Refresco automático cuando
     * cambian asientos o se importan PDFs.
     */
    private Node buildClientKpisBlock(
            javafx.beans.property.ObjectProperty<LocalDate> fromProp,
            javafx.beans.property.ObjectProperty<LocalDate> toProp) {
        // Selector de período: año + trimestre. Por defecto el actual.
        LocalDate today = LocalDate.now();
        int currentQuarter = (today.getMonthValue() - 1) / 3 + 1;

        ComboBox<Integer> yearCombo = new ComboBox<>();
        for (int y = today.getYear() - 5; y <= today.getYear() + 1; y++) yearCombo.getItems().add(y);
        yearCombo.setValue(today.getYear());

        ComboBox<Integer> quarterCombo = new ComboBox<>();
        quarterCombo.getItems().addAll(1, 2, 3, 4);
        quarterCombo.setValue(currentQuarter);
        quarterCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(Integer q) {
                return q == null ? "" : "T" + q;
            }
            @Override public Integer fromString(String s) {
                return s == null || s.isBlank() ? null
                        : Integer.parseInt(s.replace("T", ""));
            }
        });

        // 6 cards (HBox). Cada una un VBox con título + valor en grande.
        Label salesValue = kpiCardValue();
        Label salesCount = kpiCardCaption();
        VBox salesCard = kpiCard(t("client.kpi.sales"), salesValue, salesCount);

        Label expensesValue = kpiCardValue();
        Label expensesCount = kpiCardCaption();
        VBox expensesCard = kpiCard(t("client.kpi.expenses"), expensesValue, expensesCount);

        Label vatChargedValue = kpiCardValue();
        VBox vatChargedCard = kpiCard(t("client.kpi.vat_charged"), vatChargedValue, null);

        Label vatBorneValue = kpiCardValue();
        VBox vatBorneCard = kpiCard(t("client.kpi.vat_borne"), vatBorneValue, null);

        Label model303Value = kpiCardValue();
        Label model303Caption = kpiCardCaption();
        VBox model303Card = kpiCard(t("client.kpi.model_303"), model303Value, model303Caption);

        // M130-1 — Modelo 130 estimado junto al 303. Solo se pinta si el cliente
        // lo presenta (autónomo en estimación directa); el backend lo decide y
        // manda model130Applicable. Arranca oculta y se enciende al cargar los
        // datos, para no dejar un hueco vacío mientras tanto.
        Label model130Value = kpiCardValue();
        Label model130Caption = kpiCardCaption();
        VBox model130Card = kpiCard(t("client.kpi.model_130"), model130Value, model130Caption);
        model130Card.setVisible(false);
        model130Card.setManaged(false);

        Label draftsValue = kpiCardValue();
        VBox draftsCard = kpiCard(t("client.kpi.drafts"), draftsValue, null);

        HBox cards = new HBox(10, salesCard, expensesCard,
                vatChargedCard, vatBorneCard, model303Card, model130Card, draftsCard);
        cards.setFillHeight(true);
        for (Node c : cards.getChildren()) HBox.setHgrow(c, Priority.ALWAYS);

        Runnable reload = () -> {
            Integer y = yearCombo.getValue();
            Integer q = quarterCombo.getValue();
            if (y == null || q == null) return;
            LocalDate from = LocalDate.of(y, (q - 1) * 3 + 1, 1);
            LocalDate to = from.plusMonths(3).minusDays(1);
            // Publicamos el periodo en las props compartidas — la tabla
            // Ventas escucha cambios y recarga automáticamente.
            fromProp.set(from);
            toProp.set(to);
            Task<com.benjagest.ui.service.AccountingApiClient.SalesAndExpensesKpis> task = new Task<>() {
                @Override
                protected com.benjagest.ui.service.AccountingApiClient.SalesAndExpensesKpis call()
                        throws Exception {
                    return accountingApiClient.kpisSalesAndExpenses(from, to);
                }
            };
            task.setOnSucceeded(ev -> {
                var k = task.getValue();
                salesValue.setText(formatMoney(k.salesTotal()));
                salesCount.setText(k.salesCount() + " " + t("client.kpi.invoices"));
                expensesValue.setText(formatMoney(k.expensesTotal()));
                expensesCount.setText(k.expensesCount() + " " + t("client.kpi.invoices"));
                vatChargedValue.setText(formatMoney(k.vatCharged()));
                vatBorneValue.setText(formatMoney(k.vatBorne()));
                model303Value.setText(formatMoney(k.model303Estimated()));
                model303Caption.setText(k.model303Estimated().signum() > 0
                        ? t("client.kpi.model_303.to_pay")
                        : k.model303Estimated().signum() < 0
                                ? t("client.kpi.model_303.to_refund")
                                : t("client.kpi.model_303.neutral"));
                model130Card.setVisible(k.model130Applicable());
                model130Card.setManaged(k.model130Applicable());
                model130Value.setText(formatMoney(k.model130Estimated()));
                // M130-3 — la leyenda dice a QUÉ TRIMESTRE corresponde la cifra.
                // Sin esto parecía congelada al cambiar el filtro (aviso de
                // Benjamin: "está fijo en todo el año"). El 130 nunca sale
                // negativo — un trimestre en pérdidas se declara a 0 y se
                // arrastra —, así que solo hay dos leyendas posibles.
                model130Caption.setText(
                        (k.model130Estimated().signum() > 0
                                ? t("client.kpi.model_130.to_pay")
                                : t("client.kpi.model_130.nothing"))
                        .replace("{q}", String.valueOf(k.model130Quarter())));
                draftsValue.setText(String.valueOf(k.draftCount()));
            });
            task.setOnFailed(ev -> {
                salesValue.setText("—"); expensesValue.setText("—");
                vatChargedValue.setText("—"); vatBorneValue.setText("—");
                model303Value.setText("—"); model130Value.setText("—");
                draftsValue.setText("—");
            });
            start(task, "client-kpis");
        };

        yearCombo.valueProperty().addListener((o, a, b) -> reload.run());
        quarterCombo.valueProperty().addListener((o, a, b) -> reload.run());

        HBox selectorRow = new HBox(8,
                new Label(t("client.kpi.year")), yearCombo,
                new Label(t("client.kpi.quarter")), quarterCombo);
        selectorRow.setAlignment(Pos.CENTER_LEFT);

        VBox block = new VBox(8, selectorRow, cards);
        block.setPadding(new Insets(4, 0, 4, 0));

        // Auto-refresh cuando se modifican asientos.
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                reload, block);
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                reload, block);
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                reload, block);

        reload.run();
        return block;
    }

    private VBox kpiCard(String title, Label valueLabel, Label captionLabel) {
        Label titleLabel = new Label(title);
        titleLabel.setStyle("-fx-text-fill: #666; -fx-font-size: 11px;");
        VBox card = new VBox(2);
        card.getChildren().add(titleLabel);
        card.getChildren().add(valueLabel);
        if (captionLabel != null) card.getChildren().add(captionLabel);
        card.setStyle("-fx-background-color: white;"
                + "-fx-background-radius: 6;"
                + "-fx-border-color: #e0e0e0;"
                + "-fx-border-radius: 6;"
                + "-fx-border-width: 1;"
                + "-fx-padding: 10 14 10 14;");
        return card;
    }

    private Label kpiCardValue() {
        Label l = new Label("—");
        // -fx-text-fill explícito: sin él, el valor hereda el texto claro del tema
        // sobre el fondo blanco de la card → invisible (el dato estaba, pero en
        // blanco; bug Benjamin 2026-06-24). El título/caption ya tenían color.
        l.setStyle("-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: #1e293b;");
        return l;
    }

    private Label kpiCardCaption() {
        Label l = new Label("");
        l.setStyle("-fx-text-fill: #888; -fx-font-size: 11px;");
        return l;
    }

    private String formatMoney(java.math.BigDecimal v) {
        if (v == null) return "—";
        // Formato es-ES: 1.234,56 €
        return String.format(java.util.Locale.forLanguageTag("es-ES"),
                "%,.2f €", v);
    }

    /**
     * Sub-tab "Ventas" del cliente NO vinculado. Modelo A3/Contasol:
     * las ventas archivadas son ASIENTOS contables con
     * {@code source_type='SALES_PDF_IMPORT'}, no facturas en
     * {@code sales_invoices} (esa tabla es para facturas emitidas con
     * VeriFactu desde BENJAGEST).
     *
     * <p>Muestra: nº asiento, fecha, concepto, total. Con botón
     * "Importar PDFs" + auto-refresh por RefreshBus.
     */
    /**
     * Sub-tab "Recurrentes" del cliente — listado de tareas recurrentes
     * filtradas por {@code kind} (SALES_INVOICE o PURCHASE). Pensado
     * para que el asesor vea de un vistazo qué plantillas tiene el
     * cliente, ejecutarlas manualmente, activarlas/desactivarlas y
     * editarlas. El cron del backend ({@code 0 10 6 * * *}) las
     * ejecuta cada día a las 06:10 automáticamente — esta pantalla
     * es solo gestión y vista.
     *
     * <p>Slice 3C-1: scaffolding + listado real (sin acciones todavía).
     * Slices 3C-2..5 añaden ejecutar/activar/historial + editor.
     *
     * @param kind            "SALES_INVOICE" o "PURCHASE".
     * @param emptyMessageKey i18n key para el placeholder cuando la
     *                        lista viene vacía.
     */
    private Node buildRecurringTab(String kind, String emptyMessageKey) {
        javafx.scene.control.TableView<com.benjagest.ui.model.AccountingModels.RecurringTask> table =
                new javafx.scene.control.TableView<>();
        table.getStyleClass().add("data-table");
        table.setPlaceholder(new Label(t("recurring.placeholder.empty")));

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringTask, com.benjagest.ui.model.AccountingModels.RecurringTask> colName =
                new javafx.scene.control.TableColumn<>(t("recurring.col.name"));
        colName.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(c.getValue()));
        colName.setCellFactory(c -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(
                    com.benjagest.ui.model.AccountingModels.RecurringTask v,
                    boolean empty) {
                super.updateItem(v, empty);
                if (empty || v == null) {
                    setText(null);
                    setGraphic(null);
                    return;
                }
                Label nameLabel = new Label(v.name() == null ? "" : v.name());
                nameLabel.getStyleClass().add("table-cell-text");
                // Slice 3R — Mostrar badge "Creada por tu asesoría"
                // solo cuando el viewer NO es la asesoría (es decir,
                // el empresario cliente abriendo SU app). Si el asesor
                // está viendo la plantilla, no tiene sentido el badge
                // porque la creó él mismo.
                if (v.createdByAdvisor() && appMode != AppMode.ADVISORY) {
                    Label badge = new Label(t("recurring.badge.created_by_advisor"));
                    badge.getStyleClass().add("status-pill");
                    badge.setStyle("-fx-background-color: #e0f2fe; "
                            + "-fx-text-fill: #075985; -fx-padding: 1 6 1 6; "
                            + "-fx-background-radius: 8; -fx-font-size: 10px;");
                    javafx.scene.control.Tooltip tip = new javafx.scene.control.Tooltip(
                            t("recurring.badge.created_by_advisor.tip"));
                    tip.setStyle("-fx-background-color: #1f2937; -fx-text-fill: white;");
                    javafx.scene.control.Tooltip.install(badge, tip);
                    javafx.scene.layout.HBox row =
                            new javafx.scene.layout.HBox(8, nameLabel, badge);
                    row.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
                    setText(null);
                    setGraphic(row);
                } else {
                    setText(v.name() == null ? "" : v.name());
                    setGraphic(null);
                }
            }
        });
        colName.setPrefWidth(260);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringTask, String> colDesc =
                new javafx.scene.control.TableColumn<>(t("recurring.col.description"));
        colDesc.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" : c.getValue().description()));
        colDesc.setPrefWidth(260);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringTask, String> colFreq =
                new javafx.scene.control.TableColumn<>(t("recurring.col.frequency"));
        colFreq.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" : humanizeFrequency(c.getValue())));
        colFreq.setPrefWidth(140);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringTask, LocalDate> colNext =
                new javafx.scene.control.TableColumn<>(t("recurring.col.next_run"));
        colNext.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(
                c.getValue() == null ? null : c.getValue().nextRunDate()));
        colNext.setCellFactory(c -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(LocalDate v, boolean empty) {
                super.updateItem(v, empty);
                setText(empty || v == null ? "" : v.toString());
            }
        });
        colNext.setPrefWidth(110);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringTask, LocalDate> colLast =
                new javafx.scene.control.TableColumn<>(t("recurring.col.last_run"));
        colLast.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(
                c.getValue() == null ? null : c.getValue().lastRunDate()));
        colLast.setCellFactory(c -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(LocalDate v, boolean empty) {
                super.updateItem(v, empty);
                setText(empty || v == null ? "—" : v.toString());
            }
        });
        colLast.setPrefWidth(110);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringTask, String> colStatus =
                new javafx.scene.control.TableColumn<>(t("recurring.col.status"));
        colStatus.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" : (c.getValue().active()
                        ? t("recurring.status.active")
                        : t("recurring.status.inactive"))));
        colStatus.setPrefWidth(90);

        // Slice 3C-2 + 3N — Columna Acciones por fila:
        //   ▶ Ejecutar ahora (POST /run-now con date=hoy)
        //   ⏸/▶ Toggle activo/inactivo (PUT /active)
        //   🕐 Ver historial (GET /runs) → diálogo con las últimas 50
        //   🗑 Eliminar plantilla recurrente (DELETE) — Slice 3N
        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringTask, Void> colActions =
                new javafx.scene.control.TableColumn<>(t("recurring.col.actions"));
        colActions.setSortable(false);
        colActions.setPrefWidth(240);
        colActions.setCellFactory(c -> new javafx.scene.control.TableCell<>() {
            private final Button run = new Button();
            private final Button toggle = new Button();
            private final Button history = new Button();
            private final Button delete = new Button();
            private final HBox actionsBox = new HBox(4, run, toggle, history, delete);
            {
                run.setGraphic(icon("fas-play"));
                run.setTooltip(legibleTooltip(t("recurring.action.run_now")));
                run.getStyleClass().add("button-icon");
                toggle.getStyleClass().add("button-icon");
                history.setGraphic(icon("fas-clock-rotate-left"));
                history.setTooltip(legibleTooltip(t("recurring.action.history")));
                history.getStyleClass().add("button-icon");
                delete.setGraphic(icon("fas-trash"));
                delete.setTooltip(legibleTooltip(t("recurring.action.delete")));
                delete.getStyleClass().addAll("button-icon", "button-danger-outline");
                actionsBox.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
            }
            @Override protected void updateItem(Void v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || getIndex() < 0 || getIndex() >= getTableView().getItems().size()) {
                    setGraphic(null);
                    return;
                }
                var task = getTableView().getItems().get(getIndex());
                if (task == null) { setGraphic(null); return; }
                // Refrescar ícono y tooltip del toggle según estado actual.
                toggle.setGraphic(icon(task.active() ? "fas-pause" : "fas-play"));
                toggle.setTooltip(legibleTooltip(task.active()
                        ? t("recurring.action.pause") : t("recurring.action.activate")));
                run.setOnAction(e -> runRecurringTaskNow(task,
                        () -> loadRecurring(table, kind)));
                toggle.setOnAction(e -> toggleRecurringTaskActive(task,
                        () -> loadRecurring(table, kind)));
                history.setOnAction(e -> showRecurringHistory(task));
                delete.setOnAction(e -> deleteRecurringTask(task,
                        () -> loadRecurring(table, kind)));
                setGraphic(actionsBox);
            }
        });

        table.getColumns().add(colName);
        table.getColumns().add(colDesc);
        table.getColumns().add(colFreq);
        table.getColumns().add(colNext);
        table.getColumns().add(colLast);
        table.getColumns().add(colStatus);
        table.getColumns().add(colActions);

        // Banner informativo: avisa de que el cron corre cada día a las
        // 06:10 y que las acciones son solo gestión manual.
        Label cronInfo = new Label(t("recurring.cron_info"));
        cronInfo.getStyleClass().addAll("muted", "small");
        cronInfo.setWrapText(true);

        Button refreshBtn = new Button(t("button.refresh"));
        refreshBtn.setGraphic(icon("fas-rotate"));
        refreshBtn.setOnAction(e -> loadRecurring(table, kind));

        // Slice 3S — En shadow companies (cliente sin vínculo desde
        // asesoría) los kinds nativos son ACCOUNTING_INCOME/EXPENSE,
        // que generan asiento contable directo SIN pasar por la
        // facturación legal. El botón cambia de etiqueta y de editor.
        boolean accountingKind = "ACCOUNTING_INCOME".equals(kind)
                || "ACCOUNTING_EXPENSE".equals(kind);
        Button newBtn = new Button(
                "ACCOUNTING_INCOME".equals(kind) ? t("recurring.new.accounting_income")
                : "ACCOUNTING_EXPENSE".equals(kind) ? t("recurring.new.accounting_expense")
                : "SALES_INVOICE".equals(kind) ? t("recurring.new.sales")
                : t("recurring.new.expense"));
        newBtn.setGraphic(icon("fas-plus"));
        newBtn.getStyleClass().add("button-primary");
        newBtn.setOnAction(e -> {
            if (accountingKind) {
                showAccountingRecurringEditor(kind, null,
                        () -> loadRecurring(table, kind));
            } else {
                showRecurringEditor(kind, null,
                        () -> loadRecurring(table, kind));
            }
        });

        // Slice 3F-2 — Botón adicional SOLO en el sub-tab de Gastos
        // para crear un "Pago periódico sin factura" (kind=JOURNAL_ENTRY).
        // No tiene sentido en Ventas: una venta siempre genera factura.
        Button newJournalBtn = null;
        if ("PURCHASE".equals(kind)) {
            newJournalBtn = new Button(t("recurring.new.journal_entry.button"));
            newJournalBtn.setGraphic(icon("fas-piggy-bank"));
            newJournalBtn.setOnAction(e -> showJournalEntryRecurringEditor(null,
                    () -> loadRecurring(table, kind)));
        }

        // Doble click en una fila → editar la tarea
        table.setRowFactory(tv -> {
            javafx.scene.control.TableRow<com.benjagest.ui.model.AccountingModels.RecurringTask> row =
                    new javafx.scene.control.TableRow<>();
            row.setOnMouseClicked(ev -> {
                if (ev.getClickCount() == 2 && !row.isEmpty() && row.getItem() != null) {
                    var item = row.getItem();
                    // Derivar al editor correcto según el kind real de
                    // la tarea (puede ser JOURNAL_ENTRY aunque la
                    // pestaña sea PURCHASE — sub-tab "Pago sin factura";
                    // o ACCOUNTING_INCOME/EXPENSE — Slice 3S).
                    if ("JOURNAL_ENTRY".equals(item.kind())) {
                        showJournalEntryRecurringEditor(item,
                                () -> loadRecurring(table, kind));
                    } else if ("ACCOUNTING_INCOME".equals(item.kind())
                            || "ACCOUNTING_EXPENSE".equals(item.kind())) {
                        showAccountingRecurringEditor(item.kind(), item,
                                () -> loadRecurring(table, kind));
                    } else {
                        showRecurringEditor(kind, item,
                                () -> loadRecurring(table, kind));
                    }
                }
            });
            return row;
        });

        HBox toolbar = newJournalBtn == null
                ? new HBox(8, newBtn, refreshBtn)
                : new HBox(8, newBtn, newJournalBtn, refreshBtn);
        toolbar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        VBox box = new VBox(8, cronInfo, toolbar, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        box.setPadding(new Insets(12));
        loadRecurring(table, kind);
        // Slice 3X — Auto-refresh cuando alguien crea/edita/elimina/
        // ejecuta una recurrente desde OTRA pantalla (botón "Hacer
        // recurrente" en listado de Ventas/Gastos, run-now desde editor,
        // etc). Antes el sub-tab Recurrentes solo se refrescaba via su
        // propio botón refresh.
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_RECURRING,
                () -> loadRecurring(table, kind), box);
        return box;
    }

    /**
     * Carga el listado de tareas recurrentes del cliente actual desde
     * el backend filtrado por {@code kind}. Pintado en el hilo JavaFX,
     * llamada HTTP en hilo aparte.
     */
    /**
     * Slice 3Q — Envuelve un Node existente (Facturas o Compras del
     * cliente desde asesoría) en un TabPane con un segundo sub-tab
     * "Recurrentes". Pensado para que cuando la asesoría entre a
     * gestionar un cliente vinculado, pueda crear plantillas
     * recurrentes en el tenant del cliente.
     *
     * @param originalContent   listado original (Facturas o Compras).
     * @param recurringKind     "SALES_INVOICE" o "PURCHASE".
     * @param originalTabLabel  etiqueta del primer tab (ya traducida).
     */
    private Node wrapWithRecurringSubTab(Node originalContent,
                                          String recurringKind,
                                          String originalTabLabel) {
        TabPane wrapper = new TabPane();
        wrapper.getStyleClass().add("inner-tabs");
        wrapper.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);

        Tab mainTab = new Tab(originalTabLabel, originalContent);
        Tab recurringTab = new Tab(
                "SALES_INVOICE".equals(recurringKind)
                        ? t("client.tab.sales_recurring")
                        : t("client.tab.expenses_recurring"),
                buildRecurringTab(recurringKind,
                        "SALES_INVOICE".equals(recurringKind)
                                ? "client.tab.sales_recurring"
                                : "client.tab.expenses_recurring"));
        recurringTab.setGraphic(icon("fas-arrows-rotate"));

        wrapper.getTabs().addAll(mainTab, recurringTab);
        return wrapper;
    }

    private void loadRecurring(
            javafx.scene.control.TableView<com.benjagest.ui.model.AccountingModels.RecurringTask> table,
            String kind) {
        new Thread(() -> {
            try {
                java.util.List<com.benjagest.ui.model.AccountingModels.RecurringTask> rows =
                        new java.util.ArrayList<>(
                                accountingApiClient.listRecurring(kind, null));
                // Slice 3F — En el sub-tab de Gastos también mostramos
                // los pagos sin factura (kind=JOURNAL_ENTRY). Una
                // factura recibida y un asiento de cuota autónomo son
                // ambos "gastos recurrentes" para el asesor; queremos
                // verlos juntos en la misma tabla.
                if ("PURCHASE".equals(kind)) {
                    try {
                        rows.addAll(accountingApiClient.listRecurring("JOURNAL_ENTRY", null));
                    } catch (Exception ignored) { /* opcional, no bloquea */ }
                }
                javafx.application.Platform.runLater(() -> {
                    table.getItems().setAll(rows);
                });
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() -> {
                    table.getItems().clear();
                    table.setPlaceholder(new Label(
                            t("recurring.error.load") + ": " + ex.getMessage()));
                });
            }
        }, "load-client-recurring").start();
    }

    /**
     * Devuelve una representación legible de la frecuencia de la tarea
     * recurrente: "Mensual (día 5)", "Trimestral", "Anual", "Semanal
     * (lunes)", "Cada N meses". Pensada para la columna Frecuencia.
     */
    private String humanizeFrequency(com.benjagest.ui.model.AccountingModels.RecurringTask task) {
        if (task == null) return "";
        String freq = task.frequency() == null ? "" : task.frequency().toUpperCase();
        Integer dom = task.dayOfMonth();
        Integer dow = task.dayOfWeek();
        return switch (freq) {
            case "MONTHLY" -> dom == null
                    ? t("recurring.freq.monthly")
                    : t("recurring.freq.monthly") + " (" + t("recurring.freq.day") + " " + dom + ")";
            case "QUARTERLY" -> t("recurring.freq.quarterly");
            case "YEARLY" -> t("recurring.freq.yearly");
            case "WEEKLY" -> dow == null
                    ? t("recurring.freq.weekly")
                    : t("recurring.freq.weekly") + " (" + dayName(dow) + ")";
            case "CUSTOM" -> t("recurring.freq.every") + " " + Math.max(1, task.monthsBetween())
                    + " " + t("recurring.freq.months");
            default -> freq;
        };
    }

    /**
     * Slice 3H-5 — ComboBox editable con la lista de cuentas habituales
     * para gastos sin factura. Etiquetas en lenguaje natural seguidas
     * del código PGC, ej.: "Cuota autónomo TGSS  ·  642". El asesor
     * que prefiera escribir el código directamente también puede.
     *
     * <p>Cubre los gastos típicos del autónomo y de la pyme:
     * <ul>
     *   <li>SS autónomo (642) y empleados (640/641/642)</li>
     *   <li>Asesoría / gestoría (623)</li>
     *   <li>Alquileres (621)</li>
     *   <li>Suministros: luz, agua, gas, internet (628)</li>
     *   <li>Comisiones bancarias (626)</li>
     *   <li>Material oficina, suscripciones (629)</li>
     *   <li>Seguros (625)</li>
     *   <li>Servicios profesionales independientes (623)</li>
     *   <li>Reparaciones y conservación (622)</li>
     *   <li>Transportes (624)</li>
     *   <li>Publicidad (627)</li>
     *   <li>Tributos AEAT (modelo 130/303/IRPF retenciones)</li>
     *   <li>Intereses de préstamo (662) — el principal no es gasto,
     *       cancela la deuda 170</li>
     * </ul>
     */
    private javafx.scene.control.ComboBox<String> buildExpenseAccountCombo() {
        javafx.scene.control.ComboBox<String> cb = new javafx.scene.control.ComboBox<>();
        cb.setEditable(true);
        cb.setPrefWidth(420);
        cb.getItems().addAll(
                "Cuota autónomo TGSS  ·  642",
                "SS empresa (Seg. Social a cargo de la empresa)  ·  642",
                "Sueldos y salarios  ·  640",
                "Asesoría / gestoría / abogados  ·  623",
                "Servicios profesionales independientes  ·  623",
                "Alquiler oficina / local  ·  621",
                "Reparaciones y conservación  ·  622",
                "Transportes  ·  624",
                "Seguros (responsabilidad civil, multirriesgo, salud…)  ·  625",
                "Comisiones bancarias  ·  626",
                "Publicidad y propaganda  ·  627",
                "Suministros (luz, agua, gas, internet, teléfono)  ·  628",
                "Material de oficina  ·  629",
                "Suscripciones a software (SaaS)  ·  629",
                "Otros servicios externos  ·  629",
                "Tributos no deducibles  ·  631",
                "Tributos deducibles  ·  634",
                "Retención IRPF empleados (Modelo 111)  ·  4751",
                "Pago fraccionado IRPF (Modelo 130)  ·  473",
                "IVA a ingresar (Modelo 303)  ·  4750",
                "Intereses de préstamo  ·  662",
                "Amortización de inmovilizado material  ·  681",
                "Amortización de inmovilizado intangible  ·  680",
                "Devolución cuota préstamo (principal)  ·  170");
        return cb;
    }

    /**
     * Slice 3H-5 — ComboBox para la cuenta de banco/caja contra la que
     * se carga el pago. Solo 2 opciones habituales; lista mínima para
     * no abrumar.
     */
    private javafx.scene.control.ComboBox<String> buildBankAccountCombo() {
        javafx.scene.control.ComboBox<String> cb = new javafx.scene.control.ComboBox<>();
        cb.setEditable(true);
        cb.setPrefWidth(420);
        cb.getItems().addAll(
                "Banco principal (cuenta corriente)  ·  572",
                "Caja (efectivo)  ·  570",
                "Banco secundario  ·  572",
                "Tarjeta de crédito  ·  551");
        return cb;
    }

    /**
     * Slice 3S — ComboBox de cuentas de ingreso para los recurrentes
     * contables (ACCOUNTING_INCOME). Cubre las principales cuentas del
     * grupo 70 del PGC PYMES.
     */
    private javafx.scene.control.ComboBox<String> buildIncomeAccountCombo() {
        javafx.scene.control.ComboBox<String> cb = new javafx.scene.control.ComboBox<>();
        cb.setEditable(true);
        cb.setPrefWidth(420);
        cb.getItems().addAll(
                "Prestación de servicios  ·  705",
                "Venta de mercaderías  ·  700",
                "Venta de productos terminados  ·  701",
                "Trabajos realizados para otras empresas  ·  730",
                "Ingresos por arrendamientos  ·  752",
                "Ingresos por comisiones  ·  754",
                "Otros ingresos de gestión  ·  759");
        return cb;
    }

    /**
     * Extrae el código PGC de la selección del ComboBox de cuenta. El
     * usuario puede haber:
     *   (a) elegido una opción del desplegable → "Etiqueta  ·  642"
     *   (b) escrito el código directamente → "642"
     * Soporta ambos: si la cadena contiene "·" agarra lo que viene
     * después; si no, devuelve la cadena trimeada (que debería ser
     * un código numérico).
     */
    private String extractAccountCode(javafx.scene.control.ComboBox<String> cb) {
        String raw = cb.getValue();
        if (raw == null) return "";
        raw = raw.trim();
        int sep = raw.lastIndexOf('·');
        if (sep >= 0) return raw.substring(sep + 1).trim();
        return raw;
    }

    /**
     * Crea un Tooltip con texto LEGIBLE (color claro sobre fondo
     * oscuro y padding razonable). Los Tooltips por defecto en
     * JavaFX 21 heredan colores de la paleta que en BENJAGEST tira a
     * gris oscuro sobre gris oscuro — ilegible. Este helper se
     * aplica a todos los tooltips de los botones de la columna de
     * acciones (Slice 3H-2).
     */
    private javafx.scene.control.Tooltip legibleTooltip(String text) {
        javafx.scene.control.Tooltip tip = new javafx.scene.control.Tooltip(text);
        tip.setStyle("-fx-background-color: #1f2937; "
                + "-fx-text-fill: #ffffff; "
                + "-fx-font-size: 12px; "
                + "-fx-padding: 6 10; "
                + "-fx-background-radius: 4;");
        tip.setShowDelay(javafx.util.Duration.millis(300));
        return tip;
    }

    /**
     * Lanza una tarea recurrente ahora (botón ▶). Pide confirmación
     * (un click accidental genera un asiento real) y al terminar
     * refresca el listado + EMITE RefreshBus para que los listados de
     * Ventas/Compras/Diario también se actualicen instantáneamente
     * (Slice 3H-3). Si falla, muestra el error completo del backend
     * (Slice 3H-4 — diagnóstico).
     */
    private void runRecurringTaskNow(
            com.benjagest.ui.model.AccountingModels.RecurringTask task,
            Runnable onDone) {
        LocalDate today = LocalDate.now();
        var choice = com.benjagest.ui.support.RecurringRunPrompt.ask(task, today, this::t);
        if (choice.isEmpty()) return;
        String mode = choice.get().mode();
        new Thread(() -> {
            try {
                accountingApiClient.runRecurringNow(task.id(), today, mode);
                javafx.application.Platform.runLater(() -> {
                    if (onDone != null) onDone.run();
                    // Slice 3H-3 — Notificar a TODOS los listados que
                    // dependan del documento generado para que se
                    // refresquen sin necesidad de cambiar de pestaña:
                    //   - SALES_INVOICE → factura DRAFT en Facturación
                    //   - PURCHASE → gasto DRAFT en Compras
                    //   - JOURNAL_ENTRY → asiento DRAFT en Contabilidad
                    com.benjagest.ui.support.RefreshBus.emit(
                            com.benjagest.ui.support.RefreshBus.TOPIC_SALES,
                            com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                            com.benjagest.ui.support.RefreshBus.TOPIC_JOURNAL,
                            com.benjagest.ui.support.RefreshBus.TOPIC_RECURRING);
                    new javafx.scene.control.Alert(
                            javafx.scene.control.Alert.AlertType.INFORMATION,
                            t("recurring.run_now.success") + "\n\n"
                                    + t("recurring.run_now.success_hint"))
                            .show();
                });
            } catch (Exception ex) {
                // Diagnóstico mejorado: el mensaje del backend (causa
                // real) más el nombre de la tarea para que el asesor
                // sepa cuál falló. Incluimos el stack stem para ver
                // si es 400, 500, NPE, etc.
                String reason = ex.getMessage();
                if (reason == null || reason.isBlank()) {
                    reason = ex.getClass().getSimpleName();
                }
                final String finalReason = reason;
                javafx.application.Platform.runLater(() -> {
                    javafx.scene.control.Alert err = new javafx.scene.control.Alert(
                            javafx.scene.control.Alert.AlertType.ERROR,
                            t("recurring.run_now.error") + ":\n\n"
                                    + task.name() + "\n\n"
                                    + finalReason);
                    err.setResizable(true);
                    err.getDialogPane().setMinWidth(520);
                    err.showAndWait();
                });
            }
        }, "recurring-run-now").start();
    }

    /**
     * Conmuta el estado activo/inactivo de la tarea (botón ⏸/▶ junto al
     * ejecutar). Refresca el listado al terminar.
     */
    private void toggleRecurringTaskActive(
            com.benjagest.ui.model.AccountingModels.RecurringTask task,
            Runnable onDone) {
        new Thread(() -> {
            try {
                accountingApiClient.setRecurringActive(task.id(), !task.active());
                javafx.application.Platform.runLater(() -> {
                    if (onDone != null) onDone.run();
                });
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() -> new javafx.scene.control.Alert(
                        javafx.scene.control.Alert.AlertType.ERROR,
                        t("recurring.toggle.error") + ": " + ex.getMessage()).show());
            }
        }, "recurring-toggle-active").start();
    }

    /**
     * Slice 3N — Elimina físicamente la plantilla recurrente tras
     * confirmar (la operación NO afecta a los documentos ya generados
     * por ella, solo evita que vuelva a ejecutarse en el futuro).
     * Refresca el listado y emite RefreshBus por si algún otro tab
     * dependía de la lista de recurrentes.
     */
    private void deleteRecurringTask(
            com.benjagest.ui.model.AccountingModels.RecurringTask task,
            Runnable onDone) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                t("recurring.confirm.delete") + "\n\n" + task.name(),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(t("recurring.action.delete"));
        var res = confirm.showAndWait();
        if (res.isEmpty() || res.get() != ButtonType.OK) return;
        new Thread(() -> {
            try {
                accountingApiClient.deleteRecurring(task.id());
                javafx.application.Platform.runLater(() -> {
                    if (onDone != null) onDone.run();
                });
            } catch (Exception ex) {
                String reason = ex.getMessage() == null
                        ? ex.getClass().getSimpleName() : ex.getMessage();
                javafx.application.Platform.runLater(() -> {
                    javafx.scene.control.Alert err = new javafx.scene.control.Alert(
                            javafx.scene.control.Alert.AlertType.ERROR,
                            t("recurring.delete.error") + ":\n\n" + reason);
                    err.setResizable(true);
                    err.getDialogPane().setMinWidth(480);
                    err.showAndWait();
                });
            }
        }, "recurring-delete").start();
    }

    /**
     * Diálogo modal con el historial de ejecuciones de la tarea
     * (las últimas 50). Tabla con fecha programada, estado, mensaje.
     */
    private void showRecurringHistory(
            com.benjagest.ui.model.AccountingModels.RecurringTask task) {
        javafx.scene.control.Dialog<Void> dlg = new javafx.scene.control.Dialog<>();
        dlg.setTitle(t("recurring.action.history") + " — " + task.name());
        dlg.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);

        javafx.scene.control.TableView<com.benjagest.ui.model.AccountingModels.RecurringTaskRun> runsTable =
                new javafx.scene.control.TableView<>();
        runsTable.setPlaceholder(new Label(t("recurring.history.empty")));
        runsTable.setPrefSize(640, 360);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringTaskRun, LocalDate> cDate =
                new javafx.scene.control.TableColumn<>(t("recurring.history.col.date"));
        cDate.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(
                c.getValue() == null ? null : c.getValue().scheduledDate()));
        cDate.setPrefWidth(110);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringTaskRun, String> cStatus =
                new javafx.scene.control.TableColumn<>(t("recurring.history.col.status"));
        cStatus.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" : c.getValue().status()));
        cStatus.setPrefWidth(100);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringTaskRun, String> cMsg =
                new javafx.scene.control.TableColumn<>(t("recurring.history.col.message"));
        cMsg.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" : c.getValue().message()));
        cMsg.setPrefWidth(380);

        runsTable.getColumns().add(cDate);
        runsTable.getColumns().add(cStatus);
        runsTable.getColumns().add(cMsg);

        new Thread(() -> {
            try {
                java.util.List<com.benjagest.ui.model.AccountingModels.RecurringTaskRun> runs =
                        accountingApiClient.listRecurringRuns(task.id(), 50);
                javafx.application.Platform.runLater(() -> runsTable.getItems().setAll(runs));
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() -> runsTable.setPlaceholder(
                        new Label(t("recurring.history.error") + ": " + ex.getMessage())));
            }
        }, "recurring-history").start();

        dlg.getDialogPane().setContent(runsTable);
        dlg.showAndWait();
    }

    /**
     * Editor crear/editar tarea recurrente. El mismo diálogo sirve para
     * SALES_INVOICE y PURCHASE; cambia el bloque de "datos del documento"
     * según {@code kind}. Si {@code existing} es null, modo crear; si
     * no, modo editar (con campos prellenados). Al guardar llama a la
     * API y dispara {@code onSaved} para que el listado se refresque.
     *
     * <p>Para SALES_INVOICE el payload generado es:
     * <pre>
     * {
     *   customerNif, customerLegalName, concept,
     *   lines: [{description, quantity, unitPrice, vatPercent, retentionPercent}]
     * }
     * </pre>
     *
     * <p>Para PURCHASE el payload es:
     * <pre>
     * {
     *   supplierNif, supplierName, invoiceNumber, concept,
     *   baseAmount, vatPercent, vatAmount, totalAmount
     * }
     * </pre>
     */
    private void showRecurringEditor(
            String kind,
            com.benjagest.ui.model.AccountingModels.RecurringTask existing,
            Runnable onSaved) {
        boolean isSales = "SALES_INVOICE".equals(kind);
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dlg = new javafx.scene.control.Dialog<>();
        // existing.id()==null → candidato pre-rellenado (Slice 3D), va
        // por el flujo CREAR. Solo "Editar" cuando hay id real.
        dlg.setTitle(existing == null || existing.id() == null
                ? (isSales ? t("recurring.new.sales") : t("recurring.new.expense"))
                : t("recurring.edit") + " — " + existing.name());

        javafx.scene.control.ButtonType saveType = new javafx.scene.control.ButtonType(
                t("button.save"), javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dlg.getDialogPane().getButtonTypes().addAll(saveType,
                javafx.scene.control.ButtonType.CANCEL);

        // ------------ Campos comunes (cualquier kind) ------------
        TextField nameField = new TextField(existing == null ? "" : existing.name());
        nameField.setPromptText(isSales
                ? "Iguala mensual Acme SL" : "Alquiler oficina mensual");

        TextField descField = new TextField(existing == null ? "" : nullSafe(existing.description()));
        descField.setPromptText(t("recurring.field.description.hint"));

        javafx.scene.control.ComboBox<String> freqCombo =
                new javafx.scene.control.ComboBox<>();
        freqCombo.getItems().addAll("MONTHLY", "QUARTERLY", "YEARLY", "WEEKLY", "CUSTOM");
        localizeEnumCombo(freqCombo, "frequency");
        freqCombo.setValue(existing == null ? "MONTHLY" : existing.frequency());

        javafx.scene.control.Spinner<Integer> domSpinner = new javafx.scene.control.Spinner<>(1, 31,
                existing == null || existing.dayOfMonth() == null ? 1 : existing.dayOfMonth());
        domSpinner.setEditable(true);

        javafx.scene.control.Spinner<Integer> dowSpinner = new javafx.scene.control.Spinner<>(1, 7,
                existing == null || existing.dayOfWeek() == null ? 1 : existing.dayOfWeek());
        dowSpinner.setEditable(true);

        javafx.scene.control.Spinner<Integer> monthsSpinner = new javafx.scene.control.Spinner<>(1, 24,
                existing == null ? 1 : Math.max(1, existing.monthsBetween()));
        monthsSpinner.setEditable(true);

        DatePicker firstRunDate = new DatePicker(
                existing == null ? LocalDate.now().plusDays(1) : existing.nextRunDate());

        // ------------ Campos específicos según kind ------------
        TextField partyNifField = new TextField();
        TextField partyNameField = new TextField();
        TextField conceptField = new TextField();
        conceptField.setPromptText(t("recurring.field.concept.hint"));

        // SALES_INVOICE: una línea simple (descripción, cantidad, precio, IVA, retención)
        TextField lineDescField = new TextField();
        javafx.scene.control.Spinner<Double> qtySpinner = new javafx.scene.control.Spinner<>(0.01, 9999.0, 1.0, 1.0);
        qtySpinner.setEditable(true);
        javafx.scene.control.Spinner<Double> priceSpinner = new javafx.scene.control.Spinner<>(0.0, 999999.0, 0.0, 10.0);
        priceSpinner.setEditable(true);
        javafx.scene.control.Spinner<Double> vatSpinner = new javafx.scene.control.Spinner<>(0.0, 21.0, 21.0, 0.5);
        vatSpinner.setEditable(true);
        javafx.scene.control.Spinner<Double> retSpinner = new javafx.scene.control.Spinner<>(0.0, 30.0, 0.0, 1.0);
        retSpinner.setEditable(true);

        // PURCHASE: importe base / IVA / total
        TextField invoiceNumberField = new TextField();
        invoiceNumberField.setPromptText("ALQ-{YYYY}{MM}");
        javafx.scene.control.Spinner<Double> baseSpinner = new javafx.scene.control.Spinner<>(0.0, 999999.0, 0.0, 10.0);
        baseSpinner.setEditable(true);
        javafx.scene.control.Spinner<Double> vatPctSpinner = new javafx.scene.control.Spinner<>(0.0, 21.0, 21.0, 0.5);
        vatPctSpinner.setEditable(true);
        // GAS-9: cuenta de gasto (6xx) del recurrente PURCHASE (p.ej. 642 para
        // la cuota RETA). Vacío = cascada automática. Se rellena tras cargar el
        // plan; prefillExpCode guarda la cuenta al editar una plantilla.
        ComboBox<AccountSummary> recExpenseAccount = new ComboBox<>();
        recExpenseAccount.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(AccountSummary a) {
                return a == null ? "" : a.code() + " — " + a.name();
            }
            @Override public AccountSummary fromString(String s) { return null; }
        });
        recExpenseAccount.setMaxWidth(Double.MAX_VALUE);
        final String[] prefillExpCode = { null };

        // Si estamos editando, prellenar desde payloadJson
        if (existing != null && existing.payloadJson() != null) {
            try {
                String pj = existing.payloadJson();
                if (isSales) {
                    partyNifField.setText(extractStringField(pj, "customerNif"));
                    partyNameField.setText(extractStringField(pj, "customerLegalName"));
                    conceptField.setText(extractStringField(pj, "concept"));
                    // primera línea: extracción superficial
                    int li = pj.indexOf("\"lines\"");
                    if (li > 0) {
                        String tail = pj.substring(li);
                        lineDescField.setText(extractStringField(tail, "description"));
                        Double q = extractDoubleField(tail, "quantity");
                        if (q != null) qtySpinner.getValueFactory().setValue(q);
                        Double up = extractDoubleField(tail, "unitPrice");
                        if (up != null) priceSpinner.getValueFactory().setValue(up);
                        Double vp = extractDoubleField(tail, "vatPercent");
                        if (vp != null) vatSpinner.getValueFactory().setValue(vp);
                        Double rp = extractDoubleField(tail, "retentionPercent");
                        if (rp != null) retSpinner.getValueFactory().setValue(rp);
                    }
                } else {
                    partyNifField.setText(extractStringField(pj, "supplierNif"));
                    partyNameField.setText(extractStringField(pj, "supplierName"));
                    conceptField.setText(extractStringField(pj, "concept"));
                    invoiceNumberField.setText(extractStringField(pj, "invoiceNumber"));
                    Double b = extractDoubleField(pj, "baseAmount");
                    if (b != null) baseSpinner.getValueFactory().setValue(b);
                    Double vp = extractDoubleField(pj, "vatPercent");
                    if (vp != null) vatPctSpinner.getValueFactory().setValue(vp);
                    prefillExpCode[0] = extractStringField(pj, "expenseAccountCode");
                }
            } catch (Exception ignored) {
                // si el JSON viene raro, dejamos campos vacíos — el asesor
                // los rellena de cero
            }
        }

        // GAS-9: cargar cuentas 6xx para el selector (solo PURCHASE) y
        // seleccionar la de la plantilla si estamos editando.
        if (!isSales) {
            Task<java.util.List<AccountSummary>> recAccTask = new Task<>() {
                @Override protected java.util.List<AccountSummary> call() throws Exception {
                    return accountingApiClient.listAccounts(null);
                }
            };
            recAccTask.setOnSucceeded(ev -> {
                java.util.List<AccountSummary> sixxx = new java.util.ArrayList<>();
                for (var acc : recAccTask.getValue()) {
                    if (acc.code() != null && acc.code().startsWith("6")) sixxx.add(acc);
                }
                recExpenseAccount.getItems().setAll(sixxx);
                if (prefillExpCode[0] != null && !prefillExpCode[0].isBlank()) {
                    for (var acc : sixxx) {
                        if (prefillExpCode[0].equals(acc.code())) {
                            recExpenseAccount.getSelectionModel().select(acc);
                            break;
                        }
                    }
                }
            });
            start(recAccTask, "recurring-expense-accounts");
        }

        // ------------ Layout ------------
        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.setPadding(new Insets(16));

        int r = 0;
        grid.add(new Label(t("recurring.field.name")), 0, r);
        grid.add(nameField, 1, r++, 3, 1);
        grid.add(new Label(t("recurring.field.description")), 0, r);
        grid.add(descField, 1, r++, 3, 1);

        // Slice 3H-1 — Mostrar las opciones del ComboBox traducidas
        // (en el ComboBox van los códigos técnicos para no romper el
        // payload del backend, pero el render se traduce con
        // localizedFrequency).
        applyFrequencyComboCells(freqCombo);

        // Las etiquetas "Día del mes" y los Spinners dow/monthsBetween
        // dependen de la frecuencia elegida. En lugar de mostrar
        // "DoW / N meses" siempre, mostramos lo apropiado y ocultamos
        // lo que no aplica.
        Label dayLabel = new Label(t("recurring.freq.day"));
        Label dowLabel = new Label(t("recurring.field.day_of_week"));
        Label monthsLabel = new Label(t("recurring.field.months_between"));
        Runnable applyFreqVisibility = () -> {
            String f = freqCombo.getValue();
            boolean monthly = "MONTHLY".equals(f) || "CUSTOM".equals(f);
            boolean weekly = "WEEKLY".equals(f);
            boolean custom = "CUSTOM".equals(f);
            dayLabel.setManaged(monthly); dayLabel.setVisible(monthly);
            domSpinner.setManaged(monthly); domSpinner.setVisible(monthly);
            dowLabel.setManaged(weekly); dowLabel.setVisible(weekly);
            dowSpinner.setManaged(weekly); dowSpinner.setVisible(weekly);
            monthsLabel.setManaged(custom); monthsLabel.setVisible(custom);
            monthsSpinner.setManaged(custom); monthsSpinner.setVisible(custom);
        };
        freqCombo.valueProperty().addListener((o, a, b) -> applyFreqVisibility.run());
        applyFreqVisibility.run();

        grid.add(new Label(t("recurring.field.frequency")), 0, r);
        grid.add(freqCombo, 1, r);
        grid.add(dayLabel, 2, r);
        grid.add(domSpinner, 3, r++);

        grid.add(dowLabel, 0, r);
        grid.add(dowSpinner, 1, r);
        grid.add(monthsLabel, 2, r);
        grid.add(monthsSpinner, 3, r++);

        grid.add(new Label(t("recurring.field.first_run")), 0, r);
        grid.add(firstRunDate, 1, r++, 3, 1);

        Label sep = new Label(isSales
                ? t("recurring.section.sale_data") : t("recurring.section.expense_data"));
        sep.getStyleClass().add("text-bold");
        grid.add(sep, 0, r++, 4, 1);

        grid.add(new Label(isSales
                ? t("recurring.field.customer_nif")
                : t("recurring.field.supplier_nif")), 0, r);
        grid.add(partyNifField, 1, r++, 3, 1);

        grid.add(new Label(isSales
                ? t("recurring.field.customer_name")
                : t("recurring.field.supplier_name")), 0, r);
        grid.add(partyNameField, 1, r++, 3, 1);

        grid.add(new Label(t("recurring.field.concept")), 0, r);
        grid.add(buildConceptWithPlaceholders(conceptField), 1, r++, 3, 1);

        if (isSales) {
            grid.add(new Label(t("recurring.field.line_desc")), 0, r);
            grid.add(lineDescField, 1, r++, 3, 1);
            grid.add(new Label(t("recurring.field.quantity")), 0, r);
            grid.add(qtySpinner, 1, r);
            grid.add(new Label(t("recurring.field.unit_price")), 2, r);
            grid.add(priceSpinner, 3, r++);
            grid.add(new Label(t("recurring.field.vat_percent")), 0, r);
            grid.add(vatSpinner, 1, r);
            grid.add(new Label(t("recurring.field.retention_percent")), 2, r);
            grid.add(retSpinner, 3, r++);
        } else {
            grid.add(new Label(t("recurring.field.invoice_number")), 0, r);
            grid.add(invoiceNumberField, 1, r++, 3, 1);
            grid.add(new Label(t("recurring.field.expense_account")), 0, r);
            grid.add(recExpenseAccount, 1, r++, 3, 1);
            grid.add(new Label(t("recurring.field.base_amount")), 0, r);
            grid.add(baseSpinner, 1, r);
            grid.add(new Label(t("recurring.field.vat_percent")), 2, r);
            grid.add(vatPctSpinner, 3, r++);
        }

        Label placeholderHint = new Label(t("recurring.placeholders.hint"));
        placeholderHint.getStyleClass().addAll("muted", "small");
        placeholderHint.setWrapText(true);
        grid.add(placeholderHint, 0, r++, 4, 1);

        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setPrefSize(640, 560);
        dlg.getDialogPane().setContent(scroll);

        // ------------ Guardar ------------
        dlg.setResultConverter(bt -> bt);
        var result = dlg.showAndWait();
        if (result.isEmpty() || result.get() != saveType) return;

        // Slice 3O — Forzar commit de TODOS los Spinners del editor.
        // Sin esto, si el usuario escribió un importe a mano y no
        // tabuló antes de Guardar, getValue() devolvía 0 → el
        // recurrente se guardaba con base=0 y al ejecutar el cron
        // generaba líneas vacías ("Línea 1: la línea está vacía"
        // del backend). Aplica a SALES (qty/price/vat/ret) y a
        // PURCHASE (base/vatPct), además de los comunes (domSpinner,
        // dowSpinner, monthsSpinner).
        commitSpinner(domSpinner);
        commitSpinner(dowSpinner);
        commitSpinner(monthsSpinner);
        if (isSales) {
            commitSpinner(qtySpinner);
            commitSpinner(priceSpinner);
            commitSpinner(vatSpinner);
            commitSpinner(retSpinner);
        } else {
            commitSpinner(baseSpinner);
            commitSpinner(vatPctSpinner);
        }

        // Slice 3I — Validar campos críticos ANTES de mandar al
        // backend para evitar el round-trip 422 con mensajes
        // técnicos. El backend del recurrente SALES_INVOICE necesita
        // sí o sí customerNif + customerLegalName cuando no hay
        // customerId. Si falta el NIF, paramos aquí con alert claro.
        if (!validateSalesRecurringNif(kind,
                partyNifField.getText(), partyNameField.getText())) {
            return;
        }

        // Slice 3O — Validar también el importe base > 0 (PURCHASE)
        // o precio unitario > 0 (SALES). Sin esto, todas las líneas
        // del payload serían 0 y el backend devolvería "línea vacía".
        double checkAmount = isSales
                ? priceSpinner.getValue() * qtySpinner.getValue()
                : baseSpinner.getValue();
        if (checkAmount <= 0.0) {
            Alert a = new Alert(Alert.AlertType.WARNING,
                    t("recurring.validate.amount_required"),
                    ButtonType.OK);
            a.setHeaderText(t("recurring.validate.amount_required_header"));
            a.showAndWait();
            return;
        }

        // Construir JSON request
        StringBuilder body = new StringBuilder();
        body.append('{');
        appendJsonField(body, "kind", kind, true);
        appendJsonField(body, "name", nameField.getText(), false);
        if (!descField.getText().isBlank()) appendJsonField(body, "description", descField.getText(), false);
        appendJsonField(body, "frequency", freqCombo.getValue(), false);
        if ("MONTHLY".equals(freqCombo.getValue()) || "CUSTOM".equals(freqCombo.getValue())) {
            body.append(",\"dayOfMonth\":").append(domSpinner.getValue());
        }
        if ("WEEKLY".equals(freqCombo.getValue())) {
            body.append(",\"dayOfWeek\":").append(dowSpinner.getValue());
        }
        if ("CUSTOM".equals(freqCombo.getValue())) {
            body.append(",\"monthsBetween\":").append(monthsSpinner.getValue());
        }
        body.append(",\"firstRunDate\":\"").append(firstRunDate.getValue()).append('"');

        // Payload anidado según kind
        body.append(",\"payload\":{");
        if (isSales) {
            appendJsonField(body, "customerNif", partyNifField.getText(), true);
            appendJsonField(body, "customerLegalName", partyNameField.getText(), false);
            if (!conceptField.getText().isBlank())
                appendJsonField(body, "concept", conceptField.getText(), false);
            body.append(",\"lines\":[{");
            body.append("\"description\":").append(jsonString(lineDescField.getText()));
            body.append(",\"quantity\":").append(qtySpinner.getValue());
            body.append(",\"unitPrice\":").append(priceSpinner.getValue());
            body.append(",\"vatPercent\":").append(vatSpinner.getValue());
            body.append(",\"retentionPercent\":").append(retSpinner.getValue());
            body.append("}]");
        } else {
            appendJsonField(body, "supplierNif", partyNifField.getText(), true);
            appendJsonField(body, "supplierName", partyNameField.getText(), false);
            appendJsonField(body, "invoiceNumber", invoiceNumberField.getText(), false);
            if (!conceptField.getText().isBlank())
                appendJsonField(body, "concept", conceptField.getText(), false);
            double base = baseSpinner.getValue();
            double vatPct = vatPctSpinner.getValue();
            double vatAmt = Math.round(base * vatPct) / 100.0;
            double total = Math.round((base + vatAmt) * 100.0) / 100.0;
            body.append(",\"baseAmount\":").append(base);
            body.append(",\"vatPercent\":").append(vatPct);
            body.append(",\"vatAmount\":").append(vatAmt);
            body.append(",\"totalAmount\":").append(total);
            AccountSummary recAcc = recExpenseAccount.getSelectionModel().getSelectedItem();
            if (recAcc != null) appendJsonField(body, "expenseAccountCode", recAcc.code(), false);
        }
        body.append("}}");

        String jsonBody = body.toString();
        new Thread(() -> {
            try {
                // existing==null → modo crear puro (botón Nuevo).
                // existing!=null && id==null → modo crear desde candidato
                // pre-rellenado (Slice 3D); existing!=null && id!=null →
                // modo editar real (PUT).
                if (existing == null || existing.id() == null) {
                    accountingApiClient.createRecurring(jsonBody);
                } else {
                    accountingApiClient.updateRecurring(existing.id(), jsonBody);
                }
                // Slice 3X — emitir RefreshBus.TOPIC_RECURRING para que
                // cualquier sub-tab Recurrentes abierto se refresque sin
                // depender del callback onSaved (que solo conoce el sub
                // -tab desde el que abrieron el editor).
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_RECURRING);
                javafx.application.Platform.runLater(() -> {
                    if (onSaved != null) onSaved.run();
                });
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() -> new javafx.scene.control.Alert(
                        javafx.scene.control.Alert.AlertType.ERROR,
                        t("recurring.save.error") + ": " + ex.getMessage()).show());
            }
        }, "recurring-save").start();
    }

    private String nullSafe(String s) { return s == null ? "" : s; }

    /**
     * Slice 3M — Fuerza el commit del texto pendiente en un Spinner
     * editable. JavaFX no commitea hasta que el campo pierde el foco,
     * así que si el usuario escribe "295" y pulsa Guardar sin tabular
     * antes, getValue() devuelve el valor anterior (típicamente 0).
     * Esto causaba "Línea 1: la línea está vacía" en el backend.
     */
    private void commitSpinner(javafx.scene.control.Spinner<?> spinner) {
        if (spinner == null) return;
        var editor = spinner.getEditor();
        if (editor == null) return;
        try {
            String text = editor.getText();
            if (text == null || text.isBlank()) return;
            var converter = spinner.getValueFactory() == null
                    ? null : spinner.getValueFactory().getConverter();
            if (converter == null) return;
            Object parsed = converter.fromString(text);
            if (parsed != null) {
                @SuppressWarnings({"unchecked", "rawtypes"})
                javafx.scene.control.SpinnerValueFactory vf = spinner.getValueFactory();
                vf.setValue(parsed);
            }
        } catch (Exception ignored) {
            // si el texto no es parseable (ej. usuario escribió "abc"),
            // dejamos el valor anterior y la validación posterior se
            // encarga de avisar.
        }
    }

    /**
     * Slice 3I — Envuelve el TextField de Concepto con un MenuButton
     * de placeholders predictivos. El usuario pulsa "Insertar" y
     * elige el placeholder (mes, año, día, trimestre...) que se
     * inserta donde tenga el cursor.
     *
     * <p>Los placeholders se expanden en runtime en el backend al
     * ejecutar el cron — ver
     * {@code RecurringTaskService#expandPlaceholders}. Sincronizado
     * con la lista del backend.
     */
    private HBox buildConceptWithPlaceholders(TextField concept) {
        javafx.scene.control.MenuButton insertBtn =
                new javafx.scene.control.MenuButton("➕ " + t("recurring.placeholders.insert"));
        insertBtn.setTooltip(legibleTooltip(t("recurring.placeholders.hint")));
        // Slice 3R-fix — trackear la última posición conocida del
        // caret MIENTRAS el TextField tiene foco. Sin esto, si el
        // usuario nunca enfocó el TextField (abre editor → click
        // directo en MenuButton), getCaretPosition() devuelve 0 y
        // el placeholder se inserta al principio.
        final int[] lastCaret = { -1 };
        concept.caretPositionProperty().addListener((obs, oldV, newV) -> {
            if (concept.isFocused() && newV != null) {
                lastCaret[0] = newV.intValue();
            }
        });
        concept.focusedProperty().addListener((obs, was, isNow) -> {
            if (isNow) lastCaret[0] = concept.getCaretPosition();
        });
        String[][] phs = {
                {"{MES}", "junio (nombre del mes en minúsculas)"},
                {"{MES_MAY}", "Junio (capitalizado)"},
                {"{MM}", "06 (mes con cero)"},
                {"{M}", "6 (mes sin cero)"},
                {"{YYYY}", "2026 (año largo)"},
                {"{YY}", "26 (año corto)"},
                {"{AÑO}", "2026 (alias de {YYYY})"},
                {"{DD}", "07 (día con cero)"},
                {"{D}", "7 (día sin cero)"},
                {"{T}", "T2 (trimestre, T1-T4)"},
                {"{Q}", "Q2 (trimestre, Q1-Q4)"}};
        for (String[] ph : phs) {
            javafx.scene.control.MenuItem item =
                    new javafx.scene.control.MenuItem(ph[0] + "  →  " + ph[1]);
            item.setOnAction(e -> {
                String text = concept.getText() == null ? "" : concept.getText();
                // Si el usuario nunca tocó el TextField, insertar al
                // FINAL (no al principio) — es lo que la mayoría
                // espera al pulsar "Insertar placeholder" sin haber
                // posicionado el cursor antes.
                int caret = lastCaret[0] >= 0 ? lastCaret[0] : text.length();
                if (caret > text.length()) caret = text.length();
                concept.setText(text.substring(0, caret) + ph[0] + text.substring(caret));
                int newCaret = caret + ph[0].length();
                lastCaret[0] = newCaret;
                concept.positionCaret(newCaret);
                concept.requestFocus();
            });
            insertBtn.getItems().add(item);
        }
        HBox row = new HBox(6, concept, insertBtn);
        HBox.setHgrow(concept, Priority.ALWAYS);
        return row;
    }

    /**
     * Slice 3I — Validador del NIF cliente antes de guardar una venta
     * recurrente. Evita el round-trip al backend que devolvía 422
     * cuando el NIF estaba vacío. Llamado desde showRecurringEditor.
     */
    private boolean validateSalesRecurringNif(String kind, String partyNif, String partyName) {
        if (!"SALES_INVOICE".equals(kind)) return true;
        if (partyNif != null && !partyNif.isBlank()) return true;
        if (partyName == null || partyName.isBlank()) return true; // ya da otro error
        Alert a = new Alert(Alert.AlertType.WARNING,
                t("recurring.validate.nif_required"),
                ButtonType.OK);
        a.setHeaderText(t("recurring.validate.nif_required_header"));
        a.showAndWait();
        return false;
    }

    /**
     * Slice 3F — Editor de "Pago periódico sin factura". Pensado para
     * gastos que se cargan en el banco sin que llegue factura ni recibo:
     * cuota autónomo TGSS, comisiones bancarias mensuales, modelos AEAT,
     * cuotas de préstamo, etc.
     *
     * <p>Genera un RecurringTask de kind=JOURNAL_ENTRY cuyo payload
     * tiene 2 líneas balanceadas:
     * <pre>
     *   DEBE  gastoCode      importe
     *   HABER bancoCode      importe
     * </pre>
     * El backend resuelve los códigos a IDs reales del PGC del tenant
     * en runtime (Slice 3F-1a).
     *
     * <p>Campos: nombre + descripción + frecuencia (combo) + día +
     * primera ejecución + concepto + cuenta gasto (código) + cuenta
     * banco (código) + importe.
     */
    private void showJournalEntryRecurringEditor(
            com.benjagest.ui.model.AccountingModels.RecurringTask existing,
            Runnable onSaved) {
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dlg = new javafx.scene.control.Dialog<>();
        dlg.setTitle(existing == null || existing.id() == null
                ? t("recurring.new.journal_entry")
                : t("recurring.edit") + " — " + existing.name());

        javafx.scene.control.ButtonType saveType = new javafx.scene.control.ButtonType(
                t("button.save"), javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dlg.getDialogPane().getButtonTypes().addAll(saveType,
                javafx.scene.control.ButtonType.CANCEL);

        // Campos comunes
        TextField nameField = new TextField(existing == null ? "" : nullSafe(existing.name()));
        nameField.setPromptText("Cuota autónomo mensual");

        TextField descField = new TextField(existing == null ? "" : nullSafe(existing.description()));
        descField.setPromptText(t("recurring.field.description.hint"));

        javafx.scene.control.ComboBox<String> freqCombo = new javafx.scene.control.ComboBox<>();
        freqCombo.getItems().addAll("MONTHLY", "QUARTERLY", "YEARLY", "WEEKLY", "CUSTOM");
        localizeEnumCombo(freqCombo, "frequency");
        freqCombo.setValue(existing == null ? "MONTHLY" : existing.frequency());
        applyFrequencyComboCells(freqCombo);

        javafx.scene.control.Spinner<Integer> domSpinner = new javafx.scene.control.Spinner<>(
                1, 31, existing == null || existing.dayOfMonth() == null ? 1 : existing.dayOfMonth());
        domSpinner.setEditable(true);

        DatePicker firstRunDate = new DatePicker(
                existing == null ? LocalDate.now().plusDays(1) : existing.nextRunDate());

        TextField conceptField = new TextField();
        conceptField.setPromptText(t("recurring.field.concept.hint"));

        // Slice 3H-5 — En lugar de pedir el código PGC en un TextField
        // (que el empresario no conoce), ofrecemos un ComboBox editable
        // con TODAS las cuentas habituales para pagos sin factura, ya
        // etiquetadas en lenguaje natural. El asesor que prefiera
        // escribir el código directamente también puede.
        javafx.scene.control.ComboBox<String> expenseAccountField =
                buildExpenseAccountCombo();
        javafx.scene.control.ComboBox<String> bankAccountField =
                buildBankAccountCombo();

        javafx.scene.control.Spinner<Double> amountSpinner =
                new javafx.scene.control.Spinner<>(0.0, 999999.0, 0.0, 10.0);
        amountSpinner.setEditable(true);

        // Slice 3J — IVA y retención. Muchos pagos sin factura sí los
        // llevan: una iguala de asesoría tiene IVA 21% + retención IRPF
        // 15%; un alquiler tiene IVA 21% + retención 19%. La cuota
        // autónomo no lleva ni uno ni otro (default 0).
        javafx.scene.control.Spinner<Double> vatPercentSpinner =
                new javafx.scene.control.Spinner<>(0.0, 21.0, 0.0, 0.5);
        vatPercentSpinner.setEditable(true);
        javafx.scene.control.Spinner<Double> retentionPercentSpinner =
                new javafx.scene.control.Spinner<>(0.0, 30.0, 0.0, 1.0);
        retentionPercentSpinner.setEditable(true);

        // Label "Total a pagar" que recalcula dinámicamente.
        Label totalLabel = new Label("0,00 €");
        totalLabel.getStyleClass().add("text-bold");
        Runnable recomputeTotal = () -> {
            double base = amountSpinner.getValue() == null ? 0 : amountSpinner.getValue();
            double vat = vatPercentSpinner.getValue() == null ? 0 : vatPercentSpinner.getValue();
            double ret = retentionPercentSpinner.getValue() == null ? 0 : retentionPercentSpinner.getValue();
            double total = base + Math.round(base * vat) / 100.0 - Math.round(base * ret) / 100.0;
            totalLabel.setText(String.format("%.2f €", total));
        };
        amountSpinner.valueProperty().addListener((o, a, b) -> recomputeTotal.run());
        vatPercentSpinner.valueProperty().addListener((o, a, b) -> recomputeTotal.run());
        retentionPercentSpinner.valueProperty().addListener((o, a, b) -> recomputeTotal.run());

        // Pre-rellenar desde payloadJson si estamos editando.
        if (existing != null && existing.payloadJson() != null) {
            String pj = existing.payloadJson();
            conceptField.setText(extractStringField(pj, "concept"));
            // El payload lleva: baseAmount, vatPercent, retentionPercent,
            // expenseAccountCode, bankAccountCode. Si encuentro estos
            // campos, los uso (formato nuevo). Si no, caigo al formato
            // antiguo basado en lines[].
            String base = extractStringField(pj, "baseAmount");
            if (base != null && !base.isBlank()) {
                try { amountSpinner.getValueFactory().setValue(Double.parseDouble(base)); }
                catch (NumberFormatException ignored) {}
                Double vp = extractDoubleField(pj, "vatPercent");
                if (vp != null) vatPercentSpinner.getValueFactory().setValue(vp);
                Double rp = extractDoubleField(pj, "retentionPercent");
                if (rp != null) retentionPercentSpinner.getValueFactory().setValue(rp);
                String exp = extractStringField(pj, "expenseAccountCode");
                String bnk = extractStringField(pj, "bankAccountCode");
                if (exp != null && !exp.isBlank()) expenseAccountField.setValue(exp);
                if (bnk != null && !bnk.isBlank()) bankAccountField.setValue(bnk);
            } else {
                // Formato antiguo: extraer desde lines[]
                int firstLine = pj.indexOf("\"lines\"");
                if (firstLine > 0) {
                    String tail = pj.substring(firstLine);
                    int firstAcc = tail.indexOf("accountCode");
                    if (firstAcc > 0) {
                        expenseAccountField.setValue(extractStringField(
                                tail.substring(firstAcc), "accountCode"));
                        int lastAcc = tail.lastIndexOf("accountCode");
                        if (lastAcc > firstAcc) {
                            bankAccountField.setValue(extractStringField(
                                    tail.substring(lastAcc), "accountCode"));
                        }
                    }
                    Double d = extractDoubleField(tail, "debit");
                    if (d != null && d > 0) amountSpinner.getValueFactory().setValue(d);
                }
            }
            recomputeTotal.run();
        }

        GridPane grid = new GridPane();
        grid.setHgap(10); grid.setVgap(8); grid.setPadding(new Insets(16));
        int r = 0;
        grid.add(new Label(t("recurring.field.name")), 0, r);
        grid.add(nameField, 1, r++, 3, 1);
        grid.add(new Label(t("recurring.field.description")), 0, r);
        grid.add(descField, 1, r++, 3, 1);
        grid.add(new Label(t("recurring.field.frequency")), 0, r);
        grid.add(freqCombo, 1, r);
        grid.add(new Label(t("recurring.freq.day")), 2, r);
        grid.add(domSpinner, 3, r++);
        grid.add(new Label(t("recurring.field.first_run")), 0, r);
        grid.add(firstRunDate, 1, r++, 3, 1);

        Label sep = new Label(t("recurring.section.payment_data"));
        sep.getStyleClass().add("text-bold");
        grid.add(sep, 0, r++, 4, 1);

        grid.add(new Label(t("recurring.field.concept")), 0, r);
        grid.add(buildConceptWithPlaceholders(conceptField), 1, r++, 3, 1);
        grid.add(new Label(t("recurring.field.expense_account")), 0, r);
        grid.add(expenseAccountField, 1, r++, 3, 1);
        grid.add(new Label(t("recurring.field.bank_account")), 0, r);
        grid.add(bankAccountField, 1, r++, 3, 1);
        grid.add(new Label(t("recurring.field.amount") + " (base)"), 0, r);
        grid.add(amountSpinner, 1, r);
        grid.add(new Label(t("recurring.field.vat_percent")), 2, r);
        grid.add(vatPercentSpinner, 3, r++);

        grid.add(new Label(t("recurring.field.retention_percent")), 0, r);
        grid.add(retentionPercentSpinner, 1, r);
        grid.add(new Label(t("recurring.field.total_to_pay")), 2, r);
        grid.add(totalLabel, 3, r++);

        Label hint = new Label(t("recurring.journal_entry.hint"));
        hint.getStyleClass().addAll("muted", "small");
        hint.setWrapText(true);
        grid.add(hint, 0, r++, 4, 1);

        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setPrefSize(620, 480);
        dlg.getDialogPane().setContent(scroll);
        dlg.setResultConverter(bt -> bt);
        var result = dlg.showAndWait();
        if (result.isEmpty() || result.get() != saveType) return;

        // Slice 3M — Forzar commit del texto pendiente en los Spinners
        // ANTES de leer getValue(). JavaFX no commitea el texto editado
        // hasta que el campo pierde el foco; si el usuario escribe
        // "295" y pulsa "Guardar" sin tabular, getValue() devuelve el
        // valor anterior (0.0) → líneas vacías y el backend dice
        // "Línea 1: la línea está vacía".
        commitSpinner(amountSpinner);
        commitSpinner(vatPercentSpinner);
        commitSpinner(retentionPercentSpinner);
        commitSpinner(domSpinner);

        // Validar que el importe es > 0 — si no, alert claro en lugar
        // de mandar al backend con 0 y recibir el mensaje genérico.
        if (amountSpinner.getValue() == null
                || amountSpinner.getValue() <= 0.0) {
            Alert a = new Alert(Alert.AlertType.WARNING,
                    t("recurring.validate.amount_required"),
                    ButtonType.OK);
            a.setHeaderText(t("recurring.validate.amount_required_header"));
            a.showAndWait();
            return;
        }

        // Slice 3J-2 — Build JSON request con IVA y retención.
        // Genera 2/3/4 líneas en el asiento según los porcentajes:
        //
        //   base                                → DEBE cuenta gasto
        //   if (iva > 0): vatAmount             → DEBE 472 IVA soportado
        //   if (ret > 0): retAmount             → HABER 4751 H.P. retenc.
        //   total a pagar (base + iva - ret)    → HABER cuenta banco
        //
        // El backend resuelve los códigos a UUIDs reales con
        // resolveAccountIdByCode (Slice 3F-1a). 472 y 4751 son
        // estándar PGC PYMES (sembrados por V46).
        double base = amountSpinner.getValue();
        double vatPct = vatPercentSpinner.getValue();
        double retPct = retentionPercentSpinner.getValue();
        double vatAmount = Math.round(base * vatPct) / 100.0;
        double retAmount = Math.round(base * retPct) / 100.0;
        double totalToPay = base + vatAmount - retAmount;
        String expAcc = extractAccountCode(expenseAccountField);
        String bankAcc = extractAccountCode(bankAccountField);
        String concept = conceptField.getText();
        String conceptStr = concept == null ? "" : concept;

        StringBuilder body = new StringBuilder();
        body.append('{');
        appendJsonField(body, "kind", "JOURNAL_ENTRY", true);
        appendJsonField(body, "name", nameField.getText(), false);
        if (!descField.getText().isBlank())
            appendJsonField(body, "description", descField.getText(), false);
        appendJsonField(body, "frequency", freqCombo.getValue(), false);
        if ("MONTHLY".equals(freqCombo.getValue()) || "CUSTOM".equals(freqCombo.getValue())) {
            body.append(",\"dayOfMonth\":").append(domSpinner.getValue());
        }
        body.append(",\"firstRunDate\":\"").append(firstRunDate.getValue()).append('"');
        body.append(",\"payload\":{");
        appendJsonField(body, "concept", conceptStr, true);
        // Metadatos para que el editor pueda re-prellenar los campos al
        // editar (Slice 3J-2). El backend los ignora — solo lee "lines".
        body.append(",\"baseAmount\":\"").append(base).append('"');
        body.append(",\"vatPercent\":").append(vatPct);
        body.append(",\"retentionPercent\":").append(retPct);
        appendJsonField(body, "expenseAccountCode", expAcc, false);
        appendJsonField(body, "bankAccountCode", bankAcc, false);

        body.append(",\"lines\":[");
        boolean firstLine = true;
        // Línea 1: DEBE cuenta gasto, importe = base
        body.append("{\"accountCode\":").append(jsonString(expAcc))
                .append(",\"description\":").append(jsonString(conceptStr))
                .append(",\"debit\":").append(base).append(",\"credit\":0}");
        firstLine = false;
        // Línea 2 (opcional): DEBE 472 IVA soportado
        if (vatAmount > 0) {
            body.append(",{\"accountCode\":\"472\"")
                    .append(",\"description\":").append(jsonString(conceptStr + " (IVA " + vatPct + "%)"))
                    .append(",\"debit\":").append(vatAmount).append(",\"credit\":0}");
        }
        // Línea 3 (opcional): HABER 4751 H.P. retenciones
        if (retAmount > 0) {
            body.append(",{\"accountCode\":\"4751\"")
                    .append(",\"description\":").append(jsonString(conceptStr + " (Retención " + retPct + "%)"))
                    .append(",\"debit\":0,\"credit\":").append(retAmount).append('}');
        }
        // Línea final: HABER cuenta banco, importe = total a pagar
        body.append(",{\"accountCode\":").append(jsonString(bankAcc))
                .append(",\"description\":").append(jsonString(conceptStr))
                .append(",\"debit\":0,\"credit\":").append(totalToPay).append('}');
        body.append(']');
        body.append("}}");

        String jsonBody = body.toString();
        new Thread(() -> {
            try {
                if (existing == null || existing.id() == null) {
                    accountingApiClient.createRecurring(jsonBody);
                } else {
                    accountingApiClient.updateRecurring(existing.id(), jsonBody);
                }
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_RECURRING);
                javafx.application.Platform.runLater(() -> {
                    if (onSaved != null) onSaved.run();
                });
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() -> new javafx.scene.control.Alert(
                        javafx.scene.control.Alert.AlertType.ERROR,
                        t("recurring.save.error") + ": " + ex.getMessage()).show());
            }
        }, "recurring-save-je").start();
    }

    /**
     * Slice 3S — Editor de recurrentes contables puros para shadow
     * companies. Genera kind=ACCOUNTING_INCOME o ACCOUNTING_EXPENSE
     * con payload completo (partyNif, partyName, base, vat, ret,
     * counterAccountCode). El backend construye el asiento de N líneas
     * con la cuenta del tercero auto-resuelta.
     *
     * <p>Diferencia clave con {@link #showJournalEntryRecurringEditor}:
     * éste lleva NIF + Nombre del tercero (cliente o proveedor) → la
     * cuenta 430.XXX o 410.XXX se crea automáticamente. Y NO lleva
     * cuenta de banco — el asiento NO se cobra/paga aún, solo se
     * devenga. El cobro/pago se hace después contra el banco vía
     * otro asiento o conciliación bancaria.
     */
    private void showAccountingRecurringEditor(
            String kind,
            com.benjagest.ui.model.AccountingModels.RecurringTask existing,
            Runnable onSaved) {
        boolean income = "ACCOUNTING_INCOME".equals(kind);
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dlg = new javafx.scene.control.Dialog<>();
        dlg.setTitle(existing == null || existing.id() == null
                ? (income ? t("recurring.new.accounting_income")
                          : t("recurring.new.accounting_expense"))
                : t("recurring.edit") + " — " + existing.name());

        javafx.scene.control.ButtonType saveType = new javafx.scene.control.ButtonType(
                t("button.save"), javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        dlg.getDialogPane().getButtonTypes().addAll(saveType,
                javafx.scene.control.ButtonType.CANCEL);

        TextField nameField = new TextField(existing == null ? "" : nullSafe(existing.name()));
        nameField.setPromptText(income ? "Iguala mensual cliente X" : "Alquiler oficina");

        TextField descField = new TextField(existing == null ? "" : nullSafe(existing.description()));
        descField.setPromptText(t("recurring.field.description.hint"));

        javafx.scene.control.ComboBox<String> freqCombo = new javafx.scene.control.ComboBox<>();
        freqCombo.getItems().addAll("MONTHLY", "QUARTERLY", "YEARLY", "WEEKLY", "CUSTOM");
        localizeEnumCombo(freqCombo, "frequency");
        freqCombo.setValue(existing == null ? "MONTHLY" : existing.frequency());
        applyFrequencyComboCells(freqCombo);

        javafx.scene.control.Spinner<Integer> domSpinner = new javafx.scene.control.Spinner<>(
                1, 31, existing == null || existing.dayOfMonth() == null ? 1 : existing.dayOfMonth());
        domSpinner.setEditable(true);

        DatePicker firstRunDate = new DatePicker(
                existing == null ? LocalDate.now().plusDays(1) : existing.nextRunDate());

        TextField partyNifField = new TextField();
        partyNifField.setPromptText("B12345678");
        TextField partyNameField = new TextField();
        partyNameField.setPromptText(income ? "Razón social del cliente" : "Razón social del proveedor");

        TextField conceptField = new TextField();
        conceptField.setPromptText(t("recurring.field.concept.hint"));

        javafx.scene.control.ComboBox<String> counterAccountField =
                income ? buildIncomeAccountCombo() : buildExpenseAccountCombo();

        javafx.scene.control.Spinner<Double> baseSpinner =
                new javafx.scene.control.Spinner<>(0.0, 999999.0, 0.0, 10.0);
        baseSpinner.setEditable(true);
        javafx.scene.control.Spinner<Double> vatPercentSpinner =
                new javafx.scene.control.Spinner<>(0.0, 21.0, 21.0, 0.5);
        vatPercentSpinner.setEditable(true);
        javafx.scene.control.Spinner<Double> retentionPercentSpinner =
                new javafx.scene.control.Spinner<>(0.0, 30.0, 0.0, 1.0);
        retentionPercentSpinner.setEditable(true);

        Label totalLabel = new Label("0,00 €");
        totalLabel.getStyleClass().add("text-bold");
        Runnable recomputeTotal = () -> {
            double base = baseSpinner.getValue() == null ? 0 : baseSpinner.getValue();
            double vat = vatPercentSpinner.getValue() == null ? 0 : vatPercentSpinner.getValue();
            double ret = retentionPercentSpinner.getValue() == null ? 0 : retentionPercentSpinner.getValue();
            double total = base + Math.round(base * vat) / 100.0 - Math.round(base * ret) / 100.0;
            totalLabel.setText(String.format("%.2f €", total));
        };
        baseSpinner.valueProperty().addListener((o, a, b) -> recomputeTotal.run());
        vatPercentSpinner.valueProperty().addListener((o, a, b) -> recomputeTotal.run());
        retentionPercentSpinner.valueProperty().addListener((o, a, b) -> recomputeTotal.run());

        // Pre-rellenar desde payloadJson si estamos editando.
        if (existing != null && existing.payloadJson() != null) {
            String pj = existing.payloadJson();
            partyNifField.setText(nullSafe(extractStringField(pj, "partyNif")));
            partyNameField.setText(nullSafe(extractStringField(pj, "partyName")));
            conceptField.setText(nullSafe(extractStringField(pj, "concept")));
            String counterCode = extractStringField(pj, "counterAccountCode");
            if (counterCode != null && !counterCode.isBlank()) counterAccountField.setValue(counterCode);
            String base = extractStringField(pj, "baseAmount");
            if (base != null && !base.isBlank()) {
                try { baseSpinner.getValueFactory().setValue(Double.parseDouble(base)); }
                catch (NumberFormatException ignored) {}
            }
            Double vp = extractDoubleField(pj, "vatPercent");
            if (vp != null) vatPercentSpinner.getValueFactory().setValue(vp);
            Double rp = extractDoubleField(pj, "retentionPercent");
            if (rp != null) retentionPercentSpinner.getValueFactory().setValue(rp);
            recomputeTotal.run();
        }

        GridPane grid = new GridPane();
        grid.setHgap(10); grid.setVgap(8); grid.setPadding(new Insets(16));
        int r = 0;
        grid.add(new Label(t("recurring.field.name")), 0, r);
        grid.add(nameField, 1, r++, 3, 1);
        grid.add(new Label(t("recurring.field.description")), 0, r);
        grid.add(descField, 1, r++, 3, 1);
        grid.add(new Label(t("recurring.field.frequency")), 0, r);
        grid.add(freqCombo, 1, r);
        grid.add(new Label(t("recurring.freq.day")), 2, r);
        grid.add(domSpinner, 3, r++);
        grid.add(new Label(t("recurring.field.first_run")), 0, r);
        grid.add(firstRunDate, 1, r++, 3, 1);

        Label sepParty = new Label(income
                ? t("recurring.section.customer_data")
                : t("recurring.section.supplier_data"));
        sepParty.getStyleClass().add("text-bold");
        grid.add(sepParty, 0, r++, 4, 1);
        grid.add(new Label(t("recurring.field.party_nif")), 0, r);
        grid.add(partyNifField, 1, r);
        grid.add(new Label(t("recurring.field.party_name")), 2, r);
        grid.add(partyNameField, 3, r++);

        Label sepFiscal = new Label(t("recurring.section.fiscal_data"));
        sepFiscal.getStyleClass().add("text-bold");
        grid.add(sepFiscal, 0, r++, 4, 1);
        grid.add(new Label(t("recurring.field.concept")), 0, r);
        grid.add(buildConceptWithPlaceholders(conceptField), 1, r++, 3, 1);
        grid.add(new Label(income
                ? t("recurring.field.income_account")
                : t("recurring.field.expense_account")), 0, r);
        grid.add(counterAccountField, 1, r++, 3, 1);
        grid.add(new Label(t("recurring.field.base_amount")), 0, r);
        grid.add(baseSpinner, 1, r);
        grid.add(new Label(t("recurring.field.vat_percent")), 2, r);
        grid.add(vatPercentSpinner, 3, r++);
        grid.add(new Label(t("recurring.field.retention_percent")), 0, r);
        grid.add(retentionPercentSpinner, 1, r);
        grid.add(new Label(income
                ? t("recurring.field.total_to_collect")
                : t("recurring.field.total_to_pay")), 2, r);
        grid.add(totalLabel, 3, r++);

        Label hint = new Label(income
                ? t("recurring.accounting_income.hint")
                : t("recurring.accounting_expense.hint"));
        hint.getStyleClass().addAll("muted", "small");
        hint.setWrapText(true);
        grid.add(hint, 0, r++, 4, 1);

        ScrollPane scroll = new ScrollPane(grid);
        scroll.setFitToWidth(true);
        scroll.setPrefSize(700, 540);
        dlg.getDialogPane().setContent(scroll);
        dlg.setResultConverter(bt -> bt);
        var result = dlg.showAndWait();
        if (result.isEmpty() || result.get() != saveType) return;

        commitSpinner(baseSpinner);
        commitSpinner(vatPercentSpinner);
        commitSpinner(retentionPercentSpinner);
        commitSpinner(domSpinner);

        // Validaciones mínimas
        if (partyNameField.getText() == null || partyNameField.getText().isBlank()) {
            new Alert(Alert.AlertType.WARNING,
                    t("recurring.validate.party_name_required"),
                    ButtonType.OK).showAndWait();
            return;
        }
        if (baseSpinner.getValue() == null || baseSpinner.getValue() <= 0.0) {
            new Alert(Alert.AlertType.WARNING,
                    t("recurring.validate.amount_required"),
                    ButtonType.OK).showAndWait();
            return;
        }

        double base = baseSpinner.getValue();
        double vatPct = vatPercentSpinner.getValue();
        double retPct = retentionPercentSpinner.getValue();
        String counterCode = extractAccountCode(counterAccountField);
        if (counterCode == null || counterCode.isBlank()) {
            counterCode = income ? "705" : "629";
        }
        String concept = conceptField.getText() == null ? "" : conceptField.getText();

        StringBuilder body = new StringBuilder();
        body.append('{');
        appendJsonField(body, "kind", kind, true);
        appendJsonField(body, "name", nameField.getText(), false);
        if (!descField.getText().isBlank())
            appendJsonField(body, "description", descField.getText(), false);
        appendJsonField(body, "frequency", freqCombo.getValue(), false);
        if ("MONTHLY".equals(freqCombo.getValue()) || "CUSTOM".equals(freqCombo.getValue())) {
            body.append(",\"dayOfMonth\":").append(domSpinner.getValue());
        }
        body.append(",\"firstRunDate\":\"").append(firstRunDate.getValue()).append('"');
        body.append(",\"payload\":{");
        appendJsonField(body, "partyNif", partyNifField.getText(), true);
        appendJsonField(body, "partyName", partyNameField.getText(), false);
        appendJsonField(body, "concept", concept, false);
        appendJsonField(body, "counterAccountCode", counterCode, false);
        body.append(",\"baseAmount\":\"").append(base).append('"');
        body.append(",\"vatPercent\":").append(vatPct);
        body.append(",\"retentionPercent\":").append(retPct);
        body.append("}}");

        String jsonBody = body.toString();
        new Thread(() -> {
            try {
                if (existing == null || existing.id() == null) {
                    accountingApiClient.createRecurring(jsonBody);
                } else {
                    accountingApiClient.updateRecurring(existing.id(), jsonBody);
                }
                com.benjagest.ui.support.RefreshBus.emit(
                        com.benjagest.ui.support.RefreshBus.TOPIC_RECURRING);
                javafx.application.Platform.runLater(() -> {
                    if (onSaved != null) onSaved.run();
                });
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() -> new javafx.scene.control.Alert(
                        javafx.scene.control.Alert.AlertType.ERROR,
                        t("recurring.save.error") + ": " + ex.getMessage()).show());
            }
        }, "recurring-save-acc").start();
    }

    private String jsonString(String raw) {
        if (raw == null) return "\"\"";
        StringBuilder sb = new StringBuilder("\"");
        for (char c : raw.toCharArray()) {
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> sb.append(c);
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private void appendJsonField(StringBuilder b, String key, String value, boolean first) {
        if (!first) b.append(',');
        b.append('"').append(key).append("\":").append(jsonString(value));
    }

    private String extractStringField(String json, String key) {
        if (json == null) return "";
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\""
        ).matcher(json);
        return m.find() ? m.group(1).replace("\\\"", "\"") : "";
    }

    private Double extractDoubleField(String json, String key) {
        if (json == null) return null;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "\"" + java.util.regex.Pattern.quote(key) + "\"\\s*:\\s*([-\\d.]+)"
        ).matcher(json);
        try { return m.find() ? Double.valueOf(m.group(1)) : null; }
        catch (NumberFormatException ex) { return null; }
    }

    /**
     * Banner accionable (Slice 3D-2) que aparece arriba del listado de
     * Facturas / Compras cuando el backend detecta facturas repetidas
     * con el mismo NIF + mismo importe. Patrón visual del Slice 3B
     * (Hyperlinks azules). Si no hay candidatos, el banner se oculta
     * solo (managed=false → no ocupa hueco).
     *
     * @param kind  "SALES_INVOICE" para arriba de Facturas, "PURCHASE"
     *              para arriba de Compras.
     */
    private Node buildRecurringCandidatesBanner(String kind) {
        // Tarde 2026-06-10 (feedback Benjamin): el Hyperlink antes
        // siempre se veía como "siempre activo" porque el banner ocultaba
        // el contenedor pero no quedaba claro al usuario. Lo cambiamos
        // por un Button con estilo destacado, y el banner ENTERO solo
        // aparece cuando hay candidatos (managed/visible coordinados).
        Label icon = new Label("🔁");
        icon.setStyle("-fx-font-size: 18px;");
        Label msg = new Label();
        msg.getStyleClass().add("muted");
        msg.setWrapText(true);
        HBox.setHgrow(msg, Priority.ALWAYS);
        Button reviewBtn = new Button(t("recurring.candidates.review"));
        reviewBtn.setGraphic(icon("fas-search"));
        reviewBtn.getStyleClass().add("button-primary");
        HBox content = new HBox(8, icon, msg, reviewBtn);
        content.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        content.setPadding(new Insets(8, 12, 8, 12));
        content.setStyle("-fx-background-color: #eef3f8; -fx-background-radius: 8;");
        content.setManaged(false);
        content.setVisible(false);

        Runnable[] refreshHolder = new Runnable[1];
        refreshHolder[0] = () -> new Thread(() -> {
            try {
                var list = accountingApiClient.listRecurringCandidates(kind, 180);
                javafx.application.Platform.runLater(() -> {
                    if (list.isEmpty()) {
                        content.setManaged(false);
                        content.setVisible(false);
                    } else {
                        msg.setText(t("recurring.candidates.banner_text")
                                .replace("{n}", String.valueOf(list.size())));
                        reviewBtn.setOnAction(e ->
                                showRecurringCandidatesDialog(list, refreshHolder[0]));
                        content.setManaged(true);
                        content.setVisible(true);
                    }
                });
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() -> {
                    content.setManaged(false);
                    content.setVisible(false);
                });
            }
        }, "recurring-candidates-refresh").start();

        // REC-YA-EXISTE: crear, editar o borrar un recurrente (o una factura)
        // desde cualquier pantalla recalcula el aviso sin pulsar Refrescar.
        com.benjagest.ui.support.RefreshBus.subscribe(
                com.benjagest.ui.support.RefreshBus.TOPIC_RECURRING, refreshHolder[0], content);
        com.benjagest.ui.support.RefreshBus.subscribe(
                "SALES_INVOICE".equals(kind)
                        ? com.benjagest.ui.support.RefreshBus.TOPIC_SALES
                        : com.benjagest.ui.support.RefreshBus.TOPIC_PURCHASES,
                refreshHolder[0], content);
        refreshHolder[0].run();
        return content;
    }

    /**
     * Diálogo que lista los candidatos detectados. Cada fila tiene
     * un botón "Crear recurrente" que abre el editor pre-rellenado.
     * Al cerrar el editor con éxito, refresca este diálogo y el
     * banner.
     */
    private void showRecurringCandidatesDialog(
            java.util.List<com.benjagest.ui.model.AccountingModels.RecurringCandidate> candidates,
            Runnable bannerRefresh) {
        javafx.scene.control.Dialog<Void> dlg = new javafx.scene.control.Dialog<>();
        dlg.setTitle(t("recurring.candidates.title"));
        dlg.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);

        javafx.scene.control.TableView<com.benjagest.ui.model.AccountingModels.RecurringCandidate> table =
                new javafx.scene.control.TableView<>();
        table.setPlaceholder(new Label(t("recurring.candidates.empty")));
        table.setPrefSize(820, 380);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringCandidate, String> cParty =
                new javafx.scene.control.TableColumn<>(t("recurring.candidates.col.party"));
        cParty.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" :
                        (nullSafe(c.getValue().partyName())
                                + (c.getValue().partyNif() == null || c.getValue().partyNif().isBlank()
                                        ? "" : " (" + c.getValue().partyNif() + ")"))));
        cParty.setPrefWidth(280);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringCandidate, String> cAmount =
                new javafx.scene.control.TableColumn<>(t("recurring.candidates.col.amount"));
        cAmount.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null || c.getValue().totalAmount() == null ? ""
                        : c.getValue().totalAmount().toPlainString() + " €"));
        cAmount.setComparator(NUMERIC_STRING_COMPARATOR);
        cAmount.setPrefWidth(110);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringCandidate, Integer> cOcc =
                new javafx.scene.control.TableColumn<>(t("recurring.candidates.col.occurrences"));
        cOcc.setCellValueFactory(c -> new javafx.beans.property.SimpleObjectProperty<>(
                c.getValue() == null ? 0 : c.getValue().occurrences()));
        cOcc.setPrefWidth(90);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringCandidate, String> cFreq =
                new javafx.scene.control.TableColumn<>(t("recurring.candidates.col.freq"));
        cFreq.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" : localizedFrequency(c.getValue().suggestedFrequency())));
        cFreq.setPrefWidth(120);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.AccountingModels.RecurringCandidate, Void> cAction =
                new javafx.scene.control.TableColumn<>(t("recurring.candidates.col.action"));
        cAction.setCellFactory(c -> new javafx.scene.control.TableCell<com.benjagest.ui.model.AccountingModels.RecurringCandidate, Void>() {
            private final Button create = new Button(t("recurring.candidates.create"));
            private final Button silence = new Button(t("recurring.candidates.silence"));
            private final HBox box2 = new HBox(6, create, silence);
            {
                create.setGraphic(icon("fas-plus"));
                create.getStyleClass().add("button-primary");
                silence.setGraphic(icon("fas-volume-mute"));
                silence.getStyleClass().add("button-secondary");
            }
            @Override protected void updateItem(Void v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || getIndex() < 0 || getIndex() >= getTableView().getItems().size()) {
                    setGraphic((javafx.scene.Node) null);
                    return;
                }
                var cand = getTableView().getItems().get(getIndex());
                create.setOnAction(e -> {
                    dlg.close();
                    showRecurringEditorFromCandidate(cand, () -> {
                        if (bannerRefresh != null) bannerRefresh.run();
                    });
                });
                silence.setOnAction(e -> {
                    showRecurringSilenceDialog(cand, () -> {
                        // Reabre el diálogo con la lista actualizada.
                        dlg.close();
                        if (bannerRefresh != null) bannerRefresh.run();
                        reloadAndShowCandidatesDialog(cand.kind(), bannerRefresh);
                    });
                });
                setGraphic(box2);
            }
        });
        cAction.setPrefWidth(230);

        table.getColumns().add(cParty);
        table.getColumns().add(cAmount);
        table.getColumns().add(cOcc);
        table.getColumns().add(cFreq);
        table.getColumns().add(cAction);
        table.getItems().setAll(candidates);

        Label hint = new Label(t("recurring.candidates.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().addAll("muted", "small");

        Button viewIgnored = new Button(t("recurring.ignored.view"));
        viewIgnored.setGraphic(icon("fas-volume-mute"));
        viewIgnored.setOnAction(e -> showRecurringIgnoredDialog(() -> {
            // Si el usuario rehabilita algo, volvemos a cargar candidatos.
            String kind = candidates.isEmpty() ? "PURCHASE" : candidates.get(0).kind();
            dlg.close();
            if (bannerRefresh != null) bannerRefresh.run();
            reloadAndShowCandidatesDialog(kind, bannerRefresh);
        }));
        HBox topBar = new HBox(8, hint, new Region(), viewIgnored);
        HBox.setHgrow(topBar.getChildren().get(1), Priority.ALWAYS);

        VBox box = new VBox(8, topBar, table);
        box.setPadding(new Insets(8));
        dlg.getDialogPane().setContent(box);
        dlg.showAndWait();
    }

    /**
     * Recarga los candidatos del kind y reabre el diálogo principal.
     * Lo usamos tras silenciar / rehabilitar para que el usuario vea el
     * efecto inmediato sin tener que abrir y cerrar a mano.
     */
    private void reloadAndShowCandidatesDialog(String kind, Runnable bannerRefresh) {
        new Thread(() -> {
            try {
                var list = accountingApiClient.listRecurringCandidates(kind, 180);
                javafx.application.Platform.runLater(() ->
                        showRecurringCandidatesDialog(list, bannerRefresh));
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() ->
                        showError(t("recurring.candidates.reload.fail.title"),
                                ex.getMessage()));
            }
        }, "recurring-candidates-reload").start();
    }

    /**
     * Modal "Silenciar candidato": elige rango (1/3/6/12 meses /
     * indefinido) y razón opcional. Tras OK, llama al endpoint y
     * dispara {@code onDone}.
     */
    private void showRecurringSilenceDialog(
            com.benjagest.ui.model.AccountingModels.RecurringCandidate cand,
            Runnable onDone) {
        if (cand == null) return;
        javafx.scene.control.Dialog<javafx.scene.control.ButtonType> dlg =
                new javafx.scene.control.Dialog<>();
        dlg.setTitle(t("recurring.silence.title"));
        dlg.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.OK,
                javafx.scene.control.ButtonType.CANCEL);

        Label sub = new Label(t("recurring.silence.subtitle")
                + " " + nullSafe(cand.partyName())
                + " · " + (cand.totalAmount() == null ? "" : cand.totalAmount().toPlainString() + " €"));
        sub.setWrapText(true);

        javafx.scene.control.ComboBox<String> range = new javafx.scene.control.ComboBox<>();
        range.getItems().addAll("M1", "M3", "M6", "M12", "INF");
        range.setValue("M6");
        range.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String it, boolean empty) {
                super.updateItem(it, empty);
                setText(empty || it == null ? "" : silenceRangeLabel(it));
            }
        });
        range.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String it, boolean empty) {
                super.updateItem(it, empty);
                setText(empty || it == null ? "" : silenceRangeLabel(it));
            }
        });

        javafx.scene.control.TextArea reason = new javafx.scene.control.TextArea();
        reason.setPromptText(t("recurring.silence.reason.prompt"));
        reason.setPrefRowCount(3);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(8);
        grid.add(new Label(t("recurring.silence.range")), 0, 0);
        grid.add(range, 1, 0);
        grid.add(new Label(t("recurring.silence.reason")), 0, 1);
        grid.add(reason, 1, 1);

        VBox box = new VBox(10, sub, grid);
        box.setPadding(new Insets(8));
        dlg.getDialogPane().setContent(box);

        dlg.showAndWait().ifPresent(bt -> {
            if (bt != javafx.scene.control.ButtonType.OK) return;
            java.time.LocalDate until = switch (range.getValue()) {
                case "M1"  -> LocalDate.now().plusMonths(1);
                case "M3"  -> LocalDate.now().plusMonths(3);
                case "M6"  -> LocalDate.now().plusMonths(6);
                case "M12" -> LocalDate.now().plusMonths(12);
                default    -> null;
            };
            new Thread(() -> {
                try {
                    accountingApiClient.ignoreRecurringCandidate(
                            cand.kind(), cand.partyNif(), cand.partyName(),
                            cand.totalAmount(), until, reason.getText());
                    javafx.application.Platform.runLater(() -> {
                        if (onDone != null) onDone.run();
                    });
                } catch (Exception ex) {
                    javafx.application.Platform.runLater(() ->
                            showError(t("recurring.silence.fail.title"), ex.getMessage()));
                }
            }, "recurring-silence").start();
        });
    }

    private String silenceRangeLabel(String code) {
        return switch (code) {
            case "M1"  -> "1 " + t("recurring.silence.range.month");
            case "M3"  -> "3 " + t("recurring.silence.range.months");
            case "M6"  -> "6 " + t("recurring.silence.range.months");
            case "M12" -> "12 " + t("recurring.silence.range.months");
            case "INF" -> t("recurring.silence.range.indefinite");
            default    -> code;
        };
    }

    /**
     * Diálogo "Silenciados activos": tabla con columna "Rehabilitar"
     * por fila. Al rehabilitar uno, vuelve a aparecer en el detector.
     */
    private void showRecurringIgnoredDialog(Runnable onChanged) {
        javafx.scene.control.Dialog<Void> dlg = new javafx.scene.control.Dialog<>();
        dlg.setTitle(t("recurring.ignored.title"));
        dlg.getDialogPane().getButtonTypes().add(javafx.scene.control.ButtonType.CLOSE);

        javafx.scene.control.TableView<com.benjagest.ui.model.RecurringCandidateIgnoredEntry> table =
                new javafx.scene.control.TableView<>();
        table.setPlaceholder(new Label(t("recurring.ignored.empty")));
        table.setPrefSize(760, 320);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.RecurringCandidateIgnoredEntry, String> cKind =
                new javafx.scene.control.TableColumn<>(t("recurring.ignored.col.kind"));
        cKind.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" : kindLabel(c.getValue().kind())));
        cKind.setPrefWidth(110);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.RecurringCandidateIgnoredEntry, String> cParty =
                new javafx.scene.control.TableColumn<>(t("recurring.ignored.col.party"));
        cParty.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" :
                        nullSafe(c.getValue().partyNameNorm())
                                + (c.getValue().partyNif() == null || c.getValue().partyNif().isBlank()
                                        ? "" : " (" + c.getValue().partyNif() + ")")));
        cParty.setPrefWidth(240);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.RecurringCandidateIgnoredEntry, String> cAmt =
                new javafx.scene.control.TableColumn<>(t("recurring.ignored.col.amount"));
        cAmt.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null || c.getValue().totalAmount() == null ? ""
                        : c.getValue().totalAmount().toPlainString() + " €"));
        cAmt.setComparator(NUMERIC_STRING_COMPARATOR);
        cAmt.setPrefWidth(100);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.RecurringCandidateIgnoredEntry, String> cUntil =
                new javafx.scene.control.TableColumn<>(t("recurring.ignored.col.until"));
        cUntil.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                c.getValue() == null ? "" :
                        (c.getValue().ignoreUntil() == null
                                ? t("recurring.silence.range.indefinite")
                                : c.getValue().ignoreUntil().toString())));
        cUntil.setComparator(ISO_DATE_COMPARATOR);
        cUntil.setPrefWidth(120);

        javafx.scene.control.TableColumn<com.benjagest.ui.model.RecurringCandidateIgnoredEntry, Void> cBtn =
                new javafx.scene.control.TableColumn<>(t("recurring.ignored.col.action"));
        cBtn.setCellFactory(c -> new javafx.scene.control.TableCell<com.benjagest.ui.model.RecurringCandidateIgnoredEntry, Void>() {
            private final Button rehab = new Button(t("recurring.ignored.rehabilitate"));
            { rehab.setGraphic(icon("fas-undo"));
              // No encoger por debajo del texto: en una columna de 140px el botón
              // podría cortar "Rehabilitar" con "..." si la fuente/idioma ensancha.
              rehab.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE); }
            @Override protected void updateItem(Void v, boolean empty) {
                super.updateItem(v, empty);
                if (empty || getIndex() < 0 || getIndex() >= getTableView().getItems().size()) {
                    setGraphic((javafx.scene.Node) null);
                    return;
                }
                var row = getTableView().getItems().get(getIndex());
                rehab.setOnAction(e -> {
                    new Thread(() -> {
                        try {
                            accountingApiClient.unignoreRecurringCandidate(row.id());
                            javafx.application.Platform.runLater(() -> {
                                table.getItems().remove(row);
                                if (onChanged != null) onChanged.run();
                            });
                        } catch (Exception ex) {
                            javafx.application.Platform.runLater(() ->
                                    showError(t("recurring.ignored.fail.title"),
                                            ex.getMessage()));
                        }
                    }, "recurring-unignore").start();
                });
                setGraphic(rehab);
            }
        });
        cBtn.setPrefWidth(150);
        cBtn.setMinWidth(150);

        table.getColumns().add(cKind);
        table.getColumns().add(cParty);
        table.getColumns().add(cAmt);
        table.getColumns().add(cUntil);
        table.getColumns().add(cBtn);

        VBox box = new VBox(8, table);
        box.setPadding(new Insets(8));
        dlg.getDialogPane().setContent(box);

        new Thread(() -> {
            try {
                var list = accountingApiClient.listIgnoredRecurringCandidates();
                javafx.application.Platform.runLater(() -> table.getItems().setAll(list));
            } catch (Exception ex) {
                javafx.application.Platform.runLater(() ->
                        showError(t("recurring.ignored.fail.title"), ex.getMessage()));
            }
        }, "recurring-ignored-load").start();

        dlg.showAndWait();
    }

    private String kindLabel(String kind) {
        if (kind == null) return "";
        return switch (kind) {
            case "SALES_INVOICE" -> t("recurring.kind.sales");
            case "PURCHASE"      -> t("recurring.kind.purchase");
            default              -> kind;
        };
    }

    /**
     * Aplica cellFactory + buttonCell a un ComboBox de frecuencias
     * para que muestre las etiquetas traducidas (Mensual/Trimestral/…)
     * en lugar de los códigos técnicos (MONTHLY/QUARTERLY/…). El
     * valor interno del ComboBox sigue siendo el código técnico para
     * que el payload del backend no cambie.
     */
    private void applyFrequencyComboCells(javafx.scene.control.ComboBox<String> combo) {
        combo.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedFrequency(item));
            }
        });
        combo.setButtonCell(new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? "" : localizedFrequency(item));
            }
        });
    }

    /**
     * Devuelve la traducción legible del código de frecuencia
     * (WEEKLY → "Semanal", MONTHLY → "Mensual", …). Reutilizable
     * desde diálogos y banners.
     */
    private String localizedFrequency(String freq) {
        if (freq == null) return "";
        return switch (freq.toUpperCase()) {
            case "WEEKLY" -> t("recurring.freq.weekly");
            case "MONTHLY" -> t("recurring.freq.monthly");
            case "QUARTERLY" -> t("recurring.freq.quarterly");
            case "YEARLY" -> t("recurring.freq.yearly");
            case "CUSTOM" -> t("recurring.freq.every") + " 6 " + t("recurring.freq.months");
            default -> freq;
        };
    }

    /**
     * Construye un RecurringTask "sintético" (id=null) con el payload
     * JSON pre-rellenado para que {@link #showRecurringEditor} lo trate
     * como modo CREAR pero con los campos ya escritos. Reutilizado por
     * los dos flujos del Slice 3D: desde candidato detectado y desde
     * "Hacer recurrente" tras validar.
     */
    private com.benjagest.ui.model.AccountingModels.RecurringTask
            buildPrefilledRecurringTask(String kind, String partyNif, String partyName,
                                         java.math.BigDecimal totalAmount,
                                         Integer dayOfMonth,
                                         String suggestedFrequency,
                                         String suggestedName) {
        boolean isSales = "SALES_INVOICE".equals(kind);
        String name = suggestedName != null && !suggestedName.isBlank()
                ? suggestedName
                : ((isSales
                        ? t("recurring.candidates.default_name_sales")
                        : t("recurring.candidates.default_name_expense"))
                    + " " + nullSafe(partyName));
        String amount = totalAmount == null ? "0" : totalAmount.toPlainString();
        String payload;
        if (isSales) {
            payload = "{\"customerNif\":" + jsonString(nullSafe(partyNif))
                    + ",\"customerLegalName\":" + jsonString(nullSafe(partyName))
                    + ",\"lines\":[{"
                    + "\"description\":" + jsonString(name)
                    + ",\"quantity\":1"
                    + ",\"unitPrice\":" + amount
                    + ",\"vatPercent\":21"
                    + ",\"retentionPercent\":0"
                    + "}]}";
        } else {
            payload = "{\"supplierNif\":" + jsonString(nullSafe(partyNif))
                    + ",\"supplierName\":" + jsonString(nullSafe(partyName))
                    + ",\"baseAmount\":" + amount
                    + ",\"vatPercent\":21"
                    + "}";
        }
        String freq = suggestedFrequency == null ? "MONTHLY" : suggestedFrequency;
        int monthsBetween = "CUSTOM".equals(freq) ? 6 : 1;
        LocalDate first = LocalDate.now().plusMonths(1);
        return new com.benjagest.ui.model.AccountingModels.RecurringTask(
                null, kind, name, "", freq,
                dayOfMonth, null, monthsBetween, first,
                null, null, 0, 0, true, payload);
    }

    /**
     * Overload del editor pre-rellenado a partir de un candidato
     * detectado por el banner (Slice 3D-2).
     */
    private void showRecurringEditorFromCandidate(
            com.benjagest.ui.model.AccountingModels.RecurringCandidate cand,
            Runnable onSaved) {
        if (cand == null) return;
        var synthetic = buildPrefilledRecurringTask(
                cand.kind(), cand.partyNif(), cand.partyName(),
                cand.totalAmount(),
                cand.lastDate() == null ? null : cand.lastDate().getDayOfMonth(),
                cand.suggestedFrequency(), null);
        showRecurringEditor(cand.kind(), synthetic, onSaved);
    }

    /**
     * Slice 3D-3 — Tras validar una venta o un gasto, ofrecer "¿hacer
     * recurrente?". Muestra un alert con dos botones; si el usuario
     * elige sí, abre el editor pre-rellenado.
     */
    private void promptMakeRecurringAfterValidation(
            String kind, String partyNif, String partyName,
            java.math.BigDecimal totalAmount, LocalDate invoiceDate) {
        Alert ask = new Alert(Alert.AlertType.CONFIRMATION,
                t("recurring.post_validate.body"),
                ButtonType.NO, ButtonType.YES);
        ask.setHeaderText(t("recurring.post_validate.title"));
        Optional<ButtonType> ans = ask.showAndWait();
        if (ans.isEmpty() || ans.get() != ButtonType.YES) {
            // Si dijo NO explícitamente, silenciar este tercero+importe para no
            // volver a preguntar (petición Benjamin 2026-06-25). Best-effort,
            // off-thread; ignoreUntil=null = indefinido.
            if (ans.isPresent() && ans.get() == ButtonType.NO) {
                new Thread(() -> {
                    try {
                        accountingApiClient.ignoreRecurringCandidate(
                                kind, partyNif, partyName, totalAmount, null,
                                "Descartado al validar");
                    } catch (Exception ignored) { /* no bloquea la validación */ }
                }, "recurring-ignore-dismiss").start();
            }
            return;
        }
        openRecurringEditorFromInvoice(kind, partyNif, partyName, totalAmount, invoiceDate);
    }

    /**
     * Slice 3E — Abre directamente el editor pre-rellenado con los
     * datos de una factura ya validada. Sin alert previo: el botón
     * "Hacer recurrente" del listado YA es una acción explícita.
     */
    private void openRecurringEditorFromInvoice(
            String kind, String partyNif, String partyName,
            java.math.BigDecimal totalAmount, LocalDate invoiceDate) {
        // Slice 3T — En shadow company (cliente sin vínculo desde
        // asesoría), las recurrentes SALES_INVOICE/PURCHASE no tienen
        // sentido porque no hay serie de facturación. Redirigir al
        // editor contable nuevo (ACCOUNTING_INCOME/EXPENSE) que genera
        // asiento directo con metadata fiscal completa.
        if (appMode == AppMode.ADVISORY
                && AuthSession.get().isActingForClient()
                && !actingForClientLinked) {
            String accountingKind = "SALES_INVOICE".equals(kind)
                    ? "ACCOUNTING_INCOME" : "ACCOUNTING_EXPENSE";
            var synthetic = buildPrefilledAccountingTask(
                    accountingKind, partyNif, partyName, totalAmount,
                    invoiceDate == null ? null : invoiceDate.getDayOfMonth());
            showAccountingRecurringEditor(accountingKind, synthetic, null);
            return;
        }
        var synthetic = buildPrefilledRecurringTask(
                kind, partyNif, partyName, totalAmount,
                invoiceDate == null ? null : invoiceDate.getDayOfMonth(),
                "MONTHLY", null);
        showRecurringEditor(kind, synthetic, null);
    }

    /**
     * Slice 3T — Construye una RecurringTask sintética pre-rellenada
     * para el editor contable (ACCOUNTING_INCOME / ACCOUNTING_EXPENSE).
     * Pensado para abrir el editor desde un botón "Hacer recurrente"
     * en el listado de facturas/gastos del cliente sin vínculo.
     */
    private com.benjagest.ui.model.AccountingModels.RecurringTask
            buildPrefilledAccountingTask(String kind, String partyNif,
                                          String partyName,
                                          java.math.BigDecimal totalAmount,
                                          Integer dayOfMonth) {
        boolean income = "ACCOUNTING_INCOME".equals(kind);
        String name = (income
                ? t("recurring.candidates.default_name_sales")
                : t("recurring.candidates.default_name_expense"))
                + " " + nullSafe(partyName);
        String amount = totalAmount == null ? "0" : totalAmount.toPlainString();
        // Heurística simple: si el importe es el TOTAL, asumir IVA 21%
        // → base = total / 1.21. El usuario lo edita en el editor.
        java.math.BigDecimal base = totalAmount == null
                ? java.math.BigDecimal.ZERO
                : totalAmount.divide(new java.math.BigDecimal("1.21"),
                        2, java.math.RoundingMode.HALF_UP);
        String counterCode = income ? "705" : "629";
        String payload = "{\"partyNif\":" + jsonString(nullSafe(partyNif))
                + ",\"partyName\":" + jsonString(nullSafe(partyName))
                + ",\"concept\":" + jsonString(name)
                + ",\"counterAccountCode\":" + jsonString(counterCode)
                + ",\"baseAmount\":\"" + base.toPlainString() + "\""
                + ",\"vatPercent\":21"
                + ",\"retentionPercent\":0"
                + "}";
        LocalDate first = LocalDate.now().plusMonths(1);
        return new com.benjagest.ui.model.AccountingModels.RecurringTask(
                null, kind, name, "", "MONTHLY",
                dayOfMonth, null, 1, first,
                null, null, 0, 0, true, payload);
    }

    /** Devuelve nombre del día de la semana 1=lunes..7=domingo. */
    private String dayName(int dow) {
        return switch (dow) {
            case 1 -> t("date.day.monday");
            case 2 -> t("date.day.tuesday");
            case 3 -> t("date.day.wednesday");
            case 4 -> t("date.day.thursday");
            case 5 -> t("date.day.friday");
            case 6 -> t("date.day.saturday");
            case 7 -> t("date.day.sunday");
            default -> "?";
        };
    }

    /**
     * AS-4 — El listado "Ventas (archivadas)" del no vinculado se extrajo a
     * {@link com.benjagest.ui.screens.ClientSalesArchivedScreen}. El shell conserva este
     * wrapper (1 caller: buildClientSalesAndExpensesTab) y provee el Host.
     */
    private Node buildClientSalesArchivedTab(
            javafx.beans.property.ObjectProperty<LocalDate> fromProp,
            javafx.beans.property.ObjectProperty<LocalDate> toProp,
            String selfTaxId) {
        return new com.benjagest.ui.screens.ClientSalesArchivedScreen(
                accountingApiClient, this::t, this,
                new com.benjagest.ui.screens.ClientSalesArchivedScreen.Host() {
                    @Override public void importSalesPdfsMulti() {
                        BenjagestUiApplication.this.importSalesPdfsMulti();
                    }
                    @Override public void importPdfsAuto(String selfTaxId) {
                        BenjagestUiApplication.this.importPdfsAuto(selfTaxId);
                    }
                    @Override public void openRecurringEditorFromInvoice(String kind, String partyNif,
                            String partyName, java.math.BigDecimal total, java.time.LocalDate invoiceDate) {
                        BenjagestUiApplication.this.openRecurringEditorFromInvoice(kind, partyNif, partyName, total, invoiceDate);
                    }
                    // COB-2 — mismo diálogo de vencimientos que Facturación/Compras.
                    @Override public void openDueDatesDialog(String kind, String invoiceId,
                            String partyName, java.math.BigDecimal total) {
                        BenjagestUiApplication.this.openDueDatesDialog(kind, invoiceId, partyName, total);
                    }
                }).buildTab(fromProp, toProp, selfTaxId);
    }

    /**
     * TPB-CLIENT-SETUP F3 — Sub-pestaña "Config. facturación" del
     * titular: reusa la pantalla de configuracion de facturacion
     * (billingConfigTab) cargada bajo el tenant del cliente. Permite a
     * la asesoria elegir VERIFACTU / NO_VERIFACTU para el cliente,
     * configurar series, textos y certificado. El boton Guardar
     * persiste bajo la shadow company del titular (actingForCompanyId).
     */
    private Node buildClientBillingConfigTab() {
        VBox holder = new VBox();
        holder.setPadding(new Insets(12));
        Label loading = new Label(t("panorama.loading"));
        loading.getStyleClass().add("settings-hint");
        holder.getChildren().add(loading);
        Task<BillingBundle> task = new Task<>() {
            @Override
            protected BillingBundle call() throws Exception {
                List<SeriesEntry> series = billingApiClient.listSeries();
                VerifactuConfig vfConfig = billingApiClient.getVerifactuConfig();
                InvoiceTexts texts = billingApiClient.getInvoiceTexts();
                List<CertificateOption> certificates;
                try { certificates = billingApiClient.listCertificateOptions(); }
                catch (Exception ignored) { certificates = List.of(); }
                return new BillingBundle(List.of(), series, vfConfig, texts, certificates);
            }
        };
        task.setOnSucceeded(ev -> {
            var b = task.getValue();
            VBox wrap = new VBox(billingConfigTab(b.verifactuConfig(), b.series(),
                    b.certificates(), b.invoiceTexts()));
            holder.getChildren().setAll(scroll(wrap));
        });
        task.setOnFailed(ev -> holder.getChildren().setAll(
                errorPanel(t("billing.shell.load_failed"))));
        start(task, "client-billing-config-load");
        return holder;
    }

    /**
     * TPB-CLIENT-SETUP F2 — Sub-pestaña "Clientes" del titular: lista
     * los receptores (customers) del cliente activo y permite crear /
     * editar. Las llamadas heredan el actingForCompanyId, asi que los
     * customers son los de la shadow company del titular.
     */
    /**
     * CLIENTES (empresario) — pantalla de módulo del directorio de clientes
     * (destinatarios de factura). Reusa {@link #buildClientCustomersTab()}
     * (lista + alta + edición). El tercero contable (subcuenta 430) NO se crea
     * aquí: se crea solo al facturar ({@code TerceroAccountResolverService}),
     * con la numeración que configura la asesoría. Así el alta del cliente no
     * ensucia el plan contable "a la ligera" y la asesoría ve los mismos
     * clientes (mismo plan de la empresa) al actuar como ella.
     */
    private void showCustomersModule() {
        recordNav(this::showCustomersModule);
        currentModule = "customers";
        select("customers");

        VBox content = content();
        Label title = new Label(t("customers.module.title"));
        title.getStyleClass().add("module-detail-title");
        Label subtitle = new Label(t("customers.module.subtitle"));
        subtitle.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, subtitle);
        StackPane moduleIcon = iconBubble("fas-users", "module-title-icon");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(16, titleBox, moduleIcon, spacer);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        Node customers = buildClientCustomersTab();
        VBox.setVgrow(customers, Priority.ALWAYS);
        content.getChildren().addAll(header, customers);
        setCenterAnimated(content);
    }

    /**
     * CONSOL-1 — Grupos de empresas (cimiento de la consolidación intragrupo).
     * Izquierda: grupos (crear/eliminar). Derecha: empresas del grupo
     * seleccionado (añadir desde candidatos / quitar). Los slices CONSOL-2..
     * añadirán el balance/PyG agregado y consolidado sobre estos grupos.
     */
    private void showConsolidationModule() {
        recordNav(this::showConsolidationModule);
        currentModule = "consolidation";
        select("consolidation");

        VBox content = content();
        Label title = new Label(t("consol.title"));
        title.getStyleClass().add("module-detail-title");
        Label subtitle = new Label(t("consol.subtitle"));
        subtitle.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, subtitle);
        StackPane moduleIcon = iconBubble("fas-sitemap", "module-title-icon");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(16, titleBox, moduleIcon, spacer);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        TableView<com.benjagest.ui.model.CompanyGroupEntry> groupsTable = new TableView<>();
        groupsTable.getStyleClass().add("data-table");
        groupsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        groupsTable.setPlaceholder(new Label(t("consol.groups.empty")));
        addCol(groupsTable, t("consol.col.group"), g -> g.name() == null ? "" : g.name(), 220);
        addCol(groupsTable, t("consol.col.members"), g -> String.valueOf(g.memberCount()), 90);
        VBox.setVgrow(groupsTable, Priority.ALWAYS);

        TableView<com.benjagest.ui.model.CompanyRef> membersTable = new TableView<>();
        membersTable.getStyleClass().add("data-table");
        membersTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        membersTable.setPlaceholder(new Label(t("consol.members.empty")));
        addCol(membersTable, t("cli.field.legalName"), m -> m.legalName() == null ? "" : m.legalName(), 240);
        addCol(membersTable, t("cli.field.taxId"), m -> m.taxIdentifier() == null ? "" : m.taxIdentifier(), 120);
        VBox.setVgrow(membersTable, Priority.ALWAYS);

        Runnable loadMembers = () -> {
            var sel = groupsTable.getSelectionModel().getSelectedItem();
            if (sel == null) { membersTable.getItems().clear(); return; }
            Task<java.util.List<com.benjagest.ui.model.CompanyRef>> task = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.CompanyRef> call() throws Exception {
                    return consolidationApiClient.listMembers(sel.id());
                }
            };
            task.setOnSucceeded(e -> membersTable.setItems(FXCollections.observableArrayList(task.getValue())));
            start(task, "consol-members");
        };
        Runnable loadGroups = () -> {
            Task<java.util.List<com.benjagest.ui.model.CompanyGroupEntry>> task = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.CompanyGroupEntry> call() throws Exception {
                    return consolidationApiClient.listGroups();
                }
            };
            task.setOnSucceeded(e -> groupsTable.setItems(FXCollections.observableArrayList(task.getValue())));
            task.setOnFailed(e -> showError(t("consol.fail.title"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "consol-groups");
        };
        groupsTable.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> loadMembers.run());

        // --- Acciones de grupo (arriba de la tabla) ---
        Button newGroup = new Button(t("consol.action.new_group"));
        newGroup.setGraphic(icon("fas-plus"));
        newGroup.getStyleClass().add("button-primary");
        newGroup.setOnAction(e -> {
            javafx.scene.control.TextInputDialog d = new javafx.scene.control.TextInputDialog();
            d.setTitle(t("consol.action.new_group"));
            d.setHeaderText(null);
            d.setContentText(t("consol.dialog.group_name"));
            d.showAndWait().ifPresent(name -> {
                if (name == null || name.isBlank()) return;
                runConsolAction(() -> consolidationApiClient.createGroup(name.trim()), loadGroups, "consol-create");
            });
        });
        Button delGroup = new Button(t("consol.action.del_group"));
        delGroup.setGraphic(icon("fas-trash-alt"));
        delGroup.getStyleClass().add("button-danger-outline");
        delGroup.setDisable(true);
        delGroup.setOnAction(e -> {
            var sel = groupsTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            Alert a = new Alert(Alert.AlertType.CONFIRMATION, t("consol.confirm.del_group"),
                    ButtonType.OK, ButtonType.CANCEL);
            a.setHeaderText(null);
            if (a.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;
            runConsolAction(() -> consolidationApiClient.deleteGroup(sel.id()), () -> {
                loadGroups.run();
                membersTable.getItems().clear();
            }, "consol-del");
        });
        HBox groupActions = new HBox(8, newGroup, delGroup);

        // --- Acciones de miembro ---
        Button addMember = new Button(t("consol.action.add_member"));
        addMember.setGraphic(icon("fas-building"));
        addMember.getStyleClass().add("button-secondary");
        addMember.setDisable(true);
        addMember.setOnAction(e -> {
            var sel = groupsTable.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            openAddGroupMemberDialog(sel.id(), membersTable.getItems(), () -> {
                loadGroups.run();
                loadMembers.run();
            });
        });
        Button delMember = new Button(t("consol.action.del_member"));
        delMember.setGraphic(icon("fas-times"));
        delMember.setDisable(true);
        delMember.setOnAction(e -> {
            var grp = groupsTable.getSelectionModel().getSelectedItem();
            var mem = membersTable.getSelectionModel().getSelectedItem();
            if (grp == null || mem == null) return;
            runConsolAction(() -> consolidationApiClient.removeMember(grp.id(), mem.companyId()), () -> {
                loadGroups.run();
                loadMembers.run();
            }, "consol-delmember");
        });
        // CONSOL-2 — balance de comprobación agregado del grupo.
        Button balanceBtn = new Button(t("consol.action.trial_balance"));
        balanceBtn.setGraphic(icon("fas-scale-balanced"));
        balanceBtn.getStyleClass().add("button-primary");
        balanceBtn.setDisable(true);
        balanceBtn.setOnAction(e -> {
            var grp = groupsTable.getSelectionModel().getSelectedItem();
            if (grp != null) showGroupTrialBalance(grp.id(), grp.name());
        });
        // CONSOL-3 — balance consolidado (agregado con eliminaciones intragrupo).
        Button consolidatedBtn = new Button(t("consol.action.consolidated"));
        consolidatedBtn.setGraphic(icon("fas-layer-group"));
        consolidatedBtn.getStyleClass().add("button-primary");
        consolidatedBtn.setDisable(true);
        consolidatedBtn.setOnAction(e -> {
            var grp = groupsTable.getSelectionModel().getSelectedItem();
            if (grp != null) showGroupConsolidated(grp.id(), grp.name());
        });
        javafx.scene.layout.FlowPane memberActions = actionFlow(addMember, delMember, balanceBtn, consolidatedBtn);

        groupsTable.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> {
            delGroup.setDisable(nv == null);
            addMember.setDisable(nv == null);
            balanceBtn.setDisable(nv == null);
            consolidatedBtn.setDisable(nv == null);
        });
        membersTable.getSelectionModel().selectedItemProperty().addListener(
                (o, ov, nv) -> delMember.setDisable(nv == null));

        Label groupsLbl = label(t("consol.section.groups"), "settings-section-title");
        Label membersLbl = label(t("consol.section.members"), "settings-section-title");
        VBox left = new VBox(8, groupsLbl, groupActions, groupsTable);
        VBox right = new VBox(8, membersLbl, memberActions, membersTable);
        left.setPrefWidth(380);
        HBox.setHgrow(right, Priority.ALWAYS);
        HBox body = new HBox(16, left, right);
        VBox.setVgrow(body, Priority.ALWAYS);

        Label hint = new Label(t("consol.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        loadGroups.run();
        content.getChildren().addAll(header, hint, body);
        setCenterAnimated(content);
    }

    /** Diálogo para añadir una empresa (candidata, no ya miembro) al grupo. */
    private void openAddGroupMemberDialog(String groupId,
            java.util.List<com.benjagest.ui.model.CompanyRef> current, Runnable onSaved) {
        Task<java.util.List<com.benjagest.ui.model.CompanyRef>> task = new Task<>() {
            @Override protected java.util.List<com.benjagest.ui.model.CompanyRef> call() throws Exception {
                return consolidationApiClient.listCandidates();
            }
        };
        task.setOnSucceeded(e -> {
            java.util.Set<String> have = new java.util.HashSet<>();
            for (var m : current) have.add(m.companyId());
            java.util.List<com.benjagest.ui.model.CompanyRef> options = task.getValue().stream()
                    .filter(c -> !have.contains(c.companyId())).toList();
            if (options.isEmpty()) {
                showInfo(t("consol.action.add_member"), t("consol.add.none"));
                return;
            }
            Dialog<ButtonType> dialog = new Dialog<>();
            dialog.setTitle(t("consol.action.add_member"));
            ComboBox<com.benjagest.ui.model.CompanyRef> combo =
                    new ComboBox<>(FXCollections.observableArrayList(options));
            combo.setConverter(new javafx.util.StringConverter<>() {
                @Override public String toString(com.benjagest.ui.model.CompanyRef c) {
                    if (c == null) return "";
                    return c.legalName() + (c.taxIdentifier() == null || c.taxIdentifier().isBlank()
                            ? "" : " (" + c.taxIdentifier() + ")");
                }
                @Override public com.benjagest.ui.model.CompanyRef fromString(String s) { return null; }
            });
            combo.getSelectionModel().selectFirst();
            combo.setPrefWidth(360);
            VBox box = new VBox(8, new Label(t("consol.dialog.pick_company")), combo);
            box.setPadding(new Insets(8));
            installDialog(dialog, box);
            dialog.getDialogPane().getButtonTypes().addAll(ButtonType.OK, ButtonType.CANCEL);
            if (dialog.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
                var picked = combo.getValue();
                if (picked != null) {
                    runConsolAction(() -> consolidationApiClient.addMember(groupId, picked.companyId()),
                            onSaved, "consol-addmember");
                }
            }
        });
        task.setOnFailed(e -> showError(t("consol.fail.title"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "consol-candidates");
    }

    /** Ejecuta una acción de consolidación en background y refresca al terminar. */
    private void runConsolAction(ConsolAction action, Runnable onOk, String taskName) {
        Task<Void> task = new Task<>() {
            @Override protected Void call() throws Exception { action.run(); return null; }
        };
        task.setOnSucceeded(e -> onOk.run());
        task.setOnFailed(e -> showError(t("consol.fail.title"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, taskName);
    }

    /**
     * CONSOL-2 — Balance de comprobación AGREGADO del grupo a una fecha (suma de
     * los libros de todas las empresas del grupo por código de cuenta). Todavía
     * sin eliminaciones intragrupo (CONSOL-3).
     */
    private void showGroupTrialBalance(String groupId, String groupName) {
        recordNav(() -> showGroupTrialBalance(groupId, groupName));
        currentModule = "consolidation";
        select("consolidation");

        VBox content = content();
        Button back = new Button(t("consol.back"));
        back.setGraphic(icon("fas-arrow-left"));
        back.setOnAction(e -> showConsolidationModule());
        Label title = new Label(t("consol.balance.title") + " — " + (groupName == null ? "" : groupName));
        title.getStyleClass().add("module-detail-title");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox header = new HBox(12, back, title, sp, iconBubble("fas-scale-balanced", "module-title-icon"));
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        DatePicker asOf = new DatePicker(java.time.LocalDate.now());
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(asOf);
        Button reloadBtn = new Button(t("labor.workdays.reload"));
        reloadBtn.setGraphic(icon("fas-sync-alt"));
        HBox filters = new HBox(8, new Label(t("consol.balance.asof")), asOf, reloadBtn);
        filters.setAlignment(Pos.CENTER_LEFT);

        TableView<com.benjagest.ui.model.ConsolidatedBalance.TrialLine> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("consol.balance.empty")));
        addCol(table, t("consol.balance.col.code"), l -> l.code() == null ? "" : l.code(), 90);
        addCol(table, t("consol.balance.col.account"), l -> l.name() == null ? "" : l.name(), 260);
        addCol(table, t("consol.balance.col.debit"), l -> money(l.debit()), 130);
        addCol(table, t("consol.balance.col.credit"), l -> money(l.credit()), 130);
        TableColumn<com.benjagest.ui.model.ConsolidatedBalance.TrialLine, String> cSaldo =
                new TableColumn<>(t("consol.balance.col.balance"));
        cSaldo.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().saldo())));
        cSaldo.setPrefWidth(130);
        table.getColumns().add(cSaldo);
        VBox.setVgrow(table, Priority.ALWAYS);

        Label summary = new Label();
        summary.getStyleClass().add("settings-hint");

        Runnable reload = () -> {
            java.time.LocalDate d = asOf.getValue();
            Task<com.benjagest.ui.model.ConsolidatedBalance> task = new Task<>() {
                @Override protected com.benjagest.ui.model.ConsolidatedBalance call() throws Exception {
                    return consolidationApiClient.trialBalance(groupId, d == null ? null : d.toString());
                }
            };
            task.setOnSucceeded(e -> {
                var b = task.getValue();
                table.setItems(FXCollections.observableArrayList(b.lines()));
                summary.setText(t("consol.balance.summary")
                        .replace("{n}", String.valueOf(b.companyCount()))
                        .replace("{debit}", money(b.totalDebit()))
                        .replace("{credit}", money(b.totalCredit()))
                        .replace("{result}", money(b.resultado())));
            });
            task.setOnFailed(e -> showError(t("consol.fail.title"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "consol-trial-balance");
        };
        reloadBtn.setOnAction(e -> reload.run());
        asOf.valueProperty().addListener((o, ov, nv) -> reload.run());
        reload.run();

        content.getChildren().addAll(header, filters, table, summary);
        setCenterAnimated(content);
    }

    /**
     * CONSOL-3 — Balance CONSOLIDADO del grupo: el agregado pero eliminando los
     * saldos recíprocos intragrupo (subcuentas 430/400 cuyo tercero es otra
     * empresa del grupo). Muestra el balance consolidado + la lista de
     * eliminaciones aplicadas + el cuadre (clientes eliminados ≈ proveedores).
     */
    private void showGroupConsolidated(String groupId, String groupName) {
        recordNav(() -> showGroupConsolidated(groupId, groupName));
        currentModule = "consolidation";
        select("consolidation");

        VBox content = content();
        Button back = new Button(t("consol.back"));
        back.setGraphic(icon("fas-arrow-left"));
        back.setOnAction(e -> showConsolidationModule());
        Label title = new Label(t("consol.consolidated.title") + " — " + (groupName == null ? "" : groupName));
        title.getStyleClass().add("module-detail-title");
        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox header = new HBox(12, back, title, sp, iconBubble("fas-layer-group", "module-title-icon"));
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        DatePicker asOf = new DatePicker(java.time.LocalDate.now());
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(asOf);
        Button reloadBtn = new Button(t("labor.workdays.reload"));
        reloadBtn.setGraphic(icon("fas-sync-alt"));
        Button pdfBtn = new Button(t("consol.action.pdf"));
        pdfBtn.setGraphic(icon("fas-file-pdf"));
        pdfBtn.getStyleClass().add("button-secondary");
        pdfBtn.setOnAction(e -> {
            java.time.LocalDate d = asOf.getValue();
            Task<byte[]> task = new Task<>() {
                @Override protected byte[] call() throws Exception {
                    return consolidationApiClient.consolidatedPdf(groupId, d == null ? null : d.toString());
                }
            };
            task.setOnSucceeded(ev -> showInternalPdfViewer(task.getValue(),
                    java.nio.file.Paths.get("consolidado.pdf")));
            task.setOnFailed(ev -> showError(t("consol.fail.title"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "consol-pdf");
        });
        HBox filters = new HBox(8, new Label(t("consol.balance.asof")), asOf, reloadBtn, pdfBtn);
        filters.setAlignment(Pos.CENTER_LEFT);

        TableView<com.benjagest.ui.model.ConsolidatedBalance.TrialLine> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("consol.balance.empty")));
        addCol(table, t("consol.balance.col.code"), l -> l.code() == null ? "" : l.code(), 90);
        addCol(table, t("consol.balance.col.account"), l -> l.name() == null ? "" : l.name(), 260);
        addCol(table, t("consol.balance.col.debit"), l -> money(l.debit()), 120);
        addCol(table, t("consol.balance.col.credit"), l -> money(l.credit()), 120);
        TableColumn<com.benjagest.ui.model.ConsolidatedBalance.TrialLine, String> cSaldo =
                new TableColumn<>(t("consol.balance.col.balance"));
        cSaldo.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().saldo())));
        cSaldo.setPrefWidth(120);
        table.getColumns().add(cSaldo);
        VBox.setVgrow(table, Priority.ALWAYS);

        Label elimLbl = label(t("consol.consolidated.eliminations"), "settings-section-title");
        TableView<com.benjagest.ui.model.ConsolidatedResult.EliminationRow> elimTable = new TableView<>();
        elimTable.getStyleClass().add("data-table");
        elimTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        elimTable.setPlaceholder(new Label(t("consol.consolidated.no_elim")));
        elimTable.setPrefHeight(150);
        addCol(elimTable, t("consol.consolidated.col.company"), e -> e.companyName() == null ? "" : e.companyName(), 180);
        addCol(elimTable, t("consol.balance.col.code"), e -> e.code() == null ? "" : e.code(), 90);
        addCol(elimTable, t("consol.balance.col.account"), e -> e.name() == null ? "" : e.name(), 200);
        addCol(elimTable, t("consol.consolidated.col.nif"), e -> e.terceroNif() == null ? "" : e.terceroNif(), 110);
        addCol(elimTable, t("consol.balance.col.balance"), e -> money(e.balance()), 120);

        Label summary = new Label();
        summary.setWrapText(true);
        summary.getStyleClass().add("settings-hint");

        Runnable reload = () -> {
            java.time.LocalDate d = asOf.getValue();
            Task<com.benjagest.ui.model.ConsolidatedResult> task = new Task<>() {
                @Override protected com.benjagest.ui.model.ConsolidatedResult call() throws Exception {
                    return consolidationApiClient.consolidated(groupId, d == null ? null : d.toString());
                }
            };
            task.setOnSucceeded(e -> {
                var r = task.getValue();
                table.setItems(FXCollections.observableArrayList(r.lines()));
                elimTable.setItems(FXCollections.observableArrayList(r.eliminations()));
                boolean cuadra = r.receivablesEliminated() != null && r.payablesEliminated() != null
                        && r.receivablesEliminated().add(r.payablesEliminated()).abs()
                                .compareTo(new java.math.BigDecimal("0.05")) <= 0;
                summary.setText(t("consol.consolidated.summary")
                        .replace("{n}", String.valueOf(r.companyCount()))
                        .replace("{result}", money(r.resultado()))
                        .replace("{recv}", money(r.receivablesEliminated()))
                        .replace("{pay}", money(r.payablesEliminated()))
                        .replace("{cuadre}", cuadra ? t("consol.consolidated.match_ok")
                                : t("consol.consolidated.match_ko")));
            });
            task.setOnFailed(e -> showError(t("consol.fail.title"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "consol-consolidated");
        };
        reloadBtn.setOnAction(e -> reload.run());
        asOf.valueProperty().addListener((o, ov, nv) -> reload.run());
        reload.run();

        content.getChildren().addAll(header, filters, table, elimLbl, elimTable, summary);
        setCenterAnimated(content);
    }

    /**
     * AS-1 — La pestaña "Clientes" se extrajo a
     * {@link com.benjagest.ui.screens.ClientCustomersScreen}. El shell conserva este
     * wrapper (3 call sites) y provee el Host con los diálogos de cliente compartidos.
     */
    private Node buildClientCustomersTab() {
        return new com.benjagest.ui.screens.ClientCustomersScreen(
                customerApiClient, this::t, this,
                new com.benjagest.ui.screens.ClientCustomersScreen.Host() {
                    @Override public void openNewCustomerDialog(Runnable onSaved) {
                        BenjagestUiApplication.this.openNewCustomerDialog(onSaved);
                    }
                    @Override public void showCustomerDetailDialog(String customerId, Runnable onSaved) {
                        BenjagestUiApplication.this.showCustomerDetailDialog(customerId, onSaved);
                    }
                }).buildTab();
    }

    /**
     * AS-6 — La pestaña "Facturación" del cliente vinculado se extrajo a
     * {@link com.benjagest.ui.screens.ClientBillingScreen}. El shell conserva este
     * wrapper (2 call sites) y provee el Host con las acciones compartidas.
     */
    private Node buildClientBillingTab() {
        return new com.benjagest.ui.screens.ClientBillingScreen(
                billingApiClient, this::t, this,
                new com.benjagest.ui.screens.ClientBillingScreen.Host() {
                    @Override public void showInvoiceEditor(String invoiceId) {
                        BenjagestUiApplication.this.showInvoiceEditor(invoiceId);
                    }
                    @Override public void validateInvoiceFromList(SalesInvoiceSummary sel) {
                        BenjagestUiApplication.this.validateInvoiceFromList(sel);
                    }
                    @Override public void importSalesPdfsMulti() {
                        BenjagestUiApplication.this.importSalesPdfsMulti();
                    }
                    @Override public void openRecurringEditorFromInvoice(String kind, String partyNif,
                            String partyName, java.math.BigDecimal total, java.time.LocalDate invoiceDate) {
                        BenjagestUiApplication.this.openRecurringEditorFromInvoice(kind, partyNif, partyName, total, invoiceDate);
                    }
                    // COB-5 — mismo dialogo de vencimientos que el resto de listados.
                    @Override public void openDueDatesDialog(String kind, String invoiceId,
                            String partyName, java.math.BigDecimal total) {
                        BenjagestUiApplication.this.openDueDatesDialog(kind, invoiceId, partyName, total);
                    }
                    @Override public void openDueDatesDialog(String kind, String invoiceId,
                            String partyName, java.math.BigDecimal total, boolean collectLocked) {
                        BenjagestUiApplication.this.openDueDatesDialog(kind, invoiceId, partyName, total, collectLocked);
                    }
                    @Override public void applyBillingGate(boolean sales, javafx.scene.layout.VBox bannerHolder,
                            javafx.scene.control.ButtonBase... toDisable) {
                        BenjagestUiApplication.this.applyBillingGate(sales, bannerHolder, toDisable);
                    }
                }).buildTab();
    }

    /**
     * Pestaña Laboral/Empleados del cliente — antes solo listaba los
     * empleados (lectura). Fix Benjamin 2026-06-13: ahora reusa el
     * módulo Labor COMPLETO ({@link #laborView}) cargado bajo el tenant
     * del cliente (las llamadas heredan actingForCompanyId). Asi la
     * asesoria puede dar de alta empleados, generar nominas, gestionar
     * contratos y fichajes del cliente SIN salir de su pantalla.
     */
    /**
     * Mi gestión — Facturación COMPLETA (la misma pantalla que el módulo
     * del sidebar: dashboard + facturas + recurrentes + configuración).
     * Reutiliza {@code billingView}. Carga async como buildClientLaborTab.
     */
    private Node buildOwnBillingTab() {
        VBox holder = new VBox();
        VBox.setVgrow(holder, Priority.ALWAYS);
        // BUG-NAV-1 — embebido en "Mi gestión": el refresco tras un CRUD de
        // series recarga ESTE holder en su sitio, no el centro entero.
        billingRefresh = () -> loadOwnBillingIntoHolder(holder);
        if ("DRAFT_SALES".equals(pendingClientBucketType) || "OVERDUE_INVOICES".equals(pendingClientBucketType)) {
            pendingBillingPaymentFilter = "ALL"; // el aviso puede ser de años anteriores
        }
        loadOwnBillingIntoHolder(holder);
        return holder;
    }

    /** Carga (o recarga en su sitio) la Facturación completa embebida. */
    private void loadOwnBillingIntoHolder(VBox holder) {
        if (holder.getChildren().isEmpty()) {
            Label loading = new Label(t("panorama.loading"));
            loading.getStyleClass().add("settings-hint");
            loading.setPadding(new Insets(12));
            holder.getChildren().add(loading);
        }
        Task<BillingBundle> task = new Task<>() {
            @Override protected BillingBundle call() throws Exception {
                List<SalesInvoiceSummary> invoices = currentYearInvoices();
                List<SeriesEntry> series = billingApiClient.listSeries();
                VerifactuConfig vfConfig = billingApiClient.getVerifactuConfig();
                InvoiceTexts texts = billingApiClient.getInvoiceTexts();
                List<CertificateOption> certificates;
                try { certificates = billingApiClient.listCertificateOptions(); }
                catch (Exception ignored) { certificates = List.of(); }
                return new BillingBundle(invoices, series, vfConfig, texts, certificates);
            }
        };
        task.setOnSucceeded(ev -> holder.getChildren().setAll(billingView(task.getValue(), false)));
        task.setOnFailed(ev -> holder.getChildren().setAll(errorPanel(t("billing.shell.load_failed"))));
        start(task, "own-billing-load");
    }

    /**
     * Mi gestión — Compras COMPLETA (listado con importar PDF + recurrentes),
     * la misma del módulo del sidebar. Reutiliza {@code purchasesWithImportView}.
     */
    private Node buildOwnPurchasesTab() {
        return purchasesWithImportView();
    }

    /**
     * Mi gestión — Modelos AEAT COMPLETO (catálogo + declaraciones + editores
     * 303/130 + calendario fiscal), la misma pantalla que el módulo del sidebar.
     * Reutiliza {@code taxView}. Carga async.
     */
    private Node buildOwnTaxTab() {
        // Embebido en una ficha (Mi gestión o cliente): el módulo opera sobre la
        // empresa activa (X-Company-Id del cliente al gestionarlo). El refresco
        // recarga SOLO esta pestaña, sin reemplazar el centro (no pierde la ficha).
        VBox holder = new VBox();
        VBox.setVgrow(holder, Priority.ALWAYS);
        var screen = new com.benjagest.ui.screens.TaxScreen(altaApiClient, this::t, this);
        if (isFilingBucket(pendingClientBucketType)) screen.startOnCalendar();
        return screen.mountInto(holder);
    }

    /**
     * Ficha (Mi gestión / cliente) — Autónomos (RETA) de la empresa: perfiles
     * de cotización + cambios de base. Reutiliza {@code retaView}. Es operativa
     * por-tenant (las llamadas llevan el X-Company-Id activo).
     */
    /**
     * CLIENT-CONFIG — tab "Configuración" de la ficha del cliente: datos de
     * gestión (periodicidad modelos, régimen, contacto, notas internas) + cifras
     * manuales para clientes sin contabilidad (anual + trimestral). Por-tenant.
     */
    /**
     * AS-2 — La pestaña "Configuración" del cliente se extrajo a
     * {@link com.benjagest.ui.screens.ClientConfigScreen}. El shell conserva este
     * wrapper y provee el Host (refresco cruzado de perfiles RETA).
     */
    private Node buildClientConfigTab(String companyType) {
        return new com.benjagest.ui.screens.ClientConfigScreen(
                laborApiClient, this::t, this,
                new com.benjagest.ui.screens.ClientConfigScreen.Host() {
                    @Override public void reloadRetaProfiles() {
                        BenjagestUiApplication.this.reloadRetaProfiles();
                    }
                }).buildTab(companyType);
    }

    /**
     * Pestaña "Autónomos (RETA)" de la ficha: TODO lo de RETA en un sitio →
     * sub-pestañas Perfiles · Tramos por año · Revisión (regularización).
     * Consolidado 2026-06-15 (antes Tramos/Revisión estaban enterrados en Laboral).
     */
    private Node buildClientRetaTab() {
        TabPane tabs = new TabPane();
        tabs.getStyleClass().add("settings-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        Tab profiles = new Tab(t("reta.tab.profiles"), buildRetaProfilesHolder());
        profiles.setGraphic(icon("fas-user-tie"));
        Tab tramos = new Tab(t("labor.tab.reta_tramos"), buildRetaTramosTab());
        tramos.setGraphic(icon("fas-layer-group"));
        Tab alerts = new Tab(t("labor.tab.reta_alerts"), buildRetaAlertsTab());
        alerts.setGraphic(icon("fas-triangle-exclamation"));
        tabs.getTabs().addAll(profiles, tramos, alerts);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        VBox box = new VBox(tabs);
        VBox.setVgrow(tabs, Priority.ALWAYS);
        return box;
    }

    /** Sub-pestaña "Perfiles" — lista + editor de autónomos (retaView async). */
    private Node buildRetaProfilesHolder() {
        retaScreen = new com.benjagest.ui.screens.RetaProfilesScreen(laborApiClient, this::t, this);
        return retaScreen.buildHolder();
    }

    private Node buildClientLaborTab() {
        VBox holder = new VBox();
        holder.setPadding(new Insets(12));
        // BUG-NAV-1 — embebido en la ficha: el refresco tras una acción
        // recarga ESTE holder en su sitio, sin reemplazar el centro (que
        // borraría las pestañas de la ficha). loadLaborIntoHolder es la
        // versión reusable del cargador (también lo invoca laborRefresh).
        laborRefresh = () -> loadLaborIntoHolder(holder);
        payslipsYear = "DRAFT_PAYSLIPS".equals(pendingClientBucketType)
                || "UNDELIVERED_PAYSLIPS".equals(pendingClientBucketType)
                ? ALL_YEARS : java.time.LocalDate.now().getYear();
        loadLaborIntoHolder(holder);
        return holder;
    }

    /** Carga (o recarga en su sitio) el módulo Labor embebido en un holder. */
    private void loadLaborIntoHolder(VBox holder) {
        // Solo mostrar "Cargando…" en la primera carga; en los refrescos se
        // mantiene el contenido anterior hasta que llega el nuevo (sin parpadeo).
        if (holder.getChildren().isEmpty()) {
            Label loading = new Label(t("panorama.loading"));
            loading.getStyleClass().add("settings-hint");
            holder.getChildren().add(loading);
        }
        Task<LaborBundle> task = new Task<>() {
            @Override
            protected LaborBundle call() throws Exception {
                var employees = laborApiClient.listEmployees(true);
                var contracts = laborApiClient.listContracts(null);
                int year = payslipsYear;
                var payslips = laborApiClient.listPayslips(year, null, null);
                java.util.List<com.benjagest.ui.model.TimeClockEventTypeEntry> evTypes;
                try { evTypes = laborApiClient.listTimeClockEventTypes(true); }
                catch (Exception ex) { evTypes = java.util.List.of(); }
                return new LaborBundle(employees, contracts, payslips, evTypes, year);
            }
        };
        task.setOnSucceeded(ev ->
                holder.getChildren().setAll(scroll(laborView(task.getValue()))));
        task.setOnFailed(ev ->
                holder.getChildren().setAll(errorPanel(t("labor.load_failed"))));
        start(task, "client-labor-full");
    }

    /** Helper genérico para añadir columnas con un getter String. */
    private <T> void addCol(javafx.scene.control.TableView<T> table, String header,
                              java.util.function.Function<T, String> getter, double width) {
        javafx.scene.control.TableColumn<T, String> c = new javafx.scene.control.TableColumn<>(header);
        c.setPrefWidth(width);
        c.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(getter.apply(cd.getValue())));
        table.getColumns().add(c);
    }

    /**
     * VG-FULL-SCAN-2 — Variante de {@link #addCol} con comparador de
     * ordenacion para columnas numericas (importes) o de fecha. Sin
     * esto JavaFX ordena como texto y "10" cae antes de "9".
     */
    private <T> void addColSorted(javafx.scene.control.TableView<T> table, String header,
                                    java.util.function.Function<T, String> getter, double width,
                                    java.util.Comparator<String> comparator) {
        javafx.scene.control.TableColumn<T, String> c = new javafx.scene.control.TableColumn<>(header);
        c.setPrefWidth(width);
        c.setCellValueFactory(cd -> new javafx.beans.property.SimpleStringProperty(getter.apply(cd.getValue())));
        c.setComparator(comparator);
        table.getColumns().add(c);
    }

    private Node buildClientPurchasesTab() {
        return buildPurchasesListing(false);
    }

    // ===================================================================
    //  ALTA-6 — Modelos AEAT: listado, calendario, editores 303/130 y
    //  editor genérico para los demás modelos.
    // ===================================================================

    /** Modelos AEAT abierto en el calendario: el destino de los avisos de plazos. */
    private void showTaxCalendar() {
        recordNav(this::showTaxCalendar);
        currentModule = "tax";
        select("tax");
        var screen = new com.benjagest.ui.screens.TaxScreen(altaApiClient, this::t, this);
        screen.startOnCalendar();
        screen.mountStandalone();
    }

    private void showTaxModels() {
        new com.benjagest.ui.screens.TaxScreen(altaApiClient, this::t, this).mountStandalone();
    }

    /** Parseo plano de un JSON {clave:valor} (compartido; TaxScreen tiene su copia). */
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

    private Node buildWorkCalendarTab() {
        return new com.benjagest.ui.screens.WorkCalendarScreen(altaApiClient, this::t, this)
                .buildWorkCalendarTab();
    }

    // ============================================================
    //  Centros de trabajo — sub-tab Labor (port CONTENDO)
    // ============================================================
    private Node buildWorkCentersTab() {
        return new com.benjagest.ui.screens.WorkCentersScreen(altaApiClient, this::t, this)
                .buildWorkCentersTab();
    }

    // ============================================================
    //  Jornadas (sub-tab Labor) — refactor 2026-06-10 tarde
    //  ----------------------------------------------------------
    //  Tras feedback Benjamin: esta pestaña se queda en "Jornadas"
    //  (plantillas de jornada por tipo de trabajo, asignación a
    //  empleados — equivalente a CONTENDO app/admin/jornadas).
    //  Los PARTES de día llegarán desde la app móvil del empleado
    //  cuando se haga; el empresario los verá aquí pero no los crea
    //  a mano.
    //
    //  Por ahora: placeholder de "Plantillas de jornada (próximamente)"
    //  + sección colapsable con histórico de work_logs ya en BD
    //  (sincronizado por V90 desde el work_logs viejo de V2). Solo
    //  lectura — sin botón "Nuevo parte".
    // ============================================================
    /** NOM-6c — Instancia de la pantalla de Partes/Jornadas. */
    private com.benjagest.ui.screens.ShiftsScreen shiftsScreen() {
        return new com.benjagest.ui.screens.ShiftsScreen(laborApiClient, altaApiClient, this::t, this);
    }

    private Node buildShiftsTab(java.util.List<com.benjagest.ui.model.EmployeeEntry> employees) {
        return shiftsScreen().buildShiftsTab(employees);
    }

    // ===================================================================
    //  MÓDULO TRABAJOS (TRB-2) — gestión de trabajos facturables
    // ===================================================================

    private void showWorkLogsModule() {
        recordNav(this::showWorkLogsModule);
        currentModule = "work-logs";
        select("work-logs");
        setCenterAnimated(buildWorkLogsModule());
    }

    /**
     * TRB-G1/G2/G3 — Trabajos agrupados por CLIENTE en un arbol plegable.
     * Cada cliente es una fila cabecera con sus agregados (nº de trabajos,
     * pendiente de facturar y total del rango); al clicar encima se despliega
     * su detalle. Seleccionar la cabecera = seleccionar todos sus trabajos
     * pendientes, para facturarlos de una vez.
     */
    private Node buildWorkLogsModule() {
        VBox content = content();

        Label title = new Label(t("trabajos.title"));
        title.getStyleClass().add("module-detail-title");
        Label subtitle = new Label(t("trabajos.subtitle"));
        subtitle.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, subtitle);
        StackPane moduleIcon = iconBubble("fas-briefcase", "module-title-icon");
        Region hsp = new Region();
        HBox.setHgrow(hsp, Priority.ALWAYS);
        Button ratesBtn = new Button(t("trabajos.action.rates"));
        ratesBtn.setGraphic(icon("fas-tags"));
        ratesBtn.getStyleClass().add("button-secondary");
        Button newBtn = new Button(t("trabajos.action.new"));
        newBtn.setGraphic(icon("fas-plus"));
        HBox header = new HBox(16, titleBox, moduleIcon, hsp, ratesBtn, newBtn);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        Label hint = new Label(t("trabajos.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        // Caches de nombres (empleado/cliente) y mapa nombre->id de clientes.
        final java.util.Map<String, String> empById = new java.util.HashMap<>();
        final java.util.LinkedHashMap<String, String> custIdByName = new java.util.LinkedHashMap<>();
        // TRB-G1 — clientes desplegados ("" = grupo "Sin cliente"). Se conserva
        // entre refrescos para que una accion no te cierre el arbol en la cara.
        final java.util.Set<String> expandedCustomers = new java.util.HashSet<>();
        // TRB-G3 — pendiente de facturar que queda FUERA del rango de fechas,
        // por cliente. Es el error de lectura mas facil de cometer: ver "0 €
        // pendiente" en un cliente que si lo tiene, pero de otro mes.
        final java.util.Map<String, java.math.BigDecimal> outsideByCustomer = new java.util.HashMap<>();
        // TRB-G5 — los MISMOS trabajos que suma outsideByCustomer, para poder
        // colgarlos de la cabecera del cliente al desplegar.
        final java.util.Map<String, java.util.List<com.benjagest.ui.model.WorkLogEntry>>
                outsideJobsByCustomer = new java.util.HashMap<>();
        final java.util.List<com.benjagest.ui.model.WorkLogEntry> allPending = new java.util.ArrayList<>();

        // TRB-G5 (peticion de Benjamin, 2026-09-02): las fechas arrancan EN BLANCO
        // y en blanco = SIN filtro de fechas (se ve TODO). Antes salian con el mes
        // en curso y eso escondia trabajos sin que se notara: un trabajo duplicado
        // que caia en otro mes desaparecia del listado aunque la cabecera del
        // cliente si avisara de el. Como buildWorkLogsModule() se reconstruye cada
        // vez que se entra a Trabajos, salir y volver deja las fechas en blanco
        // otra vez — que es justo lo que se pidio.
        DatePicker fromPick = new DatePicker();
        fromPick.setPromptText(t("trabajos.filter.date_any"));
        DatePicker toPick = new DatePicker();
        toPick.setPromptText(t("trabajos.filter.date_any"));
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(fromPick);
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(toPick);

        ComboBox<String> custFilter = new ComboBox<>();
        custFilter.getItems().add(t("trabajos.filter.all_customers"));
        custFilter.getSelectionModel().selectFirst();
        ComboBox<String> statusFilter = new ComboBox<>(FXCollections.observableArrayList(
                "", "DRAFT", "SUBMITTED", "APPROVED", "BILLED"));
        statusFilter.setValue("");
        statusFilter.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String s) {
                return s == null || s.isBlank() ? t("trabajos.filter.all_status")
                        : t("worklog_status." + s);
            }
            @Override public String fromString(String s) { return s; }
        });
        CheckBox pendingOnly = new CheckBox(t("trabajos.filter.pending_only"));
        Button reloadBtn = new Button(t("accounting.action.refresh"));
        reloadBtn.setGraphic(icon("fas-sync-alt"));

        TreeTableView<WorkLogNode> tree = new TreeTableView<>();
        tree.getStyleClass().add("data-table");
        tree.setShowRoot(false);
        tree.setColumnResizePolicy(TreeTableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        tree.setPlaceholder(new Label(t("trabajos.empty")));
        VBox.setVgrow(tree, Priority.ALWAYS);
        tree.getSelectionModel().setSelectionMode(javafx.scene.control.SelectionMode.MULTIPLE);
        // Fila de cliente: se marca con su clase CSS y alterna plegado al clicar
        // encima (es lo que se pidio); la flechita se ignora porque ya alterna sola.
        tree.setRowFactory(tv -> {
            javafx.scene.control.TreeTableRow<WorkLogNode> row = new javafx.scene.control.TreeTableRow<>() {
                @Override protected void updateItem(WorkLogNode item, boolean empty) {
                    super.updateItem(item, empty);
                    getStyleClass().removeAll("worklog-group-row", "worklog-outside-row");
                    if (empty || item == null) return;
                    if (item.group()) getStyleClass().add("worklog-group-row");
                    else if (item.outside) getStyleClass().add("worklog-outside-row");
                }
            };
            row.setOnMouseClicked(ev -> {
                if (ev.getButton() != javafx.scene.input.MouseButton.PRIMARY) return;
                if (row.isEmpty() || row.getItem() == null || !row.getItem().group()) return;
                if (isDisclosureTarget(ev.getTarget())) return;
                javafx.scene.control.TreeItem<WorkLogNode> ti = row.getTreeItem();
                if (ti != null) ti.setExpanded(!ti.isExpanded());
            });
            return row;
        });

        // Columna del arbol (la de la flechita) = el cliente. En las filas de
        // detalle va vacia: el cliente ya lo dice la cabecera de la que cuelgan.
        TreeTableColumn<WorkLogNode, String> cCust = workLogCol(t("trabajos.col.customer"),
                n -> n.group() ? n.customerName : "", 210);
        TreeTableColumn<WorkLogNode, String> cDate = workLogCol(t("trabajos.col.date"),
                n -> n.group() ? n.lastDate : n.entry.logDate(), 100);
        cDate.setComparator(ISO_DATE_COMPARATOR);
        TreeTableColumn<WorkLogNode, String> cEmp = workLogCol(t("trabajos.col.employee"), n -> {
            if (n.group()) {
                String s = t("trabajos.group.jobs").replace("{n}", String.valueOf(n.jobs.size()));
                if (!n.outsideJobs.isEmpty()) {
                    s += " " + t("trabajos.group.jobs_outside")
                            .replace("{n}", String.valueOf(n.outsideJobs.size()));
                }
                return s;
            }
            // OJO: el parser devuelve "" (no null) para los campos nulos. Comprobar
            // solo != null dejaba la celda Empleado VACIA en los trabajos del
            // titular, en vez de poner "Yo / titular".
            String empId = n.entry.employeeId();
            if (empId == null || empId.isBlank()) return t("trabajos.field.owner");
            String empName = n.entry.employeeName();
            if (empName != null && !empName.isBlank()) return empName;
            return empById.getOrDefault(empId, shortId(empId));
        }, 150);
        TreeTableColumn<WorkLogNode, String> cDesc = workLogCol(t("trabajos.col.description"), n -> {
            if (!n.group()) {
                String d = n.entry.description() == null ? "" : n.entry.description();
                return n.outside ? d + "  · " + t("trabajos.row.outside") : d;
            }
            String s = workLogGroupStatuses(n);
            java.math.BigDecimal out = outsideByCustomer.get(n.customerId);
            if (out != null && out.signum() > 0) {
                s = (s.isEmpty() ? "" : s + " · ")
                        + t("trabajos.group.outside").replace("{amount}", money(out.toPlainString()));
            }
            return s;
        }, 340);
        TreeTableColumn<WorkLogNode, String> cUnit = workLogCol(t("trabajos.col.valuation"),
                n -> n.group() ? "" : workLogValuationLabel(n.entry), 170);
        // Pendiente de facturar y total: los dos numeros que se quieren ver de un
        // vistazo con el cliente plegado. En cero se deja en blanco, para que el
        // ojo vaya directo a los clientes que si tienen algo pendiente.
        TreeTableColumn<WorkLogNode, String> cPending = workLogCol(t("trabajos.col.pending"), n -> {
            java.math.BigDecimal v = n.group() ? n.pending
                    : (workLogPending(n.entry) && n.entry.billableAmount() != null
                            ? n.entry.billableAmount() : java.math.BigDecimal.ZERO);
            return v.signum() == 0 ? "" : money(v.toPlainString());
        }, 105);
        cPending.setComparator(NUMERIC_STRING_COMPARATOR);
        TreeTableColumn<WorkLogNode, String> cTotal = workLogCol(t("trabajos.col.total"), n -> {
            java.math.BigDecimal v = n.group() ? n.total
                    : (n.entry.billableAmount() == null ? java.math.BigDecimal.ZERO : n.entry.billableAmount());
            return v.signum() == 0 ? "" : money(v.toPlainString());
        }, 105);
        cTotal.setComparator(NUMERIC_STRING_COMPARATOR);
        TreeTableColumn<WorkLogNode, String> cStatus = workLogCol(t("trabajos.col.status"),
                n -> n.group() ? (n.pending.signum() > 0 ? t("trabajos.group.to_bill") : t("trabajos.group.up_to_date"))
                        : t("worklog_status." + n.entry.status()), 110);
        tree.getColumns().addAll(java.util.List.of(cCust, cDate, cEmp, cDesc, cUnit, cPending, cTotal, cStatus));

        // TRB-TOTAL — suma de los trabajos listados (con los filtros aplicados).
        final Label totalLbl = new Label();
        totalLbl.getStyleClass().add("settings-hint");
        // TRB-G3 — aviso de pendiente fuera del rango filtrado.
        final Label outsideLbl = new Label();
        outsideLbl.getStyleClass().add("settings-hint");
        outsideLbl.setVisible(false);
        outsideLbl.setManaged(false);

        // Al mover fechas con el boton "todo lo pendiente" se cambian varios
        // filtros de golpe; esto evita encadenar una recarga por cada uno.
        final boolean[] suppressReload = {false};

        Runnable reload = () -> {
            // TRB-G5 — fecha en blanco = extremo abierto. Con las dos en blanco
            // (el arranque) se listan TODOS los trabajos, sin rango.
            java.time.LocalDate from = fromPick.getValue() == null
                    ? WORKLOG_MIN_DATE : fromPick.getValue();
            java.time.LocalDate to = toPick.getValue() == null
                    ? java.time.LocalDate.now().plusYears(5) : toPick.getValue();
            String custId = custIdByName.get(custFilter.getValue());
            String st = statusFilter.getValue();
            boolean pend = pendingOnly.isSelected();
            Task<java.util.List<com.benjagest.ui.model.WorkLogEntry>> task = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.WorkLogEntry> call() throws Exception {
                    java.util.List<com.benjagest.ui.model.WorkLogEntry> rows =
                            altaApiClient.listWorkLogs(from, to, custId, st, pend);
                    // TRB-G3 — segunda llamada: TODO lo pendiente de facturar, sin
                    // rango de fechas. Si falla NO se rompe el listado: solo se
                    // pierde el aviso de "hay pendiente fuera del rango".
                    outsideByCustomer.clear();
                    outsideJobsByCustomer.clear();
                    allPending.clear();
                    try {
                        java.util.List<com.benjagest.ui.model.WorkLogEntry> pendingAll = altaApiClient.listWorkLogs(
                                WORKLOG_MIN_DATE, java.time.LocalDate.now().plusYears(5), custId, null, true);
                        allPending.addAll(pendingAll);
                        String fromIso = from.toString(), toIso = to.toString();
                        for (com.benjagest.ui.model.WorkLogEntry w : pendingAll) {
                            if (w.logDate() == null || w.logDate().isBlank()) continue;
                            if (w.logDate().compareTo(fromIso) >= 0 && w.logDate().compareTo(toIso) <= 0) continue;
                            String key = w.customerId() == null || w.customerId().isBlank() ? "" : w.customerId();
                            outsideByCustomer.merge(key,
                                    w.billableAmount() == null ? java.math.BigDecimal.ZERO : w.billableAmount(),
                                    java.math.BigDecimal::add);
                            outsideJobsByCustomer
                                    .computeIfAbsent(key, k -> new java.util.ArrayList<>())
                                    .add(w);
                        }
                    } catch (Exception ignored) {
                        // sin aviso de fuera de rango; el listado principal manda
                    }
                    return rows;
                }
            };
            task.setOnSucceeded(ev -> {
                java.util.List<com.benjagest.ui.model.WorkLogEntry> rows = task.getValue();
                java.util.List<WorkLogNode> groups =
                        groupWorkLogsByCustomer(rows, outsideJobsByCustomer);
                // TRB-G4 (peticion de Benjamin): NUNCA se despliega solo, ni cuando
                // hay un unico cliente ni al filtrar por uno. Solo queda abierto lo
                // que el usuario haya abierto (expandedCustomers).
                javafx.scene.control.TreeItem<WorkLogNode> root = new javafx.scene.control.TreeItem<>();
                root.setExpanded(true);
                for (WorkLogNode g : groups) {
                    javafx.scene.control.TreeItem<WorkLogNode> gi = new javafx.scene.control.TreeItem<>(g);
                    for (com.benjagest.ui.model.WorkLogEntry w : g.jobs) {
                        gi.getChildren().add(new javafx.scene.control.TreeItem<>(new WorkLogNode(w)));
                    }
                    // TRB-G5 — al final, los pendientes de fuera del rango (fila
                    // atenuada y marcada). Ordenados por fecha para que no queden
                    // sueltos en medio del detalle del cliente.
                    g.outsideJobs.sort((a, b) -> {
                        String da = a.logDate() == null ? "" : a.logDate();
                        String db = b.logDate() == null ? "" : b.logDate();
                        return db.compareTo(da);
                    });
                    for (com.benjagest.ui.model.WorkLogEntry w : g.outsideJobs) {
                        gi.getChildren().add(new javafx.scene.control.TreeItem<>(new WorkLogNode(w, true)));
                    }
                    gi.setExpanded(expandedCustomers.contains(g.customerId));
                    gi.expandedProperty().addListener((o, a, b) -> {
                        if (Boolean.TRUE.equals(b)) expandedCustomers.add(g.customerId);
                        else expandedCustomers.remove(g.customerId);
                    });
                    root.getChildren().add(gi);
                }
                tree.setRoot(root);

                java.math.BigDecimal tot = java.math.BigDecimal.ZERO, pendTot = java.math.BigDecimal.ZERO;
                for (WorkLogNode g : groups) {
                    tot = tot.add(g.total);
                    pendTot = pendTot.add(g.pending);
                }
                totalLbl.setText(t("trabajos.footer.total")
                        .replace("{total}", money(tot.toPlainString()))
                        .replace("{pending}", money(pendTot.toPlainString()))
                        .replace("{n}", String.valueOf(rows.size())));
                java.math.BigDecimal outside = java.math.BigDecimal.ZERO;
                for (java.math.BigDecimal v : outsideByCustomer.values()) outside = outside.add(v);
                boolean hasOutside = outside.signum() > 0;
                outsideLbl.setText(t("trabajos.footer.outside")
                        .replace("{amount}", money(outside.toPlainString())));
                outsideLbl.setVisible(hasOutside);
                outsideLbl.setManaged(hasOutside);
            });
            task.setOnFailed(ev -> showError(t("trabajos.fail.title"),
                    task.getException() == null ? "" : humanizeBackendError(task.getException().getMessage())));
            start(task, "worklogs-load");
        };
        Runnable maybeReload = () -> { if (!suppressReload[0]) reload.run(); };
        reloadBtn.setOnAction(e -> reload.run());
        custFilter.valueProperty().addListener((o, a, b) -> maybeReload.run());
        statusFilter.valueProperty().addListener((o, a, b) -> maybeReload.run());
        pendingOnly.selectedProperty().addListener((o, a, b) -> maybeReload.run());

        // TRB-G3 — llevar el rango de fechas a TODO lo que hay pendiente de facturar.
        Button allPendingBtn = new Button(t("trabajos.action.all_pending"));
        allPendingBtn.setGraphic(icon("fas-calendar-alt"));
        allPendingBtn.getStyleClass().add("button-secondary");
        allPendingBtn.setOnAction(e -> {
            String min = null, max = null;
            for (com.benjagest.ui.model.WorkLogEntry w : allPending) {
                if (w.logDate() == null || w.logDate().isBlank()) continue;
                if (min == null || w.logDate().compareTo(min) < 0) min = w.logDate();
                if (max == null || w.logDate().compareTo(max) > 0) max = w.logDate();
            }
            if (min == null) { showInfo(t("trabajos.title"), t("trabajos.all_pending.none")); return; }
            suppressReload[0] = true;
            try {
                fromPick.setValue(java.time.LocalDate.parse(min));
                toPick.setValue(java.time.LocalDate.parse(max));
                statusFilter.setValue("");
                pendingOnly.setSelected(true);
            } finally {
                suppressReload[0] = false;
            }
            reload.run();
        });

        // TRB-G4 — el hermano del anterior: estirar el rango a TODOS los trabajos
        // (no solo los pendientes) y quitar los filtros, para poder verlo todo sin
        // tener que saberte la fecha del primer trabajo. Consulta el rango completo
        // al pulsarlo, no en cada refresco.
        Button allJobsBtn = new Button(t("trabajos.action.all_jobs"));
        allJobsBtn.setGraphic(icon("fas-list"));
        allJobsBtn.getStyleClass().add("button-secondary");
        allJobsBtn.setOnAction(e -> {
            String custId = custIdByName.get(custFilter.getValue());
            Task<java.util.List<com.benjagest.ui.model.WorkLogEntry>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.WorkLogEntry> call() throws Exception {
                    return altaApiClient.listWorkLogs(WORKLOG_MIN_DATE,
                            java.time.LocalDate.now().plusYears(5), custId, null, false);
                }
            };
            tk.setOnSucceeded(ev -> {
                String min = null, max = null;
                for (com.benjagest.ui.model.WorkLogEntry w : tk.getValue()) {
                    if (w.logDate() == null || w.logDate().isBlank()) continue;
                    if (min == null || w.logDate().compareTo(min) < 0) min = w.logDate();
                    if (max == null || w.logDate().compareTo(max) > 0) max = w.logDate();
                }
                if (min == null) { showInfo(t("trabajos.title"), t("trabajos.all_jobs.none")); return; }
                suppressReload[0] = true;
                try {
                    fromPick.setValue(java.time.LocalDate.parse(min));
                    toPick.setValue(java.time.LocalDate.parse(max));
                    statusFilter.setValue("");
                    pendingOnly.setSelected(false);
                } finally {
                    suppressReload[0] = false;
                }
                reload.run();
            });
            tk.setOnFailed(ev -> showError(t("trabajos.fail.title"),
                    tk.getException() == null ? "" : humanizeBackendError(tk.getException().getMessage())));
            start(tk, "worklogs-all");
        });

        java.util.function.Consumer<Boolean> setAllExpanded = v -> {
            if (tree.getRoot() == null) return;
            for (javafx.scene.control.TreeItem<WorkLogNode> ti : tree.getRoot().getChildren()) ti.setExpanded(v);
        };
        Button expandAllBtn = new Button(t("trabajos.action.expand_all"));
        expandAllBtn.setGraphic(icon("fas-angle-double-down"));
        expandAllBtn.getStyleClass().add("button-secondary");
        expandAllBtn.setOnAction(e -> setAllExpanded.accept(true));
        Button collapseAllBtn = new Button(t("trabajos.action.collapse_all"));
        collapseAllBtn.setGraphic(icon("fas-angle-double-up"));
        collapseAllBtn.getStyleClass().add("button-secondary");
        collapseAllBtn.setOnAction(e -> setAllExpanded.accept(false));

        // Carga inicial de empleados + clientes (para combos), luego refresca.
        Task<Void> meta = new Task<>() {
            @Override protected Void call() throws Exception {
                for (var emp : laborApiClient.listEmployees(true)) empById.put(emp.id(), emp.fullName());
                for (var cust : customerApiClient.list()) custIdByName.put(cust.legalName(), cust.id());
                return null;
            }
        };
        meta.setOnSucceeded(ev -> {
            suppressReload[0] = true;
            try {
                custFilter.getItems().setAll(t("trabajos.filter.all_customers"));
                custFilter.getItems().addAll(custIdByName.keySet());
                custFilter.getSelectionModel().selectFirst();
            } finally {
                suppressReload[0] = false;
            }
            reload.run();
        });
        meta.setOnFailed(ev -> reload.run());
        start(meta, "worklogs-meta");

        newBtn.setOnAction(e -> showWorkLogForm(null, empById, custIdByName, reload));
        ratesBtn.setOnAction(e -> showWorkRatesManager(custIdByName));

        // El trabajo seleccionado (null si lo seleccionado es una cabecera de cliente).
        java.util.function.Supplier<com.benjagest.ui.model.WorkLogEntry> selectedJob = () -> {
            javafx.scene.control.TreeItem<WorkLogNode> ti = tree.getSelectionModel().getSelectedItem();
            return ti == null || ti.getValue() == null || ti.getValue().group() ? null : ti.getValue().entry;
        };
        // TRB-G2 — que se factura: lo seleccionado, y si hay una CABECERA de
        // cliente seleccionada, todos sus trabajos pendientes de golpe.
        java.util.function.Supplier<java.util.List<com.benjagest.ui.model.WorkLogEntry>> billingSelection = () -> {
            java.util.LinkedHashMap<String, com.benjagest.ui.model.WorkLogEntry> out = new java.util.LinkedHashMap<>();
            for (javafx.scene.control.TreeItem<WorkLogNode> ti : tree.getSelectionModel().getSelectedItems()) {
                if (ti == null || ti.getValue() == null) continue;
                WorkLogNode n = ti.getValue();
                if (n.group()) {
                    for (com.benjagest.ui.model.WorkLogEntry w : n.jobs) {
                        if (workLogPending(w)) out.put(w.id(), w);
                    }
                } else {
                    out.put(n.entry.id(), n.entry);
                }
            }
            return new java.util.ArrayList<>(out.values());
        };

        Button editBtn = new Button(t("trabajos.action.edit"));
        editBtn.setGraphic(icon("fas-edit"));
        editBtn.setDisable(true);
        editBtn.setOnAction(e -> {
            var sel = selectedJob.get();
            if (sel != null) showWorkLogForm(sel, empById, custIdByName, reload);
        });
        // TRB-DUP — duplicar el trabajo seleccionado (formulario prellenado, se guarda
        // como trabajo NUEVO; vale también para los ya facturados).
        Button dupBtn = new Button(t("trabajos.action.duplicate"));
        dupBtn.setGraphic(icon("fas-copy"));
        dupBtn.setDisable(true);
        dupBtn.setOnAction(e -> {
            var sel = selectedJob.get();
            if (sel != null) showWorkLogForm(sel, true, empById, custIdByName, reload);
        });
        Button delBtn = new Button(t("trabajos.action.delete"));
        delBtn.setGraphic(icon("fas-trash"));
        delBtn.setDisable(true);
        delBtn.setOnAction(e -> {
            var sel = selectedJob.get();
            if (sel == null) return;
            Alert c = new Alert(Alert.AlertType.CONFIRMATION, t("trabajos.delete.confirm"),
                    ButtonType.OK, ButtonType.CANCEL);
            c.setHeaderText(null);
            c.showAndWait().ifPresent(bt -> {
                if (bt != ButtonType.OK) return;
                runWorkLogTask(() -> altaApiClient.deleteWorkLog(sel.id()), reload);
            });
        });
        Button approveBtn = new Button(t("trabajos.action.approve"));
        approveBtn.setGraphic(icon("fas-check"));
        approveBtn.setDisable(true);
        approveBtn.setOnAction(e -> {
            var sel = selectedJob.get();
            if (sel == null) return;
            // APPROVED → DRAFT (desaprobar); DRAFT o SUBMITTED → APPROVED (aprobar).
            String next = "APPROVED".equals(sel.status()) ? "DRAFT" : "APPROVED";
            runWorkLogTask(() -> altaApiClient.setWorkLogStatus(sel.id(), next), reload);
        });
        Button billBtn = new Button(t("trabajos.action.bill"));
        billBtn.setGraphic(icon("fas-file-invoice-dollar"));
        billBtn.getStyleClass().add("button-primary");
        billBtn.setDisable(true);
        billBtn.setOnAction(e -> showWorkLogBillingDialog(billingSelection.get(), reload));

        tree.getSelectionModel().selectedItemProperty().addListener((o, ov, nv) -> {
            var sel = selectedJob.get();
            boolean one = sel != null;
            boolean editable = one && !"BILLED".equals(sel.status())
                    && (sel.billedInvoiceLineId() == null || sel.billedInvoiceLineId().isBlank());
            editBtn.setDisable(!editable);
            dupBtn.setDisable(!one);
            delBtn.setDisable(!editable);
            approveBtn.setDisable(!one || "BILLED".equals(sel.status()));
            approveBtn.setText(one && "APPROVED".equals(sel.status())
                    ? t("trabajos.action.unapprove") : t("trabajos.action.approve"));
        });
        // El botón Facturar se habilita si TODO lo que se va a facturar es facturable,
        // sin facturar y del MISMO cliente (se factura por cliente).
        tree.getSelectionModel().getSelectedItems().addListener(
                (javafx.collections.ListChangeListener<javafx.scene.control.TreeItem<WorkLogNode>>) ch ->
                        billBtn.setDisable(!sameCustomerBillable(billingSelection.get())));

        javafx.scene.layout.FlowPane actions = actionFlow(
                editBtn, dupBtn, approveBtn, delBtn, billBtn, totalLbl, outsideLbl);
        javafx.scene.layout.FlowPane filters = actionFlow(
                filterGroup(t("accounting.filter.from"), fromPick),
                filterGroup(t("accounting.filter.to"), toPick),
                filterGroup(t("trabajos.col.customer"), custFilter),
                filterGroup(t("trabajos.col.status"), statusFilter),
                pendingOnly, allPendingBtn, allJobsBtn, expandAllBtn, collapseAllBtn, reloadBtn);

        content.getChildren().addAll(header, hint, filters, actions, tree);
        return content;
    }

    /** TRB-G3 — fecha de inicio para "todo lo pendiente" (antes no hay nada). */
    private static final java.time.LocalDate WORKLOG_MIN_DATE = java.time.LocalDate.of(2000, 1, 1);

    /**
     * TRB-G1 — nodo del arbol de Trabajos. Tiene dos caras: CABECERA de cliente
     * (con los agregados del grupo) o TRABAJO (fila de detalle). Las columnas son
     * las mismas para las dos, asi que cada celda decide segun {@link #group()}.
     */
    private static final class WorkLogNode {
        final com.benjagest.ui.model.WorkLogEntry entry;   // null en las cabeceras
        final String customerId;                           // "" = sin cliente
        final String customerName;
        /** TRB-G5 — true si esta fila de detalle cae FUERA del rango filtrado. */
        final boolean outside;
        final java.util.List<com.benjagest.ui.model.WorkLogEntry> jobs = new java.util.ArrayList<>();
        /**
         * TRB-G5 — pendientes de facturar de ESTE cliente que caen fuera del rango
         * de fechas. Cuelgan de la cabecera como filas atenuadas para que lo que
         * avisa la cabecera se VEA al desplegar (antes solo salia el aviso y el
         * trabajo no aparecia por ningun lado). Van aparte de {@code jobs} a
         * proposito: no suman en los agregados ni entran en la seleccion masiva
         * de la cabecera, porque el filtro de fechas sigue mandando en lo que se
         * factura de golpe. Se pueden seleccionar una a una.
         */
        final java.util.List<com.benjagest.ui.model.WorkLogEntry> outsideJobs = new java.util.ArrayList<>();
        final java.util.Map<String, Integer> byStatus = new java.util.LinkedHashMap<>();
        java.math.BigDecimal pending = java.math.BigDecimal.ZERO;
        java.math.BigDecimal total = java.math.BigDecimal.ZERO;
        String lastDate = "";

        /** Fila de detalle. */
        WorkLogNode(com.benjagest.ui.model.WorkLogEntry entry) {
            this(entry, false);
        }

        /** Fila de detalle, marcando si cae fuera del rango filtrado. */
        WorkLogNode(com.benjagest.ui.model.WorkLogEntry entry, boolean outside) {
            this.entry = entry;
            this.customerId = null;
            this.customerName = null;
            this.outside = outside;
        }

        /** Cabecera de cliente. */
        WorkLogNode(String customerId, String customerName) {
            this.entry = null;
            this.customerId = customerId;
            this.customerName = customerName;
            this.outside = false;
        }

        boolean group() { return entry == null; }

        void add(com.benjagest.ui.model.WorkLogEntry w) {
            jobs.add(w);
            java.math.BigDecimal amount = w.billableAmount() == null
                    ? java.math.BigDecimal.ZERO : w.billableAmount();
            total = total.add(amount);
            if (workLogPending(w)) pending = pending.add(amount);
            if (w.logDate() != null && w.logDate().compareTo(lastDate) > 0) lastDate = w.logDate();
            byStatus.merge(w.status() == null ? "" : w.status(), 1, Integer::sum);
        }
    }

    /** TRB-G1 — true si el trabajo esta pendiente de facturar (facturable y sin factura). */
    private static boolean workLogPending(com.benjagest.ui.model.WorkLogEntry w) {
        if (w == null || !w.billable() || "BILLED".equals(w.status())) return false;
        return w.billedInvoiceLineId() == null || w.billedInvoiceLineId().isBlank();
    }

    /**
     * TRB-G1 — agrupa los trabajos por cliente. Orden: primero el cliente con mas
     * PENDIENTE de facturar (que es lo que hay que atacar), luego por total y por
     * nombre; el grupo "Sin cliente" siempre al final.
     */
    private java.util.List<WorkLogNode> groupWorkLogsByCustomer(
            java.util.List<com.benjagest.ui.model.WorkLogEntry> rows,
            java.util.Map<String, java.util.List<com.benjagest.ui.model.WorkLogEntry>> outsideJobs) {
        java.util.LinkedHashMap<String, WorkLogNode> byCustomer = new java.util.LinkedHashMap<>();
        for (com.benjagest.ui.model.WorkLogEntry w : rows) {
            String id = w.customerId() == null || w.customerId().isBlank() ? "" : w.customerId();
            String name = w.customerName() != null && !w.customerName().isBlank() ? w.customerName()
                    : (id.isEmpty() ? t("trabajos.group.no_customer") : shortId(id));
            byCustomer.computeIfAbsent(id, k -> new WorkLogNode(k, name)).add(w);
        }
        // TRB-G5 — engancha a cada cliente sus pendientes de fuera del rango. Si un
        // cliente SOLO tiene trabajos fuera del rango se le crea la cabecera igual:
        // si no, se avisaria de un pendiente que no se puede ver por ningun lado.
        outsideJobs.forEach((id, list) -> {
            if (list == null || list.isEmpty()) return;
            com.benjagest.ui.model.WorkLogEntry first = list.get(0);
            String name = first.customerName() != null && !first.customerName().isBlank()
                    ? first.customerName()
                    : (id.isEmpty() ? t("trabajos.group.no_customer") : shortId(id));
            byCustomer.computeIfAbsent(id, k -> new WorkLogNode(k, name)).outsideJobs.addAll(list);
        });
        java.util.List<WorkLogNode> out = new java.util.ArrayList<>(byCustomer.values());
        out.sort((a, b) -> {
            if (a.customerId.isEmpty() != b.customerId.isEmpty()) return a.customerId.isEmpty() ? 1 : -1;
            int c = b.pending.compareTo(a.pending);
            if (c != 0) return c;
            c = b.total.compareTo(a.total);
            if (c != 0) return c;
            return a.customerName.compareToIgnoreCase(b.customerName);
        });
        return out;
    }

    /** TRB-G1 — desglose de estados de una cabecera: "3 Borrador · 2 Aprobado". */
    private String workLogGroupStatuses(WorkLogNode g) {
        StringBuilder sb = new StringBuilder();
        for (String s : java.util.List.of("DRAFT", "SUBMITTED", "APPROVED", "BILLED")) {
            Integer n = g.byStatus.get(s);
            if (n == null || n == 0) continue;
            if (sb.length() > 0) sb.append(" · ");
            sb.append(n).append(" ").append(t("worklog_status." + s));
        }
        return sb.toString();
    }

    /** TRB-G1 — columna del arbol de Trabajos (mismo texto para cabecera y detalle). */
    private TreeTableColumn<WorkLogNode, String> workLogCol(
            String title, java.util.function.Function<WorkLogNode, String> value, double width) {
        TreeTableColumn<WorkLogNode, String> col = new TreeTableColumn<>(title);
        col.setCellValueFactory(c -> {
            WorkLogNode n = c.getValue() == null ? null : c.getValue().getValue();
            String v = n == null ? "" : value.apply(n);
            return new SimpleStringProperty(v == null ? "" : v);
        });
        if (width > 0) col.setPrefWidth(width);
        return col;
    }

    /** True si el click cayo en la flechita de desplegar (que ya alterna sola). */
    private static boolean isDisclosureTarget(javafx.event.EventTarget target) {
        javafx.scene.Node n = target instanceof javafx.scene.Node node ? node : null;
        while (n != null) {
            if (n.getStyleClass().contains("tree-disclosure-node") || n.getStyleClass().contains("arrow")) {
                return true;
            }
            n = n.getParent();
        }
        return false;
    }

    /** Etiqueta de valoración: "8 h × 30 €" o "Precio cerrado". */
    private String workLogValuationLabel(com.benjagest.ui.model.WorkLogEntry e) {
        if (!e.billable()) return "—";
        if ("FIXED".equals(e.billingUnit())) return t("trabajos.unit.FIXED");
        if (e.quantity() != null && e.unitPrice() != null) {
            return e.quantity().toPlainString() + " " + t("trabajos.unit." + e.billingUnit())
                    + " × " + money(e.unitPrice().toPlainString());
        }
        return "";
    }

    /** True si la selección es no vacía, toda facturable, sin facturar y del mismo cliente. */
    private boolean sameCustomerBillable(java.util.List<com.benjagest.ui.model.WorkLogEntry> sel) {
        if (sel == null || sel.isEmpty()) return false;
        String cust = null;
        for (var w : sel) {
            // OJO: el parser devuelve "" (no null) para campos null. Por eso se
            // comprueba isBlank, no != null (bug: el boton Facturar no se activaba).
            boolean billed = w.billedInvoiceLineId() != null && !w.billedInvoiceLineId().isBlank();
            if (!w.billable() || billed || "BILLED".equals(w.status())) return false;
            if (w.customerId() == null || w.customerId().isBlank()) return false;
            if (cust == null) cust = w.customerId();
            else if (!cust.equals(w.customerId())) return false;
        }
        return true;
    }

    private void runWorkLogTask(WorkLogAction action, Runnable onDone) {
        Task<Void> t = new Task<>() {
            @Override protected Void call() throws Exception { action.run(); return null; }
        };
        t.setOnSucceeded(s -> onDone.run());
        t.setOnFailed(s -> showError(t("trabajos.fail.title"),
                t.getException() == null ? "" : humanizeBackendError(t.getException().getMessage())));
        start(t, "worklog-action");
    }

    /** Alta/edición de un trabajo. */
    private void showWorkLogForm(com.benjagest.ui.model.WorkLogEntry existing,
                                 java.util.Map<String, String> empById,
                                 java.util.LinkedHashMap<String, String> custIdByName,
                                 Runnable onSaved) {
        showWorkLogForm(existing, false, empById, custIdByName, onSaved);
    }

    /**
     * Alta/edición/duplicado de un trabajo. Con {@code duplicate}=true el formulario
     * se prellena con {@code existing} pero al guardar CREA un trabajo nuevo (DRAFT),
     * cambiando lo que se quiera (fecha, cliente…). TRB-MULTI: al crear (alta o
     * duplicado) se puede repetir el mismo trabajo hasta una fecha (un trabajo por
     * día, opcionalmente saltando fines de semana).
     */
    private void showWorkLogForm(com.benjagest.ui.model.WorkLogEntry existing,
                                 boolean duplicate,
                                 java.util.Map<String, String> empById,
                                 java.util.LinkedHashMap<String, String> custIdByName,
                                 Runnable onSaved) {
        final boolean isNew = existing == null || duplicate;
        Stage dlg = new Stage();
        dlg.setTitle(existing == null ? t("trabajos.form.add")
                : duplicate ? t("trabajos.form.duplicate") : t("trabajos.form.edit"));
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        // "Yo / titular" = trabajo SIN empleado (autónomo que trabaja solo). Va el
        // primero y es el valor por defecto si no hay empleados.
        final String ownerLabel = t("trabajos.field.owner");
        java.util.LinkedHashMap<String, String> empIdByName = new java.util.LinkedHashMap<>();
        empIdByName.put(ownerLabel, null);
        empById.forEach((id, name) -> empIdByName.put(name, id));
        ComboBox<String> empCombo = new ComboBox<>(FXCollections.observableArrayList(empIdByName.keySet()));
        empCombo.setValue(ownerLabel);
        ComboBox<String> custCombo = new ComboBox<>();
        custCombo.getItems().add("");
        custCombo.getItems().addAll(custIdByName.keySet());
        custCombo.setValue("");
        DatePicker dateP = new DatePicker(java.time.LocalDate.now());
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(dateP);
        TextArea desc = new TextArea();
        desc.setWrapText(true);
        desc.setPrefRowCount(4);
        CheckBox billable = new CheckBox(t("trabajos.field.billable"));
        ComboBox<String> unitCombo = new ComboBox<>(FXCollections.observableArrayList(
                "HOURS", "DAYS", "MONTHS", "FIXED"));
        unitCombo.setConverter(localizedConverter("trabajos.unit"));
        unitCombo.setValue("HOURS");
        TextField qty = new TextField(); qty.setPromptText("0");
        TextField price = new TextField(); price.setPromptText("0,00");
        TextField fixedAmount = new TextField(); fixedAmount.setPromptText("0,00");
        Label qtyLbl = new Label(t("trabajos.field.quantity"));
        Label priceLbl = new Label(t("trabajos.field.unit_price"));
        Label fixedLbl = new Label(t("trabajos.field.fixed_amount"));
        // TRB-4 — Tarifa: desplegable con las tarifas del cliente (+ generales) para
        // la unidad elegida; al elegir una, autorrellena el precio (y el concepto/
        // importe si es cerrado).
        Label rateLbl = new Label(t("trabajos.field.rate"));
        ComboBox<com.benjagest.ui.model.WorkRateEntry> rateCombo = new ComboBox<>();
        rateCombo.setMaxWidth(Double.MAX_VALUE);
        rateCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(com.benjagest.ui.model.WorkRateEntry rt) {
                return rt == null ? "" : rt.concept() + "  ·  " + money(rt.price().toPlainString());
            }
            @Override public com.benjagest.ui.model.WorkRateEntry fromString(String s) { return null; }
        });
        final java.util.List<com.benjagest.ui.model.WorkRateEntry> rateCache = new java.util.ArrayList<>();

        Runnable refreshUnitFields = () -> {
            boolean fixed = "FIXED".equals(unitCombo.getValue());
            boolean bill = billable.isSelected();
            qtyLbl.setVisible(bill && !fixed); qty.setVisible(bill && !fixed);
            priceLbl.setVisible(bill && !fixed); price.setVisible(bill && !fixed);
            fixedLbl.setVisible(bill && fixed); fixedAmount.setVisible(bill && fixed);
            unitCombo.setDisable(!bill);
        };
        unitCombo.valueProperty().addListener((o, a, b) -> refreshUnitFields.run());
        billable.selectedProperty().addListener((o, a, b) -> refreshUnitFields.run());

        if (existing != null) {
            empCombo.setValue(existing.employeeId() == null ? ownerLabel
                    : empById.getOrDefault(existing.employeeId(), ownerLabel));
            if (existing.customerName() != null) custCombo.setValue(existing.customerName());
            if (existing.logDate() != null) dateP.setValue(java.time.LocalDate.parse(existing.logDate()));
            desc.setText(existing.description());
            billable.setSelected(existing.billable());
            unitCombo.setValue(existing.billingUnit() == null ? "HOURS" : existing.billingUnit());
            if (existing.quantity() != null) qty.setText(existing.quantity().toPlainString());
            if (existing.unitPrice() != null) price.setText(existing.unitPrice().toPlainString());
            if ("FIXED".equals(existing.billingUnit()) && existing.billableAmount() != null) {
                fixedAmount.setText(existing.billableAmount().toPlainString());
            }
        } else {
            billable.setSelected(true);
        }
        refreshUnitFields.run();

        // TRB-MULTI — solo al crear: repetir el trabajo hasta una fecha (un
        // trabajo por día). Vacío = solo el día indicado.
        DatePicker repeatUntil = new DatePicker();
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(repeatUntil);
        CheckBox skipWeekends = new CheckBox(t("trabajos.field.skip_weekends"));
        skipWeekends.setSelected(true);

        // TRB-4 — carga de tarifas del cliente (+ generales) y autorrelleno.
        Runnable refreshRateCombo = () -> {
            String u = unitCombo.getValue();
            java.util.List<com.benjagest.ui.model.WorkRateEntry> matching = rateCache.stream()
                    .filter(rt -> u != null && u.equals(rt.unit())).toList();
            rateCombo.setItems(FXCollections.observableArrayList(matching));
            boolean show = billable.isSelected() && !matching.isEmpty();
            rateLbl.setVisible(show); rateCombo.setVisible(show);
        };
        Runnable loadRates = () -> {
            String cust = custIdByName.get(custCombo.getValue());
            Task<java.util.List<com.benjagest.ui.model.WorkRateEntry>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.WorkRateEntry> call() throws Exception {
                    return altaApiClient.listWorkRates(cust, true);
                }
            };
            tk.setOnSucceeded(ev -> { rateCache.clear(); rateCache.addAll(tk.getValue()); refreshRateCombo.run(); });
            tk.setOnFailed(ev -> { rateCache.clear(); refreshRateCombo.run(); });
            start(tk, "form-rates");
        };
        custCombo.valueProperty().addListener((o, a, b) -> loadRates.run());
        unitCombo.valueProperty().addListener((o, a, b) -> refreshRateCombo.run());
        billable.selectedProperty().addListener((o, a, b) -> refreshRateCombo.run());
        rateCombo.valueProperty().addListener((o, ov, rt) -> {
            if (rt == null) return;
            if ("FIXED".equals(rt.unit())) {
                fixedAmount.setText(rt.price().toPlainString());
                if (desc.getText() == null || desc.getText().isBlank()) desc.setText(rt.concept());
            } else {
                price.setText(rt.price().toPlainString());
            }
        });
        loadRates.run();

        GridPane g = new GridPane();
        g.setHgap(10); g.setVgap(8); g.setPadding(new javafx.geometry.Insets(12));
        // La columna de inputs crece para que la descripción (y los combos) sean anchos.
        javafx.scene.layout.ColumnConstraints c0 = new javafx.scene.layout.ColumnConstraints();
        javafx.scene.layout.ColumnConstraints c1 = new javafx.scene.layout.ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS); c1.setFillWidth(true);
        g.getColumnConstraints().addAll(c0, c1);
        empCombo.setMaxWidth(Double.MAX_VALUE);
        custCombo.setMaxWidth(Double.MAX_VALUE);
        unitCombo.setMaxWidth(Double.MAX_VALUE);
        int r = 0;
        g.add(new Label(t("trabajos.field.employee")), 0, r); g.add(empCombo, 1, r++);
        g.add(new Label(t("trabajos.field.customer")), 0, r); g.add(custCombo, 1, r++);
        g.add(new Label(t("trabajos.field.date")), 0, r); g.add(dateP, 1, r++);
        if (isNew) {
            g.add(new Label(t("trabajos.field.repeat_until")), 0, r); g.add(repeatUntil, 1, r++);
            g.add(skipWeekends, 1, r++);
        }
        g.add(new Label(t("trabajos.field.description")), 0, r); g.add(desc, 1, r++);
        g.add(billable, 1, r++);
        g.add(new Label(t("trabajos.field.unit")), 0, r); g.add(unitCombo, 1, r++);
        g.add(rateLbl, 0, r); g.add(rateCombo, 1, r++);
        g.add(qtyLbl, 0, r); g.add(qty, 1, r++);
        g.add(priceLbl, 0, r); g.add(price, 1, r++);
        g.add(fixedLbl, 0, r); g.add(fixedAmount, 1, r++);

        Button save = new Button(t("dialog.save"));
        save.setGraphic(icon("fas-check"));
        save.getStyleClass().add("button-primary");
        save.setOnAction(e -> {
            // empId null = trabajo del titular (sin empleado): permitido.
            String empId = empIdByName.get(empCombo.getValue());
            boolean bill = billable.isSelected();
            String custId = custIdByName.get(custCombo.getValue());
            if (bill && custId == null) { showError(t("trabajos.fail.title"), t("trabajos.fail.customer")); return; }
            String unit = bill ? unitCombo.getValue() : null;
            java.math.BigDecimal q = bill && !"FIXED".equals(unit) ? parseDecSafe(qty.getText()) : null;
            java.math.BigDecimal p = bill && !"FIXED".equals(unit) ? parseDecSafe(price.getText()) : null;
            java.math.BigDecimal fixed = bill && "FIXED".equals(unit) ? parseDecSafe(fixedAmount.getText()) : null;

            if (!isNew) {
                com.benjagest.ui.model.WorkLogEntry payload = new com.benjagest.ui.model.WorkLogEntry(
                        existing.id(), empId, null,
                        dateP.getValue().toString(), 0, custId, null,
                        desc.getText(), bill, unit, q, p, fixed,
                        existing.status(), null);
                runWorkLogTask(() -> altaApiClient.updateWorkLog(existing.id(), payload),
                        () -> { dlg.close(); onSaved.run(); });
                return;
            }

            // TRB-MULTI — lista de días a crear: solo la fecha, o el rango hasta
            // "Repetir hasta" (máx. 92 días), saltando fines de semana si procede.
            java.time.LocalDate firstDay = dateP.getValue();
            java.time.LocalDate until = repeatUntil.getValue();
            java.time.LocalDate end = until == null ? firstDay : until;
            if (end.isBefore(firstDay) || firstDay.plusDays(92).isBefore(end)) {
                showError(t("trabajos.fail.title"), t("trabajos.fail.repeat_range"));
                return;
            }
            boolean skipWk = until != null && skipWeekends.isSelected();
            java.util.List<java.time.LocalDate> days = new java.util.ArrayList<>();
            for (java.time.LocalDate d = firstDay; !d.isAfter(end); d = d.plusDays(1)) {
                if (skipWk && (d.getDayOfWeek() == java.time.DayOfWeek.SATURDAY
                        || d.getDayOfWeek() == java.time.DayOfWeek.SUNDAY)) continue;
                days.add(d);
            }
            if (days.isEmpty()) {
                showError(t("trabajos.fail.title"), t("trabajos.fail.repeat_range"));
                return;
            }
            runWorkLogTask(() -> {
                for (java.time.LocalDate d : days) {
                    altaApiClient.createWorkLog(new com.benjagest.ui.model.WorkLogEntry(
                            null, empId, null, d.toString(), 0, custId, null,
                            desc.getText(), bill, unit, q, p, fixed, "DRAFT", null));
                }
            }, () -> { dlg.close(); onSaved.run(); });
        });
        Button cancel = new Button(t("dialog.cancel"));
        cancel.setOnAction(e -> dlg.close());
        HBox btns = new HBox(10, cancel, save);
        btns.setAlignment(Pos.CENTER_RIGHT);

        VBox root = new VBox(10, g, btns);
        root.setPadding(new javafx.geometry.Insets(8));
        root.setPrefSize(640, 520);
        Scene scene = new Scene(root);
        scene.getStylesheets().add(getClass().getResource("/com/benjagest/ui/app.css").toExternalForm());
        com.benjagest.ui.support.EditableCells.enableDateMaskOnFocus(scene);
        dlg.setScene(scene);
        dlg.setResizable(true);
        dlg.showAndWait();
    }

    /**
     * TRB-3 — Facturar los trabajos seleccionados (mismo cliente, facturables, sin
     * facturar). Pregunta: una LÍNEA por trabajo o AGRUPAR en una (concepto editable
     * + suma). Crea una factura BORRADOR del cliente y marca los trabajos BILLED.
     */
    private void showWorkLogBillingDialog(java.util.List<com.benjagest.ui.model.WorkLogEntry> sel,
                                          Runnable onDone) {
        if (!sameCustomerBillable(sel)) {
            showError(t("trabajos.fail.title"), t("trabajos.bill.invalid_selection"));
            return;
        }
        Stage dlg = new Stage();
        dlg.setTitle(t("trabajos.bill.title"));
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        java.math.BigDecimal total = sel.stream()
                .map(w -> w.billableAmount() == null ? java.math.BigDecimal.ZERO : w.billableAmount())
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        Label info = new Label(t("trabajos.bill.summary")
                .replace("{n}", String.valueOf(sel.size()))
                .replace("{customer}", sel.get(0).customerName() == null ? "" : sel.get(0).customerName())
                .replace("{total}", money(total.toPlainString())));
        info.setWrapText(true);

        javafx.scene.control.ToggleGroup mode = new javafx.scene.control.ToggleGroup();
        javafx.scene.control.RadioButton perJob = new javafx.scene.control.RadioButton(t("trabajos.bill.per_job"));
        perJob.setToggleGroup(mode); perJob.setSelected(true);
        javafx.scene.control.RadioButton merge = new javafx.scene.control.RadioButton(t("trabajos.bill.merge"));
        merge.setToggleGroup(mode);
        TextField mergedConcept = new TextField(t("trabajos.bill.merged_default"));
        mergedConcept.disableProperty().bind(merge.selectedProperty().not());

        Button create = new Button(t("trabajos.bill.create"));
        create.setGraphic(icon("fas-file-invoice-dollar"));
        create.getStyleClass().add("button-primary");
        create.setOnAction(e -> {
            boolean mergeMode = merge.isSelected();
            java.util.List<String> ids = sel.stream().map(com.benjagest.ui.model.WorkLogEntry::id).toList();
            String concept = mergeMode ? mergedConcept.getText() : null;
            runWorkLogTask(() -> altaApiClient.billWorkLogs(ids, mergeMode, concept),
                    () -> {
                        dlg.close();
                        com.benjagest.ui.support.RefreshBus.emit(com.benjagest.ui.support.RefreshBus.TOPIC_SALES);
                        onDone.run();
                        // Aplazado: mostrar el aviso DESPUÉS de cerrar el modal evita que el
                        // Alert salga en blanco/sin botón (carrera al cerrar el Stage modal).
                        javafx.application.Platform.runLater(() ->
                                showInfo(t("trabajos.bill.ok.title"), t("trabajos.bill.ok.body")));
                    });
        });
        Button cancel = new Button(t("dialog.cancel"));
        cancel.setOnAction(e -> dlg.close());
        HBox btns = new HBox(10, cancel, create);
        btns.setAlignment(Pos.CENTER_RIGHT);

        VBox root = new VBox(12, info, new Separator(), perJob, merge, mergedConcept, btns);
        root.setPadding(new javafx.geometry.Insets(16));
        root.setPrefWidth(520);
        Scene scene = new Scene(root);
        scene.getStylesheets().add(getClass().getResource("/com/benjagest/ui/app.css").toExternalForm());
        dlg.setScene(scene);
        dlg.showAndWait();
    }

    /** TRB-4 — Gestor de tarifas: elige ámbito (General o un cliente) y gestiona sus tarifas. */
    private void showWorkRatesManager(java.util.LinkedHashMap<String, String> custIdByName) {
        Stage dlg = new Stage();
        dlg.setTitle(t("trabajos.rates.title"));
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        final String generalLabel = t("trabajos.rates.general");
        ComboBox<String> scope = new ComboBox<>();
        scope.getItems().add(generalLabel);
        scope.getItems().addAll(custIdByName.keySet());
        scope.setValue(generalLabel);
        java.util.function.Supplier<String> scopeCustomerId = () ->
                generalLabel.equals(scope.getValue()) ? null : custIdByName.get(scope.getValue());

        TableView<com.benjagest.ui.model.WorkRateEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("trabajos.rates.empty")));
        VBox.setVgrow(table, Priority.ALWAYS);
        TableColumn<com.benjagest.ui.model.WorkRateEntry, String> rUnit = new TableColumn<>(t("trabajos.field.unit"));
        rUnit.setCellValueFactory(c -> new SimpleStringProperty(t("trabajos.unit." + c.getValue().unit())));
        rUnit.setPrefWidth(120);
        TableColumn<com.benjagest.ui.model.WorkRateEntry, String> rConcept = new TableColumn<>(t("trabajos.col.description"));
        rConcept.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().concept()));
        TableColumn<com.benjagest.ui.model.WorkRateEntry, String> rPrice = new TableColumn<>(t("trabajos.rates.price"));
        rPrice.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().price() == null ? "" : money(c.getValue().price().toPlainString())));
        rPrice.setPrefWidth(110);
        table.getColumns().addAll(java.util.List.of(rUnit, rConcept, rPrice));

        Runnable reload = () -> {
            String cust = scopeCustomerId.get();
            Task<java.util.List<com.benjagest.ui.model.WorkRateEntry>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.WorkRateEntry> call() throws Exception {
                    return altaApiClient.listWorkRates(cust, false);
                }
            };
            tk.setOnSucceeded(ev -> table.setItems(FXCollections.observableArrayList(tk.getValue())));
            tk.setOnFailed(ev -> showError(t("trabajos.rates.fail"),
                    tk.getException() == null ? "" : humanizeBackendError(tk.getException().getMessage())));
            start(tk, "rates-load");
        };
        scope.valueProperty().addListener((o, a, b) -> reload.run());
        reload.run();

        Button add = new Button(t("trabajos.action.new"));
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

        javafx.scene.layout.FlowPane actions = actionFlow(add, edit, del);
        Region sp = new Region(); HBox.setHgrow(sp, Priority.ALWAYS);
        HBox top = new HBox(8, new Label(t("trabajos.rates.scope")), scope, sp, close);
        top.setAlignment(Pos.CENTER_LEFT);
        Label hint = new Label(t("trabajos.rates.hint"));
        hint.setWrapText(true); hint.getStyleClass().add("settings-hint");

        VBox root = new VBox(12, top, hint, actions, table);
        root.setPadding(new javafx.geometry.Insets(16));
        root.setPrefSize(620, 480);
        Scene scene = new Scene(root);
        scene.getStylesheets().add(getClass().getResource("/com/benjagest/ui/app.css").toExternalForm());
        dlg.setScene(scene);
        dlg.showAndWait();
    }

    /** Alta/edición de una tarifa de un ámbito (cliente o general). */
    private void showWorkRateForm(com.benjagest.ui.model.WorkRateEntry existing,
                                  String customerId, Runnable onSaved) {
        Stage dlg = new Stage();
        dlg.setTitle(existing == null ? t("trabajos.rates.add") : t("trabajos.rates.edit"));
        dlg.initModality(javafx.stage.Modality.APPLICATION_MODAL);

        ComboBox<String> unit = new ComboBox<>(FXCollections.observableArrayList("HOURS", "DAYS", "MONTHS", "FIXED"));
        unit.setConverter(localizedConverter("trabajos.unit"));
        unit.setValue(existing == null ? "HOURS" : existing.unit());
        TextField concept = new TextField(existing == null ? "" : existing.concept());
        TextField price = new TextField(existing == null || existing.price() == null ? "" : existing.price().toPlainString());
        price.setPromptText("0,00");

        GridPane g = new GridPane();
        g.setHgap(10); g.setVgap(8); g.setPadding(new javafx.geometry.Insets(12));
        g.add(new Label(t("trabajos.field.unit")), 0, 0); g.add(unit, 1, 0);
        g.add(new Label(t("trabajos.rates.concept")), 0, 1); g.add(concept, 1, 1);
        g.add(new Label(t("trabajos.rates.price")), 0, 2); g.add(price, 1, 2);

        Button save = new Button(t("dialog.save"));
        save.setGraphic(icon("fas-check")); save.getStyleClass().add("button-primary");
        save.setOnAction(e -> {
            if (concept.getText() == null || concept.getText().isBlank()) {
                showError(t("trabajos.rates.fail"), t("trabajos.rates.fail_concept")); return;
            }
            java.math.BigDecimal p = parseDecSafe(price.getText());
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
        root.setPadding(new javafx.geometry.Insets(8));
        root.setPrefWidth(420);
        Scene scene = new Scene(root);
        scene.getStylesheets().add(getClass().getResource("/com/benjagest/ui/app.css").toExternalForm());
        dlg.setScene(scene);
        dlg.showAndWait();
    }

    /**
     * TRB — Importa trabajos pendientes del cliente como líneas de la factura en
     * edición. Pregunta: una línea por trabajo (preservando cantidad×precio) o
     * agrupar en una (concepto editable + suma). Al guardar/validar la factura, los
     * trabajos importados se marcan FACTURADOS (persistDraft).
     */


    // ===== JOR-2: planificacion de jornada (plantillas de horario) =====

    /** NOM-6b — Instancia de la pantalla de Planificación de jornada. */
    private com.benjagest.ui.screens.ScheduleTemplatesScreen scheduleTemplatesScreen() {
        return new com.benjagest.ui.screens.ScheduleTemplatesScreen(laborApiClient, this::t, this);
    }

    private Node buildScheduleTemplatesTab(java.util.List<com.benjagest.ui.model.EmployeeEntry> employees) {
        return scheduleTemplatesScreen().buildScheduleTemplatesTab(employees);
    }

    private void openShiftCreateDialog(
            java.util.List<com.benjagest.ui.model.EmployeeEntry> employees,
            Runnable onSaved) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(t("labor.shifts.add"));
        dialog.setHeaderText(t("labor.shifts.add.header"));

        ComboBox<com.benjagest.ui.model.EmployeeEntry> empCombo =
                new ComboBox<>(FXCollections.observableArrayList(employees));
        empCombo.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(com.benjagest.ui.model.EmployeeEntry e) {
                return e == null ? "" : e.fullName();
            }
            @Override public com.benjagest.ui.model.EmployeeEntry fromString(String s) { return null; }
        });
        DatePicker dateP = new DatePicker(java.time.LocalDate.now());
        com.benjagest.ui.support.EditableCells.installFlexibleConverter(dateP);
        TextField minutes = new TextField("0");
        TextField desc = new TextField();
        desc.setPromptText(t("labor.shifts.add.desc_prompt"));
        CheckBox billable = new CheckBox(t("labor.shifts.col.billable"));
        TextField amount = new TextField();
        amount.setPromptText(t("labor.shifts.add.amount_prompt"));

        VBox form = new VBox(8,
                new Label(t("labor.shifts.col.employee")), empCombo,
                new Label(t("labor.shifts.col.date")), dateP,
                new Label(t("labor.shifts.col.minutes")), minutes,
                new Label(t("labor.shifts.col.description")), desc,
                billable,
                new Label(t("labor.shifts.col.amount")), amount);
        form.setPadding(new Insets(16));
        form.setPrefWidth(400);
        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.CANCEL, javafx.scene.control.ButtonType.OK);

        dialog.setResultConverter(bt -> {
            if (bt == javafx.scene.control.ButtonType.OK) {
                if (empCombo.getValue() == null || dateP.getValue() == null) {
                    showError(t("labor.shifts.fail.title"), t("labor.shifts.add.missing"));
                    return null;
                }
                int mins;
                java.math.BigDecimal amt = null;
                try {
                    mins = Integer.parseInt(minutes.getText().trim());
                    if (amount.getText() != null && !amount.getText().isBlank()) {
                        amt = new java.math.BigDecimal(amount.getText().trim());
                    }
                } catch (NumberFormatException ex) {
                    showError(t("labor.shifts.fail.title"), t("labor.shifts.add.invalid"));
                    return null;
                }
                final java.math.BigDecimal amtFinal = amt;
                final int minsFinal = mins;
                Task<Void> t = new Task<>() {
                    @Override protected Void call() throws Exception {
                        altaApiClient.createWorkLog(new com.benjagest.ui.model.WorkLogEntry(
                                null, empCombo.getValue().id(), null,
                                dateP.getValue().toString(), minsFinal,
                                null, null, desc.getText(), billable.isSelected(),
                                null, null, null, amtFinal, "DRAFT", null));
                        return null;
                    }
                };
                t.setOnSucceeded(s -> onSaved.run());
                t.setOnFailed(s -> showError(t("labor.shifts.fail.title"),
                        t.getException() == null ? "" : t.getException().getMessage()));
                start(t, "shifts-create");
            }
            return null;
        });
        dialog.showAndWait();
    }

    // ============================================================
    //  L2-IT — Bajas médicas (Incapacidad Temporal)
    // ============================================================
    //
    //  Pestaña del módulo Labor con CRUD de bajas. Backend cerrado en
    //  sesión 2026-06-09 (`labor.leaves.MedicalLeaveService`), UI
    //  pendiente — añadida en sesión autónoma 2026-06-09.
    //
    //  Patrón mínimo: tabla (período, empleado, tipo, estado) + botones
    //  Nueva/Editar/Eliminar + diálogo formulario. Sin filtros por ahora.
    //  Pendientes futuros: filtro por empleado, exportable, vinculo con
    //  cálculo nómina.
    //
    //  i18n: keys "labor.leaves.*" en ambos idiomas.
    private Node buildMedicalLeavesTab(
            java.util.List<com.benjagest.ui.model.EmployeeEntry> employees) {
        return absencesScreen().buildMedicalLeavesTab(employees);
    }

    // ============================================================
    //  L2-SS — Cotizaciones Seguridad Social (TC1 / sistema RED)
    // ============================================================
    //
    //  Listado solo-lectura. Las cuotas se calculan desde las nóminas;
    //  el editor manual NO es prioritario (lo que querría editar el
    //  usuario es la nómina, no la cuota individual).
    //
    //  Patrón: filtros Año + Mes + Empleado al cabezal + tabla con
    //  período, empleado/empresa, tipo, base, cuota, estado. Botón
    //  Eliminar solo activo para DRAFT (backend bloquea DELETE si
    //  !=DRAFT vía 409).
    /**
     * Tipos de cotización a la Seguridad Social por año (PARAM-YEAR). El
     * cálculo de nóminas los lee de aquí; al cambiar la ley solo hay que
     * añadir/editar el año, sin tocar código.
     */
    /** NOM-1 — Instancia de la pantalla de Parámetros laborales (categoría Params). */
    private com.benjagest.ui.screens.LaborParamsScreen laborParamsScreen() {
        return new com.benjagest.ui.screens.LaborParamsScreen(laborApiClient, this::t, this);
    }

    private Node buildSsRatesTab() {
        return laborParamsScreen().buildSsRatesTab();
    }

    /**
     * FM — Gestión de KIOSCOS de fichaje: alta, código de activación (QR) y
     * empleados asignados. El dispositivo abre la web /api/public/kiosk/app y se
     * activa con el código generado aquí.
     */
    /** NOM-6a — Instancia de la pantalla de Kioscos de fichaje. */
    private com.benjagest.ui.screens.KioskDevicesScreen kioskDevicesScreen() {
        return new com.benjagest.ui.screens.KioskDevicesScreen(laborApiClient, this::t, this);
    }

    private Node buildKioskDevicesTab(java.util.List<com.benjagest.ui.model.EmployeeEntry> employees) {
        return kioskDevicesScreen().buildKioskDevicesTab(employees);
    }

    /**
     * N3(b) — Topes de INDEMNIZACIÓN por despido por año (no-code, V127).
     * Tabla editable: el asesor clona el último año y ajusta días/año, topes y
     * exención de IRPF cuando cambie la ley, sin tocar código. El motor de cese
     * (TerminationService) lee de aquí el año del cese.
     */
    private Node buildSeveranceParamsTab() {
        return laborParamsScreen().buildSeveranceParamsTab();
    }

    /**
     * Bases de cotización SS por GRUPO (1-11) y año (V121, patrón no-code).
     * Tabla editable: el asesor selecciona el año, edita las bases mín/máx de
     * cada grupo y puede clonar el último año a uno nuevo. La nómina NO consume
     * todavía esta tabla; las cifras 2026 están marcadas "pendiente de validar".
     */
    private Node buildSsGroupBasesTab() {
        return laborParamsScreen().buildSsGroupBasesTab();
    }

    /**
     * Parámetros de IRPF por año: escala de retención editable + clonar año.
     * Los mínimos/reducciones se arrastran al clonar (raramente cambian).
     */
    private Node buildIrpfParamsTab() {
        return laborParamsScreen().buildIrpfParamsTab();
    }

    /**
     * RETA-0 — Editor de los TRAMOS de cotización del autónomo por año
     * (tabla reta_tramos). Mismo patrón que los parámetros IRPF: combo de año,
     * clonar año y editar la tabla. No-code: al cambiar 2027 se edita aquí.
     */
    /**
     * RETA-3 — Avisos de regularización: recorre la empresa actual + su cartera
     * y marca los autónomos con la base de cotización fuera del tramo que les
     * toca por su rendimiento real (P&L). Desde "Mi gestión" cubre toda la cartera.
     */
    private Node buildRetaAlertsTab() {
        VBox content = new VBox(12);
        content.setPadding(new Insets(16));
        Label hint = new Label(t("labor.retaalerts.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        ComboBox<Integer> yearCombo = new ComboBox<>();
        int cy = java.time.Year.now().getValue();
        for (int y = cy; y >= cy - 4; y--) yearCombo.getItems().add(y);
        yearCombo.setValue(cy);
        yearCombo.setPrefWidth(110);

        TableView<com.benjagest.ui.model.RetaRegularizationEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("labor.retaalerts.empty")));
        TableColumn<com.benjagest.ui.model.RetaRegularizationEntry, String> cCo = new TableColumn<>(t("labor.retaalerts.col.company"));
        cCo.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().companyName()));
        TableColumn<com.benjagest.ui.model.RetaRegularizationEntry, String> cName = new TableColumn<>(t("labor.retaalerts.col.name"));
        cName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().fullName()));
        TableColumn<com.benjagest.ui.model.RetaRegularizationEntry, String> cNet = new TableColumn<>(t("labor.retaalerts.col.net"));
        cNet.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().netIncome())));
        cNet.setComparator(NUMERIC_STRING_COMPARATOR);
        TableColumn<com.benjagest.ui.model.RetaRegularizationEntry, String> cBase = new TableColumn<>(t("labor.retaalerts.col.base"));
        cBase.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().currentBase())));
        cBase.setComparator(NUMERIC_STRING_COMPARATOR);
        TableColumn<com.benjagest.ui.model.RetaRegularizationEntry, String> cTramo = new TableColumn<>(t("labor.retaalerts.col.tramo"));
        cTramo.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().tramoLabel() + " (" + money(c.getValue().baseMin()) + " – " + money(c.getValue().baseMax()) + ")"));
        TableColumn<com.benjagest.ui.model.RetaRegularizationEntry, String> cStatus = new TableColumn<>(t("labor.retaalerts.col.status"));
        cStatus.setCellValueFactory(c -> new SimpleStringProperty(t("labor.retaalerts.status." + c.getValue().status())));
        table.getColumns().addAll(java.util.List.of(cCo, cName, cNet, cBase, cTramo, cStatus));

        Label summary = new Label("");
        summary.getStyleClass().add("settings-hint");

        Runnable scan = () -> {
            Integer y = yearCombo.getValue();
            if (y == null) return;
            summary.setText(t("panorama.loading"));
            Task<java.util.List<com.benjagest.ui.model.RetaRegularizationEntry>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.RetaRegularizationEntry> call() throws Exception {
                    return laborApiClient.scanRetaRegularization(y);
                }
            };
            tk.setOnSucceeded(ev -> {
                var rows = tk.getValue();
                table.setItems(FXCollections.observableArrayList(rows));
                summary.setText(rows.isEmpty()
                        ? t("labor.retaalerts.ok")
                        : t("labor.retaalerts.count").replace("{n}", String.valueOf(rows.size())));
            });
            tk.setOnFailed(ev -> { summary.setText(""); showError(t("labor.retaalerts.failed"),
                    tk.getException() == null ? "" : tk.getException().getMessage()); });
            start(tk, "reta-regularization-scan");
        };
        yearCombo.valueProperty().addListener((o, a, b) -> scan.run());

        Button refresh = new Button(t("labor.retaalerts.scan"));
        refresh.setGraphic(icon("fas-magnifying-glass-chart"));
        refresh.getStyleClass().add("button-primary");
        refresh.setOnAction(e -> scan.run());

        HBox actions = new HBox(8, new Label(t("labor.ssrates.col.year")), yearCombo, refresh, summary);
        actions.setAlignment(Pos.CENTER_LEFT);

        scan.run();
        VBox body = new VBox(10, hint, actions, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        content.getChildren().add(body);
        VBox.setVgrow(body, Priority.ALWAYS);
        return content;
    }

    private Node buildRetaTramosTab() {
        VBox content = new VBox(12);
        content.setPadding(new Insets(16));
        Label hint = new Label(t("labor.retatramos.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        ComboBox<Integer> yearCombo = new ComboBox<>();
        TableView<com.benjagest.ui.model.RetaTramoEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("labor.retatramos.empty")));
        TableColumn<com.benjagest.ui.model.RetaTramoEntry, String> cLabel = new TableColumn<>(t("labor.retatramos.col.label"));
        cLabel.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().label()));
        TableColumn<com.benjagest.ui.model.RetaTramoEntry, String> cInc = new TableColumn<>(t("labor.retatramos.col.income_max"));
        cInc.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().incomeMaxMonthly())));
        cInc.setComparator(NUMERIC_STRING_COMPARATOR);
        TableColumn<com.benjagest.ui.model.RetaTramoEntry, String> cBmin = new TableColumn<>(t("labor.retatramos.col.base_min"));
        cBmin.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().baseMin())));
        cBmin.setComparator(NUMERIC_STRING_COMPARATOR);
        TableColumn<com.benjagest.ui.model.RetaTramoEntry, String> cBmax = new TableColumn<>(t("labor.retatramos.col.base_max"));
        cBmax.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().baseMax())));
        cBmax.setComparator(NUMERIC_STRING_COMPARATOR);
        TableColumn<com.benjagest.ui.model.RetaTramoEntry, String> cQ = new TableColumn<>(t("labor.retatramos.col.quota_min"));
        cQ.setCellValueFactory(c -> new SimpleStringProperty(money(c.getValue().quotaMin())));
        cQ.setComparator(NUMERIC_STRING_COMPARATOR);
        table.getColumns().addAll(java.util.List.of(cLabel, cInc, cBmin, cBmax, cQ));

        Runnable loadTramos = () -> {
            Integer y = yearCombo.getValue();
            if (y == null) return;
            Task<java.util.List<com.benjagest.ui.model.RetaTramoEntry>> tk = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.RetaTramoEntry> call() throws Exception {
                    return laborApiClient.listRetaTramos(y);
                }
            };
            tk.setOnSucceeded(ev -> table.setItems(FXCollections.observableArrayList(tk.getValue())));
            tk.setOnFailed(ev -> showError(t("labor.retatramos.load_failed"),
                    tk.getException() == null ? "" : tk.getException().getMessage()));
            start(tk, "retatramos-load");
        };
        yearCombo.valueProperty().addListener((o, ov, nv) -> loadTramos.run());

        Runnable loadYears = () -> {
            Task<java.util.List<Integer>> tk = new Task<>() {
                @Override protected java.util.List<Integer> call() throws Exception {
                    return laborApiClient.listRetaTramoYears();
                }
            };
            tk.setOnSucceeded(ev -> {
                Integer prev = yearCombo.getValue();
                yearCombo.getItems().setAll(tk.getValue());
                if (prev != null && tk.getValue().contains(prev)) yearCombo.getSelectionModel().select(prev);
                else if (!tk.getValue().isEmpty()) yearCombo.getSelectionModel().selectFirst();
                loadTramos.run();
            });
            tk.setOnFailed(ev -> showError(t("labor.retatramos.load_failed"),
                    tk.getException() == null ? "" : tk.getException().getMessage()));
            start(tk, "retatramos-years");
        };

        Button cloneBtn = new Button(t("labor.irpfparams.clone"));
        cloneBtn.getStyleClass().add("button-primary");
        cloneBtn.setOnAction(e -> {
            int next = (yearCombo.getItems().isEmpty() ? java.time.Year.now().getValue()
                    : yearCombo.getItems().get(0)) + 1;
            TextInputDialog ask = new TextInputDialog(String.valueOf(next));
            ask.setTitle(t("labor.irpfparams.clone"));
            ask.setHeaderText(t("labor.retatramos.clone_prompt"));
            ask.showAndWait().ifPresent(s -> {
                Integer y = parseIntSafe(s);
                if (y == null) return;
                int src = yearCombo.getValue() != null ? yearCombo.getValue()
                        : (yearCombo.getItems().isEmpty() ? y - 1 : yearCombo.getItems().get(0));
                Task<Void> tk = new Task<>() {
                    @Override protected Void call() throws Exception { laborApiClient.cloneRetaTramos(y, src); return null; }
                };
                tk.setOnSucceeded(ev -> { yearCombo.getSelectionModel().clearSelection(); loadYears.run(); });
                tk.setOnFailed(ev -> showError(t("labor.irpfparams.clone"),
                        humanizeBackendError(tk.getException() == null ? "" : tk.getException().getMessage())));
                start(tk, "retatramos-clone");
            });
        });
        Button editBtn = new Button(t("labor.irpfparams.edit"));
        editBtn.getStyleClass().add("button-secondary");
        editBtn.setOnAction(e -> {
            Integer y = yearCombo.getValue();
            if (y != null) showRetaTramosEditor(y, new java.util.ArrayList<>(table.getItems()), loadTramos);
        });
        HBox actions = new HBox(8, new Label(t("labor.ssrates.col.year")), yearCombo, editBtn, cloneBtn);
        actions.setAlignment(Pos.CENTER_LEFT);

        loadYears.run();
        VBox body = new VBox(10, hint, actions, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        content.getChildren().add(body);
        VBox.setVgrow(body, Priority.ALWAYS);
        return content;
    }

    private void showRetaTramosEditor(int year,
            java.util.List<com.benjagest.ui.model.RetaTramoEntry> initial, Runnable onSaved) {
        Dialog<ButtonType> d = new Dialog<>();
        d.setTitle(t("labor.retatramos.edit") + " — " + year);
        ButtonType save = new ButtonType(t("labor.ssrates.save_btn"), ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(save, ButtonType.CANCEL);

        VBox rows = new VBox(6);
        java.util.List<TextField[]> fields = new java.util.ArrayList<>();
        java.util.function.Consumer<com.benjagest.ui.model.RetaTramoEntry> addRow = tr -> {
            TextField fLabel = new TextField(tr == null || tr.label() == null ? "" : tr.label());
            fLabel.setPromptText(t("labor.retatramos.col.label")); fLabel.setPrefWidth(150);
            TextField fInc = new TextField(tr == null || tr.incomeMaxMonthly() == null ? "" : tr.incomeMaxMonthly().toPlainString());
            fInc.setPromptText(t("labor.retatramos.col.income_max")); fInc.setPrefWidth(110);
            TextField fBmin = new TextField(tr == null || tr.baseMin() == null ? "" : tr.baseMin().toPlainString());
            fBmin.setPromptText(t("labor.retatramos.col.base_min")); fBmin.setPrefWidth(100);
            TextField fBmax = new TextField(tr == null || tr.baseMax() == null ? "" : tr.baseMax().toPlainString());
            fBmax.setPromptText(t("labor.retatramos.col.base_max")); fBmax.setPrefWidth(100);
            TextField fQ = new TextField(tr == null || tr.quotaMin() == null ? "" : tr.quotaMin().toPlainString());
            fQ.setPromptText(t("labor.retatramos.col.quota_min")); fQ.setPrefWidth(100);
            TextField[] tuple = {fLabel, fInc, fBmin, fBmax, fQ};
            fields.add(tuple);
            Button del = new Button("✕"); del.getStyleClass().add("button-secondary");
            HBox row = new HBox(8, fLabel, fInc, fBmin, fBmax, fQ, del);
            row.setAlignment(Pos.CENTER_LEFT);
            del.setOnAction(e -> { fields.remove(tuple); rows.getChildren().remove(row); });
            rows.getChildren().add(row);
        };
        for (com.benjagest.ui.model.RetaTramoEntry b : initial) addRow.accept(b);
        Button addBtn = new Button(t("labor.irpfparams.add_row"));
        addBtn.getStyleClass().add("button-secondary");
        addBtn.setOnAction(e -> addRow.accept(null));

        VBox box = new VBox(10, new Label(t("labor.retatramos.edit_hint")), rows, addBtn);
        box.setPadding(new Insets(12));
        installDialog(d, box);
        d.showAndWait().ifPresent(bt -> {
            if (bt != save) return;
            java.util.List<com.benjagest.ui.model.RetaTramoEntry> out = new java.util.ArrayList<>();
            for (TextField[] p : fields) {
                java.math.BigDecimal inc = parseDecSafe(p[1].getText());
                java.math.BigDecimal bmin = parseDecSafe(p[2].getText());
                java.math.BigDecimal bmax = parseDecSafe(p[3].getText());
                java.math.BigDecimal q = parseDecSafe(p[4].getText());
                String label = p[0].getText() == null ? "" : p[0].getText().trim();
                if (inc == null && bmin == null && bmax == null && q == null && label.isBlank()) continue;
                out.add(new com.benjagest.ui.model.RetaTramoEntry(label, inc, bmin, bmax, q));
            }
            Task<Void> tk = new Task<>() {
                @Override protected Void call() throws Exception { laborApiClient.saveRetaTramos(year, out); return null; }
            };
            tk.setOnSucceeded(ev -> onSaved.run());
            tk.setOnFailed(ev -> showError(t("labor.retatramos.edit"),
                    tk.getException() == null ? "" : tk.getException().getMessage()));
            start(tk, "retatramos-save");
        });
    }

    /**
     * CV-VAC — Registro de vacaciones por empleado. Permite que el finiquito
     * calcule las vacaciones pendientes (devengadas − disfrutadas) solo.
     */
    private Node buildVacationsTab(java.util.List<com.benjagest.ui.model.EmployeeEntry> employees) {
        return absencesScreen().buildVacationsTab(employees);
    }

    /**
     * Reporte de coste de empresa por empleado (bloque NOM). Coste anual
     * = bruto pagado + SS a cargo de la empresa (cuotas TC EMPLOYER_*).
     */
    /** NOM-8 — Instancia de la pantalla de Coste empresa + Cotizaciones SS. */
    private com.benjagest.ui.screens.EmployerCostScreen employerCostScreen() {
        return new com.benjagest.ui.screens.EmployerCostScreen(laborApiClient, altaApiClient, this::t, this);
    }

    private Node buildEmployerCostTab() {
        return employerCostScreen().buildEmployerCostTab();
    }

    private Node buildSsContributionsTab(
            java.util.List<com.benjagest.ui.model.EmployeeEntry> employees) {
        return employerCostScreen().buildSsContributionsTab(employees);
    }

}
