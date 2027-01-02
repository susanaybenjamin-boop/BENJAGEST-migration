package com.benjagest.ui.screens;

import com.benjagest.ui.model.AppMode;
import com.benjagest.ui.model.CompanyData;
import com.benjagest.ui.model.CompanyModuleEntry;
import com.benjagest.ui.model.EmailConfig;
import com.benjagest.ui.model.Language;
import com.benjagest.ui.service.AltaApiClient;
import com.benjagest.ui.service.AuthApiClient;
import com.benjagest.ui.service.CertificateApiClient;
import com.benjagest.ui.service.SettingsApiClient;
import com.benjagest.ui.support.Router;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import com.benjagest.ui.model.AuditEvent;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.*;
import javafx.scene.layout.*;

/**
 * SM-2 — Módulo Configuración/Settings (bloque UIR). Extraído del God Object como
 * movimiento puro (mismas claves i18n y CSS, mismo comportamiento). SM-2a mueve el
 * NÚCLEO (empresa, correo + integración Google, módulos, certificados, sesión/PIN,
 * about) + showSettings/settingsView. Las pestañas pesadas (owners, credenciales,
 * auditoría, backup, mi-asesoría, mi-tpb, boe) siguen en el shell y llegan por
 * {@link Host} hasta SM-2b, que las mueve aquí.
 *
 * <p>Todo lo que toca ESTADO del shell (traer ventana al frente, comprobar
 * actualización, timeout de bloqueo, estilo del salvapantallas, nombre de
 * empresa de la sesión, refresco del shell al renombrar empresa o guardar
 * módulos) se delega vía {@link Host}. Los factories puros de UI
 * (textInput/settingsSection/passwordWithToggle) se copian aquí (se comparten
 * con login/perfil, que aún viven en el shell).
 */
public class SettingsScreen extends ScreenBase {

    /** Puente hacia el estado/navegación del shell y las pestañas aún no movidas. */
    public interface Host {
        /** PAR — pantalla de Parámetros por año (la monta el shell). */
        Node yearParams();
        void bringToFront();
        javafx.stage.Window ownerWindow();
        void checkForUpdates(boolean manual);
        // DR-2 — visor PDF interno del shell (mismo que contratos/facturas).
        void showInternalPdfViewer(byte[] bytes, java.nio.file.Path tempPath);
        void refreshLockTimeout(int newTimeoutMin);
        void setScreensaverStyle(String style);
        String sessionCompanyName();
        void onCompanyRenamed(String legalName);
        void onModulesSaved(List<CompanyModuleEntry> catalog);
        // Puentes de "Mi asesoría" hacia estado global del shell (invitaciones + sidebar).
        void pollPendingInvitations();
        void refreshActiveModulesAndRender();
        // MODE-UP — cierra sesion y la app (el modo se arma al arrancar el shell).
        void logoutAndExit();
        void showTpbSignWithPinDialog(com.benjagest.ui.model.TpbAgreementEntry a, javafx.scene.layout.VBox parentSlot);
        void tpbDownloadSignedPdfAction(String agreementId);
        void tpbRevokeAction(String agreementId, Runnable onDone);
        String humanizeTpbStatus(String s);
        String humanizeTpbMethod(String m);
        String humanizeTpbScope(com.benjagest.ui.model.TpbAgreementEntry a);
    }

    private final SettingsApiClient settingsApiClient;
    private final AuthApiClient authApiClient;
    private final CertificateApiClient certificateApi;
    private final AltaApiClient altaApiClient;
    private final AppMode appMode;
    private final Language language;
    private final com.benjagest.ui.service.AdvisoryInvitationApiClient invitationsApi;
    private final Host host;

    // Campos de la pestaña Módulos (movidos del shell).
    private final java.util.Map<String, Boolean> pendingModuleChanges = new java.util.LinkedHashMap<>();
    private final java.util.Map<String, Boolean> moduleBaselineState = new java.util.LinkedHashMap<>();
    private Button saveModulesButton;
    private Label modulesDirtyHint;

    public SettingsScreen(SettingsApiClient settingsApiClient, AuthApiClient authApiClient,
                          CertificateApiClient certificateApi, AltaApiClient altaApiClient,
                          AppMode appMode, Language language,
                          Function<String, String> tt, Router router, com.benjagest.ui.service.AdvisoryInvitationApiClient invitationsApi, Host host) {
        super(tt, router);
        this.settingsApiClient = settingsApiClient;
        this.authApiClient = authApiClient;
        this.certificateApi = certificateApi;
        this.altaApiClient = altaApiClient;
        this.appMode = appMode;
        this.language = language;
        this.invitationsApi = invitationsApi;
        this.host = host;
    }

    // ---- delegados a estado del shell (mismas firmas que el código movido) ----
    private void bringToFront() { host.bringToFront(); }
    private void checkForUpdates(boolean manual) { host.checkForUpdates(manual); }
    private void refreshLockTimeout(int newTimeoutMin) { host.refreshLockTimeout(newTimeoutMin); }
    private void showTpbSignWithPinDialog(com.benjagest.ui.model.TpbAgreementEntry a, javafx.scene.layout.VBox parentSlot) { host.showTpbSignWithPinDialog(a, parentSlot); }
    private void tpbDownloadSignedPdfAction(String agreementId) { host.tpbDownloadSignedPdfAction(agreementId); }
    private void tpbRevokeAction(String agreementId, Runnable onDone) { host.tpbRevokeAction(agreementId, onDone); }
    private String humanizeTpbStatus(String s) { return host.humanizeTpbStatus(s); }
    private String humanizeTpbMethod(String m) { return host.humanizeTpbMethod(m); }
    private String humanizeTpbScope(com.benjagest.ui.model.TpbAgreementEntry a) { return host.humanizeTpbScope(a); }
    private void pollPendingInvitations() { host.pollPendingInvitations(); }
    private void refreshActiveModulesAndRender() { host.refreshActiveModulesAndRender(); }

    // ---- factories puros copiados del shell (se comparten con login/perfil) ----
    private TextField textInput(String value, String prompt) {
        TextField field = new TextField(value == null ? "" : value);
        field.setPromptText(prompt);
        return field;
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

    private Node passwordWithToggle(PasswordField pf) {
        TextField visible = new TextField();
        visible.setPromptText(pf.getPromptText());
        visible.setManaged(false);
        visible.setVisible(false);
        visible.textProperty().bindBidirectional(pf.textProperty());
        javafx.scene.layout.StackPane stack = new javafx.scene.layout.StackPane(pf, visible);
        HBox.setHgrow(stack, Priority.ALWAYS);

        javafx.scene.control.ToggleButton eye = new javafx.scene.control.ToggleButton();
        eye.setGraphic(icon("fas-eye"));
        eye.setFocusTraversable(false);
        eye.setTooltip(new javafx.scene.control.Tooltip(t("password.toggle")));
        eye.setOnAction(e -> {
            boolean show = eye.isSelected();
            pf.setVisible(!show); pf.setManaged(!show);
            visible.setVisible(show); visible.setManaged(show);
            eye.setGraphic(icon(show ? "fas-eye-slash" : "fas-eye"));
        });

        HBox box = new HBox(4, stack, eye);
        box.setAlignment(Pos.CENTER_LEFT);
        box.setMaxWidth(Double.MAX_VALUE);
        return box;
    }

    private static String humanSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024L * 1024) return String.format("%.1f KB", bytes / 1024.0);
        return String.format("%.1f MB", bytes / (1024.0 * 1024));
    }

    private String humanizeCode(String code) {
        if (code == null || code.isBlank()) return "";
        String s = code.replace('_', ' ').trim().toLowerCase();
        return s.isEmpty() ? "" : Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private static String humanizeBackendError(String raw) {
        return com.benjagest.ui.support.BackendErrors.humanize(raw);
    }

    // ---- helpers de layout/formulario copiados del shell (compartidos) ----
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

    private void addFormRow(GridPane grid, int row, String labelText, javafx.scene.Node input) {
        Label fieldLabel = new Label(labelText);
        fieldLabel.getStyleClass().add("form-label");
        grid.add(fieldLabel, 0, row);
        grid.add(input, 1, row);
        GridPane.setHgrow(input, Priority.ALWAYS);
    }

    // ==== cuerpo movido del monolito (SM-2a) ====

    public void showSettings() {
        // Cargamos los tres recursos en paralelo (3 llamadas REST) y
        // construimos el TabPane cuando todas hayan respondido. Si una
        // falla, mostramos error.
        Task<SettingsBundle> task = new Task<>() {
            @Override
            protected SettingsBundle call() throws Exception {
                CompanyData company = settingsApiClient.getCompany();
                EmailConfig email = settingsApiClient.getEmailConfig();
                List<CompanyModuleEntry> modules = settingsApiClient.listModules();
                return new SettingsBundle(company, email, modules);
            }
        };
        task.setOnSucceeded(event -> setCenterAnimated(settingsView(task.getValue())));
        task.setOnFailed(event -> setCenterAnimated(scroll(errorPanel(t("settings.load_failed")))));
        start(task, "settings-load");
    }

    /**
     * REG-3 — Configuración → Integraciones → Google. El admin pega el Client ID
     * y el Client Secret de SU proyecto Google (tipo "Aplicación de escritorio").
     * El secreto se guarda cifrado en el backend y nunca se vuelve a mostrar.
     */
    /**
     * Panel de conexión con Google (Gmail + Calendar) reutilizable. Vive
     * dentro del tab Correo, visible solo cuando el proveedor elegido es
     * Google. La configuración de "mi propio proyecto Google" (client-id/
     * secret per-instalación) queda plegada como avanzado: por defecto se
     * usan las credenciales centrales de BENJAGEST.
     */
    private VBox googleIntegrationPanel() {
        Label title = new Label(t("settings.integrations.google.title"));
        title.getStyleClass().add("settings-section-title");
        Label hint = new Label(t("settings.integrations.google.hint"));
        hint.getStyleClass().add("settings-hint"); hint.setWrapText(true); hint.setMaxWidth(620);
        Label steps = new Label(t("settings.integrations.google.steps"));
        steps.getStyleClass().add("settings-hint"); steps.setWrapText(true); steps.setMaxWidth(620);

        TextField clientId = new TextField();
        clientId.setPromptText("Client ID (…apps.googleusercontent.com)");
        clientId.setMaxWidth(Double.MAX_VALUE);
        PasswordField clientSecret = new PasswordField();
        clientSecret.setPromptText(t("settings.integrations.google.secret_prompt"));
        Label status = new Label();
        status.getStyleClass().add("settings-hint");

        Button save = new Button(t("settings.integrations.google.save"));
        save.getStyleClass().add("button-primary");

        Runnable loadStatus = () -> {
            Task<com.benjagest.ui.service.AuthApiClient.GoogleConfig> tk = new Task<>() {
                @Override protected com.benjagest.ui.service.AuthApiClient.GoogleConfig call() {
                    return authApiClient.googleConfig();
                }
            };
            tk.setOnSucceeded(e -> {
                var c = tk.getValue();
                if (c.clientId() != null) clientId.setText(c.clientId());
                status.setText(c.enabled()
                        ? t("settings.integrations.google.status.enabled")
                        : t("settings.integrations.google.status.disabled"));
            });
            start(tk, "google-cfg-load");
        };

        save.setOnAction(e -> {
            if (clientId.getText() == null || clientId.getText().isBlank()) {
                showError(t("settings.integrations.google.title"), t("settings.integrations.google.need_client_id"));
                return;
            }
            save.setDisable(true);
            Task<Void> tk = new Task<>() {
                @Override protected Void call() throws Exception {
                    authApiClient.saveGoogleConfig(clientId.getText().trim(), clientSecret.getText());
                    return null;
                }
            };
            tk.setOnSucceeded(ev -> {
                save.setDisable(false); clientSecret.clear(); loadStatus.run();
                showInfo(t("settings.integrations.google.title"), t("settings.integrations.google.saved"));
            });
            tk.setOnFailed(ev -> { save.setDisable(false); showError(t("settings.integrations.google.title"),
                    humanizeBackendError(tk.getException() == null ? "" : tk.getException().getMessage())); });
            start(tk, "google-cfg-save");
        });

        GridPane g = new GridPane();
        g.setHgap(10); g.setVgap(8);
        g.add(new Label(t("settings.integrations.google.client_id")), 0, 0); g.add(clientId, 1, 0);
        g.add(new Label(t("settings.integrations.google.secret")), 0, 1); g.add(passwordWithToggle(clientSecret), 1, 1);
        javafx.scene.layout.ColumnConstraints c1 = new javafx.scene.layout.ColumnConstraints();
        c1.setHgrow(Priority.ALWAYS); c1.setFillWidth(true);
        g.getColumnConstraints().addAll(new javafx.scene.layout.ColumnConstraints(), c1);

        // --- Conectar Gmail para enviar correo (sin contraseña de aplicación) ---
        Label gmailTitle = new Label(t("settings.integrations.gmail.title"));
        gmailTitle.getStyleClass().add("settings-section-title");
        Label gmailHint = new Label(t("settings.integrations.gmail.hint"));
        gmailHint.getStyleClass().add("settings-hint"); gmailHint.setWrapText(true); gmailHint.setMaxWidth(620);
        Label gmailStatusLbl = new Label();
        gmailStatusLbl.getStyleClass().add("settings-hint");
        Button connectGmailBtn = new Button(t("settings.integrations.gmail.connect"));
        connectGmailBtn.getStyleClass().add("button-primary");
        connectGmailBtn.setGraphic(icon("fab-google"));
        Button disconnectGmailBtn = new Button(t("settings.integrations.gmail.disconnect"));
        disconnectGmailBtn.getStyleClass().add("button-danger-outline");

        Runnable loadGmail = () -> {
            Task<com.benjagest.ui.service.AuthApiClient.GmailStatus> tk = new Task<>() {
                @Override protected com.benjagest.ui.service.AuthApiClient.GmailStatus call() throws Exception {
                    return authApiClient.gmailStatus();
                }
            };
            tk.setOnSucceeded(e -> {
                var s = tk.getValue();
                gmailStatusLbl.setText(s.gmail()
                        ? t("settings.integrations.gmail.connected").replace("{email}", s.email() == null ? "" : s.email())
                        : t("settings.integrations.gmail.not_connected"));
                disconnectGmailBtn.setDisable(!s.gmail());
            });
            start(tk, "gmail-status");
        };

        connectGmailBtn.setOnAction(e -> {
            connectGmailBtn.setDisable(true);
            Task<Void> tk = new Task<>() {
                @Override protected Void call() throws Exception {
                    com.benjagest.ui.service.AuthApiClient.GoogleConfig cfg = authApiClient.googleConfig();
                    if (!cfg.enabled() || cfg.clientId() == null) throw new IllegalStateException(t("google.not_configured"));
                    var oauth = com.benjagest.ui.service.GoogleDesktopOAuth.authorize(cfg.clientId(),
                            "openid email profile https://www.googleapis.com/auth/gmail.send", true);
                    authApiClient.connectGmail(oauth);
                    return null;
                }
            };
            tk.setOnSucceeded(ev -> { connectGmailBtn.setDisable(false); bringToFront(); loadGmail.run();
                    showInfo(t("settings.integrations.gmail.title"), t("settings.integrations.gmail.connected_ok")); });
            tk.setOnFailed(ev -> { connectGmailBtn.setDisable(false); bringToFront();
                    showError(t("settings.integrations.gmail.title"),
                            tk.getException() == null ? t("google.failed") : tk.getException().getMessage()); });
            start(tk, "gmail-connect");
        });
        disconnectGmailBtn.setOnAction(e -> {
            Task<Void> tk = new Task<>() {
                @Override protected Void call() throws Exception { authApiClient.disconnectGmail(); return null; }
            };
            tk.setOnSucceeded(ev -> loadGmail.run());
            start(tk, "gmail-disconnect");
        });

        // --- Conectar Google Calendar y sincronizar con la Agenda ---
        Label calTitle = new Label(t("settings.integrations.calendar.title"));
        calTitle.getStyleClass().add("settings-section-title");
        Label calHint = new Label(t("settings.integrations.calendar.hint"));
        calHint.getStyleClass().add("settings-hint"); calHint.setWrapText(true); calHint.setMaxWidth(620);
        Label calStatusLbl = new Label();
        calStatusLbl.getStyleClass().add("settings-hint");
        Button connectCalBtn = new Button(t("settings.integrations.calendar.connect"));
        connectCalBtn.getStyleClass().add("button-primary");
        connectCalBtn.setGraphic(icon("fab-google"));
        Button syncCalBtn = new Button(t("settings.integrations.calendar.sync"));
        syncCalBtn.getStyleClass().add("button-secondary");
        syncCalBtn.setGraphic(icon("fas-sync-alt"));

        Runnable loadCalendar = () -> {
            Task<com.benjagest.ui.service.AuthApiClient.GmailStatus> tk = new Task<>() {
                @Override protected com.benjagest.ui.service.AuthApiClient.GmailStatus call() throws Exception {
                    return authApiClient.gmailStatus();
                }
            };
            tk.setOnSucceeded(e -> {
                var s = tk.getValue();
                calStatusLbl.setText(s.calendar()
                        ? t("settings.integrations.calendar.connected").replace("{email}", s.email() == null ? "" : s.email())
                        : t("settings.integrations.calendar.not_connected"));
                syncCalBtn.setDisable(!s.calendar());
            });
            start(tk, "calendar-status");
        };

        connectCalBtn.setOnAction(e -> {
            connectCalBtn.setDisable(true);
            Task<Void> tk = new Task<>() {
                @Override protected Void call() throws Exception {
                    com.benjagest.ui.service.AuthApiClient.GoogleConfig cfg = authApiClient.googleConfig();
                    if (!cfg.enabled() || cfg.clientId() == null) throw new IllegalStateException(t("google.not_configured"));
                    var oauth = com.benjagest.ui.service.GoogleDesktopOAuth.authorize(cfg.clientId(),
                            "openid email profile https://www.googleapis.com/auth/calendar", true);
                    authApiClient.connectCalendar(oauth);
                    return null;
                }
            };
            tk.setOnSucceeded(ev -> { connectCalBtn.setDisable(false); bringToFront(); loadCalendar.run();
                    showInfo(t("settings.integrations.calendar.title"), t("settings.integrations.calendar.connected_ok")); });
            tk.setOnFailed(ev -> { connectCalBtn.setDisable(false); bringToFront();
                    showError(t("settings.integrations.calendar.title"),
                            tk.getException() == null ? t("google.failed") : tk.getException().getMessage()); });
            start(tk, "calendar-connect");
        });
        syncCalBtn.setOnAction(e -> {
            syncCalBtn.setDisable(true);
            Task<com.benjagest.ui.service.AuthApiClient.CalendarSync> tk = new Task<>() {
                @Override protected com.benjagest.ui.service.AuthApiClient.CalendarSync call() throws Exception {
                    return authApiClient.calendarSync();
                }
            };
            tk.setOnSucceeded(ev -> { syncCalBtn.setDisable(false);
                    var r = tk.getValue();
                    com.benjagest.ui.support.RefreshBus.emit(com.benjagest.ui.support.RefreshBus.TOPIC_CALENDAR);
                    showInfo(t("settings.integrations.calendar.title"),
                            t("settings.integrations.calendar.sync_done")
                                    .replace("{pushed}", String.valueOf(r.pushed()))
                                    .replace("{pulled}", String.valueOf(r.pulled()))); });
            tk.setOnFailed(ev -> { syncCalBtn.setDisable(false);
                    showError(t("settings.integrations.calendar.title"),
                            tk.getException() == null ? t("google.failed") : tk.getException().getMessage()); });
            start(tk, "calendar-sync");
        });

        // Config per-instalación (client-id/secret propio): AVANZADO y plegado.
        // Por defecto se usan las credenciales centrales de BENJAGEST.
        VBox advancedContent = new VBox(8, hint, steps, g, new HBox(8, save), status);
        advancedContent.setPadding(new Insets(8, 0, 0, 0));
        javafx.scene.control.TitledPane advanced = new javafx.scene.control.TitledPane(
                t("settings.integrations.google.advanced"), advancedContent);
        advanced.setExpanded(false);
        advanced.setMaxWidth(680);

        VBox box = new VBox(12, title,
                gmailTitle, gmailHint,
                new HBox(8, connectGmailBtn, disconnectGmailBtn), gmailStatusLbl,
                new Separator(), calTitle, calHint,
                new HBox(8, connectCalBtn, syncCalBtn), calStatusLbl,
                new Separator(), advanced);
        box.setMaxWidth(680);
        javafx.application.Platform.runLater(loadStatus);
        javafx.application.Platform.runLater(loadGmail);
        javafx.application.Platform.runLater(loadCalendar);
        return box;
    }

    /** Configuración → Acerca de: versión instalada + buscar actualización. */
    private Node settingsAboutTab() {
        VBox box = new VBox(12);
        box.setPadding(new Insets(16));
        Label section = label(t("settings.about.section"), "settings-section-title");
        Label ver = new Label(t("settings.about.version")
                .replace("{v}", com.benjagest.ui.service.UpdateService.APP_VERSION));
        Label hint = new Label(t("settings.about.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");
        Button check = new Button(t("settings.about.check"));
        check.setGraphic(icon("fas-cloud-download-alt"));
        check.getStyleClass().add("primary-button");
        check.setOnAction(e -> checkForUpdates(true));

        // DR-2 — Declaración responsable del fabricante (RD 1007/2023 +
        // Orden HAC/1177/2024): debe constar "por escrito y de modo
        // visible en el propio sistema informático en cada una de sus
        // versiones". Por eso vive aquí (Acerca de es accesible siempre,
        // tenga o no la empresa el módulo de facturación activo) y se
        // pide con la versión instalada real.
        Label drSection = label(t("settings.about.dr.section"), "settings-section-title");
        Label drHint = new Label(t("settings.about.dr.hint"));
        drHint.setWrapText(true);
        drHint.getStyleClass().add("settings-hint");
        TextArea drText = new TextArea();
        drText.setEditable(false);
        drText.setWrapText(true);
        drText.setPrefRowCount(12);
        Button drPdf = new Button(t("settings.about.dr.pdf"));
        drPdf.setGraphic(icon("fas-file-pdf"));
        drPdf.getStyleClass().add("primary-button");
        drPdf.setOnAction(e -> {
            drPdf.setDisable(true);
            Task<byte[]> dl = new Task<>() {
                @Override protected byte[] call() throws Exception {
                    return altaApiClient.downloadManufacturerDeclarationPdf(
                            com.benjagest.ui.service.UpdateService.APP_VERSION);
                }
            };
            dl.setOnSucceeded(ev -> {
                drPdf.setDisable(false);
                try {
                    java.nio.file.Path tmp = java.nio.file.Files.createTempFile(
                            "declaracion-responsable-", ".pdf");
                    java.nio.file.Files.write(tmp, dl.getValue());
                    host.showInternalPdfViewer(dl.getValue(), tmp);
                } catch (Exception ex) {
                    showError(t("settings.about.dr.fail.title"), ex.getMessage());
                }
            });
            dl.setOnFailed(ev -> {
                drPdf.setDisable(false);
                showError(t("settings.about.dr.fail.title"),
                        humanizeBackendError(dl.getException() == null ? ""
                                : dl.getException().getMessage()));
            });
            start(dl, "dr-pdf");
        });
        Task<String> loadDr = new Task<>() {
            @Override protected String call() throws Exception {
                return altaApiClient.getManufacturerDeclarationText(
                        com.benjagest.ui.service.UpdateService.APP_VERSION);
            }
        };
        loadDr.setOnSucceeded(ev -> drText.setText(loadDr.getValue()));
        loadDr.setOnFailed(ev -> drText.setText(t("settings.about.dr.load_fail")));
        start(loadDr, "dr-text");

        box.getChildren().addAll(section, ver, hint, check,
                new Separator(), drSection, drHint, drText, drPdf);
        return box;
    }

    private VBox settingsView(SettingsBundle bundle) {
        VBox content = content();

        Label title = new Label(t("settings.shell.title"));
        title.getStyleClass().add("module-detail-title");
        Label subtitle = new Label(host.sessionCompanyName());
        subtitle.getStyleClass().add("module-detail-description");
        VBox titleBox = new VBox(4, title, subtitle);
        StackPane moduleIcon = iconBubble("fas-cog", "module-title-icon");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox header = new HBox(16, titleBox, moduleIcon, spacer);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("module-detail-header");

        TabPane tabs = new TabPane();
        tabs.getStyleClass().add("settings-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        Tab companyTab = new Tab(t("settings.tab.company"), settingsCompanyTab(bundle.company()));
        companyTab.setGraphic(icon("fas-building"));
        Tab ownersTab = new Tab(t("settings.tab.owners"), settingsOwnersTab());
        ownersTab.setGraphic(icon("fas-users"));
        Tab emailTab = new Tab(t("settings.tab.email"), settingsEmailTab(bundle.email()));
        emailTab.setGraphic(icon("fas-envelope"));
        Tab modulesTab = new Tab(t("settings.tab.modules"), settingsModulesTab(bundle.modules()));
        modulesTab.setGraphic(icon("fas-cubes"));
        // CRED-OUT (2026-07-15): fuera la pestaña "Credenciales". Guardaba claves de
        // sistemas externos (DEHú, SS RED, SILTRA) que NADIE leía nunca — un almacén
        // pasivo sin consumidores. Los conectores que la justificaban no se harán:
        // el acceso automatizado del DEHú exige ser "Gran destinatario" (persona
        // jurídica con volumen importante) y Benjamin es autónomo. Él entra a esos
        // sistemas con el gestor-navegador y su certificado.
        // El log de uso de certificados que vivía en esa pestaña SÍ está vivo
        // (lo escribe BrowserCertSessionService) y se movió a Certificados.
        // El backend y la tabla external_credentials se conservan intactos.
        //
        // El antiguo tab "Integraciones" (Google) se fusionó en el tab Correo:
        // el panel Google aparece al elegir el proveedor Google.
        Tab certificateTab = new Tab(t("settings.tab.certificate"), settingsCertificateTab());
        certificateTab.setGraphic(icon("fas-certificate"));
        Tab auditTab = new Tab(t("settings.tab.audit"), settingsAuditTab());
        auditTab.setGraphic(icon("fas-shield-alt"));
        // PORT-4 SESSION (2026-06-10) — pestaña Sesión con timeout
        // de inactividad, PIN de sesión y salvapantallas.
        Tab sessionTab = new Tab(t("settings.tab.session"), settingsSessionTab());
        sessionTab.setGraphic(icon("fas-user-clock"));
        // Acerca de / Actualizaciones (versión + buscar actualización).
        Tab aboutTab = new Tab(t("settings.tab.about"), settingsAboutTab());
        aboutTab.setGraphic(icon("fas-sync-alt"));

        // "Mi asesoría" solo tiene sentido para empresas CLIENT — una
        // asesoría no necesita otra asesoría que la asesore.
        tabs.getTabs().addAll(companyTab, ownersTab, emailTab, modulesTab,
                certificateTab, sessionTab, aboutTab);
        if (appMode != AppMode.ADVISORY) {
            Tab advisoryTab = new Tab(t("settings.tab.my_advisory"), settingsMyAdvisoryTab());
            advisoryTab.setGraphic(icon("fas-handshake"));
            tabs.getTabs().add(advisoryTab);
            // Acuerdo TPB con la asesoria — solo cliente. Aqui el
            // empresario consulta estado, descarga el PDF firmado y
            // puede firmar/revocar.
            Tab myTpbTab = new Tab(t("settings.tab.my_tpb"), settingsMyTpbTab());
            myTpbTab.setGraphic(icon("fas-file-signature"));
            tabs.getTabs().add(myTpbTab);
        }
        // BOE-RSS — Alertas BOE solo en modo asesoría.
        if (appMode == AppMode.ADVISORY) {
            Tab boeTab = new Tab(t("settings.tab.boe_alerts"), settingsBoeAlertsTab());
            boeTab.setGraphic(icon("fas-newspaper"));
            tabs.getTabs().add(boeTab);
        }
        // PAR — único sitio de los valores legales, en los dos modos: el
        // empresario también hace nóminas.
        Tab yearParamsTab = new Tab(t("yearparams.title"), host.yearParams());
        yearParamsTab.setGraphic(icon("fas-sliders-h"));
        tabs.getTabs().add(yearParamsTab);
        // SUPERV — Estado del sistema. Va ANTES de Copias de seguridad porque
        // es la pantalla que responde "¿esto está funcionando?", incluida la
        // propia copia. Visible siempre: el caso que la motivó (34 días de
        // avisos del BOE caídos) le pasó al titular, no a un técnico.
        Tab systemTab = new Tab(t("settings.tab.system"), settingsSystemStatusTab());
        systemTab.setGraphic(icon("fas-heartbeat"));
        tabs.getTabs().add(systemTab);

        // BACKUP-LOCAL — pestaña Backups para OWNER/ADMIN.
        Tab backupTab = new Tab(t("settings.tab.backup"), settingsBackupTab());
        backupTab.setGraphic(icon("fas-hdd"));
        tabs.getTabs().add(backupTab);
        tabs.getTabs().add(auditTab);
        // El TabPane crece hasta el final del area central; sin esto, los
        // botones del pie de cada tab podrian quedar fuera de pantalla en
        // portatil.
        VBox.setVgrow(tabs, Priority.ALWAYS);

        content.getChildren().addAll(header, tabs);
        return content;
    }

    private record SettingsBundle(CompanyData company, EmailConfig email, List<CompanyModuleEntry> modules) {
    }

    // ----- Pestana Empresa -----

    private Node settingsCompanyTab(CompanyData company) {
        TextField legalName = textInput(company.legalName(), t("settings.company.prompt.legal_name"));
        TextField tradeName = textInput(company.tradeName(), t("settings.company.prompt.trade_name"));
        TextField taxId = textInput(company.taxIdentifier(), t("settings.company.prompt.tax_id"));
        TextField email = textInput(company.email(), t("settings.company.prompt.email"));
        TextField phone = textInput(company.phone(), t("settings.company.prompt.phone"));
        TextField website = textInput(company.website(), t("settings.company.prompt.website"));

        TextField addressLine = textInput(company.addressLine(), t("settings.company.prompt.address_line"));
        TextField city = textInput(company.city(), t("settings.company.prompt.city"));
        TextField province = textInput(company.province(), t("settings.company.prompt.province"));
        TextField postalCode = textInput(company.postalCode(), t("settings.company.prompt.postal_code"));
        TextField country = textInput(company.country() == null || company.country().isBlank() ? t("settings.company.country.default") : company.country(), t("settings.company.prompt.country"));

        TextField iban = textInput(company.iban(), t("settings.company.prompt.iban"));
        TextField registry = textInput(company.registryInformation(), t("settings.company.prompt.registry"));

        GridPane generalGrid = formGrid();
        addFormRow(generalGrid, 0, t("settings.company.field.legal_name"), legalName);
        addFormRow(generalGrid, 1, t("settings.company.field.trade_name"), tradeName);
        addFormRow(generalGrid, 2, t("settings.company.field.tax_id"), taxId);
        addFormRow(generalGrid, 3, t("settings.company.field.email"), email);
        addFormRow(generalGrid, 4, t("settings.company.field.phone"), phone);
        addFormRow(generalGrid, 5, t("settings.company.field.website"), website);

        GridPane addressGrid = formGrid();
        addFormRow(addressGrid, 0, t("settings.company.field.address"), addressLine);
        addFormRow(addressGrid, 1, t("settings.company.field.city"), city);
        addFormRow(addressGrid, 2, t("settings.company.field.province"), province);
        addFormRow(addressGrid, 3, t("settings.company.field.postal_code"), postalCode);
        addFormRow(addressGrid, 4, t("settings.company.field.country"), country);

        // Tras V22 (consolidacion 2026-06-04), los textos "de factura"
        // (pie, condiciones legales, exencion IVA, IVA reducido,
        // rectificativa) se editan SOLO en Facturacion -> Configuracion
        // -> Textos legales. Aqui solo quedan los datos administrativos
        // (IBAN para domiciliacion, registro mercantil para
        // identificacion juridica).
        GridPane billingGrid = formGrid();
        addFormRow(billingGrid, 0, t("settings.company.field.iban"), iban);
        addFormRow(billingGrid, 1, t("settings.company.field.registry"), registry);
        Label billingNote = new Label(t("settings.company.billing_note"));
        billingNote.setWrapText(true);
        billingNote.getStyleClass().add("settings-hint");

        Label typeNote = new Label(t("settings.company.type_note_prefix")
                + localizedEnum("customer_type", company.companyType())
                + t("settings.company.type_note_suffix"));
        typeNote.getStyleClass().add("settings-hint");

        Button save = new Button(t("settings.company.save"));
        save.setGraphic(icon("fas-save"));
        save.setOnAction(event -> saveCompany(new CompanyData(
                company.id(),
                legalName.getText(),
                tradeName.getText(),
                taxId.getText(),
                company.companyType(),
                email.getText(),
                phone.getText(),
                website.getText(),
                addressLine.getText(),
                city.getText(),
                province.getText(),
                postalCode.getText(),
                country.getText(),
                iban.getText(),
                registry.getText()
        )));

        HBox actions = new HBox(save);
        actions.getStyleClass().add("settings-actions");

        // PORT-4 LOGO (2026-06-10) — Sección Logo de empresa.
        Node logoSection = buildCompanyLogoSection();

        VBox body = new VBox(16,
                label(t("settings.company.section.general"), "settings-section-title"),
                generalGrid,
                typeNote,
                new Separator(),
                label(t("settings.company.section.address"), "settings-section-title"),
                addressGrid,
                new Separator(),
                label(t("settings.company.section.billing"), "settings-section-title"),
                label(t("settings.company.section.billing.hint"), "settings-hint"),
                billingGrid,
                billingNote,
                new Separator(),
                logoSection
        );

        // MODE-UP — "Subir a modo asesoria". Solo aparece a quien puede hacerlo
        // (OWNER de una empresa CLIENT en modo empresario); el backend lo vuelve
        // a comprobar.
        Node upgradeSection = buildAdvisoryUpgradeSection(company);
        if (upgradeSection != null) {
            body.getChildren().addAll(new Separator(), upgradeSection);
        }

        Label sectionTitle = label(t("settings.company.section_label"), "settings-section-title");
        return tabLayout(sectionTitle, body, actions);
    }

    // ============================================================
    //  PIN-PAIR-SESSION — Emparejar este equipo desde la sesion
    // ============================================================

    /**
     * Empareja ESTE equipo con la sesión ya abierta, para poder abrir la app
     * con el PIN. Es el camino de quien entra con Google: el emparejado de la
     * pantalla de arranque pide la contraseña de la cuenta, y una cuenta de
     * Google no tiene.
     *
     * <p>Sin PIN de sesión definido no se empareja: el teclado del arranque
     * compara contra ese PIN, así que el equipo quedaría emparejado y sin
     * forma de entrar.
     */
    private void pairThisDevice(boolean[] sessionPinConfigured, Runnable reloadDevices) {
        if (!sessionPinConfigured[0]) {
            showInfo(t("settings.session.devices.pair_this.need_pin.title"),
                    t("settings.session.devices.pair_this.need_pin.body"));
            return;
        }
        TextInputDialog ask = new TextInputDialog();
        ask.setTitle(t("settings.session.devices.pair_this"));
        ask.setHeaderText(t("settings.session.devices.pair_this.ask.title"));
        ask.setContentText(t("settings.session.devices.pair_this.ask.prompt"));
        ask.getDialogPane().setPrefSize(520, 220);
        if (host.ownerWindow() != null) ask.initOwner(host.ownerWindow());
        String name = ask.showAndWait().map(String::trim).orElse("");
        if (name.isEmpty()) return;

        Task<com.benjagest.ui.service.AuthApiClient.PairResult> task = new Task<>() {
            @Override protected com.benjagest.ui.service.AuthApiClient.PairResult call()
                    throws Exception {
                return altaApiClient.pairThisDevice(name);
            }
        };
        task.setOnSucceeded(ev -> {
            var r = task.getValue();
            try {
                com.benjagest.ui.service.DeviceConfig.save(
                        r.deviceId(), r.deviceSecret(), r.companyId(), r.companyName());
            } catch (java.io.IOException ex) {
                showError(t("settings.session.devices.pair_this.fail.title"),
                        t("pin.pair.save.fail.body"));
                return;
            }
            showInfo(t("settings.session.devices.pair_this.ok.title"),
                    t("settings.session.devices.pair_this.ok.body"));
            reloadDevices.run();
        });
        task.setOnFailed(ev -> showError(t("settings.session.devices.pair_this.fail.title"),
                task.getException() == null || task.getException().getMessage() == null
                        ? t("settings.session.devices.pair_this.fail.body")
                        : task.getException().getMessage()));
        start(task, "pair-this-device");
    }

    // ============================================================
    //  MODE-UP — Subida de EMPRESARIO a ASESORIA
    // ============================================================

    /**
     * Bloque que ofrece convertir la cuenta en asesoria. Devuelve {@code null}
     * cuando no aplica: en modo asesoria (ya esta hecho), en una empresa que no
     * sea CLIENT, o si quien mira no es OWNER.
     */
    private Node buildAdvisoryUpgradeSection(CompanyData company) {
        boolean clientCompany = "CLIENT".equalsIgnoreCase(company.companyType());
        boolean owner = "OWNER".equalsIgnoreCase(
                com.benjagest.ui.service.AuthSession.get().roleInActiveCompany());
        if (appMode == AppMode.ADVISORY || !clientCompany || !owner) return null;

        Label title = label(t("settings.company.upgrade.section"), "settings-section-title");
        Label hint = label(t("settings.company.upgrade.hint"), "settings-hint");
        hint.setWrapText(true);
        Button upgrade = new Button(t("settings.company.upgrade.button"));
        upgrade.setGraphic(icon("fas-briefcase"));
        upgrade.getStyleClass().add("primary-button");
        upgrade.setOnAction(ev -> confirmAdvisoryUpgrade());
        HBox upgradeActions = new HBox(8, upgrade);
        upgradeActions.setAlignment(Pos.CENTER_LEFT);

        VBox box = new VBox(8, title, hint, upgradeActions);
        box.getStyleClass().add("settings-section");
        return box;
    }

    /**
     * Confirmacion + llamada. Al terminar bien, la app se cierra: el modo se
     * arma al arrancar el shell, asi que hay que volver a abrirla para entrar ya
     * como asesoria.
     */
    private void confirmAdvisoryUpgrade() {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle(t("settings.company.upgrade.confirm.title"));
        confirm.setHeaderText(t("settings.company.upgrade.confirm.title"));
        confirm.getDialogPane().setContentText(t("settings.company.upgrade.confirm.body"));
        confirm.getDialogPane().setPrefSize(620, 320);
        if (host.ownerWindow() != null) confirm.initOwner(host.ownerWindow());
        if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) return;

        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                settingsApiClient.upgradeToAdvisory();
                return null;
            }
        };
        task.setOnSucceeded(ev -> {
            // info() es modal: el cierre ocurre cuando el usuario acepta.
            showInfo(t("settings.company.upgrade.done.title"),
                    t("settings.company.upgrade.done.body"));
            host.logoutAndExit();
        });
        task.setOnFailed(ev -> {
            Throwable error = task.getException();
            String raw = error == null || error.getMessage() == null ? "" : error.getMessage();
            String key;
            if (raw.contains("LINKED_TO_ADVISORY")) {
                key = "settings.company.upgrade.error.linked";
            } else if (raw.contains("ALREADY_ADVISORY")) {
                key = "settings.company.upgrade.error.already";
            } else {
                key = "settings.company.upgrade.error.generic";
            }
            showError(t("settings.company.upgrade.error.title"), t(key));
        });
        start(task, "advisory-upgrade");
    }

    // ============================================================
    //  PORT-4 SESSION — Pestaña "Sesión" de Configuración
    // ============================================================
    private Node settingsSessionTab() {
        VBox body = new VBox(20);
        body.setPadding(new Insets(8));

        // --- Sección 1: bloqueo por inactividad ---
        Label lockTitle = label(t("settings.session.lock.title"), "settings-section-title");
        Label lockHint = new Label(t("settings.session.lock.hint"));
        lockHint.setWrapText(true);
        lockHint.getStyleClass().add("settings-hint");
        javafx.scene.control.Spinner<Integer> timeoutSpin =
                new javafx.scene.control.Spinner<>(0, 120, 0, 1);
        timeoutSpin.setEditable(true);
        Label timeoutSuffix = new Label(t("settings.session.lock.minutes"));
        HBox timeoutRow = new HBox(8, timeoutSpin, timeoutSuffix);
        timeoutRow.setAlignment(Pos.CENTER_LEFT);
        Label zeroHint = new Label(t("settings.session.lock.zero_hint"));
        zeroHint.getStyleClass().add("settings-hint");
        zeroHint.setWrapText(true);
        VBox lockSection = new VBox(8, lockTitle, lockHint, timeoutRow, zeroHint);
        lockSection.getStyleClass().add("settings-section");

        // --- Sección 2: PIN de sesión ---
        Label pinTitle = label(t("settings.session.pin.title"), "settings-section-title");
        Label pinHint = new Label(t("settings.session.pin.hint"));
        pinHint.setWrapText(true);
        pinHint.getStyleClass().add("settings-hint");
        Label pinStatus = new Label(t("settings.session.pin.status.unknown"));
        pinStatus.getStyleClass().add("settings-hint");
        Button definePinBtn = new Button(t("settings.session.pin.btn.define"));
        definePinBtn.setGraphic(icon("fas-lock"));
        Button changePinBtn = new Button(t("settings.session.pin.btn.change"));
        changePinBtn.setGraphic(icon("fas-key"));
        Button removePinBtn = new Button(t("settings.session.pin.btn.remove"));
        removePinBtn.setGraphic(icon("fas-unlock"));
        HBox pinActions = new HBox(8, definePinBtn, changePinBtn, removePinBtn);
        pinActions.setAlignment(Pos.CENTER_LEFT);
        VBox pinSection = new VBox(8, pinTitle, pinHint, pinStatus, pinActions);
        pinSection.getStyleClass().add("settings-section");

        // --- Sección 3: Equipos vinculados (multi-puesto por PIN) ---
        // Antes no había forma de ver/quitar los equipos emparejados: al llegar al
        // límite (5) no se podía emparejar ninguno más y no aparecían en ningún sitio.
        Label devTitle = label(t("settings.session.devices.title"), "settings-section-title");
        Label devHint = new Label(t("settings.session.devices.hint"));
        devHint.setWrapText(true);
        devHint.getStyleClass().add("settings-hint");
        javafx.scene.control.ListView<com.benjagest.ui.model.PairedDeviceEntry> devList =
                new javafx.scene.control.ListView<>();
        devList.setPrefHeight(150);
        devList.setPlaceholder(new Label(t("settings.session.devices.empty")));
        devList.setCellFactory(lv -> new javafx.scene.control.ListCell<>() {
            @Override protected void updateItem(com.benjagest.ui.model.PairedDeviceEntry d, boolean empty) {
                super.updateItem(d, empty);
                if (empty || d == null) { setText(null); return; }
                String name = d.name() == null || d.name().isBlank() ? "—" : d.name();
                String seen = d.lastSeenAt() == null || d.lastSeenAt().isBlank()
                        ? t("settings.session.devices.never") : d.lastSeenAt();
                setText(name + "   ·   " + t("settings.session.devices.last_seen") + " " + seen);
            }
        });
        Button devRefresh = new Button(t("refresh"));
        devRefresh.setGraphic(icon("fas-sync-alt"));
        Button devRevoke = new Button(t("settings.session.devices.revoke"));
        devRevoke.setGraphic(icon("fas-unlink"));
        devRevoke.setDisable(true);
        devList.getSelectionModel().selectedItemProperty().addListener(
                (o, a, b) -> devRevoke.setDisable(b == null));
        // ¿Hay PIN de sesión definido? Lo rellena la carga de más abajo. Sin
        // PIN, emparejar no sirve de nada: el teclado del arranque no te
        // dejaría entrar.
        boolean[] sessionPinConfigured = { false };

        // PIN-PAIR-SESSION — emparejar ESTE equipo con la sesión ya abierta.
        // El emparejado de la pantalla de arranque pide la contraseña de la
        // cuenta, y quien entra con Google no tiene: este es su camino.
        Button devPairThis = new Button(t("settings.session.devices.pair_this"));
        devPairThis.setGraphic(icon("fas-link"));
        devPairThis.getStyleClass().add("primary-button");
        HBox devActions = new HBox(8, devPairThis, devRefresh, devRevoke);
        devActions.setAlignment(Pos.CENTER_LEFT);
        VBox devSection = new VBox(8, devTitle, devHint, devList, devActions);
        devSection.getStyleClass().add("settings-section");

        // PIN-PAIR-SESSION — "Cómo entras": hasta ahora la app no decía en
        // ningún sitio si la cuenta tiene contraseña, con lo que el emparejado
        // clásico fallaba con un "Credenciales no válidas" sin explicación.
        Label loginTitle = label(t("settings.session.login_method.title"), "settings-section-title");
        Label loginStatus = new Label(t("settings.session.login_method.unknown"));
        loginStatus.setWrapText(true);
        loginStatus.getStyleClass().add("settings-hint");
        VBox loginSection = new VBox(8, loginTitle, loginStatus);
        loginSection.getStyleClass().add("settings-section");

        Runnable reloadDevices = () -> {
            Task<java.util.List<com.benjagest.ui.model.PairedDeviceEntry>> dtask = new Task<>() {
                @Override protected java.util.List<com.benjagest.ui.model.PairedDeviceEntry> call()
                        throws Exception {
                    return altaApiClient.listPairedDevices();
                }
            };
            dtask.setOnSucceeded(ev -> devList.getItems().setAll(dtask.getValue()));
            dtask.setOnFailed(ev -> { /* silencioso: no bloquea la pestaña Sesión */ });
            start(dtask, "list-devices");
        };
        devRefresh.setOnAction(e -> reloadDevices.run());
        devRevoke.setOnAction(e -> {
            com.benjagest.ui.model.PairedDeviceEntry sel = devList.getSelectionModel().getSelectedItem();
            if (sel == null) return;
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    t("settings.session.devices.revoke.confirm"), ButtonType.YES, ButtonType.NO);
            confirm.setHeaderText(t("settings.session.devices.revoke"));
            confirm.showAndWait().ifPresent(bt -> {
                if (bt != ButtonType.YES) return;
                Task<Void> rtask = new Task<>() {
                    @Override protected Void call() throws Exception {
                        altaApiClient.revokePairedDevice(sel.id());
                        return null;
                    }
                };
                rtask.setOnSucceeded(ev -> reloadDevices.run());
                rtask.setOnFailed(ev -> showError(t("settings.session.devices.revoke"),
                        rtask.getException() == null ? "" : rtask.getException().getMessage()));
                start(rtask, "revoke-device");
            });
        });
        devPairThis.setOnAction(e -> pairThisDevice(sessionPinConfigured, reloadDevices));
        reloadDevices.run();

        // --- Sección 3: Salvapantallas ---
        // SALVAPANTALLAS: único estilo = reloj sobre fondo azul (decisión Benjamin
        // 2026-06-27 — el logo/carrusel provocaba crash nativo D3D en Windows).
        // Se queda fijo por defecto; sin selector.

        // --- Footer guardar ---
        Button saveBtn = new Button(t("settings.session.save"));
        saveBtn.setGraphic(icon("fas-save"));
        saveBtn.getStyleClass().add("button-primary");
        HBox footer = new HBox(saveBtn);
        footer.setAlignment(Pos.CENTER_RIGHT);

        body.getChildren().addAll(loginSection, lockSection, pinSection, devSection, footer);

        // --- Carga + handlers ---
        Runnable reloadLoginMethods = () -> {
            Task<com.benjagest.ui.service.AltaApiClient.LoginMethods> lm = new Task<>() {
                @Override protected com.benjagest.ui.service.AltaApiClient.LoginMethods call()
                        throws Exception {
                    return altaApiClient.loginMethods();
                }
            };
            lm.setOnSucceeded(ev -> {
                var m = lm.getValue();
                String key;
                if (m.hasPassword() && m.googleLinked()) {
                    key = "settings.session.login_method.both";
                } else if (m.googleLinked()) {
                    key = "settings.session.login_method.google";
                } else if (m.hasPassword()) {
                    key = "settings.session.login_method.password";
                } else {
                    key = "settings.session.login_method.unknown";
                }
                loginStatus.setText(t(key));
            });
            lm.setOnFailed(ev -> { /* silencioso: es informativo */ });
            start(lm, "login-methods");
        };
        reloadLoginMethods.run();

        Runnable reload = () -> {
            Task<com.benjagest.ui.model.SessionStatusEntry> task = new Task<>() {
                @Override protected com.benjagest.ui.model.SessionStatusEntry call() throws Exception {
                    return altaApiClient.getSessionStatus();
                }
            };
            task.setOnSucceeded(ev -> {
                var s = task.getValue();
                timeoutSpin.getValueFactory().setValue(s.pinTimeoutMin());
                sessionPinConfigured[0] = s.pinConfigured();
                if (s.pinConfigured()) {
                    pinStatus.setText(t("settings.session.pin.status.configured"));
                    definePinBtn.setDisable(true);
                    changePinBtn.setDisable(false);
                    removePinBtn.setDisable(false);
                } else {
                    pinStatus.setText(t("settings.session.pin.status.missing"));
                    definePinBtn.setDisable(false);
                    changePinBtn.setDisable(true);
                    removePinBtn.setDisable(true);
                }
                // Aplicar el timeout al checker LOCK en caliente.
                refreshLockTimeout(s.pinTimeoutMin());
                host.setScreensaverStyle("clock");
            });
            task.setOnFailed(ev -> showError(t("settings.session.fail.title"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "session-load");
        };

        saveBtn.setOnAction(ev -> {
            Task<com.benjagest.ui.model.SessionStatusEntry> save = new Task<>() {
                @Override protected com.benjagest.ui.model.SessionStatusEntry call() throws Exception {
                    return altaApiClient.saveSessionSettings(
                            timeoutSpin.getValue(), "clock");
                }
            };
            save.setOnSucceeded(s -> {
                refreshLockTimeout(save.getValue().pinTimeoutMin());
                host.setScreensaverStyle("clock");
                Alert ok = new Alert(Alert.AlertType.INFORMATION);
                ok.setTitle(t("settings.session.save.ok.title"));
                ok.setHeaderText(t("settings.session.save.ok.body"));
                ok.showAndWait();
            });
            save.setOnFailed(s -> showError(t("settings.session.fail.title"),
                    save.getException() == null ? "" : save.getException().getMessage()));
            start(save, "session-save");
        });

        definePinBtn.setOnAction(ev -> openSessionPinDialog(false, reload));
        changePinBtn.setOnAction(ev -> openSessionPinDialog(true, reload));
        removePinBtn.setOnAction(ev -> openSessionPinRemoveDialog(reload));

        reload.run();

        ScrollPane scroll = new ScrollPane(body);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("content-scroll");
        return scroll;
    }

    private void openSessionPinDialog(boolean requireCurrent, Runnable onSaved) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(t(requireCurrent
                ? "settings.session.pin.dialog.change.title"
                : "settings.session.pin.dialog.define.title"));
        dialog.setHeaderText(t(requireCurrent
                ? "settings.session.pin.dialog.change.header"
                : "settings.session.pin.dialog.define.header"));

        PasswordField currentField = new PasswordField();
        currentField.setPromptText(t("settings.session.pin.dialog.current"));
        PasswordField newField = new PasswordField();
        newField.setPromptText(t("settings.session.pin.dialog.new"));
        PasswordField confirmField = new PasswordField();
        confirmField.setPromptText(t("settings.session.pin.dialog.confirm"));

        VBox form = new VBox(10);
        if (requireCurrent) {
            form.getChildren().addAll(
                    new Label(t("settings.session.pin.dialog.current")), currentField);
        }
        form.getChildren().addAll(
                new Label(t("settings.session.pin.dialog.new")), newField,
                new Label(t("settings.session.pin.dialog.confirm")), confirmField,
                new Label(t("settings.session.pin.dialog.rules")));
        form.setPadding(new Insets(16));
        form.setPrefWidth(380);

        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.CANCEL, javafx.scene.control.ButtonType.OK);
        ((javafx.scene.control.Button) dialog.getDialogPane()
                .lookupButton(javafx.scene.control.ButtonType.OK))
                .setText(t("settings.session.pin.dialog.save"));

        dialog.setResultConverter(bt -> {
            if (bt == javafx.scene.control.ButtonType.OK) {
                String newPin = newField.getText();
                String confirm = confirmField.getText();
                if (newPin == null || newPin.isBlank() || !newPin.equals(confirm)) {
                    showError(t("settings.session.pin.dialog.error.title"),
                            t("settings.session.pin.dialog.error.mismatch"));
                    return null;
                }
                String current = requireCurrent ? currentField.getText() : "";
                Task<Void> t = new Task<>() {
                    @Override protected Void call() throws Exception {
                        altaApiClient.setSessionPin(current, newPin);
                        return null;
                    }
                };
                t.setOnSucceeded(s -> onSaved.run());
                t.setOnFailed(s -> showError(t("settings.session.fail.title"),
                        t.getException() == null ? "" : t.getException().getMessage()));
                start(t, "session-pin-set");
            }
            return null;
        });
        dialog.showAndWait();
    }

    private void openSessionPinRemoveDialog(Runnable onDone) {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(t("settings.session.pin.dialog.remove.title"));
        dialog.setHeaderText(t("settings.session.pin.dialog.remove.header"));

        PasswordField currentField = new PasswordField();
        currentField.setPromptText(t("settings.session.pin.dialog.current"));
        VBox form = new VBox(10,
                new Label(t("settings.session.pin.dialog.current")), currentField,
                new Label(t("settings.session.pin.dialog.remove.warning")));
        form.setPadding(new Insets(16));
        form.setPrefWidth(380);

        dialog.getDialogPane().setContent(form);
        dialog.getDialogPane().getButtonTypes().addAll(
                javafx.scene.control.ButtonType.CANCEL, javafx.scene.control.ButtonType.OK);
        ((javafx.scene.control.Button) dialog.getDialogPane()
                .lookupButton(javafx.scene.control.ButtonType.OK))
                .setText(t("settings.session.pin.dialog.remove.confirm"));

        dialog.setResultConverter(bt -> {
            if (bt == javafx.scene.control.ButtonType.OK) {
                String current = currentField.getText();
                if (current == null || current.isBlank()) {
                    showError(t("settings.session.pin.dialog.error.title"),
                            t("settings.session.pin.dialog.error.current_required"));
                    return null;
                }
                Task<Void> t = new Task<>() {
                    @Override protected Void call() throws Exception {
                        altaApiClient.deleteSessionPin(current);
                        return null;
                    }
                };
                t.setOnSucceeded(s -> onDone.run());
                t.setOnFailed(s -> showError(t("settings.session.fail.title"),
                        t.getException() == null ? "" : t.getException().getMessage()));
                start(t, "session-pin-delete");
            }
            return null;
        });
        dialog.showAndWait();
    }

    /** Estilo de salvapantallas activo (clock/logo/dark/carousel). */
    private String screensaverStyle = "clock";

    /** PORT-4 LOGO — Sección del logo de empresa en Configuración → Empresa. */
    private Node buildCompanyLogoSection() {
        VBox box = new VBox(10);
        Label title = label(t("settings.company.section.logo"), "settings-section-title");
        Label hint = new Label(t("settings.company.section.logo.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        javafx.scene.image.ImageView preview = new javafx.scene.image.ImageView();
        preview.setFitWidth(200);
        preview.setFitHeight(120);
        preview.setPreserveRatio(true);
        preview.setSmooth(true);
        StackPane previewBox = new StackPane(preview);
        previewBox.setMinHeight(120);
        previewBox.setMaxWidth(220);
        previewBox.setStyle("-fx-background-color: #f1f5f9; -fx-background-radius: 8;"
                + " -fx-border-color: #cbd5e1; -fx-border-radius: 8;");

        Button uploadBtn = new Button(t("settings.company.logo.upload"));
        uploadBtn.setGraphic(icon("fas-upload"));
        uploadBtn.getStyleClass().add("button-primary");
        Button deleteBtn = new Button(t("settings.company.logo.delete"));
        deleteBtn.setGraphic(icon("fas-trash"));
        deleteBtn.setDisable(true);

        Runnable reload = () -> {
            Task<byte[]> task = new Task<>() {
                @Override protected byte[] call() throws Exception {
                    return altaApiClient.getCompanyLogoBytes();
                }
            };
            task.setOnSucceeded(ev -> {
                byte[] bytes = task.getValue();
                if (bytes == null || bytes.length == 0) {
                    preview.setImage(null);
                    deleteBtn.setDisable(true);
                } else {
                    preview.setImage(new javafx.scene.image.Image(
                            new java.io.ByteArrayInputStream(bytes)));
                    deleteBtn.setDisable(false);
                }
            });
            task.setOnFailed(ev -> { /* sin logo o sin permisos — ignorar */ });
            start(task, "logo-load");
        };

        uploadBtn.setOnAction(ev -> {
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setTitle(t("settings.company.logo.upload"));
            fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter(
                    "PNG / JPG", "*.png", "*.jpg", "*.jpeg"));
            java.io.File f = fc.showOpenDialog(box.getScene().getWindow());
            if (f == null) return;
            Task<Boolean> up = new Task<>() {
                @Override protected Boolean call() throws Exception {
                    return altaApiClient.uploadCompanyLogo(f);
                }
            };
            up.setOnSucceeded(s -> reload.run());
            up.setOnFailed(s -> showError(t("settings.company.logo.fail.title"),
                    up.getException() == null ? "" : up.getException().getMessage()));
            start(up, "logo-upload");
        });

        deleteBtn.setOnAction(ev -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle(t("settings.company.logo.delete"));
            confirm.setHeaderText(t("settings.company.logo.delete.confirm"));
            confirm.showAndWait().ifPresent(rsp -> {
                if (rsp == javafx.scene.control.ButtonType.OK) {
                    Task<Void> d = new Task<>() {
                        @Override protected Void call() throws Exception {
                            altaApiClient.deleteCompanyLogo();
                            return null;
                        }
                    };
                    d.setOnSucceeded(s -> reload.run());
                    d.setOnFailed(s -> showError(t("settings.company.logo.fail.title"),
                            d.getException() == null ? "" : d.getException().getMessage()));
                    start(d, "logo-delete");
                }
            });
        });

        HBox actions = new HBox(8, uploadBtn, deleteBtn);
        actions.setAlignment(Pos.CENTER_LEFT);

        reload.run();
        box.getChildren().addAll(title, hint, previewBox, actions);
        return box;
    }

    private void saveCompany(CompanyData data) {
        if (data.legalName() == null || data.legalName().isBlank()) {
            showError(t("settings.company.error.missing_legal_name.title"), t("settings.company.error.missing_legal_name.body"));
            return;
        }
        Task<CompanyData> task = new Task<>() {
            @Override
            protected CompanyData call() throws Exception {
                return settingsApiClient.updateCompany(data);
            }
        };
        task.setOnSucceeded(event -> {
            // Refresh silencioso: actualizamos AuthSession con la nueva
            // razon social y repintamos el shell (header + sidebar).
            // No reconstruimos la pantalla de Configuracion, asi te
            // quedas en el tab Empresa con los datos guardados visibles.
            CompanyData saved = task.getValue();
            host.onCompanyRenamed(saved.legalName());
        });
        task.setOnFailed(event -> showError(t("settings.company.save.fail.title"), t("settings.company.save.fail.body")));
        start(task, "settings-company-save");
    }

    // ----- Pestana Email SMTP -----

    private Node settingsEmailTab(EmailConfig config) {
        TextField smtpHost = textInput(config.smtpHost(), t("settings.email.prompt.host"));
        TextField smtpPort = textInput(config.smtpPort() == null ? "" : config.smtpPort().toString(), t("settings.email.prompt.port"));
        TextField smtpUser = textInput(config.smtpUser(), t("settings.email.prompt.user"));
        PasswordField smtpPassword = new PasswordField();
        smtpPassword.setPromptText(config.passwordConfigured()
                ? t("settings.email.prompt.password.saved")
                : t("settings.email.prompt.password"));
        TextField fromAddress = textInput(config.fromAddress(), t("settings.email.prompt.from_address"));
        TextField fromName = textInput(config.fromName(), t("settings.email.prompt.from_name"));
        TextField replyTo = textInput(config.replyTo(), t("settings.email.prompt.reply_to"));
        CheckBox tlsEnabled = new CheckBox(t("settings.email.flag.tls"));
        tlsEnabled.setSelected(config.tlsEnabled());
        CheckBox authRequired = new CheckBox(t("settings.email.flag.auth"));
        authRequired.setSelected(config.authRequired());

        // Slice 4A — Selector de proveedor que autorrellena los campos
        // técnicos (host/puerto/TLS/auth) según el servicio elegido. El
        // asesor/empresario solo necesita pegar su email y la contraseña
        // (o app password). Detecta el proveedor por defecto a partir
        // del host actual si ya está configurado.
        ComboBox<String> providerCombo = new ComboBox<>();
        providerCombo.getItems().addAll(
                t("settings.email.provider.custom"),
                "Gmail / Google Workspace",
                "Outlook / Office 365 / Hotmail",
                "Yahoo Mail",
                "iCloud",
                "Zoho Mail",
                "Dondominio",
                "Webempresa",
                "OVH",
                "IONOS / 1&1",
                "Strato",
                "Arsys");
        providerCombo.setValue(detectProviderFromHost(smtpHost.getText()));
        providerCombo.setMaxWidth(360);

        // Hint dinámico con info específica del proveedor y link.
        javafx.scene.control.Hyperlink helpLink = new javafx.scene.control.Hyperlink();
        helpLink.setVisible(false);
        helpLink.setManaged(false);
        Label helpHint = new Label();
        helpHint.getStyleClass().add("settings-hint");
        helpHint.setWrapText(true);

        Runnable refreshHelp = () -> {
            String prov = providerCombo.getValue();
            ProviderPreset preset = providerPreset(prov);
            if (preset == null) {
                helpHint.setText(t("settings.email.help.custom"));
                helpLink.setVisible(false);
                helpLink.setManaged(false);
            } else {
                helpHint.setText(preset.hint);
                if (preset.helpUrl != null) {
                    helpLink.setText(preset.helpText);
                    helpLink.setVisible(true);
                    helpLink.setManaged(true);
                    helpLink.setOnAction(e -> openExternalUrl(preset.helpUrl));
                } else {
                    helpLink.setVisible(false);
                    helpLink.setManaged(false);
                }
            }
        };
        providerCombo.valueProperty().addListener((obs, oldV, newV) -> {
            ProviderPreset preset = providerPreset(newV);
            if (preset != null) {
                smtpHost.setText(preset.host);
                smtpPort.setText(String.valueOf(preset.port));
                tlsEnabled.setSelected(preset.tls);
                authRequired.setSelected(preset.auth);
            }
            refreshHelp.run();
        });
        refreshHelp.run();

        // Si los campos están vacíos, intenta pre-rellenar smtpUser y
        // fromAddress con el email de la empresa (pestaña Empresa →
        // contact_email) — minimiza tecleo en el alta inicial.
        if (smtpUser.getText() == null || smtpUser.getText().isBlank()) {
            String companyEmail = tryReadCompanyContactEmail();
            if (companyEmail != null) {
                smtpUser.setText(companyEmail);
                if (fromAddress.getText() == null || fromAddress.getText().isBlank()) {
                    fromAddress.setText(companyEmail);
                }
            }
        }

        GridPane grid = formGrid();
        addFormRow(grid, 0, t("settings.email.field.provider"), providerCombo);
        addFormRow(grid, 1, t("settings.email.field.host"), smtpHost);
        addFormRow(grid, 2, t("settings.email.field.port"), smtpPort);
        addFormRow(grid, 3, t("settings.email.field.user"), smtpUser);
        addFormRow(grid, 4, t("settings.email.field.password"), smtpPassword);
        addFormRow(grid, 5, t("settings.email.field.from_address"), fromAddress);
        addFormRow(grid, 6, t("settings.email.field.from_name"), fromName);
        addFormRow(grid, 7, t("settings.email.field.reply_to"), replyTo);

        VBox flags = new VBox(8, tlsEnabled, authRequired);

        // Bloque de ayuda contextual, debajo del formulario.
        VBox helpBox = new VBox(4, helpHint, helpLink);
        helpBox.setPadding(new Insets(4, 0, 0, 0));

        TextField testRecipient = new TextField();
        testRecipient.setPromptText(t("settings.email.test.prompt"));

        Button save = new Button(t("settings.email.btn.save"));
        save.setGraphic(icon("fas-save"));
        save.setOnAction(event -> saveEmailConfig(
                smtpHost.getText(),
                parseIntOrNull(smtpPort.getText()),
                smtpUser.getText(),
                smtpPassword.getText(),
                fromAddress.getText(),
                fromName.getText(),
                replyTo.getText(),
                tlsEnabled.isSelected(),
                authRequired.isSelected()
        ));

        Button test = new Button(t("settings.email.btn.test"));
        test.setGraphic(icon("fas-paper-plane"));
        test.setOnAction(event -> sendTestEmail(testRecipient.getText()));

        testRecipient.getStyleClass().add("form-input");

        HBox actions = new HBox(test, save);
        actions.getStyleClass().add("settings-actions");

        // Panel de conexión con Google (Gmail + Calendar): visible solo cuando
        // el proveedor elegido es Google. Sustituye al antiguo tab Integraciones.
        // Con Google conectado el correo sale por Gmail (OAuth) sin contraseña
        // de aplicación; si el proveedor no es Google, se usa SMTP.
        VBox googleBox = googleIntegrationPanel();
        Label googleNote = label(t("settings.email.google.note"), "settings-hint");
        googleNote.setWrapText(true); googleNote.setMaxWidth(620);
        VBox googleSection = new VBox(8, new Separator(), googleNote, googleBox);
        Runnable toggleGoogle = () -> {
            String p = providerCombo.getValue();
            boolean isGoogle = p != null && p.startsWith("Gmail");
            googleSection.setVisible(isGoogle);
            googleSection.setManaged(isGoogle);
        };
        providerCombo.valueProperty().addListener((o, ov, nv) -> toggleGoogle.run());
        toggleGoogle.run();

        VBox center = new VBox(16,
                grid,
                flags,
                helpBox,
                googleSection,
                new Separator(),
                label(t("settings.email.section.test"), "settings-section-title"),
                label(t("settings.email.section.test.hint"), "settings-hint"),
                testRecipient
        );
        return tabLayout(label(t("settings.email.section"), "settings-section-title"), center, actions);
    }

    /**
     * Slice 4A — Presets SMTP por proveedor. El usuario solo elige el
     * combo y los campos host/port/tls/auth se autorrellenan.
     */
    private record ProviderPreset(
            String host, int port, boolean tls, boolean auth,
            String hint, String helpText, String helpUrl) {}

    private ProviderPreset providerPreset(String provider) {
        if (provider == null) return null;
        if (provider.startsWith("Gmail")) return new ProviderPreset(
                "smtp.gmail.com", 587, true, true,
                t("settings.email.help.gmail"),
                t("settings.email.help.gmail.link"),
                "https://myaccount.google.com/apppasswords");
        if (provider.startsWith("Outlook")) return new ProviderPreset(
                "smtp.office365.com", 587, true, true,
                t("settings.email.help.outlook"),
                t("settings.email.help.outlook.link"),
                "https://account.live.com/proofs/AppPassword");
        if (provider.startsWith("Yahoo")) return new ProviderPreset(
                "smtp.mail.yahoo.com", 587, true, true,
                t("settings.email.help.yahoo"),
                t("settings.email.help.yahoo.link"),
                "https://login.yahoo.com/account/security/app-passwords");
        if (provider.startsWith("iCloud")) return new ProviderPreset(
                "smtp.mail.me.com", 587, true, true,
                t("settings.email.help.icloud"),
                t("settings.email.help.icloud.link"),
                "https://appleid.apple.com/account/manage");
        if (provider.startsWith("Zoho")) return new ProviderPreset(
                "smtp.zoho.eu", 587, true, true,
                t("settings.email.help.zoho"),
                t("settings.email.help.zoho.link"),
                "https://accounts.zoho.eu/u/h#sessions/apppasswords");
        if (provider.startsWith("Dondominio")) return new ProviderPreset(
                "mail.tudominio.com", 587, true, true,
                t("settings.email.help.dondominio"), null, null);
        if (provider.startsWith("Webempresa")) return new ProviderPreset(
                "mail.tudominio.com", 587, true, true,
                t("settings.email.help.generic_hosting"), null, null);
        if (provider.startsWith("OVH")) return new ProviderPreset(
                "ssl0.ovh.net", 587, true, true,
                t("settings.email.help.ovh"), null, null);
        if (provider.startsWith("IONOS")) return new ProviderPreset(
                "smtp.ionos.es", 587, true, true,
                t("settings.email.help.ionos"), null, null);
        if (provider.startsWith("Strato")) return new ProviderPreset(
                "smtp.strato.com", 587, true, true,
                t("settings.email.help.generic_hosting"), null, null);
        if (provider.startsWith("Arsys")) return new ProviderPreset(
                "smtp.arsys.es", 587, true, true,
                t("settings.email.help.generic_hosting"), null, null);
        return null; // "Personalizado" o desconocido
    }

    /**
     * Detecta el proveedor a partir del host SMTP guardado. Permite
     * que al entrar a la pantalla, el combo refleje lo que ya hay
     * configurado en lugar de quedarse en blanco.
     */
    private String detectProviderFromHost(String host) {
        if (host == null || host.isBlank()) return t("settings.email.provider.custom");
        String h = host.toLowerCase();
        if (h.contains("gmail")) return "Gmail / Google Workspace";
        if (h.contains("office365") || h.contains("outlook") || h.contains("hotmail"))
            return "Outlook / Office 365 / Hotmail";
        if (h.contains("yahoo")) return "Yahoo Mail";
        if (h.contains("me.com") || h.contains("icloud")) return "iCloud";
        if (h.contains("zoho")) return "Zoho Mail";
        if (h.contains("dondominio")) return "Dondominio";
        if (h.contains("webempresa")) return "Webempresa";
        if (h.contains("ovh")) return "OVH";
        if (h.contains("ionos") || h.contains("1and1")) return "IONOS / 1&1";
        if (h.contains("strato")) return "Strato";
        if (h.contains("arsys")) return "Arsys";
        return t("settings.email.provider.custom");
    }

    /**
     * Lee perezosamente el email de la empresa actual de la pestaña
     * "Empresa" para pre-rellenar smtpUser/fromAddress. Si el endpoint
     * falla por cualquier motivo, devolvemos null sin ruido.
     */
    private String tryReadCompanyContactEmail() {
        try {
            var company = settingsApiClient.getCompany();
            if (company != null && company.email() != null
                    && !company.email().isBlank()) {
                return company.email();
            }
        } catch (Exception ignored) {}
        return null;
    }

    /**
     * Abre una URL en el navegador del sistema. Si Desktop no está
     * soportado (entornos headless, Linux sin DE), muestra la URL
     * en un diálogo para que el usuario la copie.
     */
    private void openExternalUrl(String url) {
        try {
            if (java.awt.Desktop.isDesktopSupported()
                    && java.awt.Desktop.getDesktop().isSupported(
                            java.awt.Desktop.Action.BROWSE)) {
                java.awt.Desktop.getDesktop().browse(new java.net.URI(url));
                return;
            }
        } catch (Exception ignored) {}
        Alert a = new Alert(Alert.AlertType.INFORMATION, url, ButtonType.OK);
        a.setHeaderText(t("settings.email.help.copy_url"));
        a.showAndWait();
    }

    private Integer parseIntOrNull(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private void saveEmailConfig(String host, Integer port, String user, String password,
                                 String fromAddress, String fromName, String replyTo,
                                 boolean tls, boolean auth) {
        Task<EmailConfig> task = new Task<>() {
            @Override
            protected EmailConfig call() throws Exception {
                return settingsApiClient.updateEmailConfig(host, port, user, password,
                        fromAddress, fromName, replyTo, tls, auth);
            }
        };
        task.setOnSucceeded(event -> {
            Alert ok = new Alert(Alert.AlertType.INFORMATION,
                    t("settings.email.save.success"), ButtonType.OK);
            ok.setHeaderText(null);
            ok.showAndWait();
            showSettings();
        });
        task.setOnFailed(event -> showError(t("settings.email.save.fail.title"), t("settings.email.save.fail.body")));
        start(task, "settings-email-save");
    }

    private void sendTestEmail(String recipient) {
        if (recipient == null || recipient.isBlank()) {
            showError(t("settings.email.test.missing.title"), t("settings.email.test.missing.body"));
            return;
        }
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                settingsApiClient.sendTestEmail(recipient.trim());
                return null;
            }
        };
        task.setOnSucceeded(event -> {
            Alert ok = new Alert(Alert.AlertType.INFORMATION,
                    t("settings.email.test.success_prefix") + recipient + t("settings.email.test.success_suffix"),
                    ButtonType.OK);
            ok.setHeaderText(null);
            ok.showAndWait();
        });
        task.setOnFailed(event -> {
            // Mostrar SIEMPRE la causa real (el backend incluye el error SMTP:
            // "No se pudo enviar el email: 535 ... auth disabled", etc.). Si
            // humanize no logra extraer un "message" limpio (timeout, JSON sin
            // ese campo), caemos al mensaje crudo en vez de dejar solo el
            // genérico — el usuario necesita ver por qué rechaza el SMTP.
            String raw = task.getException() == null ? null : task.getException().getMessage();
            String detail = humanizeBackendError(raw);
            if (detail == null || detail.isBlank()) detail = raw;
            showError(t("settings.email.test.fail.title"),
                    detail == null || detail.isBlank() ? t("settings.email.test.fail.body")
                            : t("settings.email.test.fail.body") + "\n\n" + detail);
        });
        start(task, "settings-email-test");
    }

    // ----- Pestana Modulos -----

    private Node settingsModulesTab(List<CompanyModuleEntry> modules) {
        pendingModuleChanges.clear();
        moduleBaselineState.clear();

        Label sectionTitle = label(t("settings.modules.section"), "settings-section-title");
        Label hint = new Label(t("settings.modules.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        VBox list = new VBox(8);
        list.getStyleClass().add("module-list");
        // Solo categorias raiz. Los sub-modulos no son configurables a
        // mano: se mueven en bloque con su categoria padre.
        for (CompanyModuleEntry category : modules.stream().filter(m -> m.parentSlug() == null || m.parentSlug().isBlank()).toList()) {
            CheckBox toggle = new CheckBox(category.label());
            toggle.setSelected(category.active());
            toggle.setDisable("settings".equals(category.slug()));
            moduleBaselineState.put(category.slug(), category.active());
            String slug = category.slug();
            toggle.selectedProperty().addListener((obs, was, now) -> {
                Boolean baseline = moduleBaselineState.get(slug);
                boolean baselineValue = baseline != null && baseline;
                if (now == null || now.booleanValue() == baselineValue) {
                    pendingModuleChanges.remove(slug);
                } else {
                    pendingModuleChanges.put(slug, now);
                }
                refreshSaveModulesButton();
            });
            HBox row = new HBox(toggle);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("module-row");
            list.getChildren().add(row);
        }

        modulesDirtyHint = label("", "settings-hint");
        saveModulesButton = new Button(t("settings.company.save"));
        saveModulesButton.setGraphic(icon("fas-save"));
        saveModulesButton.setOnAction(event -> saveModuleChanges());

        HBox actions = new HBox(modulesDirtyHint, new Region(), saveModulesButton);
        HBox.setHgrow(actions.getChildren().get(1), Priority.ALWAYS);
        actions.getStyleClass().add("settings-actions");
        actions.setAlignment(Pos.CENTER_RIGHT);

        VBox header = new VBox(8, sectionTitle, hint);
        Node body = tabLayout(header, list, actions);
        refreshSaveModulesButton();
        return body;
    }

    // ===================================================================
    //  CERT-IMPORT (2026-06-05) — pestaña Certificado en Configuración
    // ===================================================================

    private TableView<com.benjagest.ui.model.CertificateSummaryEntry> certsTable;

    public Node settingsCertificateTab() {
        Label sectionTitle = label(t("settings.cert.section"), "settings-section-title");
        Label hint = new Label(t("settings.cert.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        certsTable = new TableView<>();
        certsTable.getStyleClass().add("data-table");
        certsTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        certsTable.setPlaceholder(new Label(t("settings.cert.placeholder.empty")));

        TableColumn<com.benjagest.ui.model.CertificateSummaryEntry, String> colAlias =
                new TableColumn<>(t("settings.cert.col.alias"));
        colAlias.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().alias()));
        colAlias.setPrefWidth(180);

        TableColumn<com.benjagest.ui.model.CertificateSummaryEntry, String> colType =
                new TableColumn<>(t("settings.cert.col.type"));
        colType.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().certificateType()));
        colType.setPrefWidth(160);

        TableColumn<com.benjagest.ui.model.CertificateSummaryEntry, String> colNif =
                new TableColumn<>(t("settings.cert.col.nif"));
        colNif.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().subjectTaxIdentifier() == null ? "—" : c.getValue().subjectTaxIdentifier()));
        colNif.setPrefWidth(110);

        TableColumn<com.benjagest.ui.model.CertificateSummaryEntry, String> colSubject =
                new TableColumn<>(t("settings.cert.col.subject"));
        colSubject.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().subjectName() == null ? "—" : c.getValue().subjectName()));

        TableColumn<com.benjagest.ui.model.CertificateSummaryEntry, String> colValidUntil =
                new TableColumn<>(t("settings.cert.col.valid_until"));
        colValidUntil.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().validTo() == null ? "—"
                        : c.getValue().validTo().atZone(java.time.ZoneId.systemDefault())
                              .toLocalDate().toString()));
        colValidUntil.setComparator(ISO_DATE_COMPARATOR);
        colValidUntil.setPrefWidth(120);

        TableColumn<com.benjagest.ui.model.CertificateSummaryEntry, String> colUploadedBy =
                new TableColumn<>(t("settings.cert.col.uploaded_by"));
        colUploadedBy.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().uploadedByAdvisory()
                        ? t("settings.cert.uploaded_by.advisory")
                        : t("settings.cert.uploaded_by.self")));
        colUploadedBy.setPrefWidth(180);

        TableColumn<com.benjagest.ui.model.CertificateSummaryEntry, Void> colActions =
                new TableColumn<>(t("settings.cert.col.actions"));
        colActions.setPrefWidth(110);
        colActions.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
            private final Button del = new Button(t("settings.cert.action.delete"));
            {
                del.getStyleClass().add("button-danger-outline");
                del.setOnAction(ev -> {
                    com.benjagest.ui.model.CertificateSummaryEntry row = getTableRow().getItem();
                    if (row != null) deleteCertificate(row);
                });
            }
            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : del);
            }
        });

        certsTable.getColumns().setAll(colAlias, colType, colNif, colSubject,
                colValidUntil, colUploadedBy, colActions);

        Button uploadBtn = new Button(t("settings.cert.action.upload"));
        uploadBtn.getStyleClass().add("button-primary");
        uploadBtn.setOnAction(ev -> showCertificateUploadDialog());

        Button refreshBtn = new Button(t("settings.cert.action.refresh"));
        refreshBtn.setOnAction(ev -> reloadCertificates());

        HBox actions = new HBox(10, uploadBtn, refreshBtn);

        // tabLayout: header + body scroll + footer fijo. La tabla con el
        // listado puede crecer mucho en clientes con varios .p12; sin
        // este patron los botones del pie quedan fuera de pantalla en
        // portatil. Mismo enfoque que las otras pestanas de Configuracion.
        VBox header = new VBox(8, sectionTitle, hint);
        // CRED-OUT (2026-07-15): el log de uso de certificados vivía en la pestaña
        // Credenciales, que se retiró. Su sitio natural es este: audita cuándo se
        // usó cada certificado (lo escribe el gestor-navegador), así que se lee
        // justo debajo del listado de certificados.
        VBox body = new VBox(12, certsTable, new Separator(), settingsCertUsageLogSection());
        VBox.setVgrow(certsTable, Priority.ALWAYS);

        reloadCertificates();
        return tabLayoutFill(header, body, actions);
    }

    private void reloadCertificates() {
        if (certsTable == null) return;
        Task<java.util.List<com.benjagest.ui.model.CertificateSummaryEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.CertificateSummaryEntry> call() throws Exception {
                return certificateApi.list();
            }
        };
        task.setOnSucceeded(e -> certsTable.getItems().setAll(task.getValue()));
        task.setOnFailed(e -> showError(t("settings.cert.fail.list.title"),
                t("settings.cert.fail.list.body")));
        start(task, "certificates-list");
    }

    private void deleteCertificate(com.benjagest.ui.model.CertificateSummaryEntry row) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                t("settings.cert.confirm.delete.body") + "\n\n" + row.alias(),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(t("settings.cert.confirm.delete.title"));
        confirm.showAndWait().filter(b -> b == ButtonType.OK).ifPresent(b -> {
            Task<Void> task = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    certificateApi.delete(row.id());
                    return null;
                }
            };
            task.setOnSucceeded(e -> reloadCertificates());
            task.setOnFailed(e -> showError(t("settings.cert.fail.delete.title"),
                    t("settings.cert.fail.delete.body")));
            start(task, "certificate-delete");
        });
    }

    private void showCertificateUploadDialog() {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(t("settings.cert.upload.title"));
        ButtonType saveBt = new ButtonType(t("settings.cert.upload.save"),
                ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        Label fileLabel = new Label(t("settings.cert.upload.no_file"));
        fileLabel.getStyleClass().add("settings-hint");
        Button chooseBtn = new Button(t("settings.cert.upload.choose"));
        // Buffer del .p12 cargado (en base64 cuando se selecciona)
        final String[] base64Holder = new String[1];

        PasswordField passwordField = new PasswordField();
        passwordField.setPrefColumnCount(28);

        TextField aliasField = new TextField();
        aliasField.setPrefColumnCount(28);
        ComboBox<String> typeCombo = new ComboBox<>();
        typeCombo.getItems().addAll(
                "FNMT_PERSONA_FISICA", "FNMT_REPRESENTANTE",
                "CAMERFIRMA", "IZENPE", "ANCERT", "SELLO_EMPRESA", "OTRO");
        typeCombo.getSelectionModel().select("OTRO");
        TextField subjectField = new TextField();
        subjectField.setPrefColumnCount(28);
        TextField nifField = new TextField();
        nifField.setPrefColumnCount(16);
        TextField validFromField = new TextField();
        validFromField.setPromptText("AAAA-MM-DD");
        com.benjagest.ui.support.EditableCells.installIsoDateMask(validFromField);
        TextField validToField = new TextField();
        validToField.setPromptText("AAAA-MM-DD");
        com.benjagest.ui.support.EditableCells.installIsoDateMask(validToField);

        Button inspectBtn = new Button(t("settings.cert.upload.inspect"));
        inspectBtn.setDisable(true); // habilita cuando hay archivo

        chooseBtn.setOnAction(ev -> {
            javafx.stage.FileChooser chooser = new javafx.stage.FileChooser();
            chooser.setTitle(t("settings.cert.upload.choose"));
            chooser.getExtensionFilters().add(
                    new javafx.stage.FileChooser.ExtensionFilter("PKCS#12 (.p12, .pfx)", "*.p12", "*.pfx"));
            java.io.File file = chooser.showOpenDialog(host.ownerWindow());
            if (file == null) return;
            try {
                byte[] bytes = java.nio.file.Files.readAllBytes(file.toPath());
                base64Holder[0] = java.util.Base64.getEncoder().encodeToString(bytes);
                fileLabel.setText(file.getName() + " (" + (bytes.length / 1024) + " KB)");
                inspectBtn.setDisable(false);
                if (aliasField.getText().isBlank()) {
                    String name = file.getName().replaceAll("(?i)\\.(p12|pfx)$", "");
                    aliasField.setText(name);
                }
            } catch (Exception ex) {
                showError(t("settings.cert.fail.read_file.title"),
                        t("settings.cert.fail.read_file.body"));
            }
        });

        inspectBtn.setOnAction(ev -> {
            if (base64Holder[0] == null) return;
            String pwd = passwordField.getText();
            Task<com.benjagest.ui.model.CertificateInspectInfo> task = new Task<>() {
                @Override
                protected com.benjagest.ui.model.CertificateInspectInfo call() throws Exception {
                    return certificateApi.inspect(base64Holder[0], pwd);
                }
            };
            task.setOnSucceeded(e -> {
                var info = task.getValue();
                if (info.subjectName() != null) subjectField.setText(info.subjectName());
                if (info.subjectTaxIdentifier() != null) nifField.setText(info.subjectTaxIdentifier());
                if (info.certificateTypeGuess() != null) typeCombo.getSelectionModel().select(info.certificateTypeGuess());
                if (info.validFrom() != null) {
                    validFromField.setText(info.validFrom().atZone(java.time.ZoneId.systemDefault())
                            .toLocalDate().toString());
                }
                if (info.validTo() != null) {
                    validToField.setText(info.validTo().atZone(java.time.ZoneId.systemDefault())
                            .toLocalDate().toString());
                }
                if (aliasField.getText().isBlank() && info.subjectName() != null) {
                    aliasField.setText(info.subjectName());
                }
            });
            task.setOnFailed(e -> showError(t("settings.cert.fail.inspect.title"),
                    t("settings.cert.fail.inspect.body")));
            start(task, "certificate-inspect");
        });

        GridPane g = new GridPane();
        g.setHgap(12); g.setVgap(10);
        int r = 0;
        g.add(new Label(t("settings.cert.upload.file")), 0, r);
        HBox fileBox = new HBox(8, chooseBtn, fileLabel);
        g.add(fileBox, 1, r++);
        g.add(new Label(t("settings.cert.upload.password")), 0, r); g.add(passwordField, 1, r++);
        g.add(new Label(""), 0, r); g.add(inspectBtn, 1, r++);
        g.add(new Separator(), 0, r++, 2, 1);
        g.add(new Label(t("settings.cert.upload.alias")), 0, r); g.add(aliasField, 1, r++);
        g.add(new Label(t("settings.cert.upload.type")), 0, r); g.add(typeCombo, 1, r++);
        g.add(new Label(t("settings.cert.upload.subject")), 0, r); g.add(subjectField, 1, r++);
        g.add(new Label(t("settings.cert.upload.nif")), 0, r); g.add(nifField, 1, r++);
        g.add(new Label(t("settings.cert.upload.valid_from")), 0, r); g.add(validFromField, 1, r++);
        g.add(new Label(t("settings.cert.upload.valid_to")), 0, r); g.add(validToField, 1, r++);
        Label tip = new Label(t("settings.cert.upload.tip"));
        tip.setWrapText(true);
        tip.getStyleClass().add("settings-hint");
        g.add(tip, 0, r++, 2, 1);

        installDialog(dialog, g);
        dialog.getDialogPane().setPrefWidth(580);

        Button save = (Button) dialog.getDialogPane().lookupButton(saveBt);
        save.addEventFilter(javafx.event.ActionEvent.ACTION, ev -> {
            ev.consume();
            if (base64Holder[0] == null) {
                showError(t("settings.cert.fail.no_file.title"),
                        t("settings.cert.fail.no_file.body"));
                return;
            }
            if (aliasField.getText().isBlank()) {
                showError(t("settings.cert.fail.no_alias.title"),
                        t("settings.cert.fail.no_alias.body"));
                return;
            }
            java.time.Instant vFrom = parseDateInstant(validFromField.getText());
            java.time.Instant vTo = parseDateInstant(validToField.getText());
            String pwd = passwordField.getText();
            String b64 = base64Holder[0];
            String alias = aliasField.getText().trim();
            String type = typeCombo.getValue() == null ? "OTRO" : typeCombo.getValue();
            String subject = subjectField.getText().trim();
            String nif = nifField.getText().trim();
            Task<com.benjagest.ui.model.CertificateSummaryEntry> task = new Task<>() {
                @Override
                protected com.benjagest.ui.model.CertificateSummaryEntry call() throws Exception {
                    return certificateApi.upload(alias, type,
                            subject.isBlank() ? null : subject,
                            nif.isBlank() ? null : nif,
                            pwd.isBlank() ? null : pwd,
                            b64, vFrom, vTo);
                }
            };
            task.setOnSucceeded(e -> {
                dialog.setResult(saveBt);
                dialog.close();
                reloadCertificates();
            });
            task.setOnFailed(e -> showError(t("settings.cert.fail.upload.title"),
                    t("settings.cert.fail.upload.body")));
            start(task, "certificate-upload");
        });

        dialog.showAndWait();
    }

    private java.time.Instant parseDateInstant(String text) {
        if (text == null || text.isBlank()) return null;
        try {
            return java.time.LocalDate.parse(text.trim())
                    .atStartOfDay(java.time.ZoneId.systemDefault()).toInstant();
        } catch (Exception ex) {
            return null;
        }
    }

    // ---- pestana Modulos: helpers movidos (estaban en la zona de helpers de formularios) ----
    private void refreshSaveModulesButton() {
        if (saveModulesButton == null) {
            return;
        }
        int count = pendingModuleChanges.size();
        saveModulesButton.setDisable(count == 0);
        if (modulesDirtyHint != null) {
            modulesDirtyHint.setText(count == 0
                    ? "Sin cambios sin guardar."
                    : count == 1 ? "1 cambio sin guardar." : count + " cambios sin guardar.");
        }
    }

    private void saveModuleChanges() {
        if (pendingModuleChanges.isEmpty()) {
            return;
        }
        java.util.Map<String, Boolean> batch = new java.util.LinkedHashMap<>(pendingModuleChanges);
        saveModulesButton.setDisable(true);
        modulesDirtyHint.setText("Guardando " + batch.size() + " cambio" + (batch.size() == 1 ? "" : "s") + "...");

        Task<List<CompanyModuleEntry>> task = new Task<>() {
            @Override
            protected List<CompanyModuleEntry> call() throws Exception {
                for (java.util.Map.Entry<String, Boolean> change : batch.entrySet()) {
                    settingsApiClient.setModuleActive(change.getKey(), change.getValue());
                }
                return settingsApiClient.listActiveCatalog();
            }
        };
        task.setOnSucceeded(event -> {
            // Sincroniza el baseline con lo que acabamos de guardar para
            // que los proximos clicks vuelvan a detectar cambios. Sin
            // esto, reactivar un modulo recien desactivado se descartaba
            // al comparar contra el valor original obsoleto.
            for (java.util.Map.Entry<String, Boolean> change : batch.entrySet()) {
                moduleBaselineState.put(change.getKey(), change.getValue());
            }
            pendingModuleChanges.clear();
            host.onModulesSaved(task.getValue());
            refreshSaveModulesButton();
            modulesDirtyHint.setText("Cambios guardados.");
        });
        task.setOnFailed(event -> {
            showError("No se pudieron guardar todos los cambios",
                    "Algunos modulos no se actualizaron. Recarga la pantalla y vuelve a intentarlo.");
            refreshSaveModulesButton();
        });
        start(task, "settings-modules-save-batch");
    }

    private TableView<com.benjagest.ui.model.CompanyOwnerEntry> ownersTable;

    public Node settingsOwnersTab() {
        Label section = label(t("settings.owners.section"), "settings-section-title");
        Label hint = new Label(t("settings.owners.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        ownersTable = new TableView<>();
        ownersTable.getStyleClass().add("data-table");
        ownersTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        ownersTable.setPlaceholder(new Label(t("settings.owners.placeholder.empty")));

        TableColumn<com.benjagest.ui.model.CompanyOwnerEntry, String> colName =
                new TableColumn<>(t("settings.owners.col.name"));
        colName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().fullName()));
        colName.setPrefWidth(200);
        TableColumn<com.benjagest.ui.model.CompanyOwnerEntry, String> colNif =
                new TableColumn<>(t("settings.owners.col.nif"));
        colNif.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().taxIdentifier()));
        colNif.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.CompanyOwnerEntry, String> colRole =
                new TableColumn<>(t("settings.owners.col.role"));
        colRole.setCellValueFactory(c -> new SimpleStringProperty(t("settings.owners.role." + c.getValue().role())));
        colRole.setPrefWidth(140);
        TableColumn<com.benjagest.ui.model.CompanyOwnerEntry, String> colSs =
                new TableColumn<>(t("settings.owners.col.ss_regime"));
        colSs.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().ssRegime() == null
                ? "" : t("settings.owners.ss_regime." + c.getValue().ssRegime())));
        colSs.setPrefWidth(160);
        TableColumn<com.benjagest.ui.model.CompanyOwnerEntry, String> colPct =
                new TableColumn<>(t("settings.owners.col.pct"));
        colPct.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().ownershipPercent() == null ? "" : c.getValue().ownershipPercent().toPlainString() + " %"));
        colPct.setPrefWidth(80);
        colPct.setComparator(NUMERIC_STRING_COMPARATOR);
        TableColumn<com.benjagest.ui.model.CompanyOwnerEntry, String> colFlags =
                new TableColumn<>(t("settings.owners.col.flags"));
        colFlags.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().active() ? "" : t("settings.owners.inactive")));
        colFlags.setPrefWidth(100);
        ownersTable.getColumns().addAll(java.util.List.of(colName, colNif, colRole, colSs, colPct, colFlags));

        Button addBtn = new Button(t("settings.owners.action.add"));
        addBtn.setGraphic(icon("fas-plus"));
        addBtn.setOnAction(ev -> showOwnerEditor(null));

        Button editBtn = new Button(t("settings.owners.action.edit"));
        editBtn.setGraphic(icon("fas-edit"));
        editBtn.setDisable(true);
        editBtn.setOnAction(ev -> {
            var sel = ownersTable.getSelectionModel().getSelectedItem();
            if (sel != null) showOwnerEditor(sel);
        });

        Button deleteBtn = new Button(t("settings.owners.action.delete"));
        deleteBtn.setGraphic(icon("fas-trash"));
        deleteBtn.setDisable(true);
        deleteBtn.setOnAction(ev -> {
            var sel = ownersTable.getSelectionModel().getSelectedItem();
            if (sel != null) deleteOwner(sel);
        });

        ownersTable.getSelectionModel().selectedItemProperty().addListener((obs, oldV, newV) -> {
            editBtn.setDisable(newV == null);
            deleteBtn.setDisable(newV == null);
        });

        HBox actions = new HBox(8, addBtn, editBtn, deleteBtn);
        actions.getStyleClass().add("settings-actions");

        reloadOwners();

        VBox body = new VBox(12, section, hint, ownersTable);
        VBox.setVgrow(ownersTable, Priority.ALWAYS); // LAYOUT-FILL: la tabla llena el alto y scrollea por dentro.
        return tabLayoutFill(label(t("settings.owners.section_label"), "settings-section-title"), body, actions);
    }

    private void reloadOwners() {
        if (ownersTable == null) return;
        Task<java.util.List<com.benjagest.ui.model.CompanyOwnerEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.CompanyOwnerEntry> call() throws Exception {
                return altaApiClient.listOwners();
            }
        };
        task.setOnSucceeded(ev -> ownersTable.setItems(FXCollections.observableArrayList(task.getValue())));
        task.setOnFailed(ev -> ownersTable.getItems().clear());
        start(task, "settings-owners-reload");
    }

    private void showOwnerEditor(com.benjagest.ui.model.CompanyOwnerEntry existing) {
        Dialog<ButtonType> dialog = new Dialog<>();
        dialog.setTitle(existing == null ? t("settings.owners.editor.title_new") : t("settings.owners.editor.title_edit"));
        ButtonType saveBt = new ButtonType(t("settings.owners.editor.save"), ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveBt, ButtonType.CANCEL);

        TextField nameField = new TextField(existing == null ? "" : existing.fullName());
        TextField nifField = new TextField(existing == null ? "" : existing.taxIdentifier());
        ComboBox<String> roleCombo = new ComboBox<>();
        roleCombo.getItems().addAll("ADMINISTRATOR", "JOINT", "SOLE", "BOARD_MEMBER", "PARTNER", "AUTONOMOUS");
        localizeEnumCombo(roleCombo, "owner_role");
        roleCombo.getSelectionModel().select(existing == null ? "ADMINISTRATOR" : existing.role());
        ComboBox<String> ssCombo = new ComboBox<>();
        ssCombo.getItems().addAll("RETA", "GENERAL", "AUTONOMO_SOCIETARIO", "NO_COTIZA", "OTHER");
        localizeEnumCombo(ssCombo, "ss_regime");
        ssCombo.getSelectionModel().select(existing == null || existing.ssRegime() == null || existing.ssRegime().isBlank()
                ? "RETA" : existing.ssRegime());
        TextField pctField = new TextField(existing == null || existing.ownershipPercent() == null
                ? "" : existing.ownershipPercent().toPlainString());
        TextField apptField = new TextField(existing == null ? "" : existing.appointmentDate());
        apptField.setPromptText("AAAA-MM-DD");
        com.benjagest.ui.support.EditableCells.installIsoDateMask(apptField);
        TextField termField = new TextField(existing == null ? "" : existing.terminationDate());
        termField.setPromptText("AAAA-MM-DD");
        com.benjagest.ui.support.EditableCells.installIsoDateMask(termField);
        TextField emailField = new TextField(existing == null ? "" : existing.email());
        TextField phoneField = new TextField(existing == null ? "" : existing.phone());
        TextArea notesField = new TextArea(existing == null ? "" : existing.notes());
        notesField.setPrefRowCount(2);
        CheckBox activeCb = new CheckBox(t("settings.owners.editor.active"));
        activeCb.setSelected(existing == null || existing.active());

        GridPane grid = new GridPane();
        grid.setHgap(10); grid.setVgap(8); grid.setPadding(new Insets(10));
        grid.add(new Label(t("settings.owners.editor.name")), 0, 0); grid.add(nameField, 1, 0);
        grid.add(new Label(t("settings.owners.editor.nif")), 0, 1); grid.add(nifField, 1, 1);
        grid.add(new Label(t("settings.owners.editor.role")), 0, 2); grid.add(roleCombo, 1, 2);
        grid.add(new Label(t("settings.owners.editor.ss_regime")), 0, 3); grid.add(ssCombo, 1, 3);
        grid.add(new Label(t("settings.owners.editor.pct")), 0, 4); grid.add(pctField, 1, 4);
        grid.add(new Label(t("settings.owners.editor.appointment")), 0, 5); grid.add(apptField, 1, 5);
        grid.add(new Label(t("settings.owners.editor.termination")), 0, 6); grid.add(termField, 1, 6);
        grid.add(new Label(t("settings.owners.editor.email")), 0, 7); grid.add(emailField, 1, 7);
        grid.add(new Label(t("settings.owners.editor.phone")), 0, 8); grid.add(phoneField, 1, 8);
        grid.add(new Label(t("settings.owners.editor.notes")), 0, 9); grid.add(notesField, 1, 9);
        grid.add(activeCb, 1, 10);
        installDialog(dialog, grid);

        dialog.showAndWait().ifPresent(bt -> {
            if (bt != saveBt) return;
            java.math.BigDecimal pct;
            try {
                pct = pctField.getText().isBlank() ? null
                        : new java.math.BigDecimal(pctField.getText().trim().replace(",", "."));
            } catch (NumberFormatException ex) {
                showError(t("settings.owners.editor.fail.title"), t("settings.owners.editor.invalid_pct"));
                return;
            }
            com.benjagest.ui.model.CompanyOwnerEntry payload = new com.benjagest.ui.model.CompanyOwnerEntry(
                    existing == null ? null : existing.id(),
                    nameField.getText().trim(),
                    nifField.getText().trim(),
                    roleCombo.getValue(),
                    ssCombo.getValue(),
                    pct,
                    blankToNullOrSelf(apptField.getText()),
                    blankToNullOrSelf(termField.getText()),
                    blankToNullOrSelf(emailField.getText()),
                    blankToNullOrSelf(phoneField.getText()),
                    blankToNullOrSelf(notesField.getText()),
                    activeCb.isSelected());
            Task<com.benjagest.ui.model.CompanyOwnerEntry> task = new Task<>() {
                @Override
                protected com.benjagest.ui.model.CompanyOwnerEntry call() throws Exception {
                    return existing == null
                            ? altaApiClient.createOwner(payload)
                            : altaApiClient.updateOwner(existing.id(), payload);
                }
            };
            task.setOnSucceeded(ev -> reloadOwners());
            task.setOnFailed(ev -> showError(t("settings.owners.editor.fail.title"),
                    t("settings.owners.editor.fail.body")));
            start(task, "settings-owners-save");
        });
    }

    private void deleteOwner(com.benjagest.ui.model.CompanyOwnerEntry entry) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                t("settings.owners.delete.body") + " " + entry.fullName(),
                ButtonType.OK, ButtonType.CANCEL);
        confirm.setHeaderText(t("settings.owners.delete.title"));
        confirm.showAndWait().ifPresent(bt -> {
            if (bt != ButtonType.OK) return;
            Task<Void> task = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    altaApiClient.deleteOwner(entry.id());
                    return null;
                }
            };
            task.setOnSucceeded(ev -> reloadOwners());
            task.setOnFailed(ev -> showError(t("settings.owners.editor.fail.title"),
                    t("settings.owners.editor.fail.body")));
            start(task, "settings-owners-delete");
        });
    }

    private TableView<com.benjagest.ui.model.CertificateUsageEntry> certUsageTable;

    // ===================================================================
    //  Log de uso de certificados (vive en la pestana Certificados desde
    //  CRED-OUT; antes estaba en la pestana Credenciales, ya retirada)
    // ===================================================================

    /**
     * CRED-OUT (2026-07-15, decisión Benjamin) — La pestaña "Credenciales" se
     * retiró de Configuración; aquí sobrevive SOLO el log de uso de certificados,
     * que ahora cuelga de la pestaña Certificados (su sitio natural).
     *
     * <p>Por qué se quitó: {@code external_credentials} era un <b>almacén pasivo
     * con CERO consumidores</b> — se cifraba al guardar y no se descifraba nunca.
     * Nació en ALTA-5 como la pieza 1 de 2 (almacén + conectores DEHú/SS RED/
     * SILTRA); la pieza 2 no se hará: el acceso automatizado del DEHú exige
     * registrarse como "Gran destinatario", reservado a <b>personas jurídicas</b>
     * con volumen importante de notificaciones, y Benjamin es autónomo (persona
     * física). La puerta está cerrada por fuera, no por falta de código.
     * Benjamin accede a esos sistemas con el gestor-navegador y su certificado,
     * que es justo lo que este log audita.
     *
     * <p>NO se borra nada del backend ni de la BD: la tabla, el service y los
     * endpoints siguen ahí. Solo desaparece la UI.
     *
     * <p><b>Ojo</b>: {@code certificate_usage_log} SÍ está vivo — lo escribe
     * {@code BrowserCertSessionService.recordUsage} cada vez que el gestor-navegador
     * usa un certificado (LOPD). Por eso se conserva.
     */
    public Node settingsCertUsageLogSection() {
        Label logSection = label(t("settings.credentials.log.section"), "settings-section-title");
        Label logHint = new Label(t("settings.credentials.log.hint"));
        logHint.setWrapText(true);
        logHint.getStyleClass().add("settings-hint");

        certUsageTable = new TableView<>();
        certUsageTable.getStyleClass().add("data-table");
        certUsageTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        certUsageTable.setPlaceholder(new Label(t("settings.credentials.log.placeholder.empty")));
        certUsageTable.setPrefHeight(220);

        TableColumn<com.benjagest.ui.model.CertificateUsageEntry, String> colWhen =
                new TableColumn<>(t("settings.credentials.log.col.when"));
        colWhen.setCellValueFactory(c -> new SimpleStringProperty(shortIso(c.getValue().usedAt())));
        colWhen.setPrefWidth(160);
        colWhen.setComparator(ISO_DATE_COMPARATOR);
        TableColumn<com.benjagest.ui.model.CertificateUsageEntry, String> colCert =
                new TableColumn<>(t("settings.credentials.log.col.cert"));
        colCert.setCellValueFactory(c -> new SimpleStringProperty(shortId(c.getValue().certificateId())));
        colCert.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.CertificateUsageEntry, String> colPurpose =
                new TableColumn<>(t("settings.credentials.log.col.purpose"));
        colPurpose.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().purpose()));
        colPurpose.setPrefWidth(140);
        TableColumn<com.benjagest.ui.model.CertificateUsageEntry, String> colOk =
                new TableColumn<>(t("settings.credentials.log.col.result"));
        colOk.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().success() ? "OK" : "ERR"));
        colOk.setPrefWidth(60);
        TableColumn<com.benjagest.ui.model.CertificateUsageEntry, String> colUserCert =
                new TableColumn<>(t("settings.credentials.log.col.user"));
        colUserCert.setCellValueFactory(c -> new SimpleStringProperty(shortId(c.getValue().userId())));
        colUserCert.setPrefWidth(110);
        TableColumn<com.benjagest.ui.model.CertificateUsageEntry, String> colIp =
                new TableColumn<>(t("settings.credentials.log.col.ip"));
        colIp.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().ipAddress()));
        colIp.setPrefWidth(120);
        TableColumn<com.benjagest.ui.model.CertificateUsageEntry, String> colMsg =
                new TableColumn<>(t("settings.credentials.log.col.message"));
        colMsg.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().errorMessage() == null ? c.getValue().targetUrl() : c.getValue().errorMessage()));
        certUsageTable.getColumns().addAll(java.util.List.of(colWhen, colCert, colPurpose, colOk, colUserCert, colIp, colMsg));

        Button refreshLog = new Button(t("settings.credentials.log.refresh"));
        refreshLog.setGraphic(icon("fas-sync-alt"));
        refreshLog.setOnAction(ev -> reloadCertUsage());

        HBox logActions = new HBox(8, refreshLog);
        logActions.setAlignment(Pos.CENTER_LEFT);

        reloadCertUsage();

        return new VBox(16, logSection, logHint, certUsageTable, logActions);
    }

    private void reloadCertUsage() {
        if (certUsageTable == null) return;
        Task<java.util.List<com.benjagest.ui.model.CertificateUsageEntry>> task = new Task<>() {
            @Override
            protected java.util.List<com.benjagest.ui.model.CertificateUsageEntry> call() throws Exception {
                return altaApiClient.listCertUsage(null, 200);
            }
        };
        task.setOnSucceeded(ev -> certUsageTable.setItems(FXCollections.observableArrayList(task.getValue())));
        task.setOnFailed(ev -> certUsageTable.getItems().clear());
        start(task, "settings-cert-usage-reload");
    }

    // CRED-OUT (2026-07-15): aqui vivian showCredentialEditor() y
    // deleteCredential(). Se retiraron con la pestana Credenciales — ver la nota
    // en settingsCertUsageLogSection(). El backend (ExternalCredentialService) y
    // la tabla external_credentials siguen intactos: si algun dia hay conector,
    // la UI se vuelve a montar sobre lo que ya existe.

    /** Tipos de evento del filtro de Auditoria (lo usa settingsAuditTab, aun en el shell hasta SM-2b). */
    private static final java.util.List<String> AUDIT_EVENT_TYPES = java.util.List.of(
            "(todos)",
            "LOGIN_OK",
            "LOGIN_FAIL",
            "COMPANY_SWITCHED",
            "MODULE_ENABLED",
            "MODULE_DISABLED",
            "COMPANY_DATA_UPDATED"
    );

    // ====================================================================
    //  SUPERV — Estado del sistema
    // ====================================================================

    /**
     * Pantalla "¿está funcionando lo que la app hace sola?".
     *
     * <p>Nace del caso del BOE: el barrido diario estuvo 34 días sin funcionar
     * (18-oct a 20-nov de 2026) y el único rastro era un {@code log.warn} en un
     * fichero de 5 MB que no mira nadie. Esta pantalla, existiendo entonces,
     * habría enseñado <i>"Alertas BOE — último acierto hace 2 días"</i> y se
     * habría cazado esa misma semana.
     *
     * <p>Los avisos llegan solos a la campana; esto es donde se comprueba.
     */
    public Node settingsSystemStatusTab() {
        Label sectionTitle = label(t("superv.section"), "settings-section-title");
        Label hint = new Label(t("superv.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        TableView<com.benjagest.ui.model.JobStatusEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("superv.empty")));

        TableColumn<com.benjagest.ui.model.JobStatusEntry, String> colJob =
                new TableColumn<>(t("superv.col.job"));
        colJob.setCellValueFactory(c -> new SimpleStringProperty(jobLabel(c.getValue())));
        colJob.setPrefWidth(230);

        TableColumn<com.benjagest.ui.model.JobStatusEntry, String> colStatus =
                new TableColumn<>(t("superv.col.status"));
        colStatus.setCellValueFactory(c -> new SimpleStringProperty(jobStatusText(c.getValue())));
        colStatus.setPrefWidth(190);
        // Rojo para lo que ha fallado o lleva sin funcionar: es lo único que el
        // usuario tiene que llegar a ver desde el otro lado de la habitación.
        colStatus.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty ? null : value);
                var row = getTableRow() == null ? null : getTableRow().getItem();
                boolean malo = row != null && isJobBad(row);
                setStyle(empty || !malo ? "" : "-fx-text-fill: #c62828; -fx-font-weight: bold;");
            }
        });

        TableColumn<com.benjagest.ui.model.JobStatusEntry, String> colLastRun =
                new TableColumn<>(t("superv.col.last_run"));
        colLastRun.setCellValueFactory(c -> new SimpleStringProperty(when(c.getValue().lastRunAt())));
        colLastRun.setPrefWidth(160);

        TableColumn<com.benjagest.ui.model.JobStatusEntry, String> colLastOk =
                new TableColumn<>(t("superv.col.last_ok"));
        colLastOk.setCellValueFactory(c -> new SimpleStringProperty(when(c.getValue().lastSuccessAt())));
        colLastOk.setPrefWidth(160);

        TableColumn<com.benjagest.ui.model.JobStatusEntry, String> colDetail =
                new TableColumn<>(t("superv.col.detail"));
        colDetail.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().lastMessage() == null ? "" : c.getValue().lastMessage()));
        colDetail.setPrefWidth(320);

        table.getColumns().addAll(List.of(colJob, colStatus, colLastRun, colLastOk, colDetail));
        VBox.setVgrow(table, Priority.ALWAYS);

        Button refresh = new Button(t("superv.btn.refresh"));
        refresh.setGraphic(icon("fas-sync-alt"));
        Runnable load = () -> loadJobStatuses(table);
        refresh.setOnAction(ev -> load.run());

        HBox controls = new HBox(10, refresh);
        controls.setAlignment(Pos.CENTER_LEFT);

        load.run();

        VBox layout = new VBox(12, sectionTitle, hint, controls, table);
        layout.getStyleClass().add("settings-tab-body");
        return layout;
    }

    /** El nombre traducido si lo hay; si no, el que manda el backend. */
    private String jobLabel(com.benjagest.ui.model.JobStatusEntry e) {
        String key = "superv.job." + e.jobName();
        String translated = t(key);
        return key.equals(translated) ? e.label() : translated;
    }

    /**
     * Texto del resultado. Si la tarea vigila ausencias y lleva más días de la
     * cuenta sin acertar, manda ESO sobre el último resultado: una tarea cuyo
     * último intento fue "bien" hace tres semanas no está bien.
     */
    private String jobStatusText(com.benjagest.ui.model.JobStatusEntry e) {
        long stale = daysSinceSuccess(e);
        if (e.maxDaysWithoutSuccess() > 0 && stale >= e.maxDaysWithoutSuccess()) {
            return t("superv.stale").replace("{n}", String.valueOf(stale));
        }
        String st = e.lastStatus();
        if (st == null || st.isBlank()) return t("superv.status.none");
        String key = "superv.status." + st;
        String translated = t(key);
        return key.equals(translated) ? st : translated;
    }

    private boolean isJobBad(com.benjagest.ui.model.JobStatusEntry e) {
        if ("ERROR".equals(e.lastStatus())) return true;
        long stale = daysSinceSuccess(e);
        return e.maxDaysWithoutSuccess() > 0 && stale >= e.maxDaysWithoutSuccess();
    }

    /** Días desde el último acierto. -1 si nunca acertó (no se puede juzgar). */
    private long daysSinceSuccess(com.benjagest.ui.model.JobStatusEntry e) {
        java.time.LocalDateTime ok = parseStamp(e.lastSuccessAt());
        if (ok == null) return -1;
        return java.time.Duration.between(ok, java.time.LocalDateTime.now()).toDays();
    }

    private static java.time.LocalDateTime parseStamp(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return java.time.LocalDateTime.parse(raw.replace(" ", "T"));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** Fecha y hora legibles; "Nunca" si no hay. */
    private String when(String raw) {
        java.time.LocalDateTime d = parseStamp(raw);
        if (d == null) return t("superv.never");
        return d.format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm"));
    }

    private void loadJobStatuses(TableView<com.benjagest.ui.model.JobStatusEntry> table) {
        Task<List<com.benjagest.ui.model.JobStatusEntry>> task = new Task<>() {
            @Override
            protected List<com.benjagest.ui.model.JobStatusEntry> call() throws Exception {
                return altaApiClient.listJobStatuses();
            }
        };
        task.setOnSucceeded(ev -> table.setItems(FXCollections.observableArrayList(task.getValue())));
        task.setOnFailed(ev -> showError(t("superv.load.fail"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "superv-jobs-load");
    }

    public Node settingsBoeAlertsTab() {
        Label sectionTitle = label(t("settings.boe.section"), "settings-section-title");
        Label hint = new Label(t("settings.boe.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        javafx.scene.control.ComboBox<Integer> daysCombo = new javafx.scene.control.ComboBox<>();
        daysCombo.getItems().addAll(7, 30, 90, 180, 365);
        daysCombo.getSelectionModel().select(Integer.valueOf(30));
        daysCombo.getStyleClass().add("form-input");

        TableView<com.benjagest.ui.model.BoeAlertEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("settings.boe.empty")));

        // BOE-BUSCAR (2026-11-22, peticion de Benjamin: "podrias anadir un
        // filtro ahi, para buscar por palabras, fechas..."). Con un ano de
        // avisos cargados la lista es inmanejable. El filtrado es LOCAL sobre
        // lo ya descargado: responde al instante y no hace falta tocar el
        // backend ni esperar a una consulta por cada letra que se teclea.
        boeMaster = FXCollections.observableArrayList();
        boeFiltered = new javafx.collections.transformation.FilteredList<>(boeMaster, x -> true);
        javafx.collections.transformation.SortedList<com.benjagest.ui.model.BoeAlertEntry> sorted =
                new javafx.collections.transformation.SortedList<>(boeFiltered);
        sorted.comparatorProperty().bind(table.comparatorProperty());
        table.setItems(sorted);

        TableColumn<com.benjagest.ui.model.BoeAlertEntry, String> colDate =
                new TableColumn<>(t("settings.boe.col.date"));
        colDate.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().alertDate()));
        colDate.setPrefWidth(110);
        colDate.setComparator(ISO_DATE_COMPARATOR);

        TableColumn<com.benjagest.ui.model.BoeAlertEntry, String> colBoeId =
                new TableColumn<>(t("settings.boe.col.boe_id"));
        colBoeId.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().boeId()));
        colBoeId.setPrefWidth(140);

        TableColumn<com.benjagest.ui.model.BoeAlertEntry, String> colTitle =
                new TableColumn<>(t("settings.boe.col.title"));
        colTitle.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().title()));
        colTitle.setPrefWidth(420);
        // BOE-ACENTOS — los titulos del BOE son larguisimos y la columna los
        // cortaba con "...", asi que no habia forma de leer de que iba la norma
        // sin abrir el PDF. Con el raton encima se ve entero.
        colTitle.setCellFactory(col -> new javafx.scene.control.TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setText(empty ? null : value);
                if (empty || value == null || value.isBlank()) {
                    setTooltip(null);
                } else {
                    Tooltip tip = new Tooltip(value);
                    tip.setWrapText(true);
                    tip.setMaxWidth(640);
                    setTooltip(tip);
                }
            }
        });

        TableColumn<com.benjagest.ui.model.BoeAlertEntry, String> colKw =
                new TableColumn<>(t("settings.boe.col.keywords"));
        colKw.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().keywordsMatched()));
        colKw.setPrefWidth(220);

        TableColumn<com.benjagest.ui.model.BoeAlertEntry, String> colDept =
                new TableColumn<>(t("settings.boe.col.department"));
        colDept.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().department()));
        colDept.setPrefWidth(220);

        table.getColumns().addAll(List.of(colDate, colBoeId, colTitle, colKw, colDept));
        VBox.setVgrow(table, Priority.ALWAYS);

        Button openPdf = new Button(t("settings.boe.btn.open"));
        openPdf.setGraphic(icon("fas-external-link-alt"));
        openPdf.setDisable(true);
        openPdf.setOnAction(ev -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel == null || sel.url() == null || sel.url().isBlank()) return;
            try { java.awt.Desktop.getDesktop().browse(java.net.URI.create(sel.url())); }
            catch (Exception ex) { showError(t("settings.boe.open.fail"), ex.getMessage()); }
        });
        table.getSelectionModel().selectedItemProperty().addListener((obs, o, n) ->
                openPdf.setDisable(n == null || n.url() == null || n.url().isBlank()));

        Button refresh = new Button(t("settings.boe.btn.refresh"));
        refresh.setGraphic(icon("fas-sync-alt"));
        Runnable load = () -> loadBoeAlerts(table, daysCombo.getValue());
        refresh.setOnAction(ev -> load.run());
        daysCombo.setOnAction(ev -> load.run());

        Button runNow = new Button(t("settings.boe.btn.run_now"));
        runNow.setGraphic(icon("fas-bolt"));
        runNow.getStyleClass().add("primary-button");
        runNow.setOnAction(ev -> runBoeNow(load));

        // BOE-FILTRO — lo primero de la fila, porque es lo que el usuario viene
        // a hacer cuando la bandeja se le llena de ruido.
        Button prefsBtn = new Button(t("settings.boe.btn.prefs"));
        prefsBtn.setGraphic(icon("fas-filter"));
        prefsBtn.getStyleClass().add("primary-button");
        prefsBtn.setOnAction(ev -> openBoePrefsDialog());

        HBox filterRow = new HBox(10,
                prefsBtn,
                label(t("settings.boe.filter.days"), "form-label"),
                daysCombo, refresh, runNow, openPdf);
        filterRow.setAlignment(Pos.CENTER_LEFT);

        // --- BOE-BUSCAR: segunda fila, la de buscar sobre lo ya cargado ---
        boeSearch = new TextField();
        boeSearch.setPromptText(t("settings.boe.search.prompt"));
        boeSearch.setPrefWidth(320);
        boeFrom = new DatePicker();
        boeFrom.setPrefWidth(140);
        boeTo = new DatePicker();
        boeTo.setPrefWidth(140);
        boeCount = new Label();
        boeCount.getStyleClass().add("settings-hint");

        Button clear = new Button(t("settings.boe.search.clear"));
        clear.setOnAction(ev -> {
            boeSearch.clear();
            boeFrom.setValue(null);
            boeTo.setValue(null);
        });

        Runnable applyFilter = this::applyBoeFilter;
        boeSearch.textProperty().addListener((o, a, b) -> applyFilter.run());
        boeFrom.valueProperty().addListener((o, a, b) -> applyFilter.run());
        boeTo.valueProperty().addListener((o, a, b) -> applyFilter.run());

        HBox searchRow = new HBox(10,
                label(t("settings.boe.search"), "form-label"), boeSearch,
                label(t("settings.boe.search.from"), "form-label"), boeFrom,
                label(t("settings.boe.search.to"), "form-label"), boeTo,
                clear, boeCount);
        searchRow.setAlignment(Pos.CENTER_LEFT);

        load.run();

        VBox layout = new VBox(12, sectionTitle, hint, filterRow, searchRow, table);
        layout.getStyleClass().add("settings-tab-body");
        return layout;
    }

    // ====================================================================
    //  BOE-FILTRO — elegir que avisos del BOE llegan
    // ====================================================================

    /**
     * Diálogo "Qué avisos quiero recibir". Benjamin: <i>"el filtro es light, y
     * se llena de noticias que no interesan, tendríamos que poder escoger qué
     * queremos que nos llegue"</i>.
     *
     * <p>Tres filtros en cadena (sección Y ministerio Y palabra) y, sobre todo,
     * un botón para <b>probar contra un día real del BOE</b> antes de guardar:
     * sin eso se cambian palabras a ciegas y hay que esperar a mañana a las
     * 06:00 para ver si sirvió de algo.
     */
    private void openBoePrefsDialog() {
        Dialog<Void> dialog = new Dialog<>();
        dialog.setTitle(t("settings.boe.prefs.title"));
        dialog.setHeaderText(t("settings.boe.prefs.header"));
        dialog.setResizable(true);
        dialog.getDialogPane().setPrefSize(900, 700);
        dialog.getDialogPane().getButtonTypes().addAll(
                ButtonType.CANCEL);

        CheckBox enabled = new CheckBox(t("settings.boe.prefs.enabled"));

        // --- Secciones ---
        Label secTitle = label(t("settings.boe.prefs.sections"), "settings-section-title");
        Label secHint = new Label(t("settings.boe.prefs.sections.hint"));
        secHint.setWrapText(true);
        secHint.getStyleClass().add("settings-hint");
        VBox sectionsBox = new VBox(4);
        java.util.Map<String, CheckBox> sectionChecks = new java.util.LinkedHashMap<>();

        // --- Ministerios ---
        Label depTitle = label(t("settings.boe.prefs.departments"), "settings-section-title");
        Label depHint = new Label(t("settings.boe.prefs.departments.hint"));
        depHint.setWrapText(true);
        depHint.getStyleClass().add("settings-hint");
        TextArea departments = new TextArea();
        departments.setPrefRowCount(4);
        departments.setPromptText(t("settings.boe.prefs.departments.prompt"));
        ComboBox<String> knownDeps = new ComboBox<>();
        knownDeps.setPromptText(t("settings.boe.prefs.departments.known"));
        knownDeps.setPrefWidth(430);
        Button addDep = new Button(t("settings.boe.prefs.add"));
        addDep.setOnAction(ev -> {
            String v = knownDeps.getValue();
            if (v == null || v.isBlank()) return;
            String cur = departments.getText() == null ? "" : departments.getText();
            if (!cur.contains(v)) {
                departments.setText(cur.isBlank() ? v : cur + "\n" + v);
            }
        });
        HBox depRow = new HBox(8, knownDeps, addDep);
        depRow.setAlignment(Pos.CENTER_LEFT);

        // --- Palabras ---
        Label kwTitle = label(t("settings.boe.prefs.keywords"), "settings-section-title");
        Label kwHint = new Label(t("settings.boe.prefs.keywords.hint"));
        kwHint.setWrapText(true);
        kwHint.getStyleClass().add("settings-hint");
        TextArea keywords = new TextArea();
        keywords.setPrefRowCount(8);
        keywords.setPromptText(t("settings.boe.prefs.keywords.prompt"));
        Button restoreKw = new Button(t("settings.boe.prefs.restore"));

        // --- Prueba en seco ---
        Label testTitle = label(t("settings.boe.prefs.test"), "settings-section-title");
        Label testHint = new Label(t("settings.boe.prefs.test.hint"));
        testHint.setWrapText(true);
        testHint.getStyleClass().add("settings-hint");
        DatePicker testDate = new DatePicker(java.time.LocalDate.now().minusDays(1));
        Button testBtn = new Button(t("settings.boe.prefs.test.run"));
        testBtn.setGraphic(icon("fas-vial"));
        Label testResult = new Label();
        testResult.setWrapText(true);
        HBox testRow = new HBox(8, testDate, testBtn, testResult);
        testRow.setAlignment(Pos.CENTER_LEFT);

        TableView<com.benjagest.ui.model.BoePreviewResult.Item> testTable = new TableView<>();
        testTable.getStyleClass().add("data-table");
        testTable.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        testTable.setPlaceholder(new Label(t("settings.boe.prefs.test.empty")));
        testTable.setPrefHeight(190);
        TableColumn<com.benjagest.ui.model.BoePreviewResult.Item, String> cKw =
                new TableColumn<>(t("settings.boe.col.keywords"));
        cKw.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().keywordsMatched()));
        cKw.setPrefWidth(160);
        TableColumn<com.benjagest.ui.model.BoePreviewResult.Item, String> cTit =
                new TableColumn<>(t("settings.boe.col.title"));
        cTit.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().title()));
        cTit.setPrefWidth(520);
        testTable.getColumns().addAll(List.of(cKw, cTit));

        Button save = new Button(t("settings.boe.prefs.save"));
        save.getStyleClass().add("primary-button");
        save.setGraphic(icon("fas-save"));

        VBox body = new VBox(10,
                enabled,
                secTitle, secHint, sectionsBox,
                depTitle, depHint, depRow, departments,
                kwTitle, kwHint, keywords, restoreKw,
                new Separator(),
                testTitle, testHint, testRow, testTable,
                new Separator(), save);
        body.setPadding(new Insets(6));
        ScrollPane sp = new ScrollPane(body);
        sp.setFitToWidth(true);
        dialog.getDialogPane().setContent(sp);

        // --- Carga de las preferencias actuales ---
        Task<com.benjagest.ui.model.BoeAlertPrefsView> load = new Task<>() {
            @Override
            protected com.benjagest.ui.model.BoeAlertPrefsView call() throws Exception {
                return altaApiClient.getBoeAlertPrefs();
            }
        };
        load.setOnSucceeded(ev -> {
            com.benjagest.ui.model.BoeAlertPrefsView v = load.getValue();
            enabled.setSelected(v.enabled());
            sectionsBox.getChildren().clear();
            sectionChecks.clear();
            for (var sec : v.sectionCatalog()) {
                CheckBox cb = new CheckBox(sec.name());
                cb.setSelected(v.sections().isEmpty() || v.sections().contains(sec.code()));
                sectionChecks.put(sec.code(), cb);
                sectionsBox.getChildren().add(cb);
            }
            departments.setText(String.join("\n", v.departments()));
            keywords.setText(String.join("\n", v.keywords()));
            knownDeps.getItems().setAll(v.knownDepartments());
            restoreKw.setOnAction(e2 -> keywords.setText(String.join("\n", v.defaultKeywords())));
        });
        load.setOnFailed(ev -> showError(t("settings.boe.prefs.load.fail"),
                load.getException() == null ? "" : load.getException().getMessage()));
        start(load, "boe-prefs-load");

        // Lee de los controles. Lista VACIA = no filtrar por eso; por eso
        // "todas las secciones marcadas" se manda como lista vacia y no como
        // las ocho, que significaria lo mismo pero envejeceria mal si el BOE
        // añade una seccion nueva.
        java.util.function.Supplier<List<String>> readSections = () -> {
            List<String> all = new ArrayList<>(sectionChecks.keySet());
            List<String> sel = new ArrayList<>();
            for (var e : sectionChecks.entrySet()) {
                if (e.getValue().isSelected()) sel.add(e.getKey());
            }
            return sel.size() == all.size() ? List.of() : sel;
        };
        java.util.function.Function<TextArea, List<String>> readLines = ta -> {
            List<String> out = new ArrayList<>();
            String txt = ta.getText() == null ? "" : ta.getText();
            for (String line : txt.split("\\r?\\n")) {
                String v = line.trim();
                if (!v.isEmpty() && !out.contains(v)) out.add(v);
            }
            return out;
        };

        // Desmarcar TODAS las secciones seria la trampa de esta pantalla: la
        // lista vacia significa "no filtrar por seccion", asi que el usuario
        // que las desmarca todas esperando no recibir nada recibiria MAS. Se
        // le dice y se le manda al interruptor de arriba, que es lo que
        // buscaba.
        java.util.function.BooleanSupplier algunaSeccion = () -> {
            for (CheckBox cb : sectionChecks.values()) {
                if (cb.isSelected()) return true;
            }
            showError(t("settings.boe.prefs.no_section.title"),
                    t("settings.boe.prefs.no_section.body"));
            return false;
        };

        testBtn.setOnAction(ev -> {
            java.time.LocalDate d = testDate.getValue();
            if (d == null) return;
            if (!algunaSeccion.getAsBoolean()) return;
            List<String> secs = readSections.get();
            List<String> deps = readLines.apply(departments);
            List<String> kws = readLines.apply(keywords);
            boolean en = enabled.isSelected();
            testResult.setText(t("settings.boe.prefs.test.running"));
            testTable.getItems().clear();
            Task<com.benjagest.ui.model.BoePreviewResult> task = new Task<>() {
                @Override
                protected com.benjagest.ui.model.BoePreviewResult call() throws Exception {
                    return altaApiClient.previewBoeAlerts(d.toString(), en, secs, deps, kws);
                }
            };
            task.setOnSucceeded(e2 -> {
                var r = task.getValue();
                if (r.error() != null && !r.error().isBlank()) {
                    testResult.setText(r.error());
                    return;
                }
                testResult.setText(t("settings.boe.prefs.test.result")
                        .replace("{total}", String.valueOf(r.totalArticles()))
                        .replace("{n}", String.valueOf(r.matched())));
                testTable.setItems(FXCollections.observableArrayList(r.items()));
            });
            task.setOnFailed(e2 -> testResult.setText(
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "boe-prefs-preview");
        });

        save.setOnAction(ev -> {
            if (!algunaSeccion.getAsBoolean()) return;
            List<String> secs = readSections.get();
            List<String> deps = readLines.apply(departments);
            List<String> kws = readLines.apply(keywords);
            boolean en = enabled.isSelected();
            Task<Void> task = new Task<>() {
                @Override
                protected Void call() throws Exception {
                    altaApiClient.saveBoeAlertPrefs(en, secs, deps, kws);
                    return null;
                }
            };
            task.setOnSucceeded(e2 -> {
                showInfo(t("settings.boe.prefs.saved.title"), t("settings.boe.prefs.saved.body"));
                dialog.setResult(null);
                dialog.close();
            });
            task.setOnFailed(e2 -> showError(t("settings.boe.prefs.save.fail"),
                    task.getException() == null ? "" : task.getException().getMessage()));
            start(task, "boe-prefs-save");
        });

        dialog.showAndWait();
    }

    // --- BOE-BUSCAR: estado del buscador del listado de alertas ---
    private javafx.collections.ObservableList<com.benjagest.ui.model.BoeAlertEntry> boeMaster;
    private javafx.collections.transformation.FilteredList<com.benjagest.ui.model.BoeAlertEntry> boeFiltered;
    private TextField boeSearch;
    private DatePicker boeFrom;
    private DatePicker boeTo;
    private Label boeCount;

    /**
     * Filtra por TEXTO y por RANGO DE FECHAS sobre lo ya descargado.
     *
     * <p>El texto se busca en titulo, identificador, palabras clave y
     * ministerio, <b>sin mirar tildes ni mayusculas</b>: escribir "resolucion"
     * tiene que encontrar "Resolución", porque nadie teclea las tildes al
     * buscar. Varias palabras separadas por espacio se exigen TODAS, que es lo
     * que uno espera al afinar una busqueda.
     */
    private void applyBoeFilter() {
        if (boeFiltered == null) return;
        String raw = boeSearch == null || boeSearch.getText() == null ? "" : boeSearch.getText().trim();
        String[] terms = raw.isEmpty() ? new String[0] : normalizeForSearch(raw).split("\\s+");
        java.time.LocalDate from = boeFrom == null ? null : boeFrom.getValue();
        java.time.LocalDate to = boeTo == null ? null : boeTo.getValue();

        boeFiltered.setPredicate(e -> {
            if (e == null) return false;
            if (from != null || to != null) {
                java.time.LocalDate d = parseIsoDate(e.alertDate());
                // Un aviso sin fecha legible no se esconde al filtrar por
                // fechas: esconderlo seria perder algo sin decirlo.
                if (d != null) {
                    if (from != null && d.isBefore(from)) return false;
                    if (to != null && d.isAfter(to)) return false;
                }
            }
            if (terms.length == 0) return true;
            String hay = normalizeForSearch(
                    nz(e.title()) + " " + nz(e.boeId()) + " "
                    + nz(e.keywordsMatched()) + " " + nz(e.department()));
            for (String term : terms) {
                if (!hay.contains(term)) return false;
            }
            return true;
        });

        if (boeCount != null) {
            boeCount.setText(t("settings.boe.search.count")
                    .replace("{n}", String.valueOf(boeFiltered.size()))
                    .replace("{total}", String.valueOf(boeMaster == null ? 0 : boeMaster.size())));
        }
    }

    private static String nz(String s) { return s == null ? "" : s; }

    /** Minusculas y sin tildes, para que la busqueda no dependa de como se teclee. */
    private static String normalizeForSearch(String s) {
        if (s == null) return "";
        String n = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder(n.length());
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (Character.getType(c) != Character.NON_SPACING_MARK) sb.append(c);
        }
        return sb.toString().toLowerCase(java.util.Locale.ROOT);
    }

    private static java.time.LocalDate parseIsoDate(String raw) {
        if (raw == null || raw.isBlank()) return null;
        try {
            return java.time.LocalDate.parse(raw.substring(0, Math.min(10, raw.length())));
        } catch (RuntimeException ex) {
            return null;
        }
    }

    private void loadBoeAlerts(TableView<com.benjagest.ui.model.BoeAlertEntry> table, Integer days) {
        int d = days == null ? 30 : days;
        Task<List<com.benjagest.ui.model.BoeAlertEntry>> task = new Task<>() {
            @Override
            protected List<com.benjagest.ui.model.BoeAlertEntry> call() throws Exception {
                return altaApiClient.listBoeAlerts(d);
            }
        };
        task.setOnSucceeded(ev -> {
            // BOE-BUSCAR: se vuelca en la lista MAESTRA; la tabla ensena la
            // filtrada. Asi recargar no se come lo que el usuario tenga escrito
            // en el buscador.
            boeMaster.setAll(task.getValue());
            applyBoeFilter();
        });
        task.setOnFailed(ev -> showError(t("settings.boe.load.fail"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "boe-alerts-load");
    }

    private void runBoeNow(Runnable onDone) {
        Task<Void> task = new Task<>() {
            @Override
            protected Void call() throws Exception {
                altaApiClient.runBoeAlertsNow(null);
                return null;
            }
        };
        task.setOnSucceeded(ev -> onDone.run());
        task.setOnFailed(ev -> showError(t("settings.boe.run.fail"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "boe-alerts-run");
    }

    /**
     * BACKUP-LOCAL — pestaña Backups: lista snapshots .sql.zip
     * existentes, muestra ultima fecha + tamaño, permite forzar
     * backup ahora y abrir la carpeta en el explorador.
     */
    public Node settingsBackupTab() {
        Label sectionTitle = label(t("settings.backup.section"), "settings-section-title");
        Label hint = new Label(t("settings.backup.hint"));
        hint.setWrapText(true);
        hint.setMinHeight(javafx.scene.layout.Region.USE_PREF_SIZE); // que no se corte con "..."
        hint.getStyleClass().add("settings-hint");

        TableView<com.benjagest.ui.service.AltaApiClient.BackupInfoEntry> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("settings.backup.empty")));

        TableColumn<com.benjagest.ui.service.AltaApiClient.BackupInfoEntry, String> colName =
                new TableColumn<>(t("settings.backup.col.file"));
        colName.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().filename()));
        colName.setPrefWidth(320);

        TableColumn<com.benjagest.ui.service.AltaApiClient.BackupInfoEntry, String> colSize =
                new TableColumn<>(t("settings.backup.col.size"));
        colSize.setCellValueFactory(c -> new SimpleStringProperty(humanSize(c.getValue().sizeBytes())));
        colSize.setPrefWidth(120);

        TableColumn<com.benjagest.ui.service.AltaApiClient.BackupInfoEntry, String> colWhen =
                new TableColumn<>(t("settings.backup.col.when"));
        colWhen.setCellValueFactory(c -> new SimpleStringProperty(shortIso(c.getValue().lastModified())));
        colWhen.setPrefWidth(180);
        colWhen.setComparator(ISO_DATE_COMPARATOR);

        TableColumn<com.benjagest.ui.service.AltaApiClient.BackupInfoEntry, String> colPath =
                new TableColumn<>(t("settings.backup.col.path"));
        colPath.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().fullPath()));
        colPath.setPrefWidth(420);

        table.getColumns().addAll(List.of(colWhen, colName, colSize, colPath));
        VBox.setVgrow(table, Priority.ALWAYS);

        Button refresh = new Button(t("settings.backup.btn.refresh"));
        refresh.setGraphic(icon("fas-sync-alt"));
        Runnable load = () -> loadBackups(table);
        refresh.setOnAction(ev -> load.run());

        Button runNow = new Button(t("settings.backup.btn.run_now"));
        runNow.setGraphic(icon("fas-save"));
        runNow.getStyleClass().add("primary-button");
        runNow.setOnAction(ev -> runBackupNow(load));

        Button openFolder = new Button(t("settings.backup.btn.open_folder"));
        openFolder.setGraphic(icon("fas-folder-open"));
        openFolder.setDisable(true);
        openFolder.setOnAction(ev -> {
            var sel = table.getSelectionModel().getSelectedItem();
            if (sel == null || sel.fullPath() == null) return;
            try {
                java.io.File parent = new java.io.File(sel.fullPath()).getParentFile();
                if (parent != null) java.awt.Desktop.getDesktop().open(parent);
            } catch (Exception ex) {
                showError(t("settings.backup.open.fail"), ex.getMessage());
            }
        });
        table.getSelectionModel().selectedItemProperty().addListener((obs, o, n) ->
                openFolder.setDisable(n == null));

        Button purgeOrphans = new Button(t("settings.backup.btn.purge_orphans"));
        purgeOrphans.setGraphic(icon("fas-broom"));
        purgeOrphans.setOnAction(ev -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle(t("settings.backup.purge.title"));
            confirm.setHeaderText(t("settings.backup.purge.confirm"));
            confirm.showAndWait().ifPresent(rsp -> {
                if (rsp != javafx.scene.control.ButtonType.OK) return;
                purgeOrphans.setDisable(true);
                Task<Integer> task = new Task<>() {
                    @Override protected Integer call() throws Exception { return altaApiClient.purgeOrphanFiles(); }
                };
                task.setOnSucceeded(s -> { purgeOrphans.setDisable(false);
                        showInfo(t("settings.backup.purge.title"),
                                t("settings.backup.purge.done").replace("{n}", String.valueOf(task.getValue()))); });
                task.setOnFailed(s -> { purgeOrphans.setDisable(false);
                        showError(t("settings.backup.purge.title"),
                                task.getException() == null ? "" : task.getException().getMessage()); });
                start(task, "backup-purge-orphans");
            });
        });

        HBox row = new HBox(10, runNow, refresh, openFolder, purgeOrphans);
        row.setAlignment(Pos.CENTER_LEFT);

        load.run();

        VBox layout = new VBox(12, sectionTitle, hint, row, table);
        layout.getStyleClass().add("settings-tab-body");
        return layout;
    }

    private void loadBackups(TableView<com.benjagest.ui.service.AltaApiClient.BackupInfoEntry> table) {
        Task<List<com.benjagest.ui.service.AltaApiClient.BackupInfoEntry>> task = new Task<>() {
            @Override
            protected List<com.benjagest.ui.service.AltaApiClient.BackupInfoEntry> call() throws Exception {
                return altaApiClient.listBackups();
            }
        };
        task.setOnSucceeded(ev -> table.setItems(FXCollections.observableArrayList(task.getValue())));
        task.setOnFailed(ev -> showError(t("settings.backup.load.fail"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "backup-list");
    }

    private void runBackupNow(Runnable onDone) {
        Task<com.benjagest.ui.service.AltaApiClient.BackupRun> task = new Task<>() {
            @Override
            protected com.benjagest.ui.service.AltaApiClient.BackupRun call() throws Exception {
                return altaApiClient.runBackupNow();
            }
        };
        task.setOnSucceeded(ev -> {
            var run = task.getValue();
            if (run.missing() == null || run.missing().isBlank()) {
                showInfo(t("settings.backup.run.ok"),
                        t("settings.backup.run.ok.body") + "\n" + run.file());
            } else {
                showError(t("settings.backup.run.incomplete"),
                        t("settings.backup.run.incomplete.body").replace("{folders}", run.missing()));
            }
            onDone.run();
        });
        task.setOnFailed(ev -> showError(t("settings.backup.run.fail"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "backup-run");
    }

    public Node settingsAuditTab() {
        Label sectionTitle = label(t("settings.audit.section"), "settings-section-title");
        Label hint = new Label(t("settings.audit.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        javafx.scene.control.ComboBox<String> typeFilter = new javafx.scene.control.ComboBox<>();
        // El primer item es el "(todos)/(all)" — lo traducimos via t(); el
        // resto son codigos tecnicos que no se traducen.
        typeFilter.getItems().add(t("list.filter.all"));
        typeFilter.getItems().addAll(AUDIT_EVENT_TYPES.subList(1, AUDIT_EVENT_TYPES.size()));
        typeFilter.getSelectionModel().selectFirst();
        typeFilter.getStyleClass().add("form-input");

        TableView<AuditEvent> table = new TableView<>();
        table.getStyleClass().add("data-table");
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(new Label(t("settings.audit.placeholder.empty")));

        TableColumn<AuditEvent, String> colWhen = new TableColumn<>(t("settings.audit.col.when"));
        colWhen.setCellValueFactory(c -> new SimpleStringProperty(shortIso(c.getValue().createdAt())));
        colWhen.setPrefWidth(160);
        colWhen.setComparator(ISO_DATE_COMPARATOR);
        TableColumn<AuditEvent, String> colType = new TableColumn<>(t("settings.audit.col.type"));
        colType.setCellValueFactory(c -> new SimpleStringProperty(humanizeCode(c.getValue().eventType())));
        colType.setPrefWidth(150);
        TableColumn<AuditEvent, String> colResult = new TableColumn<>(t("settings.audit.col.result"));
        colResult.setCellValueFactory(c -> new SimpleStringProperty(localizedEnum("audit_result", c.getValue().result())));
        colResult.setPrefWidth(80);
        TableColumn<AuditEvent, String> colSeq = new TableColumn<>(t("settings.audit.col.seq"));
        colSeq.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().sequenceNumber() == null ? "—" : c.getValue().sequenceNumber().toString()));
        colSeq.setComparator(NUMERIC_STRING_COMPARATOR);
        colSeq.setPrefWidth(60);
        TableColumn<AuditEvent, String> colUser = new TableColumn<>(t("settings.audit.col.user"));
        // Muestra el display_name humano resuelto en backend. Si el
        // user fue borrado, cae a userId.
        colUser.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().userName() == null || c.getValue().userName().isBlank()
                        ? shortId(c.getValue().userId())
                        : c.getValue().userName()));
        colUser.setPrefWidth(160);
        TableColumn<AuditEvent, String> colEntity = new TableColumn<>(t("settings.audit.col.entity"));
        colEntity.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().entityType() == null ? "" : humanizeCode(c.getValue().entityType()) + ":" + shortId(c.getValue().entityId())
        ));
        colEntity.setPrefWidth(160);
        TableColumn<AuditEvent, String> colIp = new TableColumn<>(t("settings.audit.col.ip"));
        colIp.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().ipAddress()));
        colIp.setPrefWidth(120);
        TableColumn<AuditEvent, String> colDetails = new TableColumn<>(t("settings.audit.col.details"));
        colDetails.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().details()));
        TableColumn<AuditEvent, String> colHash = new TableColumn<>(t("settings.audit.col.hash"));
        colHash.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().eventHash() == null ? "—"
                        : c.getValue().eventHash().substring(0,
                                Math.min(12, c.getValue().eventHash().length()))));
        colHash.setPrefWidth(110);
        table.getColumns().addAll(List.of(colSeq, colWhen, colType, colResult, colUser, colEntity, colIp, colDetails, colHash));

        Button refresh = new Button(t("settings.audit.btn.refresh"));
        refresh.setGraphic(icon("fas-sync-alt"));
        refresh.setOnAction(event -> loadAuditEvents(table, typeFilter.getValue()));
        typeFilter.setOnAction(event -> loadAuditEvents(table, typeFilter.getValue()));

        Button verifyBtn = new Button(t("settings.audit.btn.verify"));
        verifyBtn.setGraphic(icon("fas-shield-alt"));
        verifyBtn.setOnAction(ev -> verifyAuditChain());

        loadAuditEvents(table, typeFilter.getValue());

        HBox filterRow = new HBox(10, label(t("settings.audit.filter.label"), "form-label"), typeFilter);
        filterRow.setAlignment(Pos.CENTER_LEFT);

        // Bloque "Exportar para Inspección/Hacienda": PDF + CSV
        // verificable del registro completo en un rango. Defaults al
        // trimestre fiscal actual (lo más común para requerimientos).
        java.time.LocalDate today = java.time.LocalDate.now();
        int quarter = (today.getMonthValue() - 1) / 3;
        java.time.LocalDate quarterStart = java.time.LocalDate.of(today.getYear(), quarter * 3 + 1, 1);
        java.time.LocalDate quarterEnd = quarterStart.plusMonths(3).minusDays(1);
        DatePicker fromPicker = new DatePicker(quarterStart);
        DatePicker toPicker = new DatePicker(quarterEnd);
        Button exportPdfBtn = new Button(t("settings.audit.export.pdf"));
        exportPdfBtn.setGraphic(icon("fas-file-pdf"));
        exportPdfBtn.getStyleClass().add("button-primary");
        exportPdfBtn.setOnAction(ev -> downloadAuditExport("pdf",
                fromPicker.getValue(), toPicker.getValue(), typeFilter.getValue()));
        Button exportCsvBtn = new Button(t("settings.audit.export.csv"));
        exportCsvBtn.setGraphic(icon("fas-file-csv"));
        exportCsvBtn.setOnAction(ev -> downloadAuditExport("csv",
                fromPicker.getValue(), toPicker.getValue(), typeFilter.getValue()));
        Label exportTitle = label(t("settings.audit.export.title"), "settings-section-title");
        Label exportHint = new Label(t("settings.audit.export.hint"));
        exportHint.setWrapText(true);
        exportHint.getStyleClass().add("settings-hint");
        HBox exportRow = new HBox(8,
                label(t("settings.audit.export.from"), "form-label"), fromPicker,
                label(t("settings.audit.export.to"), "form-label"), toPicker,
                exportPdfBtn, exportCsvBtn);
        exportRow.setAlignment(Pos.CENTER_LEFT);
        VBox exportBlock = new VBox(8, new Separator(), exportTitle, exportHint, exportRow);

        HBox actions = new HBox(8, refresh, verifyBtn);
        actions.getStyleClass().add("settings-actions");

        // 2026-06-11 noche — SIF-LEGAL-CLEAR: el botón "Reiniciar cadena
        // SIF" se eliminó por completo. RD 1007/2023 art. 11 prohíbe
        // que el SIF disponga de cualquier función de cancelación,
        // modificación o supresión de los registros. Solo se conserva
        // el botón de VERIFICACIÓN (lectura, legal).
        Button sifVerifyNowBtn = new Button(t("settings.audit.sif_verify_now"));
        sifVerifyNowBtn.setGraphic(icon("fas-shield-alt"));
        sifVerifyNowBtn.setOnAction(ev -> verifySifChainNow());
        Label sifVerifyHint = new Label(t("settings.audit.sif_verify_now.hint"));
        sifVerifyHint.setWrapText(true);
        sifVerifyHint.getStyleClass().add("settings-hint");
        VBox sifVerifyBlock = new VBox(8, new Separator(), sifVerifyHint, sifVerifyNowBtn);

        VBox header = new VBox(8, sectionTitle, hint, filterRow);
        VBox content = new VBox(16, table, exportBlock, sifVerifyBlock);
        VBox.setVgrow(table, Priority.ALWAYS);
        return tabLayout(header, content, actions);
    }

    /** Dispara verify-now de las cadenas SIF (facturas + eventos).
     *  Reemplaza al @Scheduled de 12h. */
    private void verifySifChainNow() {
        Task<Void> task = new Task<>() {
            @Override protected Void call() throws Exception {
                altaApiClient.verifySifChainNow();
                return null;
            }
        };
        task.setOnSucceeded(ev -> showInfo(t("settings.audit.sif_verify_now.ok.title"),
                t("settings.audit.sif_verify_now.ok.body")));
        task.setOnFailed(ev -> showError(t("settings.audit.sif_verify_now.fail.title"),
                task.getException() == null ? "" : task.getException().getMessage()));
        start(task, "sif-verify-now");
    }

    /** Llama al endpoint /verify y muestra el resultado en un dialog. */
    private void verifyAuditChain() {
        Task<com.benjagest.ui.service.SettingsApiClient.ChainVerification> task = new Task<>() {
            @Override
            protected com.benjagest.ui.service.SettingsApiClient.ChainVerification call() throws Exception {
                return settingsApiClient.verifyAuditChain();
            }
        };
        task.setOnSucceeded(ev -> {
            var v = task.getValue();
            if (v.valid()) {
                showInfo(t("settings.audit.verify.ok.title"),
                        t("settings.audit.verify.ok.body") + "\n"
                                + v.count() + " " + t("settings.audit.verify.events"));
            } else {
                showError(t("settings.audit.verify.fail.title"),
                        t("settings.audit.verify.fail.body") + "\n"
                                + (v.brokenAtId() == null ? "" : "ID: " + v.brokenAtId() + "\n")
                                + (v.message() == null ? "" : v.message()));
            }
        });
        task.setOnFailed(ev -> showError(t("settings.audit.verify.fail.title"),
                t("settings.audit.verify.fail.body")));
        start(task, "audit-verify-chain");
    }

    /** Descarga el export de auditoría y guarda con FileChooser. */
    private void downloadAuditExport(String format,
                                      java.time.LocalDate from, java.time.LocalDate to,
                                      String selectedTypeFilter) {
        if (from == null || to == null || from.isAfter(to)) {
            showError(t("settings.audit.export.fail.range.title"),
                    t("settings.audit.export.fail.range.body"));
            return;
        }
        // El backend acepta eventTypePrefix (no exact match). Solo lo
        // mandamos si el usuario eligió un tipo concreto del combo.
        String filter = selectedTypeFilter;
        if (filter != null && ("(todos)".equals(filter) || "(all)".equals(filter)
                || t("list.filter.all").equals(filter))) {
            filter = null;
        }
        String prefix = filter;
        Task<byte[]> task = new Task<>() {
            @Override protected byte[] call() throws Exception {
                return settingsApiClient.exportAuditEvents(format,
                        from.toString(), to.toString(), prefix);
            }
        };
        task.setOnSucceeded(ev -> {
            byte[] body = task.getValue();
            javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
            fc.setInitialFileName("auditoria-" + from + "_" + to + "." + format);
            fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter(
                    format.toUpperCase(), "*." + format));
            java.io.File target = fc.showSaveDialog(host.ownerWindow());
            if (target == null) return;
            try {
                java.nio.file.Files.write(target.toPath(), body);
                showInfo(t("settings.audit.export.ok.title"),
                        t("settings.audit.export.ok.body") + "\n" + target.getAbsolutePath());
            } catch (java.io.IOException ex) {
                showError(t("settings.audit.export.fail.write.title"), ex.getMessage());
            }
        });
        task.setOnFailed(ev -> showError(t("settings.audit.export.fail.title"),
                t("settings.audit.export.fail.body")));
        start(task, "audit-export-" + format);
    }

    private void loadAuditEvents(TableView<AuditEvent> table, String selectedType) {
        // Comparamos contra ambos idiomas — el "(todos)/(all)" del filtro
        // depende del idioma activo en el momento de pintar el ComboBox.
        String filter = selectedType == null
                || "(todos)".equals(selectedType)
                || "(all)".equals(selectedType)
                || t("list.filter.all").equals(selectedType)
                ? null : selectedType;
        Task<List<AuditEvent>> task = new Task<>() {
            @Override
            protected List<AuditEvent> call() throws Exception {
                return settingsApiClient.listAuditEvents(filter, null, 200);
            }
        };
        task.setOnSucceeded(event -> table.setItems(FXCollections.observableArrayList(task.getValue())));
        task.setOnFailed(event -> table.setPlaceholder(new Label(t("settings.audit.load.fail"))));
        start(task, "settings-audit-load");
    }

    public Node settingsMyTpbTab() {
        Label title = label(t("settings.my_tpb.section"), "settings-section-title");
        Label hint = new Label(t("settings.my_tpb.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        VBox stateSlot = new VBox(10);
        stateSlot.setPadding(new Insets(8, 0, 0, 0));

        Runnable[] reloadHolder = new Runnable[1];
        Runnable reload = () -> {
            stateSlot.getChildren().clear();
            Label loading = new Label(t("settings.my_tpb.loading"));
            loading.getStyleClass().add("settings-hint");
            stateSlot.getChildren().add(loading);
            Task<Object[]> task = new Task<>() {
                @Override
                protected Object[] call() throws Exception {
                    var linked = invitationsApi.getLinkedAdvisory();
                    if (linked == null || linked.id() == null) return null;
                    var a = altaApiClient.tpbFindCurrent(linked.id());
                    return new Object[]{ a, linked };
                }
            };
            task.setOnSucceeded(ev -> renderMyTpbState(stateSlot, task.getValue(),
                    reloadHolder[0]));
            task.setOnFailed(ev -> {
                stateSlot.getChildren().clear();
                Label err = new Label(t("settings.my_tpb.fail") + " "
                        + (task.getException() == null ? "" : task.getException().getMessage()));
                err.setWrapText(true);
                err.setStyle("-fx-text-fill: #b91c1c;");
                stateSlot.getChildren().add(err);
            });
            start(task, "my-tpb-load");
        };
        reloadHolder[0] = reload;
        reload.run();

        Button reloadBtn = new Button(t("tpb.action.reload"));
        reloadBtn.setGraphic(icon("fas-sync-alt"));
        reloadBtn.setOnAction(e -> reload.run());

        Region sp = new Region();
        HBox.setHgrow(sp, Priority.ALWAYS);
        HBox titleRow = new HBox(12, title, sp, reloadBtn);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        VBox layout = new VBox(12, titleRow, hint, stateSlot);
        layout.getStyleClass().add("settings-tab-body");
        return layout;
    }

    private void renderMyTpbState(VBox slot, Object[] res, Runnable reload) {
        slot.getChildren().clear();
        if (res == null) {
            Label none = new Label(t("settings.my_tpb.no_linked"));
            none.setWrapText(true);
            slot.getChildren().add(none);
            return;
        }
        var a = (com.benjagest.ui.model.TpbAgreementEntry) res[0];
        var linked = (com.benjagest.ui.service.AdvisoryInvitationApiClient.LinkedAdvisory) res[1];
        String advisoryName = linked.tradeName() != null && !linked.tradeName().isBlank()
                ? linked.tradeName() : linked.legalName();
        Label advisoryLbl = new Label(t("settings.my_tpb.advisor") + " " + advisoryName);
        advisoryLbl.setStyle("-fx-font-weight: bold;");
        slot.getChildren().add(advisoryLbl);
        if (a == null) {
            Label none = new Label(t("settings.my_tpb.empty"));
            none.setWrapText(true);
            slot.getChildren().add(none);
            return;
        }
        GridPane g = new GridPane();
        g.setHgap(20); g.setVgap(6);
        int r = 0;
        g.add(new Label(t("tpb.field.status")), 0, r);
        Label st = new Label(humanizeTpbStatus(a.status()));
        st.setStyle("-fx-font-weight: bold; -fx-text-fill: "
                + (a.isActive() ? "#16a34a" : a.isPending() ? "#d97706" : "#64748b") + ";");
        g.add(st, 1, r++);
        g.add(new Label(t("tpb.field.scope")), 0, r);
        g.add(new Label(humanizeTpbScope(a)), 1, r++);
        if (a.signedAt() != null && !a.signedAt().isBlank()) {
            g.add(new Label(t("tpb.field.signed_at")), 0, r);
            g.add(new Label(a.signedAt()), 1, r++);
            g.add(new Label(t("tpb.field.signed_method")), 0, r);
            g.add(new Label(humanizeTpbMethod(a.signedMethod())), 1, r++);
        }
        slot.getChildren().add(g);

        HBox actions = new HBox(8);
        actions.setAlignment(Pos.CENTER_LEFT);
        if (a.isPending()) {
            Button sign = new Button(t("tpb.banner.sign"));
            sign.setGraphic(icon("fas-signature"));
            sign.getStyleClass().add("button-primary");
            sign.setOnAction(e -> {
                // Reusamos el mismo dialogo del banner. Tras firmar
                // recargamos este panel para reflejar ACTIVE.
                VBox holder = new VBox();
                showTpbSignWithPinDialog(a, holder);
                reload.run();
            });
            actions.getChildren().add(sign);
        }
        if (a.isActive()) {
            Button dl = new Button(t("tpb.signed.download"));
            dl.setGraphic(icon("fas-file-pdf"));
            dl.setOnAction(e -> tpbDownloadSignedPdfAction(a.id()));
            actions.getChildren().add(dl);
        }
        if (a.isActive() || a.isPending()) {
            Button revoke = new Button(t("tpb.revoke"));
            revoke.setGraphic(icon("fas-ban"));
            revoke.setOnAction(e -> tpbRevokeAction(a.id(), reload));
            actions.getChildren().add(revoke);
        }
        slot.getChildren().add(actions);
    }

    /**
     * BOE-RSS — Pestaña de alertas BOE para la asesoría.
     * Lista alertas históricas (últimos N días, default 30) y permite
     * forzar el barrido del día actual (botón "Buscar ahora").
     */

    /**
     * Pestaña "Mi asesoría" del empresario: muestra la asesoría a la
     * que está vinculado (si la hay) + botón Desvincular. Si no hay
     * vínculo, muestra hint explicando cómo aceptar una invitación
     * y ofrece un campo para pegar el token directamente (útil
     * cuando la invitación llegó pero el banner del Home no la
     * recogió, o cuando el empresario quiere re-vincularse).
     */
    private Node settingsMyAdvisoryTab() {
        Label sectionTitle = label(t("settings.my_advisory.section"), "settings-section-title");
        Label hint = new Label(t("settings.my_advisory.hint"));
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");

        VBox infoSlot = new VBox(8);
        infoSlot.setPadding(new Insets(8, 0, 0, 0));

        // Bloque "Pegar token" — siempre visible para que el empresario
        // pueda vincularse manualmente con cualquier token que le
        // pasen, independientemente de si tiene una asesoría vinculada
        // (en ese caso, debe desvincularse primero, claro).
        Label tokenTitle = label(t("settings.my_advisory.paste_token.title"), "settings-section-title");
        Label tokenHint = new Label(t("settings.my_advisory.paste_token.hint"));
        tokenHint.setWrapText(true);
        tokenHint.getStyleClass().add("settings-hint");
        TextField tokenField = new TextField();
        tokenField.setPromptText(t("settings.my_advisory.paste_token.prompt"));
        tokenField.setPrefColumnCount(40);
        Button acceptTokenBtn = new Button(t("settings.my_advisory.paste_token.accept"));
        acceptTokenBtn.setGraphic(icon("fas-link"));
        acceptTokenBtn.getStyleClass().add("button-primary");
        HBox tokenRow = new HBox(8, tokenField, acceptTokenBtn);
        tokenRow.setAlignment(Pos.CENTER_LEFT);
        VBox tokenBlock = new VBox(8, tokenTitle, tokenHint, tokenRow);
        tokenBlock.setPadding(new Insets(12, 0, 0, 0));

        Button unlinkBtn = new Button(t("settings.my_advisory.action.unlink"));
        unlinkBtn.setGraphic(icon("fas-unlink"));
        unlinkBtn.getStyleClass().add("button-danger-outline");
        unlinkBtn.setDisable(true);

        Runnable reload = () -> {
            infoSlot.getChildren().clear();
            unlinkBtn.setDisable(true);
            Task<com.benjagest.ui.service.AdvisoryInvitationApiClient.LinkedAdvisory> task = new Task<>() {
                @Override
                protected com.benjagest.ui.service.AdvisoryInvitationApiClient.LinkedAdvisory
                        call() throws Exception {
                    return invitationsApi.getLinkedAdvisory();
                }
            };
            task.setOnSucceeded(e -> {
                var link = task.getValue();
                if (link == null) {
                    Label empty = new Label(t("settings.my_advisory.empty"));
                    empty.setWrapText(true);
                    empty.getStyleClass().add("settings-hint");
                    infoSlot.getChildren().add(empty);
                    unlinkBtn.setDisable(true);
                    return;
                }
                GridPane g = new GridPane();
                g.setHgap(12); g.setVgap(6);
                int r = 0;
                g.add(new Label(t("settings.my_advisory.field.legal_name")), 0, r);
                g.add(new Label(link.legalName() == null ? "—" : link.legalName()), 1, r++);
                if (link.tradeName() != null && !link.tradeName().isBlank()) {
                    g.add(new Label(t("settings.my_advisory.field.trade_name")), 0, r);
                    g.add(new Label(link.tradeName()), 1, r++);
                }
                g.add(new Label(t("settings.my_advisory.field.nif")), 0, r);
                g.add(new Label(link.taxIdentifier() == null ? "—" : link.taxIdentifier()), 1, r++);
                g.add(new Label(t("settings.my_advisory.field.email")), 0, r);
                g.add(new Label(link.email() == null ? "—" : link.email()), 1, r++);
                infoSlot.getChildren().add(g);
                unlinkBtn.setDisable(false);
            });
            task.setOnFailed(e -> showError(t("settings.my_advisory.fail.load.title"),
                    t("settings.my_advisory.fail.load.body")));
            start(task, "my-advisory-load");
        };

        unlinkBtn.setOnAction(ev -> {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                    t("settings.my_advisory.confirm.unlink.body"),
                    ButtonType.OK, ButtonType.CANCEL);
            confirm.setHeaderText(t("settings.my_advisory.confirm.unlink.title"));
            confirm.showAndWait().filter(b -> b == ButtonType.OK).ifPresent(b -> {
                Task<Void> task = new Task<>() {
                    @Override
                    protected Void call() throws Exception {
                        invitationsApi.unlink();
                        return null;
                    }
                };
                task.setOnSucceeded(e -> {
                    // Refresco local inmediato: la pestaña "Mi asesoría"
                    // tiene que mostrar YA que el vínculo desapareció,
                    // sin esperar al tick de 5s.
                    reload.run();
                    pollPendingInvitations();
                    // COMM-LINK 2026-06-11: el módulo Comunicación
                    // desaparece del sidebar al perder el vínculo.
                    refreshActiveModulesAndRender();
                });
                task.setOnFailed(e -> showError(t("settings.my_advisory.fail.unlink.title"),
                        t("settings.my_advisory.fail.unlink.body")));
                start(task, "my-advisory-unlink");
            });
        });

        acceptTokenBtn.setOnAction(ev -> {
            String token = tokenField.getText();
            if (token == null || token.isBlank()) {
                showError(t("settings.my_advisory.paste_token.fail.empty.title"),
                        t("settings.my_advisory.paste_token.fail.empty.body"));
                return;
            }
            Task<com.benjagest.ui.model.AdvisoryInvitationEntry> task = new Task<>() {
                @Override
                protected com.benjagest.ui.model.AdvisoryInvitationEntry call() throws Exception {
                    return invitationsApi.accept(token.trim());
                }
            };
            task.setOnSucceeded(e -> {
                showInfo(t("advisory.invitation.accept.ok.title"),
                        t("advisory.invitation.accept.ok.body"));
                tokenField.clear();
                reload.run();
                pollPendingInvitations();
            });
            task.setOnFailed(e -> showError(t("advisory.invitation.accept.fail.title"),
                    t("advisory.invitation.accept.fail.body")));
            start(task, "advisory-invitation-accept-by-token");
        });

        HBox actions = new HBox(8, unlinkBtn);
        VBox header = new VBox(8, sectionTitle, hint);
        VBox body = new VBox(12, infoSlot, new Separator(), tokenBlock);

        reload.run();
        // 2026-06-11 — los sub-tabs Mensajes y Documentos se han movido
        // al nuevo módulo "Comunicación" del sidebar (showCommModule).
        // "Mi asesoría" de Configuración mantiene solo el panel de
        // Vínculo (token de emparejado + datos asesoría + desvincular).
        return tabLayout(header, body, actions);
    }

}