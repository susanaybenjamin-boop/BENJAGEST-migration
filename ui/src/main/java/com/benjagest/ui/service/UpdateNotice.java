package com.benjagest.ui.service;

import static com.benjagest.ui.i18n.I18n.t;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * UPD-AVISO (2027-01-02, pedido de Benjamin) — Aviso en pantalla desde que la
 * app se cierra para actualizarse hasta que vuelve a abrirse. Sin él, durante
 * ese rato no se veía nada y parecía que ya había terminado.
 *
 * <p>Es un proceso APARTE del que reabre la app
 * ({@link UpdateService#spawnRelauncher}) a propósito: si el aviso no pudiera
 * mostrarse, la actualización y la reapertura no se enteran. La ventana está en
 * {@code update/update-notice.ps1}; no puede ser JavaFX porque una app viva
 * bloquea los jar que el instalador tiene que reemplazar.
 */
public final class UpdateNotice {

    private static final String RES = "/com/benjagest/ui/";

    /** Lo que la app espera, como mucho, a que el aviso esté en pantalla. */
    private static final int READY_SECONDS = 6;

    private UpdateNotice() {
    }

    /**
     * Lanza el aviso y espera a que se vea. NO llamar desde el hilo de JavaFX.
     *
     * @param workingDir carpeta FUERA de la instalación (ver UPD-3b en UpdateService).
     * @return true si el aviso confirmó que está en pantalla.
     */
    public static boolean show(String version, Path marker, Path workingDir)
            throws IOException, InterruptedException {
        return show(version, marker, workingDir, "BENJAGEST");
    }

    /** {@code appProcess}: el proceso cuya ventana da por terminado el aviso. */
    static boolean show(String version, Path marker, Path workingDir, String appProcess)
            throws IOException, InterruptedException {
        Path dir = Files.createDirectories(workingDir.resolve("benjagest-aviso"));
        Path script = extract("update/update-notice.ps1", dir.resolve("update-notice.ps1"));
        Path logo = extract("app-icon.png", dir.resolve("app-icon.png"));
        Path config = dir.resolve("update-notice.json");
        Files.writeString(config, config(version, marker, logo, appProcess), StandardCharsets.UTF_8);

        Process p = new ProcessBuilder("powershell", "-NoProfile", "-STA",
                "-WindowStyle", "Hidden", "-ExecutionPolicy", "Bypass",
                "-File", script.toString(), "-Config", config.toString())
                .directory(workingDir.toFile())
                .redirectError(ProcessBuilder.Redirect.DISCARD)
                .start();
        CompletableFuture<Boolean> ready = new CompletableFuture<>();
        Thread.ofVirtual().start(() -> {
            try {
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8));
                String line = r.readLine();
                while (line != null && !"READY".equals(line.trim())) line = r.readLine();
                ready.complete(line != null);
            } catch (IOException ex) {
                ready.complete(false);
            }
        });
        return ready.completeOnTimeout(false, READY_SECONDS, TimeUnit.SECONDS).join();
    }

    private static Path extract(String resource, Path target) throws IOException {
        try (InputStream in = UpdateNotice.class.getResourceAsStream(RES + resource)) {
            if (in == null) throw new IOException("Falta el recurso " + resource);
            Files.copy(in, target, StandardCopyOption.REPLACE_EXISTING);
        }
        return target;
    }

    private static String config(String version, Path marker, Path logo, String appProcess) {
        // <raiz>/updates/update-done.marker -> <raiz>/logs/update.log
        Path log = marker.getParent().getParent().resolve("logs").resolve("update.log");
        Map<String, String> texts = new LinkedHashMap<>();
        texts.put("title", t("update.notice.title").replace("{v}", version));
        texts.put("hint", t("update.notice.hint"));
        texts.put("count", t("update.notice.count"));
        texts.put("doneTitle", t("update.notice.done.title"));
        texts.put("doneText", t("update.notice.done.text"));
        texts.put("failTitle", t("update.notice.fail.title"));
        texts.put("failText", t("update.notice.fail.text"));
        texts.put("rebootTitle", t("update.notice.reboot.title"));
        texts.put("rebootText", t("update.notice.reboot.text"));
        texts.put("slowTitle", t("update.notice.slow.title"));
        texts.put("slowText", t("update.notice.slow.text"));
        texts.put("marker", marker.toString());
        texts.put("log", log.toString());
        texts.put("logo", logo.toString());
        texts.put("appProcess", appProcess);

        StringBuilder sb = new StringBuilder("{");
        texts.forEach((k, v) -> sb.append(json(k)).append(':').append(json(v)).append(','));
        sb.append("\"steps\":[")
                .append(json(t("update.notice.step.closing"))).append(',')
                .append(json(t("update.notice.step.stopping"))).append(',')
                .append(json(t("update.notice.step.installing"))).append(',')
                .append(json(t("update.notice.step.opening"))).append("],");
        sb.append("\"appPid\":").append(ProcessHandle.current().pid()).append(',');
        // Mensajes finales: 1 min. Abrir la app: 2 min (el Launcher espera hasta
        // 90 s al servicio). Techo: los mismos 20 min que el vigia que la reabre.
        sb.append("\"finalSeconds\":60,\"openSeconds\":120,\"maxSeconds\":1200}");
        return sb.toString();
    }

    private static String json(String s) {
        return '"' + s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + '"';
    }
}
