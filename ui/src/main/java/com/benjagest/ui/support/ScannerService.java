package com.benjagest.ui.support;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/**
 * SCAN-1 — escanear una factura desde el programa con el escáner que tenga
 * Windows (WIA: Brother, Epson, HP... cualquiera con driver de Windows).
 *
 * <p>Java no habla WIA directamente, así que se lanza un PowerShell corto
 * que usa el objeto COM {@code WIA.CommonDialog}: Windows enseña su propia
 * ventana para elegir escáner (si hay más de uno) y la del driver con sus
 * opciones (color, resolución, vista previa). Cada llamada escanea UNA
 * página; las páginas se juntan luego en un PDF con {@link #imagesToPdf}.
 *
 * <p>No toca la red ni el backend: solo el escáner local y una carpeta.
 */
public final class ScannerService {

    private ScannerService() {}

    /** Resultado de escanear una página. */
    public record ScanResult(Status status, Path image, String detail, String deviceId) {
        public ScanResult(Status status, Path image, String detail) { this(status, image, detail, null); }
    }

    public enum Status { OK, CANCELLED, NO_SCANNER, ERROR }

    /** Script PowerShell que habla con WIA (en resources, junto a la clase). */
    private static final String SCRIPT_RESOURCE = "/com/benjagest/ui/scan/wia-scan.ps1";

    /**
     * Escanea una página. Bloquea hasta que el usuario termina o cancela en
     * la ventana del escáner: llamar SIEMPRE fuera del hilo de JavaFX.
     */
    public static ScanResult scanPage(Path workDir) {
        return scanPage(workDir, null);
    }

    /**
     * Igual, pero con el escáner ya elegido en la página anterior
     * ({@code deviceId}): no vuelve a preguntar cuál usar.
     */
    public static ScanResult scanPage(Path workDir, String deviceId) {
        Path script = null;
        try {
            Files.createDirectories(workDir);
            script = Files.createTempFile("benjagest-scan-", ".ps1");
            try (InputStream res = ScannerService.class.getResourceAsStream(SCRIPT_RESOURCE)) {
                if (res == null) return new ScanResult(Status.ERROR, null, "falta " + SCRIPT_RESOURCE);
                Files.write(script, res.readAllBytes());
            }
            Path outBase = workDir.resolve("pagina-" + System.nanoTime());
            Process p = new ProcessBuilder("powershell.exe", "-NoProfile", "-STA",
                    "-WindowStyle", "Hidden", "-ExecutionPolicy", "Bypass", "-File", script.toString(), outBase.toString(),
                    deviceId == null ? "" : deviceId)
                    .redirectErrorStream(true)
                    .start();
            String out;
            try (InputStream in = p.getInputStream()) {
                out = new String(in.readAllBytes(), StandardCharsets.UTF_8).trim();
            }
            if (!p.waitFor(30, TimeUnit.MINUTES)) {
                p.destroyForcibly();
                return new ScanResult(Status.ERROR, null, "timeout");
            }
            String last = out.isEmpty() ? "" : out.lines().reduce((a, b) -> b).orElse("");
            if (last.startsWith("OK|")) {
                String[] parts = last.substring(3).split("\\|", 2);
                Path img = Path.of(parts[0].trim());
                String dev = parts.length > 1 ? parts[1].trim() : null;
                return Files.isRegularFile(img)
                        ? new ScanResult(Status.OK, img, null, dev)
                        : new ScanResult(Status.ERROR, null, "no se guardó la imagen");
            }
            if (last.startsWith("NO_SCANNER")) return new ScanResult(Status.NO_SCANNER, null, null);
            if (last.startsWith("CANCELLED")) return new ScanResult(Status.CANCELLED, null, null);
            String detail = last.startsWith("ERROR|") ? last.substring(6) : out;
            return new ScanResult(Status.ERROR, null, detail);
        } catch (IOException | RuntimeException ex) {
            return new ScanResult(Status.ERROR, null, ex.getMessage());
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return new ScanResult(Status.ERROR, null, "interrumpido");
        } finally {
            if (script != null) {
                try { Files.deleteIfExists(script); } catch (IOException ignored) { /* temporal */ }
            }
        }
    }

    /**
     * SCAN-2 — gira la imagen escaneada {@code degrees} (90, 180 o 270, en el
     * sentido de las agujas del reloj) y la reescribe en el mismo archivo.
     */
    public static void rotateImage(Path imgPath, int degrees) throws IOException {
        int d = ((degrees % 360) + 360) % 360;
        if (d == 0) return;
        BufferedImage src = javax.imageio.ImageIO.read(imgPath.toFile());
        if (src == null) throw new IOException("Imagen ilegible: " + imgPath.getFileName());
        int w = src.getWidth(), h = src.getHeight();
        boolean swap = d == 90 || d == 270;
        int type = src.getType() == BufferedImage.TYPE_BYTE_GRAY
                ? BufferedImage.TYPE_BYTE_GRAY : BufferedImage.TYPE_INT_RGB;
        BufferedImage dst = new BufferedImage(swap ? h : w, swap ? w : h, type);
        java.awt.Graphics2D g = dst.createGraphics();
        try {
            java.awt.geom.AffineTransform at = new java.awt.geom.AffineTransform();
            switch (d) {
                case 90 -> { at.translate(h, 0); at.rotate(Math.PI / 2); }
                case 180 -> { at.translate(w, h); at.rotate(Math.PI); }
                default -> { at.translate(0, w); at.rotate(-Math.PI / 2); }
            }
            g.drawImage(src, at, null);
        } finally {
            g.dispose();
        }
        String name = imgPath.getFileName().toString().toLowerCase();
        String fmt = name.endsWith(".png") ? "png" : name.endsWith(".bmp") ? "bmp" : "jpg";
        if (!javax.imageio.ImageIO.write(dst, fmt, imgPath.toFile())) {
            throw new IOException("No se pudo guardar la imagen girada (" + fmt + ")");
        }
    }

    /**
     * Junta las páginas escaneadas en un PDF, una imagen por página A4
     * ajustada sin deformar. Guarda las páginas como JPEG para que el PDF
     * no pese varios MB por hoja.
     */
    public static Path imagesToPdf(List<Path> images, Path pdfOut) throws IOException {
        Files.createDirectories(pdfOut.getParent());
        try (PDDocument doc = new PDDocument()) {
            for (Path imgPath : images) {
                BufferedImage img = javax.imageio.ImageIO.read(imgPath.toFile());
                if (img == null) throw new IOException("Imagen ilegible: " + imgPath.getFileName());
                PDRectangle a4 = PDRectangle.A4;
                boolean landscape = img.getWidth() > img.getHeight();
                PDRectangle box = landscape ? new PDRectangle(a4.getHeight(), a4.getWidth()) : a4;
                PDPage page = new PDPage(box);
                doc.addPage(page);
                PDImageXObject x = JPEGFactory.createFromImage(doc, img, 0.85f);
                float scale = Math.min(box.getWidth() / img.getWidth(), box.getHeight() / img.getHeight());
                float w = img.getWidth() * scale;
                float h = img.getHeight() * scale;
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.drawImage(x, (box.getWidth() - w) / 2f, box.getHeight() - h, w, h);
                }
            }
            doc.save(pdfOut.toFile());
        }
        return pdfOut;
    }

    /**
     * Carpeta donde se guardan los PDF escaneados para no perderlos:
     * Documentos\BENJAGEST\Escaneos (o la carpeta personal si no hay Documentos).
     */
    public static Path scansFolder() {
        Path home = Path.of(System.getProperty("user.home"));
        Path docs = home.resolve("Documents");
        Path base = Files.isDirectory(docs) ? docs : home;
        return base.resolve("BENJAGEST").resolve("Escaneos");
    }

    /** Nombre del PDF final: escaneo-2026-12-19_13-45-10.pdf */
    public static Path newScanPdfPath() {
        String ts = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss"));
        return scansFolder().resolve("escaneo-" + ts + ".pdf");
    }
}
