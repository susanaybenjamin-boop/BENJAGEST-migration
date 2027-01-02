package com.benjagest.backend.purchases.pdfimport;

import com.benjagest.backend.auth.CurrentUserService;
import com.benjagest.backend.auth.RequiresRole;
import com.benjagest.backend.modules.RequiresModule;
import com.benjagest.backend.tenant.TenantContext;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/**
 * Servicio de plantillas de extracción por proveedor.
 *
 * {@code rules} es un JSON por proveedor con dos tipos de datos:
 *   - Valores fijos: "supplierName", "vatPercent", "emitterNif", "concept".
 *   - APR (2027-01-02), reglas de {@link FieldRules} para lo que cambia en cada
 *     factura: "numberRule", "dateRule", "baseRule", "vatAmountRule",
 *     "totalRule", y "vatPercentFromAmounts" (calcular el % con la cuota).
 *
 * Qué plantilla toca ({@link #resolve}): la del NIF que DETECTA el lector. Si el
 * lector detecta un NIF equivocado o ninguno, "detectedAs" apunta desde el
 * proveedor bueno a lo detectado, y solo vale si su NIF está impreso en el
 * documento: así la corrección no salpica a otro proveedor.
 *
 * Aprendizaje ({@link #learn}): al guardar el gasto se compara lo que enseñó el
 * lector con lo que guardó el usuario. El aprendido es por empresa y proveedor.
 */
@Service
public class SupplierTemplateService {

    private final JdbcTemplate jdbcTemplate;
    private final TenantContext tenantContext;
    private final CurrentUserService currentUserService;

    public SupplierTemplateService(JdbcTemplate jdbcTemplate,
                                     TenantContext tenantContext,
                                     CurrentUserService currentUserService) {
        this.jdbcTemplate = jdbcTemplate;
        this.tenantContext = tenantContext;
        this.currentUserService = currentUserService;
    }

    public List<TemplateView> list() {
        return jdbcTemplate.query("""
                SELECT id, supplier_nif, supplier_name, rules, uses_count,
                       last_used_at, created_at, updated_at
                  FROM supplier_extraction_templates
                 WHERE company_id = ?
                 ORDER BY uses_count DESC, supplier_name
                """, this::mapView, tenantContext.getCurrentCompanyId());
    }

    public TemplateView findByNif(String nif) {
        if (!StringUtils.hasText(nif)) return null;
        return jdbcTemplate.query("""
                SELECT id, supplier_nif, supplier_name, rules, uses_count,
                       last_used_at, created_at, updated_at
                  FROM supplier_extraction_templates
                 WHERE company_id = ? AND supplier_nif = ?
                """, this::mapView,
                tenantContext.getCurrentCompanyId(), nif.toUpperCase())
                .stream().findFirst().orElse(null);
    }

    @Transactional
    public TemplateView saveOrUpdate(SaveRequest req) {
        if (!StringUtils.hasText(req.supplierNif())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "supplierNif requerido");
        }
        String nif = req.supplierNif().toUpperCase();
        String userId;
        try { userId = currentUserService.require().userId(); }
        catch (Exception ex) { userId = null; }

        TemplateView existing = findByNif(nif);
        // Lo nuevo se suma a lo ya aprendido: antes lo sustituía y lo borraba.
        Map<String, Object> merged = parseRules(existing == null ? null : existing.rules());
        merged.putAll(parseRules(req.rulesJson()));
        String rules = writeRules(merged);
        if (existing != null) {
            jdbcTemplate.update("""
                    UPDATE supplier_extraction_templates
                       SET supplier_name = ?, rules = ?, last_used_at = CURRENT_TIMESTAMP
                     WHERE id = ? AND company_id = ?
                    """, req.supplierName(), rules,
                    existing.id(), tenantContext.getCurrentCompanyId());
            return findByNif(nif);
        }
        String id = UUID.randomUUID().toString();
        jdbcTemplate.update("""
                INSERT INTO supplier_extraction_templates (
                    id, company_id, supplier_nif, supplier_name, rules,
                    uses_count, created_by_user_id
                ) VALUES (?, ?, ?, ?, ?, 0, ?)
                """,
                id, tenantContext.getCurrentCompanyId(),
                nif, req.supplierName(), rules, userId);
        return findByNif(nif);
    }

    @Transactional
    public void delete(String id) {
        int n = jdbcTemplate.update("""
                DELETE FROM supplier_extraction_templates
                 WHERE id = ? AND company_id = ?
                """, id, tenantContext.getCurrentCompanyId());
        if (n == 0) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Plantilla no encontrada");
    }

    // ------------------------------------------------------------------
    //  Aplicar lo aprendido
    // ------------------------------------------------------------------

    /** Resultado del lector con lo aprendido de ese proveedor ya aplicado. */
    public InvoiceFieldsExtractor.ExtractionResult applyLearned(PdfInvoiceReader.ReadInvoice read) {
        Applied applied = resolve(read);
        if (applied == null) return read.result();
        // Contador de usos: no bloquea la importación si falla.
        try {
            jdbcTemplate.update("""
                    UPDATE supplier_extraction_templates
                       SET uses_count = uses_count + 1, last_used_at = CURRENT_TIMESTAMP
                     WHERE id = ? AND company_id = ?
                    """, applied.template().id(), tenantContext.getCurrentCompanyId());
        } catch (Exception ignored) { /* no bloquear si falla */ }
        return compute(read, applied);
    }

    /** Plantilla que corresponde a la factura y NIF que hay que enseñar. */
    private record Applied(TemplateView template, String emitterNif) {}

    private Applied resolve(PdfInvoiceReader.ReadInvoice read) {
        String detected = FieldRules.compactNif(read.result().emitterNif());
        List<TemplateView> aliases = new ArrayList<>();
        for (TemplateView t : list()) {
            if (detectedAs(parseRules(t.rules())).contains(detected)
                    && FieldRules.containsNif(read.layout(), t.supplierNif())) aliases.add(t);
        }
        // Con dos candidatos no se adivina.
        if (aliases.size() == 1) {
            return new Applied(aliases.get(0), aliases.get(0).supplierNif());
        }
        TemplateView own = findByNif(read.result().emitterNif());
        if (own == null) return null;
        // Corrección de NIF guardada con el botón: el detectado es "equivocado
        // pero consistente" (p. ej. el LU de Amazon en vez del W español).
        String corrected = text(parseRules(own.rules()), "emitterNif");
        return new Applied(own, corrected != null ? corrected : read.result().emitterNif());
    }

    private InvoiceFieldsExtractor.ExtractionResult compute(PdfInvoiceReader.ReadInvoice read,
                                                            Applied applied) {
        InvoiceFieldsExtractor.ExtractionResult base = read.result();
        LayoutDocument doc = read.layout();
        Map<String, Object> rules = parseRules(applied.template().rules());

        String number = base.invoiceNumber();
        if (find(doc, FieldRules.Field.NUMBER, rules) instanceof String n
                && !FieldRules.compactNif(n).equals(FieldRules.compactNif(applied.emitterNif()))) {
            number = n;
        }
        LocalDate date = find(doc, FieldRules.Field.DATE, rules) instanceof LocalDate d
                ? d : base.invoiceDate();

        // Importes: lo aprendido solo manda si las cuentas cuadran. Si no, se
        // queda lo que leyó el lector y como mucho se rellena lo que faltaba.
        BigDecimal net = learnedAmount(doc, FieldRules.Field.BASE, rules, base.baseAmount());
        BigDecimal vat = learnedAmount(doc, FieldRules.Field.VAT, rules, base.vatAmount());
        BigDecimal total = learnedAmount(doc, FieldRules.Field.TOTAL, rules, base.totalAmount());
        if (!coherent(net, vat, total)) {
            net = base.baseAmount() != null ? base.baseAmount() : net;
            vat = base.vatAmount() != null ? base.vatAmount() : vat;
            total = base.totalAmount() != null ? base.totalAmount() : total;
        }
        boolean amountsChanged = !sameAmount(net, base.baseAmount())
                || !sameAmount(vat, base.vatAmount())
                || !sameAmount(total, base.totalAmount());
        BigDecimal pct = base.vatPercent();
        if ((amountsChanged || Boolean.TRUE.equals(rules.get("vatPercentFromAmounts")))
                && coherent(net, vat, total) && net.signum() != 0) {
            pct = percentOf(net, vat);
        }
        if (text(rules, "vatPercent") != null) pct = toBigDecimal(text(rules, "vatPercent"));

        String name = text(rules, "supplierName");
        // PDF-EXTRACT-2: concepto fijo por proveedor ("Asesoría fiscal
        // mensual") si la plantilla lo define; si no, el extraído del PDF.
        String concept = text(rules, "concept");
        return new InvoiceFieldsExtractor.ExtractionResult(
                base.allDetectedNifs(),
                applied.emitterNif(),
                name != null ? name : base.supplierName(),
                number, date, net, pct, vat, total,
                base.documentSha256(),
                amountsChanged && coherent(net, vat, total)
                        ? InvoiceFieldsExtractor.Confidence.HIGH : base.confidence(),
                base.rawTextHead(),
                base.receiverNif(),
                base.receiverName(),
                base.rectifying(),
                base.rectifiedInvoiceNumber(),
                concept != null ? concept : base.concept()
        );
    }

    private static Object find(LayoutDocument doc, FieldRules.Field field, Map<String, Object> rules) {
        Object stored = rules.get(RULE_KEYS.get(field));
        if (stored == null) return null;
        try {
            return FieldRules.find(doc, field, JSON.convertValue(stored, FieldRules.Rule.class));
        } catch (IllegalArgumentException ex) {
            return null;
        }
    }

    private static BigDecimal learnedAmount(LayoutDocument doc, FieldRules.Field field,
                                            Map<String, Object> rules, BigDecimal fallback) {
        return find(doc, field, rules) instanceof BigDecimal v ? v : fallback;
    }

    /** base + IVA = total, o descontando una retención habitual. */
    static boolean coherent(BigDecimal net, BigDecimal vat, BigDecimal total) {
        if (net == null || vat == null || total == null) return false;
        BigDecimal withheld = net.add(vat).subtract(total);
        for (String pct : new String[]{"0", "0.01", "0.02", "0.07", "0.15", "0.19", "0.24"}) {
            if (withheld.subtract(net.multiply(new BigDecimal(pct))).abs()
                    .compareTo(new BigDecimal("0.02")) <= 0) return true;
        }
        return false;
    }

    private static BigDecimal percentOf(BigDecimal net, BigDecimal vat) {
        return vat.multiply(BigDecimal.valueOf(100)).divide(net, 0, RoundingMode.HALF_UP).abs();
    }

    private static boolean sameAmount(BigDecimal a, BigDecimal b) {
        return a == null ? b == null : b != null && a.compareTo(b) == 0;
    }

    // ------------------------------------------------------------------
    //  Aprender de lo corregido
    // ------------------------------------------------------------------

    /**
     * Compara lo que enseñó el lector con lo que dejó el usuario y aprende la
     * diferencia. Con {@code fixed} (botón "Guardar plantilla") además se fijan
     * el nombre y el % de IVA, y el NIF aunque no esté impreso en el PDF.
     */
    @Transactional
    public LearnResult learn(PdfInvoiceReader.ReadInvoice read, Corrections c, String ownNif, boolean fixed) {
        List<String> learned = new ArrayList<>();
        List<String> notFound = new ArrayList<>();
        InvoiceFieldsExtractor.ExtractionResult raw = read.result();
        Applied applied = resolve(read);
        InvoiceFieldsExtractor.ExtractionResult shown = applied == null ? raw : compute(read, applied);

        String detected = FieldRules.compactNif(raw.emitterNif());
        String shownNif = FieldRules.compactNif(shown.emitterNif());
        String typedNif = FieldRules.compactNif(c.supplierNif());
        // Sin NIF del proveedor (o con el propio) no hay a quién apuntárselo.
        if (typedNif.isEmpty() || typedNif.equals(FieldRules.compactNif(ownNif))) {
            return new LearnResult(learned, notFound);
        }

        TemplateView target;
        String key;
        String alias = null;
        String fixedNif = null;
        if (typedNif.equals(shownNif)) {
            target = applied == null ? null : applied.template();
            key = target == null ? raw.emitterNif() : target.supplierNif();
        } else if (FieldRules.containsNif(read.layout(), typedNif)) {
            target = findByNif(typedNif);
            key = typedNif;
            alias = detected;
            learned.add("EMITTER_NIF");
        } else if (fixed) {
            key = detected.isEmpty() ? typedNif : raw.emitterNif();
            target = findByNif(key);
            if (!detected.isEmpty()) fixedNif = typedNif;
            learned.add("EMITTER_NIF");
        } else {
            // El NIF bueno no está en el PDF: la próxima factura no se podría
            // reconocer como suya, así que no hay nada fiable que guardar.
            notFound.add("EMITTER_NIF");
            return new LearnResult(learned, notFound);
        }

        Map<String, Object> rules = parseRules(target == null ? null : target.rules());
        String before = writeRules(rules);
        if (alias != null) {
            Set<String> all = new LinkedHashSet<>(detectedAs(rules));
            all.add(alias);
            rules.put("detectedAs", new ArrayList<>(all));
        }
        if (fixedNif != null) rules.put("emitterNif", fixedNif);

        if (StringUtils.hasText(c.supplierName())) {
            boolean corrected = !c.supplierName().trim().equals(shown.supplierName());
            if (corrected) learned.add("SUPPLIER_NAME");
            if (corrected || fixed) rules.put("supplierName", c.supplierName().trim());
        }
        if (StringUtils.hasText(c.invoiceNumber())
                && !FieldRules.squash(c.invoiceNumber()).equals(FieldRules.squash(shown.invoiceNumber()))) {
            learnRule(read, FieldRules.Field.NUMBER, c.invoiceNumber().trim(), rules, learned, notFound);
        }
        if (c.invoiceDate() != null && !c.invoiceDate().equals(shown.invoiceDate())) {
            learnRule(read, FieldRules.Field.DATE, c.invoiceDate(), rules, learned, notFound);
        }
        if (c.baseAmount() != null && !sameAmount(c.baseAmount(), shown.baseAmount())) {
            learnRule(read, FieldRules.Field.BASE, c.baseAmount(), rules, learned, notFound);
        }
        if (c.vatAmount() != null && !sameAmount(c.vatAmount(), shown.vatAmount())) {
            learnRule(read, FieldRules.Field.VAT, c.vatAmount(), rules, learned, notFound);
        }
        if (c.totalAmount() != null && !sameAmount(c.totalAmount(), shown.totalAmount())) {
            learnRule(read, FieldRules.Field.TOTAL, c.totalAmount(), rules, learned, notFound);
        }
        if (c.vatPercent() != null) {
            boolean corrected = !sameAmount(c.vatPercent(), shown.vatPercent());
            if (fixed) {
                rules.put("vatPercent", c.vatPercent().stripTrailingZeros().toPlainString());
                if (corrected) learned.add("VAT_PERCENT");
            } else if (corrected) {
                // Un proveedor puede facturar a varios tipos: el % no se fija,
                // se calcula con la cuota. Un % fijado que ya no vale se retira.
                rules.remove("vatPercent");
                if (coherent(c.baseAmount(), c.vatAmount(), c.totalAmount())
                        && c.baseAmount().signum() != 0
                        && sameAmount(percentOf(c.baseAmount(), c.vatAmount()), c.vatPercent())) {
                    rules.put("vatPercentFromAmounts", true);
                    learned.add("VAT_PERCENT");
                } else {
                    notFound.add("VAT_PERCENT");
                }
            }
        }

        if (!writeRules(rules).equals(before)) {
            String name = StringUtils.hasText(c.supplierName()) ? c.supplierName().trim()
                    : target == null ? null : target.supplierName();
            saveOrUpdateRules(key, name, rules, target);
        }
        return new LearnResult(learned, notFound);
    }

    private static void learnRule(PdfInvoiceReader.ReadInvoice read, FieldRules.Field field, Object value,
                                  Map<String, Object> rules, List<String> learned, List<String> notFound) {
        FieldRules.Rule rule = FieldRules.learn(read.layout(), field, value);
        if (rule == null) {
            notFound.add(FIELD_CODES.get(field));
            return;
        }
        rules.put(RULE_KEYS.get(field), rule);
        learned.add(FIELD_CODES.get(field));
    }

    private void saveOrUpdateRules(String nif, String name, Map<String, Object> rules, TemplateView target) {
        if (target == null) {
            saveOrUpdate(new SaveRequest(nif, name, writeRules(rules)));
            return;
        }
        jdbcTemplate.update("""
                UPDATE supplier_extraction_templates
                   SET supplier_name = ?, rules = ?
                 WHERE id = ? AND company_id = ?
                """, name, writeRules(rules), target.id(), tenantContext.getCurrentCompanyId());
    }

    private static final Map<FieldRules.Field, String> RULE_KEYS = Map.of(
            FieldRules.Field.NUMBER, "numberRule", FieldRules.Field.DATE, "dateRule",
            FieldRules.Field.BASE, "baseRule", FieldRules.Field.VAT, "vatAmountRule",
            FieldRules.Field.TOTAL, "totalRule");

    /** Códigos que la UI traduce con {@code purchases.import.learn.field.*}. */
    private static final Map<FieldRules.Field, String> FIELD_CODES = Map.of(
            FieldRules.Field.NUMBER, "INVOICE_NUMBER", FieldRules.Field.DATE, "INVOICE_DATE",
            FieldRules.Field.BASE, "BASE", FieldRules.Field.VAT, "VAT_AMOUNT",
            FieldRules.Field.TOTAL, "TOTAL");

    // ------------------------------------------------------------------
    //  JSON de reglas
    // ------------------------------------------------------------------

    private static final ObjectMapper JSON = new ObjectMapper();

    private static Map<String, Object> parseRules(String json) {
        if (json == null || json.isBlank()) return new LinkedHashMap<>();
        try {
            Map<String, Object> m = JSON.readValue(json, new TypeReference<LinkedHashMap<String, Object>>() {});
            return m == null ? new LinkedHashMap<>() : m;
        } catch (JsonProcessingException ex) {
            return new LinkedHashMap<>();
        }
    }

    private static String writeRules(Map<String, Object> rules) {
        try {
            return JSON.writeValueAsString(rules);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException(ex);
        }
    }

    private static String text(Map<String, Object> rules, String key) {
        Object v = rules.get(key);
        return v == null || v.toString().isBlank() ? null : v.toString();
    }

    /** NIF que el lector detecta en las facturas de este proveedor ("" = ninguno). */
    private static List<String> detectedAs(Map<String, Object> rules) {
        return rules.get("detectedAs") instanceof List<?> l
                ? l.stream().map(String::valueOf).toList() : List.of();
    }

    private BigDecimal toBigDecimal(String s) {
        try { return new BigDecimal(s.replace(",", ".").trim()); }
        catch (Exception ex) { return null; }
    }

    private TemplateView mapView(ResultSet rs, int rowNum) throws SQLException {
        Timestamp lu = rs.getTimestamp("last_used_at");
        Timestamp ca = rs.getTimestamp("created_at");
        Timestamp ua = rs.getTimestamp("updated_at");
        return new TemplateView(
                rs.getString("id"),
                rs.getString("supplier_nif"),
                rs.getString("supplier_name"),
                rs.getString("rules"),
                rs.getInt("uses_count"),
                lu == null ? null : lu.toInstant(),
                ca == null ? null : ca.toInstant(),
                ua == null ? null : ua.toInstant()
        );
    }

    public record TemplateView(
            String id, String supplierNif, String supplierName, String rules,
            int usesCount, Instant lastUsedAt, Instant createdAt, Instant updatedAt
    ) {}

    public record SaveRequest(
            String supplierNif, String supplierName, String rulesJson
    ) {}

    /** Lo que dejó el usuario en el formulario al guardar. */
    public record Corrections(
            String supplierNif, String supplierName, String invoiceNumber, LocalDate invoiceDate,
            BigDecimal baseAmount, BigDecimal vatPercent, BigDecimal vatAmount, BigDecimal totalAmount
    ) {}

    /** Campos corregidos que se han aprendido y los que no están en el PDF. */
    public record LearnResult(List<String> learned, List<String> notFound) {}

    @RestController
    @RequestMapping("/api/purchases/extraction-templates")
    @RequiresModule("purchases")
    @RequiresRole({"OWNER", "ADMIN", "ACCOUNTANT", "EMPLOYEE"})
    public static class TemplateController {
        private final SupplierTemplateService service;
        private final PdfInvoiceReader reader;

        public TemplateController(SupplierTemplateService service, PdfInvoiceReader reader) {
            this.service = service;
            this.reader = reader;
        }

        @GetMapping
        public List<TemplateView> list() { return service.list(); }

        @PostMapping
        public TemplateView save(@RequestBody SaveRequest req) { return service.saveOrUpdate(req); }

        /** APR — aprende de lo que el usuario ha corregido en una factura importada. */
        @PostMapping("/learn")
        public LearnResult learn(
                @RequestParam("file") MultipartFile file,
                @RequestParam(name = "invoiceIndex", defaultValue = "0") int invoiceIndex,
                @RequestParam(name = "fixed", defaultValue = "false") boolean fixed,
                @RequestParam(name = "supplierNif", required = false) String supplierNif,
                @RequestParam(name = "supplierName", required = false) String supplierName,
                @RequestParam(name = "invoiceNumber", required = false) String invoiceNumber,
                @RequestParam(name = "invoiceDate", required = false)
                @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate invoiceDate,
                @RequestParam(name = "baseAmount", required = false) BigDecimal baseAmount,
                @RequestParam(name = "vatPercent", required = false) BigDecimal vatPercent,
                @RequestParam(name = "vatAmount", required = false) BigDecimal vatAmount,
                @RequestParam(name = "totalAmount", required = false) BigDecimal totalAmount) {
            List<PdfInvoiceReader.ReadInvoice> read;
            try {
                read = reader.readAgain(file.getBytes());
            } catch (IOException ex) {
                throw new ResponseStatusException(HttpStatus.UNPROCESSABLE_ENTITY,
                        "No se pudo leer el PDF: " + ex.getMessage());
            }
            if (invoiceIndex < 0 || invoiceIndex >= read.size()) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Factura no encontrada en el PDF");
            }
            InvoiceFieldsExtractor.OwnParty own = reader.ownParty();
            return service.learn(read.get(invoiceIndex),
                    new Corrections(supplierNif, supplierName, invoiceNumber, invoiceDate,
                            baseAmount, vatPercent, vatAmount, totalAmount),
                    own == null ? null : own.nif(), fixed);
        }

        @DeleteMapping("/{id}")
        @ResponseStatus(HttpStatus.NO_CONTENT)
        public void delete(@PathVariable("id") String id) { service.delete(id); }
    }
}
