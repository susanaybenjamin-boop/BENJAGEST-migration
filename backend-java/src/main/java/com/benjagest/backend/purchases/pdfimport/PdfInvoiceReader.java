package com.benjagest.backend.purchases.pdfimport;

import com.benjagest.backend.tenant.TenantContext;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Lee las facturas de un PDF SIN aplicar lo aprendido: los campos del extractor
 * genérico y el trozo de documento de cada factura. Lo comparten la importación
 * y el aprendizaje, para que ambos vean exactamente lo mismo.
 */
@Service
public class PdfInvoiceReader {

    private static final Logger log = LoggerFactory.getLogger(PdfInvoiceReader.class);
    private static final int REMEMBERED = 20;

    private final PdfTextExtractor textExtractor;
    private final InvoiceFieldsExtractor fieldsExtractor;
    private final JdbcTemplate jdbcTemplate;
    private final TenantContext tenantContext;

    /**
     * Últimas lecturas (empresa + huella del PDF). Al guardar el gasto hay que
     * volver a mirar el documento; en un escaneado repetir el OCR son segundos.
     */
    private final Map<String, List<ReadInvoice>> recent = Collections.synchronizedMap(
            new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, List<ReadInvoice>> e) {
                    return size() > REMEMBERED;
                }
            });

    public record ReadInvoice(InvoiceFieldsExtractor.ExtractionResult result, LayoutDocument layout) {}

    public PdfInvoiceReader(PdfTextExtractor textExtractor, InvoiceFieldsExtractor fieldsExtractor,
                            JdbcTemplate jdbcTemplate, TenantContext tenantContext) {
        this.textExtractor = textExtractor;
        this.fieldsExtractor = fieldsExtractor;
        this.jdbcTemplate = jdbcTemplate;
        this.tenantContext = tenantContext;
    }

    /** Lee el PDF. Lista vacía si no se le puede sacar texto. */
    public List<ReadInvoice> read(byte[] bytes) throws IOException {
        // v2: extraemos preservando layout (X/Y por span). Las
        // facturas son tablas — sin posiciones se mezclan etiqueta
        // y valor de columnas distintas.
        LayoutDocument layout = textExtractor.extractLayout(bytes);
        // PDF-EXTRACT-1: extractLayout ya cae a OCR con escaneados y con
        // text-layer entrelazado. Si aun así no hay líneas, no hay nada
        // que leer (imagen ilegible o OCR no disponible).
        if (layout.pages().isEmpty() || layout.allLines().isEmpty()) return List.of();
        // Multi-factura: Amazon puede empaquetar varias facturas en
        // un único PDF (cada una con su "Página 1 de N"). El
        // extractor devuelve una lista; la UI procesa una por una.
        InvoiceFieldsExtractor.OwnParty own = ownParty();
        List<ReadInvoice> out = readLayout(layout, bytes, own);
        // OCR-UPLOAD — segunda opinión: si el PDF traía texto pero de él no
        // salen los datos clave (texto incrustado por un escáner, de mala
        // calidad), se pasa también por OCR y se queda el que más saque.
        // Solo con una factura por PDF: los multi-factura (Amazon) son
        // digitales y su texto nativo es siempre el bueno.
        if (!layout.fromOcr() && out.size() == 1 && keyFieldScore(out.get(0).result()) < 4) {
            LayoutDocument ocrLayout = textExtractor.extractLayoutViaOcr(bytes);
            if (ocrLayout != null && !ocrLayout.allLines().isEmpty()) {
                List<ReadInvoice> ocr = readLayout(ocrLayout, bytes, own);
                if (ocr.size() == 1
                        && keyFieldScore(ocr.get(0).result()) > keyFieldScore(out.get(0).result())) {
                    log.info("PDF-EXTRACT: texto del PDF pobre ({} datos clave), OCR mejor ({}) — se usa el OCR",
                            keyFieldScore(out.get(0).result()), keyFieldScore(ocr.get(0).result()));
                    out = ocr;
                }
            }
        }
        recent.put(key(bytes), out);
        return out;
    }

    /** Como {@link #read}, pero reutiliza la lectura si el PDF se acaba de importar. */
    public List<ReadInvoice> readAgain(byte[] bytes) throws IOException {
        List<ReadInvoice> known = recent.get(key(bytes));
        return known != null ? known : read(bytes);
    }

    private List<ReadInvoice> readLayout(LayoutDocument layout, byte[] bytes,
                                         InvoiceFieldsExtractor.OwnParty own) {
        List<ReadInvoice> out = new ArrayList<>();
        for (LayoutDocument one : fieldsExtractor.splitInvoices(layout)) {
            out.add(new ReadInvoice(fieldsExtractor.extractOne(one, bytes, own), one));
        }
        return out;
    }

    private String key(byte[] bytes) {
        try {
            return tenantContext.getCurrentCompanyId() + ":" + HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException(ex);
        }
    }

    /** Cuántos de los 6 datos clave de una factura se han extraído. */
    static int keyFieldScore(InvoiceFieldsExtractor.ExtractionResult r) {
        int n = 0;
        if (r.emitterNif() != null && !r.emitterNif().isBlank()) n++;
        if (r.invoiceNumber() != null && !r.invoiceNumber().isBlank()) n++;
        if (r.invoiceDate() != null) n++;
        if (r.baseAmount() != null) n++;
        if (r.vatAmount() != null) n++;
        if (r.totalAmount() != null) n++;
        return n;
    }

    /**
     * PDF-EXTRACT-1 — identidad (NIF + razón social) de la empresa activa,
     * para que el extractor no la confunda con el emisor de la factura.
     */
    InvoiceFieldsExtractor.OwnParty ownParty() {
        try {
            var rows = jdbcTemplate.queryForList("""
                    SELECT tax_identifier, legal_name FROM companies WHERE id = ?
                    """, tenantContext.getCurrentCompanyId());
            if (!rows.isEmpty()) {
                return new InvoiceFieldsExtractor.OwnParty(
                        (String) rows.get(0).get("tax_identifier"),
                        (String) rows.get(0).get("legal_name"));
            }
        } catch (Exception ignored) {
            // sin identidad propia el extractor funciona igual (sin exclusión)
        }
        return null;
    }
}
