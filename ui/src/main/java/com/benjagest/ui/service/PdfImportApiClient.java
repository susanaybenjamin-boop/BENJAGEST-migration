package com.benjagest.ui.service;

import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Duration;
import java.util.UUID;

/**
 * Cliente HTTP para el endpoint de extraccion de PDF de compras (C3).
 *
 * El endpoint backend es multipart/form-data — usamos un envio
 * artesanal porque JDK HttpClient no incluye builder multipart, y
 * meter una dependencia (Apache HttpClient) para una sola llamada no
 * compensa.
 *
 * Envia el PDF entero por la red. Si el archivo es muy grande se
 * podria streamear, pero hoy las facturas tipicas son &lt;500 KB.
 */
public class PdfImportApiClient {

    private static final String DEFAULT_API_BASE_URL = "http://localhost:8080/api";
    private final HttpClient httpClient = HttpClient.newHttpClient();
    private final String baseUrl;

    public PdfImportApiClient() {
        this(System.getenv().getOrDefault("BENJAGEST_API_BASE_URL", DEFAULT_API_BASE_URL));
    }

    public PdfImportApiClient(String baseUrl) {
        this.baseUrl = baseUrl;
    }

    /**
     * Sube el PDF al backend y devuelve el JSON con los campos
     * extraidos. La UI parsea el JSON con regex.
     */
    public String uploadAndExtract(File pdfFile) throws IOException, InterruptedException {
        String boundary = "----benjagest-" + UUID.randomUUID();
        byte[] body = buildMultipartBody(pdfFile, boundary);

        // OCR-UPLOAD — una factura escaneada pasa por OCR (300 ppp, hasta 4
        // giros por pagina): 30 s se quedaban cortos. La UI muestra una
        // ventana de espera mientras tanto.
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(baseUrl + "/purchases/pdf-import"))
                .timeout(Duration.ofSeconds(180))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body));
        AuthSession.get().authorize(builder);
        HttpResponse<String> response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new IOException("HTTP " + response.statusCode() + ": " + response.body());
        }
        return response.body();
    }

    /** Campos corregidos que se han aprendido y los que no están en el PDF (códigos). */
    public record Learned(java.util.List<String> learned, java.util.List<String> notFound) {}

    /**
     * Envía el PDF y lo que ha quedado en el formulario para que el programa
     * aprenda lo corregido de ese proveedor. {@code fixed} = botón "Guardar
     * plantilla" (fija también nombre y % de IVA).
     */
    public Learned learn(byte[] pdf, int invoiceIndex, boolean fixed,
                         java.util.Map<String, String> fields) throws IOException, InterruptedException {
        String boundary = "----benjagest-" + UUID.randomUUID();
        java.util.Map<String, String> all = new java.util.LinkedHashMap<>(fields);
        all.put("invoiceIndex", String.valueOf(invoiceIndex));
        all.put("fixed", String.valueOf(fixed));
        java.io.ByteArrayOutputStream body = new java.io.ByteArrayOutputStream();
        for (var f : all.entrySet()) {
            body.writeBytes(("--" + boundary + "\r\n"
                    + "Content-Disposition: form-data; name=\"" + f.getKey() + "\"\r\n"
                    + "Content-Type: text/plain; charset=UTF-8\r\n\r\n"
                    + f.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"factura.pdf\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(pdf);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        HttpRequest.Builder builder = HttpRequest
                .newBuilder(URI.create(baseUrl + "/purchases/extraction-templates/learn"))
                .timeout(Duration.ofSeconds(180))
                .header("Content-Type", "multipart/form-data; boundary=" + boundary)
                .POST(HttpRequest.BodyPublishers.ofByteArray(body.toByteArray()));
        AuthSession.get().authorize(builder);
        HttpResponse<String> r = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
        if (r.statusCode() < 200 || r.statusCode() >= 300) {
            throw new IOException("HTTP " + r.statusCode() + ": " + r.body());
        }
        return new Learned(codes(r.body(), "learned"), codes(r.body(), "notFound"));
    }

    /** Lista de códigos de un JSON plano: "campo":["A","B"]. */
    private static java.util.List<String> codes(String json, String field) {
        var m = java.util.regex.Pattern.compile("\"" + field + "\"\\s*:\\s*\\[([^\\]]*)]").matcher(json);
        if (!m.find()) return java.util.List.of();
        return java.util.regex.Pattern.compile("\"([A-Z_]+)\"").matcher(m.group(1))
                .results().map(x -> x.group(1)).toList();
    }

    private byte[] buildMultipartBody(File file, String boundary) throws IOException {
        String prefix = "--" + boundary + "\r\n"
                + "Content-Disposition: form-data; name=\"file\"; filename=\"" + file.getName() + "\"\r\n"
                + "Content-Type: application/pdf\r\n\r\n";
        String suffix = "\r\n--" + boundary + "--\r\n";

        byte[] prefixBytes = prefix.getBytes(StandardCharsets.UTF_8);
        byte[] fileBytes = Files.readAllBytes(file.toPath());
        byte[] suffixBytes = suffix.getBytes(StandardCharsets.UTF_8);

        byte[] out = new byte[prefixBytes.length + fileBytes.length + suffixBytes.length];
        System.arraycopy(prefixBytes, 0, out, 0, prefixBytes.length);
        System.arraycopy(fileBytes, 0, out, prefixBytes.length, fileBytes.length);
        System.arraycopy(suffixBytes, 0, out, prefixBytes.length + fileBytes.length, suffixBytes.length);
        return out;
    }
}
