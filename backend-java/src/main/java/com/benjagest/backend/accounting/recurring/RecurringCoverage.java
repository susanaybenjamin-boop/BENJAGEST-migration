package com.benjagest.backend.accounting.recurring;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.Normalizer;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * REC-YA-EXISTE (2027-01-01) — decide si una plantilla recurrente ya cubre a
 * un tercero + importe.
 *
 * <p>Antes se buscaba el importe como TEXTO dentro del JSON: la plantilla
 * guarda {@code 472.0} y la factura trae {@code 472.00}, así que cualquier
 * importe acabado en cero "no existía" y el aviso volvía a ofrecerlo. Aquí se
 * lee el JSON y se comparan números.
 */
final class RecurringCoverage {

    private static final ObjectMapper JSON = new ObjectMapper();

    private final String partyId;
    private final String nif;
    private final String name;
    private final Set<BigDecimal> amounts;

    private RecurringCoverage(String partyId, String nif, String name, Set<BigDecimal> amounts) {
        this.partyId = partyId;
        this.nif = nif;
        this.name = name;
        this.amounts = amounts;
    }

    /** Lee una plantilla; un JSON ilegible no cubre nada. */
    static RecurringCoverage of(String kind, String payloadJson) {
        JsonNode p;
        try {
            p = JSON.readTree(payloadJson == null ? "{}" : payloadJson);
        } catch (Exception ex) {
            p = JSON.createObjectNode();
        }
        boolean sales = "SALES_INVOICE".equals(kind);
        return new RecurringCoverage(
                p.path("customerId").asText("").trim(),
                normalize(p.path(sales ? "customerNif" : "supplierNif").asText("")),
                normalize(p.path(sales ? "customerLegalName" : "supplierName").asText("")),
                sales ? salesAmounts(p) : purchaseAmounts(p));
    }

    /**
     * El tercero se compara por id o por NIF; el nombre solo decide cuando a
     * uno de los dos lados le falta el NIF. El importe vale si coincide con la
     * base o con el total, porque los avisos mandan uno u otro según la pantalla.
     */
    boolean covers(String otherPartyId, String otherNif, String otherName, BigDecimal amount) {
        if (amount == null || !amounts.contains(money(amount))) return false;
        if (!partyId.isEmpty() && partyId.equals(otherPartyId)) return true;
        String n = normalize(otherNif);
        if (!nif.isEmpty() && !n.isEmpty()) return nif.equals(n);
        return !name.isEmpty() && name.equals(normalize(otherName));
    }

    private static Set<BigDecimal> purchaseAmounts(JsonNode p) {
        Set<BigDecimal> out = new HashSet<>();
        BigDecimal base = number(p, "baseAmount");
        BigDecimal total = number(p, "totalAmount");
        if (base != null) {
            out.add(money(base));
            if (total == null) {
                BigDecimal vat = number(p, "vatAmount");
                total = base.add(vat != null ? vat : percent(base, number(p, "vatPercent")));
            }
        }
        if (total != null) out.add(money(total));
        return out;
    }

    /** Mismo cálculo por línea que SalesInvoiceService.computeLines. */
    private static Set<BigDecimal> salesAmounts(JsonNode p) {
        Set<BigDecimal> out = new HashSet<>();
        JsonNode lines = p.path("lines");
        if (!lines.isArray() || lines.isEmpty()) return out;
        BigDecimal base = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
        for (JsonNode l : lines) {
            BigDecimal qty = number(l, "quantity");
            BigDecimal unit = number(l, "unitPrice");
            BigDecimal sub = money((qty == null ? BigDecimal.ONE : qty)
                    .multiply(unit == null ? BigDecimal.ZERO : unit));
            base = base.add(sub);
            total = total.add(sub)
                    .add(percent(sub, number(l, "vatPercent")))
                    .subtract(percent(sub, number(l, "retentionPercent")));
        }
        out.add(money(base));
        out.add(money(total));
        return out;
    }

    private static BigDecimal percent(BigDecimal base, BigDecimal pct) {
        return pct == null ? BigDecimal.ZERO
                : base.multiply(pct).divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal number(JsonNode node, String field) {
        String s = node.path(field).asText("").trim();
        if (s.isEmpty()) return null;
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    private static BigDecimal money(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }

    /** Sin tildes, espacios ni signos: "B-123" = "b123", "Acme, S.L." = "ACME SL". */
    private static String normalize(String s) {
        if (s == null) return "";
        return Normalizer.normalize(s, Normalizer.Form.NFD)
                .toUpperCase(Locale.ROOT)
                .replaceAll("[^\\p{L}\\p{N}]", "");
    }
}
