package com.benjagest.backend.purchases.pdfimport;

import com.benjagest.backend.auth.RequiresRole;
import com.benjagest.backend.modules.RequiresModule;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Endpoint de extraccion de campos desde un PDF de factura recibida
 * (C3). Devuelve los campos detectados sin persistir nada — el
 * frontend muestra al usuario un formulario rellenable con los
 * valores extraidos, que el usuario corrige y guarda en el modulo
 * de compras (cuando ese exista).
 *
 * Hoy NO persiste en `purchase_invoices` porque ese modulo no esta
 * implementado todavia. Cuando se cierre el slice de compras, esta
 * misma extraccion sera el primer paso del flujo "subir PDF" del
 * modulo.
 */
@RestController
@RequestMapping("/api/purchases/pdf-import")
@RequiresModule("purchases")
@RequiresRole({"OWNER", "ADMIN", "ACCOUNTANT", "EMPLOYEE"})
public class PdfImportController {

    private final PdfInvoiceReader reader;
    private final SupplierTemplateService templateService;

    public PdfImportController(PdfInvoiceReader reader, SupplierTemplateService templateService) {
        this.reader = reader;
        this.templateService = templateService;
    }

    /**
     * Acepta un PDF multipart, extrae texto + campos, devuelve resultado
     * para previsualizacion.
     *
     * Limites: tamano maximo del PDF lo controla
     * spring.servlet.multipart.max-file-size en application.properties
     * (default 1MB, se puede subir a 10MB si hay PDFs grandes).
     */
    @PostMapping
    public List<InvoiceFieldsExtractor.ExtractionResult> extract(@RequestParam("file") MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Archivo PDF requerido");
        }
        if (!"application/pdf".equalsIgnoreCase(file.getContentType())
                && (file.getOriginalFilename() == null
                        || !file.getOriginalFilename().toLowerCase().endsWith(".pdf"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "El archivo debe ser un PDF");
        }
        try {
            List<PdfInvoiceReader.ReadInvoice> read = reader.read(file.getBytes());
            if (read.isEmpty()) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "No se pudo extraer texto del PDF (imagen ilegible u OCR no disponible).");
            }
            List<InvoiceFieldsExtractor.ExtractionResult> out = new ArrayList<>();
            for (var invoice : read) out.add(templateService.applyLearned(invoice));
            return out;
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                    "No se pudo leer el PDF: " + e.getMessage());
        }
    }
}
