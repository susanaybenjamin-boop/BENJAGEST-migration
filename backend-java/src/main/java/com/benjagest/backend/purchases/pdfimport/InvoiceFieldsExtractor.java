package com.benjagest.backend.purchases.pdfimport;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.stereotype.Service;

/**
 * Extractor de campos de factura. Versión 2 (2026-06-04).
 *
 * Cambios respecto a la v1:
 *
 *   - Trabaja con {@link LayoutDocument} (X/Y por span) además del
 *     texto plano. Esto permite encontrar valores "a la derecha" de su
 *     etiqueta cuando comparten línea pero con tab/columna entre medias.
 *   - Pre-normalización (NBSP, em/en dash, comillas inteligentes,
 *     OCR fixes típicos) similar al calendarioParser.v3 de CONTENDO.
 *   - Diccionario de etiquetas ampliado en ES + EN.
 *   - Detección de PROVEEDOR como bloque cabecera (primeras N líneas,
 *     descartando "Factura A:" y similares).
 *   - Validación cruzada: si base + IVA ≈ total (±0,02 €), la
 *     confianza del campo total sube a HIGH; si no, baja a LOW.
 *   - SHA-256 del PDF para que el caller detecte duplicados sin
 *     re-procesar.
 *
 * Sin IA — solo expresiones regulares y heurísticas. Pretende cubrir
 * ~85% de facturas comunes; los casos límite los corrige el operador
 * en la UI antes de guardar.
 */
@Service
public class InvoiceFieldsExtractor {

    // ====================================================================
    //  Normalización OCR (mismo enfoque que CONTENDO calendarioParser.v3)
    // ====================================================================

    private static final List<Pattern[]> OCR_FIXES = List.of(
            new Pattern[]{Pattern.compile("\\u00a0"), Pattern.compile(" ")}, // NBSP
            new Pattern[]{Pattern.compile("[\\u2014\\u2013]"), Pattern.compile("-")}, // em/en dash
            new Pattern[]{Pattern.compile("[\\u201c\\u201d]"), Pattern.compile("\"")}, // " smart
            new Pattern[]{Pattern.compile("[\\u2018\\u2019]"), Pattern.compile("'")}  // ' smart
    );

    private static final Pattern MULTI_SPACE = Pattern.compile("[ \\t]{2,}");

    // ====================================================================
    //  Patrones reutilizables
    // ====================================================================

    /**
     * NIF/CIF/NIE según AEAT.
     * <p>Acepta también la variante "24259998 N" (espacio antes de la
     * letra de control) que algunos editores PDF generan cuando el
     * número y la letra están en glyphs separados. La regex normaliza
     * en {@link #cleanNif} eliminando el espacio.
     */
    /** AMZ-NUM — nº de factura de Amazon: "ES6" + 9-11 alfanuméricos. */
    private static final Pattern AMAZON_INVOICE_NO =
            Pattern.compile("\\bES6[0-9A-Z]{9,11}\\b");

    private static final Pattern NIF_PATTERN = Pattern.compile(
            // OCR-UPLOAD: también "23803500-H" (DNI con guion, ropa de trabajo).
            "\\b([XYZxyz]?\\d{7,8}[\\s\\-]?[A-HJ-NP-TV-Za-hj-np-tv-z]|" +
            "[A-HJ-NP-SUVWa-hj-np-suvw]\\d{7}\\s?[0-9A-Ja-j]|" +
            // PDF-EXTRACT-2: DNI con dígitos AGRUPADOS por espacio o punto —
            // "24 259 998 N" (factura artesanal), "24.239.576-Z" (taller).
            "\\d{2}[. ]\\d{3}[. ]\\d{3}[. \\-]{0,2}\\s?[A-HJ-NP-TV-Za-hj-np-tv-z])\\b"
    );

    /**
     * Número de IVA intracomunitario:
     *   LU20260743, IE6388047V, FR12345678901, DE123456789, NL123456789B01…
     * Útil para emisores extranjeros tipo Amazon EU S.à r.l. (LU).
     */
    private static final Pattern EU_VAT_PATTERN = Pattern.compile(
            "\\b((?:AT|BE|BG|CY|CZ|DE|DK|EE|EL|ES|FI|FR|GB|HR|HU|IE|IT|LT|LU|LV|MT|NL|PL|PT|RO|SE|SI|SK)\\d{8,12}[A-Z]?)\\b"
    );

    /**
     * Etiqueta "IVA LU20260743" o "VAT LU20260743" típica de Amazon u
     * otros proveedores intracomunitarios.
     */
    private static final Pattern EU_VAT_LABELED_PATTERN = Pattern.compile(
            "(?i)(?:IVA|VAT|n\\.?\\s*registro\\s+de\\s+IVA|nº\\s*reg(?:istro)?\\s+iva)\\s*#?\\s*:?\\s*" +
            "((?:AT|BE|BG|CY|CZ|DE|DK|EE|EL|ES|FI|FR|GB|HR|HU|IE|IT|LT|LU|LV|MT|NL|PL|PT|RO|SE|SI|SK)\\d{8,12}[A-Z]?)\\b"
    );

    /**
     * NIF español ETIQUETADO ("NIF W0184081H", "C.I.F. B12345678", "NIF
     * de la sucursal W0184081H"…). Mayor prioridad que el EU VAT cuando
     * conviven (caso típico: Amazon ES tiene LU20260743 + W0184081H — el
     * fiscal en España es el W, NO el LU).
     */
    private static final Pattern SPANISH_NIF_LABELED_PATTERN = Pattern.compile(
            "(?i)\\b(?:nif|c\\.?i\\.?f\\.?)\\s*(?:de\\s+la\\s+\\w+\\s+)?(?:emisor|empresa|sucursal|fiscal)?\\s*:?\\s*" +
            "([XYZxyz]?\\d{7,8}\\s?[A-HJ-NP-TV-Za-hj-np-tv-z]|" +
            "[A-HJ-NP-SUVWa-hj-np-suvw]\\d{7}\\s?[0-9A-Ja-j])\\b"
    );

    /**
     * VAT español "ESW0184081H" o "ES W0184081H" — extraemos la parte
     * sin el prefijo ES porque es un NIF español válido.
     */
    private static final Pattern SPANISH_VAT_PREFIX_PATTERN = Pattern.compile(
            "(?i)\\bES\\s?" +
            "([XYZ]?\\d{7,8}[A-HJ-NP-TV-Z]|" +
            "[A-HJ-NP-SUVW]\\d{7}[0-9A-J])\\b"
    );

    /**
     * Bloque "Vendido por" típico de Amazon. La línea siguiente es la
     * razón social del proveedor.
     */
    private static final Pattern SOLD_BY_PATTERN = Pattern.compile(
            // "Vendido por <razón>" o "Vendido por\n<razón>" — ambos formatos.
            // El captured group recoge hasta fin de línea.
            "(?i)(?:vendido\\s+por|sold\\s+by|seller)\\s*:?\\s*\\n?\\s*([^\\n]{3,120})"
    );

    /**
     * Meses en español para detectar fechas tipo "11 abril 2026" o
     * "11 de abril de 2026".
     */
    private static final String MONTH_NAMES_REGEX =
            "(enero|febrero|marzo|abril|mayo|junio|julio|agosto|" +
            "septiembre|setiembre|octubre|noviembre|diciembre)";

    private static final Pattern DATE_SPANISH_NAMED_PATTERN = Pattern.compile(
            "(?i)\\b(\\d{1,2})\\s+(?:de\\s+)?" + MONTH_NAMES_REGEX +
            "\\s+(?:de\\s+)?(\\d{4})\\b"
    );

    /**
     * PDF-EXTRACT-2: fecha con mes ABREVIADO y separadores de guion/punto,
     * formato típico de ERPs viejos: "24-mar.-2026", "24 mar 2026",
     * "24-MAR-26". Forjados La Azucena la imprime así.
     */
    private static final Pattern DATE_SPANISH_ABBREV_PATTERN = Pattern.compile(
            "(?i)\\b(\\d{1,2})[\\s\\-]+(ene|feb|mar|abr|may|jun|jul|ago|sep|set|oct|nov|dic)" +
            "[a-z]*\\.?[\\s\\-]+(?:de\\s+)?(\\d{2,4})\\b"
    );

    private static final java.util.Map<String, Integer> SPANISH_MONTH_ABBREVS = java.util.Map.ofEntries(
            java.util.Map.entry("ene", 1), java.util.Map.entry("feb", 2),
            java.util.Map.entry("mar", 3), java.util.Map.entry("abr", 4),
            java.util.Map.entry("may", 5), java.util.Map.entry("jun", 6),
            java.util.Map.entry("jul", 7), java.util.Map.entry("ago", 8),
            java.util.Map.entry("sep", 9), java.util.Map.entry("set", 9),
            java.util.Map.entry("oct", 10), java.util.Map.entry("nov", 11),
            java.util.Map.entry("dic", 12)
    );

    private static final java.util.Map<String, Integer> SPANISH_MONTHS = java.util.Map.ofEntries(
            java.util.Map.entry("enero", 1),
            java.util.Map.entry("febrero", 2),
            java.util.Map.entry("marzo", 3),
            java.util.Map.entry("abril", 4),
            java.util.Map.entry("mayo", 5),
            java.util.Map.entry("junio", 6),
            java.util.Map.entry("julio", 7),
            java.util.Map.entry("agosto", 8),
            java.util.Map.entry("septiembre", 9),
            java.util.Map.entry("setiembre", 9),
            java.util.Map.entry("octubre", 10),
            java.util.Map.entry("noviembre", 11),
            java.util.Map.entry("diciembre", 12)
    );

    /**
     * Importes. Soporta:
     *   1.234,56   1234,56   1234.56   1,234.56   1234   -1.234,56
     *   con o sin símbolo €/EUR/EURO/Euros.
     */
    static final String AMOUNT_NUMBER =
            "-?\\d{1,3}(?:\\.\\d{3})+,\\d{2}" +    // 1.234,56
            "|-?\\d{1,3}(?:,\\d{3})+\\.\\d{2}" +    // 1,234.56 (EN)
            "|-?\\d+,\\d{2}" +                       // 1234,56
            "|-?\\d+\\.\\d{2}";                     // 1234.56

    private static final Pattern AMOUNT_PATTERN = Pattern.compile(
            "(" + AMOUNT_NUMBER + ")\\s*(?:€|EUR|EURO|EUROS)?"
    );

    /** Fechas DD/MM/YYYY DD-MM-YYYY DD.MM.YYYY DD/MM/YY YYYY-MM-DD. */
    private static final Pattern DATE_PATTERN = Pattern.compile(
            "\\b(\\d{1,2})[/.\\-](\\d{1,2})[/.\\-](\\d{2,4})\\b" +
            "|" +
            "\\b(\\d{4})[/.\\-](\\d{1,2})[/.\\-](\\d{1,2})\\b"
    );

    /** APR — todos los formatos de fecha completos que entiende el lector. */
    static final List<Pattern> DATE_TOKENS = List.of(
            DATE_PATTERN, DATE_SPANISH_NAMED_PATTERN, DATE_SPANISH_ABBREV_PATTERN);

    /** Convierte un fragmento encontrado con {@link #DATE_TOKENS} en fecha, o null. */
    static LocalDate parseDateToken(String token) {
        LocalDate d = parseFirstNumericDate(token);
        return d != null ? d : parseFirstNamedDate(token);
    }

    /** "21%", "21 %", "21,00 %", "0%". */
    private static final Pattern VAT_PCT_PATTERN = Pattern.compile(
            "(\\d{1,2}(?:[,.]\\d{1,2})?)\\s*%"
    );

    /**
     * Número de factura — versión amplia. Acepta variantes:
     *   - "Factura nº X" / "Número factura X" / "Nº de factura X"
     *   - "Número de la factura X" (Amazon)
     *   - "Número del documento X" (Amazon Bellota)
     *   - "Núm. Factura X" (Solred / Repsol)
     *   - "Invoice no/#/number X"
     */
    private static final Pattern INVOICE_NUMBER_PATTERN = Pattern.compile(
            // Tolerancia extra al char "º/°": variantes Unicode
            // (U+00BA, U+00B0, U+2070) + abreviaturas "Nro", "Núm".
            "(?i)(?:" +
            // 1) Label con "factura" / "documento" / "invoice".
            "n[\\u00ba\\u00b0\\u2070\\.\\s\\u00famero]*(?:del\\s+|de\\s+(?:la\\s+|el\\s+)?)?(?:factura|documento)" +
            "|n[\\u00famero]+\\.?\\s*factura" +
            "|factura\\s*n[\\u00ba\\u00b0\\u2070\\.\\s]*" +
            "|invoice\\s*(?:no|#|number)?" +
            "|ref(?:erencia)?\\.?\\s*factura" +
            // 2) "Nº/N°/Nro/Núm" sueltos. Al final para no canibalizar
            //    los más específicos.
            "|n[\\u00ba\\u00b0\\u2070]\\.?" +
            "|\\bnro\\.?" +
            "|\\bnum\\.?" +
            ")\\s*:?\\s*\\n?\\s*" +
            // Captura PERMISIVA: cualquier secuencia razonable de
            // letras/dígitos/separadores. Cubre cualquier prefijo
            // sin limitar el número de letras:
            //   "FRA-2026-0004"      — prefijo letras + guiones
            //   "A/2026/0004"        — letra suelta + barras
            //   "RECT-2026/001"      — rectificativa con barra
            //   "RECTIFICATIVA-001"  — prefijo largo
            //   "2026-0004"          — sin prefijo
            //   "FACT2026.0001"      — sin separador entre prefijo/nº
            //   "F-001/2026"         — letra suelta inicial
            //   "23-A-0042"          — números + letras + números
            //
            // IMPORTANTE: hemos quitado "fra[-]/fact[-]" como label
            // suelto porque canibalizaba el prefijo del propio nº
            // ("FRA-2026-0006" matchearía "FRA-" como label y
            // capturaría solo "2026-0006"). El número con prefijo
            // ya queda capturado correctamente por la captura de
            // la derecha cuando el label es "Nº FACTURA:".
            "([A-Z0-9][A-Z0-9\\-/_.]{1,38}[A-Z0-9])"
    );

    /**
     * Patrón "RECTIFICATIVA" en el head/body del documento. Detecta
     * variaciones: "FACTURA RECTIFICATIVA", "RECTIFICATIVA Nº", "Crédito
     * rectificativo", "Nota de abono nº", "Credit note". También captura
     * de qué factura es rectificación si aparece junto.
     */
    private static final Pattern RECTIFYING_PATTERN = Pattern.compile(
            "(?i)\\b(?:factura\\s+rectificativa|rectificativa|nota\\s+de\\s+abono|" +
            "credit\\s+note|abono\\s+sobre|rectifica\\s+(?:la\\s+)?factura)\\b"
    );

    /**
     * Captura el nº de la factura ORIGINAL anulada. Patrones típicos:
     *   "rectifica la factura 2024-001"
     *   "anula factura nº FRA-001"
     *   "abono sobre factura 2024-001"
     */
    private static final Pattern RECTIFIED_ORIGINAL_PATTERN = Pattern.compile(
            "(?i)(?:rectifica|anula|abono\\s+sobre|sustituye\\s+a|cancels?)\\s*" +
            "(?:la\\s+|el\\s+|the\\s+)?(?:factura|invoice|fra\\.?)\\s*" +
            "(?:n[\\u00ba\\u00b0]?\\.?\\s*)?" +
            "([A-Z0-9][A-Z0-9\\-/_.]{2,29})"
    );

    /**
     * Tabla de cabecera tipo:
     *   Número   Serie   Fecha       Cliente
     *   263274   1       31-05-2026  11755
     *
     * Detectamos la cabecera y leemos la siguiente línea con dígitos. El
     * primer entero de esa línea es el número de factura.
     */
    private static final Pattern INVOICE_NUMBER_TABLE_HEADER = Pattern.compile(
            "(?i)\\bn[\\u00fa\\u00fa\\u00famero]*\\b[\\s\\S]{0,40}?\\bserie\\b[\\s\\S]{0,40}?\\bfecha\\b"
    );

    // NOTA PDF-EXTRACT-2: se intentó leer el nº de SH Asesores de la tabla
    // OCR "NUDE FACTURA | IDENTIFICACIÓN CLIENTE / 229 RECIO LOPEZ..." pero
    // el 229 es el CÓDIGO DE CLIENTE (idéntico en enero/febrero/marzo); el
    // nº real lo tapa el QR y no es recuperable. Mejor null que un nº falso
    // repetido que dispararía la detección de duplicados.

    /**
     * CIF explícito en pie de factura / mercantil:
     *   "CIF B12345678", "C.I.F.: B12345678", "NIF B12345678".
     * Mayor prioridad que NIFs sueltos en el texto.
     */
    private static final Pattern CIF_EXPLICIT_PATTERN = Pattern.compile(
            "(?i)\\b(?:cif|c\\.i\\.f\\.|nif\\s+empresa)\\s*:?\\s*" +
            "([A-HJ-NP-SUVWa-hj-np-suvw]\\d{7}[0-9A-Ja-j])\\b"
    );

    /**
     * Línea de cabecera de tabla de TOTALES tipo:
     *   SUMA IMPORTES % DTO DTO BASE IMPONIBLE % IVA CUOTA TOTAL A PAGAR
     * Detectamos varias etiquetas juntas y luego leemos la siguiente
     * línea numérica para asignar BASE / %IVA / CUOTA / TOTAL por orden.
     */
    private static final Pattern TOTALS_TABLE_HEADER = Pattern.compile(
            // Importante: NO usar \b antes de % o números (no es boundary
            // válido). Usamos lookarounds simples y espacios.
            "(?i)base\\s+imp(?:onible)?[\\s\\S]{0,60}?%\\s*iva[\\s\\S]{0,60}?" +
            "cuota[\\s\\S]{0,60}?total"
    );

    /** Importes/números genéricos en una línea (también enteros sueltos). */
    private static final Pattern NUMBER_TOKEN = Pattern.compile(
            "-?\\d{1,3}(?:\\.\\d{3})+,\\d{2}" +   // 1.234,56
            "|-?\\d+,\\d{2}" +                     // 1234,56
            "|-?\\d+\\.\\d{2}" +                   // 1234.56
            "|-?\\d{1,3}(?:\\.\\d{3})+" +          // 1.234 (sin decimales)
            "|-?\\d+"                              // entero suelto (21)
    );

    /** Etiquetas para etiquetas de "TOTAL" (ES + EN). */
    private static final Pattern TOTAL_LABEL = Pattern.compile(
            "(?i)\\b(total\\s+factura|total\\s+a\\s+pagar|importe\\s+total|" +
            "total\\s+con\\s+iva|total\\s+general|gran\\s+total|" +
            "amount\\s+due|total\\s+due|grand\\s+total|" +
            "total)\\b\\s*:?\\s*"
    );

    /** Base imponible / subtotal / neto. */
    private static final Pattern BASE_LABEL = Pattern.compile(
            "(?i)\\b(base\\s+imponible|base\\s+imp\\.?|b\\.?\\s*imp\\.?|" +
            "subtotal(?:\\s+sin\\s+iva)?|importe\\s+sin\\s+iva|" +
            "importe\\s+neto|s/iva|s\\.\\s*iva|" +
            "net\\s+amount|subtotal|" +
            "base)\\b\\s*:?\\s*"
    );

    /** Cuota / importe IVA. */
    private static final Pattern VAT_AMOUNT_LABEL = Pattern.compile(
            "(?i)\\b(cuota\\s+iva|importe\\s+iva|total\\s+iva|" +
            "iva\\s+repercutido|" +
            "vat\\s+amount|tax\\s+amount|" +
            "i\\.?\\s*v\\.?\\s*a\\.?)\\b\\s*:?\\s*"
    );

    /** Retención IRPF. */
    private static final Pattern RETENTION_LABEL = Pattern.compile(
            "(?i)\\b(retenci\\u00f3n|retencion|" +
            "irpf|i\\.?\\s*r\\.?\\s*p\\.?\\s*f\\.?|" +
            "withholding)\\b\\s*:?\\s*"
    );

    /**
     * Etiquetas que indican que el NIF que sigue es el RECEPTOR, no el
     * emisor. Lista ampliada estilo CONTENDO con todos los formatos que
     * usan los softwares de facturación españoles y americanos.
     */
    private static final Pattern RECEIVER_LABEL = Pattern.compile(
            "(?i)\\b(cliente|destinatario|factura\\s+a|facturar\\s+a|" +
            "bill\\s+to|sold\\s+to|invoice\\s+to|ship\\s+to|" +
            "customer|buyer|comprador|" +
            "datos\\s+del\\s+cliente|datos\\s+del\\s+comprador|" +
            "raz[\\u00f3o]n\\s+social\\s+del?\\s+cliente|" +
            "raz[\\u00f3o]n\\s+social\\s+del?\\s+comprador|" +
            "para\\s*:|recibe\\s*:|destinatario\\s*:|" +
            "n\\.?\\s*if\\.?\\s+(?:cliente|destinatario|comprador)|" +
            "nif\\s+del\\s+cliente|cif\\s+del\\s+cliente)\\b"
    );

    // ====================================================================
    //  API pública
    // ====================================================================

    /**
     * PDF-EXTRACT-1 (2026-07-09) — identidad de la PROPIA empresa (el
     * comprador que importa el gasto). En una factura recibida su NIF y su
     * nombre son el RECEPTOR: se excluyen como candidatos a emisor/proveedor.
     * Era el fallo nº1 reportado por Benjamin: "el NIF del proveedor pone el
     * mío". El match de NIF es difuso por dígitos (el text-layer/OCR muta la
     * letra o pierde un dígito: 74668351R → 74668351N / 7466835N).
     */
    public record OwnParty(String nif, String name) {}

    /**
     * ¿El NIF candidato es el de la propia empresa? Difuso por dígitos:
     * se comparan las secuencias de dígitos (≥6) por contención, para
     * cazar mutaciones del text-layer/OCR (74668351R → 74668351N,
     * 7466835N) sin falsos positivos con otros NIFs.
     */
    static boolean isOwnNif(String candidate, OwnParty own) {
        if (candidate == null || own == null || own.nif() == null || own.nif().isBlank()) return false;
        String cd = candidate.replaceAll("\\D", "");
        String od = own.nif().replaceAll("\\D", "");
        if (cd.length() < 6 || od.length() < 6) {
            return candidate.replaceAll("[\\s.\\-]", "").equalsIgnoreCase(own.nif().replaceAll("[\\s.\\-]", ""));
        }
        return cd.contains(od) || od.contains(cd);
    }

    /** Cabeceras de tabla y otras líneas que jamás son una razón social. */
    private static final Pattern JUNK_SUPPLIER_NAME = Pattern.compile(
            "(?i)(art[íi]?culo\\s+cantidad|n[úu]m\\.?\\s*de\\s*cuenta|qr\\s+tribu|"
            + "p[áa]gina\\s*:|c[óo]digo\\s+concepto|base\\s+imponible|"
            + "identificaci[óo]n\\s+cliente|cantidad\\s+precio|fecha\\s+vto)");

    /** true si el nombre es nulo, basura de tabla o la PROPIA empresa. */
    static boolean isJunkSupplierName(String name, OwnParty own) {
        if (name == null || name.isBlank()) return true;
        if (JUNK_SUPPLIER_NAME.matcher(name).find()) return true;
        // Una razón social no es mayormente números ("A26- 628 24-mar.-2026").
        long alnum = name.chars().filter(Character::isLetterOrDigit).count();
        long digits = name.chars().filter(Character::isDigit).count();
        if (alnum > 0 && digits * 100 / alnum > 35) return true;
        if (own != null && own.name() != null && !own.name().isBlank()) {
            String n = stripAccents(name).toUpperCase();
            String o = stripAccents(own.name()).toUpperCase();
            // contiene el nombre propio completo, o comparte >=2 tokens largos
            // (apellidos) — "Núm. de Cuenta 4600.. RECIO LOPEZ BENJAMIN".
            if (n.contains(o)) return true;
            int shared = 0;
            for (String tok : o.split("\\s+")) {
                if (tok.length() >= 4 && n.contains(tok)) shared++;
            }
            if (shared >= 2) return true;
        }
        return false;
    }

    /** Quita diacríticos para comparar nombres con/sin tildes u OCR sucio. */
    private static String stripAccents(String s) {
        return java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD)
                .replaceAll("\\p{InCombiningDiacriticalMarks}+", "");
    }

    /** Sufijos societarios para el rescate de razón social. */
    private static final Pattern CORPORATE_NAME_PATTERN = Pattern.compile(
            "([A-ZÁÉÍÓÚÜÑ][A-Za-zÁÉÍÓÚÜÑáéíóúüñ0-9&.'\\- ]{2,55}?,?\\s+"
            + "(?:S\\.? ?L\\.? ?U?\\.?|S\\.? ?A\\.? ?U?\\.?|S\\.? ?C(?:OOP)?\\.?|"
            + "S\\.? ?L\\.? ?L\\.?|GmbH|Sp\\.? ?z ?o\\.? ?o\\.?))(?![A-Za-z])");

    /**
     * Primer nombre con sufijo societario del documento que no sea la propia
     * empresa ni basura de tabla. Última red: en facturas como Forjados La
     * Azucena la razón social solo aparece en el párrafo LOPD del pie.
     */
    static String findCorporateNameFallback(String text, OwnParty own) {
        Matcher m = CORPORATE_NAME_PATTERN.matcher(text);
        while (m.find()) {
            String candidate = m.group(1).trim();
            if (!isJunkSupplierName(candidate, own)) return candidate;
        }
        return null;
    }

    public ExtractionResult extract(String plainText) {
        return extract(plainText, null, null, null);
    }

    public ExtractionResult extractFromLayout(LayoutDocument document) {
        if (document == null) return extract("", null, null, null);
        return extract(document.toPlainText(), document, null, null);
    }

    public ExtractionResult extractFromLayout(LayoutDocument document, byte[] originalBytes) {
        if (document == null) return extract("", null, originalBytes, null);
        return extract(document.toPlainText(), document, originalBytes, null);
    }

    /**
     * Extrae UNA O VARIAS facturas del mismo PDF. Caso típico: Amazon
     * agrupa varias facturas pequeñas en un solo PDF (una página por
     * factura) — CONTENDO ya lo soportaba; aquí se replica.
     *
     * Estrategia de partición:
     *   - Se busca en CADA página el marcador "Página X de Y".
     *   - Cuando aparece "Página 1 de Y", ese grupo de páginas
     *     contiguas (Y páginas) constituye UNA factura.
     *   - Si NINGUNA página tiene marcador, se devuelve UNA sola
     *     factura con todo el documento (comportamiento legacy).
     *
     * Cada factura comparte el {@code documentSha256} del PDF completo
     * — eso identifica el contenedor, no la factura individual. La
     * deduplicación fina (por nº de factura + emisor) se hace al
     * persistir.
     */
    public List<ExtractionResult> extractAll(LayoutDocument document, byte[] originalBytes) {
        return extractAll(document, originalBytes, null);
    }

    public List<ExtractionResult> extractAll(LayoutDocument document, byte[] originalBytes, OwnParty own) {
        if (document == null || document.pages().isEmpty()) {
            return List.of(extract("", null, originalBytes, own));
        }
        List<ExtractionResult> results = new ArrayList<>();
        for (LayoutDocument one : splitInvoices(document)) {
            results.add(extractOne(one, originalBytes, own));
        }
        return results;
    }

    /** Campos de UNA factura ya separada con {@link #splitInvoices}. */
    ExtractionResult extractOne(LayoutDocument one, byte[] originalBytes, OwnParty own) {
        return extract(one.toPlainText(), one, originalBytes, own);
    }

    /** El documento de cada factura del PDF (él mismo si solo hay una). */
    List<LayoutDocument> splitInvoices(LayoutDocument document) {
        // 1) Calcular marcador "Página X de Y" por página.
        Pattern marker = Pattern.compile(
                "(?i)(?:p[áa]gina|page)\\s+(\\d+)\\s+(?:de|of)\\s+(\\d+)");
        List<int[]> pageMarkers = new ArrayList<>(); // [pageIndex, x, y]
        for (int i = 0; i < document.pages().size(); i++) {
            LayoutDocument.LayoutPage page = document.pages().get(i);
            StringBuilder pageText = new StringBuilder();
            for (LayoutDocument.LayoutLine l : page.lines()) {
                pageText.append(l.text()).append('\n');
            }
            Matcher m = marker.matcher(pageText);
            if (m.find()) {
                pageMarkers.add(new int[]{
                        i, Integer.parseInt(m.group(1)),
                        Integer.parseInt(m.group(2))});
            } else {
                pageMarkers.add(new int[]{i, 0, 0});
            }
        }
        boolean anyMarker = false;
        for (int[] mk : pageMarkers) if (mk[1] > 0 && mk[2] > 0) { anyMarker = true; break; }
        if (!anyMarker) {
            return List.of(document);
        }
        // 2) Agrupar páginas por marcador "Página 1 de N".
        List<List<Integer>> groups = new ArrayList<>();
        List<Integer> current = new ArrayList<>();
        for (int[] mk : pageMarkers) {
            if (mk[1] == 1 && !current.isEmpty()) {
                groups.add(current);
                current = new ArrayList<>();
            }
            current.add(mk[0]);
        }
        if (!current.isEmpty()) groups.add(current);
        // 3) Para cada grupo, construir un LayoutDocument parcial.
        List<LayoutDocument> out = new ArrayList<>();
        for (List<Integer> g : groups) {
            LayoutDocument sub = new LayoutDocument();
            for (int idx : g) sub.addPage(document.pages().get(idx));
            if (document.fromOcr()) sub.markFromOcr();
            out.add(sub);
        }
        return out;
    }

    private ExtractionResult extract(String rawText, LayoutDocument layout, byte[] originalBytes, OwnParty own) {
        String text = normalize(rawText);
        if (text.isBlank()) {
            return new ExtractionResult(List.of(),
                    null, null, null, null, null, null, null, null,
                    hashOf(originalBytes), Confidence.LOW, "");
        }

        // Cabecera (primeras 25 líneas) para detectar el emisor.
        String head = trimToLines(text, 25);

        // 1. Recolectar todos los NIFs nacionales (orden de aparición).
        //    También recolectamos VAT intracomunitarios — Amazon EU
        //    S.à r.l. y similares no tienen NIF AEAT pero sí "IVA LU…".
        List<String> allNifs = findAll(NIF_PATTERN, text);
        List<String> allEuVat = findAll(EU_VAT_PATTERN, text);
        // PDF-EXTRACT-1: el NIF de la PROPIA empresa nunca es el emisor.
        List<String> emitterCandidateNifs = new ArrayList<>(allNifs);
        emitterCandidateNifs.removeIf(n -> isOwnNif(n, own));

        // 2. Emisor:
        //    a) RD 1619/2012 art. 6: emisor en la mitad IZQUIERDA del
        //       PDF. Si hay layout y encontramos un NIF allí, ése es
        //       el emisor con altísima fiabilidad. Cubre el caso
        //       común en que el text plano reconstruido pone el NIF
        //       del cliente ANTES que el del emisor (porque las
        //       líneas Y del bloque cliente están más arriba que las
        //       del CIF del emisor en facturas con 2 columnas).
        //    b) Si no hay layout o no encuentra → cascada textual
        //       antigua (CIF labeled, primer NIF, etc.).
        String emitterNif = guessEmitterByLayout(layout);
        // PDF-EXTRACT-1: si el layout eligió el NIF PROPIO (facturas donde el
        // único NIF impreso es el del cliente — p.ej. Forjados La Azucena),
        // se descarta y se cae a la cascada textual sin él.
        if (isOwnNif(emitterNif, own)) emitterNif = null;
        if (emitterNif == null) {
            emitterNif = guessEmitterNif(text, emitterCandidateNifs, allEuVat, own);
        }
        if (isOwnNif(emitterNif, own)) emitterNif = null;
        // Normalizar: quitar espacios internos para que las
        // comparaciones funcionen consistentemente con el receptor.
        if (emitterNif != null) emitterNif = cleanNif(emitterNif);

        // 3. Razón social del emisor — prioridad al bloque "Vendido por".
        String supplierName = guessSupplierName(text, head, emitterNif);
        // PDF-EXTRACT-1: descartar nombres basura (cabeceras de tabla, línea
        // del QR tributario, "Núm. de Cuenta..." del cliente) y sobre todo el
        // nombre de la PROPIA empresa. Red de seguridad: primer nombre con
        // sufijo societario (S.L., S.A., GmbH...) que no sea el propio —
        // cubre facturas donde la razón social solo está en el pie legal.
        if (isJunkSupplierName(supplierName, own)) {
            supplierName = findCorporateNameFallback(text, own);
        }
        // PDF-EXTRACT-2: última red — proveedor SIN sufijo societario
        // (persona física, factura artesanal tipo A-024). El nombre vive
        // pegado al NIF del emisor: misma línea o 1-3 líneas antes.
        if (isJunkSupplierName(supplierName, own) && emitterNif != null) {
            supplierName = findSupplierNameNearNif(text, emitterNif, own);
        }
        // PDF-EXTRACT-2: cortar la columna de dirección/contacto que el
        // layout pega al nombre ("Miguel Martin Palomo  C/ Ermita 52").
        if (supplierName != null) {
            supplierName = cleanupNameCandidate(supplierName);
        }

        // 4. Número de factura. Triple estrategia:
        //    a) Regex clásico "Factura nº XYZ" / "Número de la factura".
        //    b) Tabla "Número Serie Fecha" + siguiente línea numérica.
        // Layout-first: en la cabecera, "FACTURA"/"Nº" suele estar en
        // la mitad DERECHA con el número a la derecha. Esto es muy
        // fiable cuando la regex textual falla por carácter "º" raro
        // o saltos de línea entre etiqueta y valor.
        // PDF-EXTRACT-1: el pie "Inscrita en el Registro Mercantil..., hoja
        // nº GR/10606" dispara los patrones de "nº" — se elimina esa línea
        // SOLO para la búsqueda del número (test real de Bloques Los Llanos).
        String textForNumber = text.replaceAll(
                "(?i)inscrita en el registro mercantil[^\\n]*", "");
        // PDF-EXTRACT-2: otros "nº" que NO son el de la factura y que los
        // patrones capturaban: "Albarán nº: 2740", "Nº Cliente: 1391",
        // "Nº CUENTA: ES21...", "Nº Pedido". Se eliminan la etiqueta y su
        // valor SOLO para la búsqueda del número.
        textForNumber = textForNumber
                .replaceAll("(?iu)albar[\\u00e1a]n\\s+n[\\u00ba\\u00b0\\u00aa]?\\.?\\s*:?\\s*\\d+", "")
                .replaceAll("(?iu)(?<!\\p{L})n[\\u00ba\\u00b0\\u00aa]?\\.?\\s*(?:de\\s+)?" +
                        "(?:cliente|cuenta|pedido|referencia(?:\\s+de\\s+pago)?|colegiado|operaci[\\u00f3o]n)\\s*:?\\s*[A-Za-z0-9 /.\\-]*", "");
        String invoiceNumber = guessInvoiceNumberByLayout(layout);
        if (invoiceNumber == null) {
            invoiceNumber = findFirstGroup(INVOICE_NUMBER_PATTERN, textForNumber, 1);
        }
        if (invoiceNumber != null) invoiceNumber = invoiceNumber.trim();
        // Filtro de falsos positivos: la regex puede capturar palabras tras
        // "Nº" cuando el documento dice "Nº FACTURA: 2026/001". Rechazamos
        // valores que son solo la palabra "FACTURA", "RECIBO", "INVOICE"…
        // y volvemos a intentar con la búsqueda en tabla.
        if (invoiceNumber != null && isInvoiceNumberNoise(invoiceNumber)) {
            invoiceNumber = null;
        }
        if (invoiceNumber == null || invoiceNumber.isBlank()) {
            invoiceNumber = findInvoiceNumberInTable(textForNumber);
        }
        // Si seguimos sin nada, intentamos un segundo pase de la regex
        // saltándonos cualquier match que sea noise (la palabra FACTURA
        // captura, pero el verdadero nº puede estar 2 líneas después).
        if (invoiceNumber == null || invoiceNumber.isBlank()) {
            Matcher mNum = INVOICE_NUMBER_PATTERN.matcher(textForNumber);
            while (mNum.find()) {
                String candidate = mNum.group(1).trim();
                if (!isInvoiceNumberNoise(candidate)) {
                    invoiceNumber = candidate;
                    break;
                }
            }
        }
        // SCAN-2: "Número | 26383 |" (escaneo con bordes de tabla).
        if (invoiceNumber == null || invoiceNumber.isBlank()) {
            invoiceNumber = findFirstGroup(BARE_NUMERO_LABEL, textForNumber, 1);
        }

        // 5. Fecha — cascada:
        //    a) Cerca de "Fecha de la factura" / "Invoice date" → prioritaria.
        //    b) Primer formato numérico DD/MM/YYYY o YYYY-MM-DD.
        //    c) Primer formato nombre "11 abril 2026" o abreviado "24-mar.-2026".
        //    d) Mes+año sueltos "(enero 2026)" → día 1 (SH: el QR pisa la fecha
        //       en OCR; al menos cae en el mes/trimestre correcto).
        // PDF-EXTRACT-2: las líneas de ALBARÁN se excluyen de la búsqueda —
        // "Albarán nº: 2740 Fecha: 20/03/2026" (Forjados) ganaba a la fecha
        // real de la factura ("24-mar.-2026").
        // AMZ-NUM: un IMPORTE ("27.90", "1.205,68") nunca es un nº de
        // factura. Con el texto revuelto de algunas de Amazon la cascada
        // acababa cogiendo un precio; mejor vacío que un número falso.
        if (invoiceNumber != null
                && invoiceNumber.trim().matches("-?\\d{1,3}(?:[.,]\\d{3})*[.,]\\d{2}")) {
            invoiceNumber = null;
        }
        // AMZ-NUM: en las facturas de Amazon (venda Amazon EU o un vendedor
        // tercero) el nº SIEMPRE tiene la forma "ES6" + 9-11 alfanuméricos
        // (ES6N7VC7AEUS, ES6013CKF4GAZS). Si el texto viene revuelto y la
        // cascada no lo encontró, se busca por esa forma.
        if (text.toLowerCase().contains("amazon")
                && (invoiceNumber == null || !AMAZON_INVOICE_NO.matcher(invoiceNumber).matches())) {
            Matcher am = AMAZON_INVOICE_NO.matcher(text);
            if (am.find()) invoiceNumber = am.group();
        }
        String textForDate = text.replaceAll("(?iu)[^\\n]*albar[\\u00e1a]n[^\\n]*", "");
        LocalDate invoiceDate = findInvoiceDateLabeled(textForDate);
        if (invoiceDate == null) invoiceDate = findFirstDate(textForDate);
        if (invoiceDate == null) invoiceDate = findFirstNamedDate(textForDate);
        if (invoiceDate == null) invoiceDate = findMonthYearFallback(textForDate);

        // 6. Importes — cascada:
        //    a) Tabla "BASE IMPONIBLE | %IVA | CUOTA | TOTAL" (facturas
        //       de software estándar tipo Bloques Los Llanos).
        //    b) Tabla Amazon "IVA % | Precio total (IVA excluido) | IVA"
        //       con filas "21%  21,73  4,56" + "Total  21,73  4,56" +
        //       "Total  26,29".
        //    c) Etiquetas + ventana (fallback).
        TotalsRow totals = findTotalsTable(text);
        if (totals == null) {
            totals = findAmazonTotalsTable(text);
        }
        if (totals == null) {
            totals = findSolredTotalsRow(text);
        }
        if (totals == null) {
            // PDF-EXTRACT-2: "Desglose de Impuestos: Impuesto 6,21 € al 21%
            // sobre 29,59 €" (Hermanos Arenas) — la frase trae cuota, % y
            // base explícitos aunque la tabla de totales salga corrupta.
            totals = findDesgloseTotals(text);
        }
        if (totals == null) {
            // PDF-EXTRACT-1: última red — línea cuyos números cumplen la
            // aritmética base(+pct|+cuota[−ret]) = total.
            totals = findArithmeticTotalsRow(text);
        }
        BigDecimal base, vatPct, vatAmount, total;
        if (totals != null && totals.total != null) {
            base = totals.base;
            vatPct = totals.vatPercent;
            vatAmount = totals.vatAmount;
            total = totals.total;
        } else {
            total = findAmountForLabel(layout, text, TOTAL_LABEL, true);
            base = findAmountForLabel(layout, text, BASE_LABEL, true);
            vatAmount = findAmountForLabel(layout, text, VAT_AMOUNT_LABEL, false);
            vatPct = findVatPercent(text);
            // PDF-EXTRACT-2: totales en VERTICAL sin etiqueta de base
            // (presupuesto/factura artesanal tipo A-024: "TOTAL ... 2.511,15" /
            // "10 % I.V.A ... 251,11" / "2.762,26" en líneas separadas). Con la
            // cuota y el % localizados, buscamos el par (base, total) del
            // documento que cumpla base×pct≈cuota y base+cuota≈total.
            TotalsRow vertical = findVerticalTotals(text, vatAmount, vatPct);
            if (vertical != null) {
                boolean incoherent = base == null || total == null
                        || base.add(vatAmount == null ? BigDecimal.ZERO : vatAmount)
                                .subtract(total).abs()
                                .compareTo(new BigDecimal("0.02")) > 0;
                if (incoherent) {
                    base = vertical.base;
                    total = vertical.total;
                }
            }
        }
        BigDecimal retentionAmount = findAmountForLabel(layout, text, RETENTION_LABEL, false);

        // 6.5 Deducción de IVA por aritmética si no salieron buenos:
        //
        //   Si tenemos BASE y TOTAL pero IVA falta o es sospechosamente
        //   pequeño respecto al total (probablemente capturó un
        //   importe de línea por error), recalculamos:
        //     vatAmount = total - base
        //     vatPct    = vatAmount * 100 / base
        //
        //   Esto cubre casos como la rectificativa que el usuario nos
        //   reportó: las líneas individuales mostraban 0% de IVA (bug
        //   del emisor) y "TOTAL FACTURA: -701,80" al pie. La regex no
        //   detectaba ni el % ni la cuota correctamente; con
        //   total=-701.80 y base=-580.00 deducimos cuota=-121.80 y
        //   %=21 sin necesidad de leer el dato del PDF.
        if (base != null && total != null) {
            BigDecimal calcVat = total.subtract(base);
            boolean vatLooksWrong = vatAmount == null
                    || (total.signum() != 0
                            && vatAmount.abs().multiply(BigDecimal.valueOf(10))
                                    .compareTo(total.abs()) < 0
                            && calcVat.abs().multiply(BigDecimal.valueOf(10))
                                    .compareTo(total.abs()) > 0);
            if (vatLooksWrong) vatAmount = calcVat;
            if (base.signum() != 0
                    && (vatPct == null || vatPct.signum() == 0)) {
                vatPct = vatAmount.multiply(BigDecimal.valueOf(100))
                        .divide(base, 0, java.math.RoundingMode.HALF_UP);
                if (vatPct.signum() < 0) vatPct = vatPct.negate();
            }
        }

        // 7. Validación cruzada base + iva ≈ total (±0,02 €)
        Confidence confidence = crossCheck(base, vatAmount, total, retentionAmount);

        // 8. Receptor (destinatario) — clave en facturas DE VENTA donde
        //    el emisor es el propio empresario y el receptor es a quien
        //    se le vendió.
        //
        //    Estrategia en cascada:
        //      a) RD 1619/2012 art. 6: en facturas españolas el emisor
        //         va en la mitad IZQUIERDA y el receptor en la mitad
        //         DERECHA de la página. Usamos coordenadas X del layout
        //         para encontrar el NIF que cae en la mitad derecha.
        //         Cobertura ~95% de facturas legales.
        //      b) Si no hay layout o no hay NIF en mitad derecha,
        //         caemos a búsqueda por etiqueta ("Cliente:", "Factura a:"
        //         etc.) sobre texto plano.
        String[] receiver = guessReceiverByLayout(layout, emitterNif);
        if (receiver == null || (receiver[0] == null && receiver[1] == null)) {
            receiver = guessReceiver(text, allNifs, allEuVat, emitterNif);
        }
        String receiverNif = receiver[0];
        String receiverName = receiver[1];

        // 9. Rectificativa — dos señales independientes:
        //    a) TEXTO: cabecera dice "FACTURA RECTIFICATIVA", "Nota de
        //       abono", "Credit note", "Abono sobre"… Patrón RECTIFYING_PATTERN.
        //    b) TOTAL NEGATIVO: por contabilidad, una factura
        //       rectificativa SIEMPRE lleva el total < 0 (es un abono
        //       al cliente). OJO: una factura normal puede llevar UNA
        //       línea en negativo (descuento puntual) pero el TOTAL
        //       sigue siendo positivo. Por eso miramos el TOTAL, no
        //       línea por línea.
        //
        //    Marcamos rectificativa si CUALQUIERA de las dos señales
        //    matchea. La señal de total negativo cubre el caso
        //    frecuente de PDFs sin la palabra "rectificativa" en la
        //    cabecera (algunos editores la imprimen como "FACTURA"
        //    a secas con totales en rojo/negativo).
        String headForRect = text.length() > 600 ? text.substring(0, 600) : text;
        boolean rectifyingByText = RECTIFYING_PATTERN.matcher(headForRect).find();
        boolean rectifyingByTotal = total != null && total.signum() < 0;
        boolean rectifying = rectifyingByText || rectifyingByTotal;
        String rectifiedNumber = null;
        if (rectifying) {
            Matcher rm = RECTIFIED_ORIGINAL_PATTERN.matcher(text);
            if (rm.find()) rectifiedNumber = rm.group(1).trim();
        }

        // 10. PDF-EXTRACT-2: concepto — primer concepto del detalle de líneas.
        String concept = findConcept(text, own);

        return new ExtractionResult(
                allNifs, emitterNif, supplierName, invoiceNumber, invoiceDate,
                base, vatPct, vatAmount, total,
                hashOf(originalBytes), confidence, head,
                receiverNif, receiverName, rectifying, rectifiedNumber, concept
        );
    }

    /**
     * Detecta receptor usando posición X/Y del layout.
     *
     * <p>Aprovecha la convención legal del RD 1619/2012 art. 6: en
     * facturas españolas el bloque del emisor va a la izquierda y el
     * del receptor a la derecha de la página. Buscamos en las primeras
     * 20 líneas (cabecera) y nos quedamos con:
     * <ol>
     *   <li>El NIF cuyo span esté en la mitad derecha (x > pageWidth/2)
     *       y NO sea el emisor.</li>
     *   <li>El nombre = primera línea con contenido en la mitad derecha
     *       de la cabecera que no sea dirección/teléfono/etiqueta.</li>
     * </ol>
     *
     * @return {@code String[]{nif, name}} o null si no hay layout.
     */
    /**
     * Detecta el NIF del emisor usando coordenadas X (RD 1619/2012):
     * busca un NIF en la mitad IZQUIERDA de la cabecera. Cobertura
     * ~95% de facturas legales españolas, independiente del software
     * emisor.
     *
     * <p>Razón por la que existe: cuando el text plano se reconstruye
     * línea-a-línea (Y), en facturas con 2 columnas el NIF del
     * CLIENTE (esquina superior-derecha) acaba apareciendo ANTES en
     * el texto que el NIF del EMISOR (mitad-izquierda, más abajo).
     * Las cascadas textuales "primer NIF antes del receptor" caen
     * en ese orden y devuelven el NIF del cliente como emisor.
     */
    private String guessEmitterByLayout(LayoutDocument layout) {
        if (layout == null || layout.pages().isEmpty()) return null;
        LayoutDocument.LayoutPage page = layout.pages().get(0);
        if (page == null || page.lines().isEmpty()) return null;
        float pageWidth = page.width();
        if (pageWidth <= 0) return null;
        float midX = pageWidth * 0.50f; // emisor a la izquierda: <50%

        Pattern nifPat = Pattern.compile(
                "\\b([XYZ]?\\d{7,8}\\s?[A-HJ-NP-TV-Z]|" +
                "[A-HJ-NP-SUVW]\\d{7}\\s?[0-9A-J])\\b");

        int headLines = Math.min(35, page.lines().size());
        for (int i = 0; i < headLines; i++) {
            LayoutDocument.LayoutLine line = page.lines().get(i);
            // Recolectamos los spans con x < midX (mitad izquierda).
            StringBuilder left = new StringBuilder();
            for (LayoutDocument.LayoutSpan span : line.spans()) {
                if (span.x() >= midX) continue;
                if (left.length() > 0) left.append(' ');
                left.append(span.text());
            }
            String s = left.toString();
            if (s.isBlank()) continue;
            Matcher m = nifPat.matcher(s);
            if (m.find()) return cleanNif(m.group(1));
        }
        return null;
    }

    /**
     * Detecta el número de factura usando layout. Estrategia:
     * <ol>
     *   <li>Busca la línea de cabecera que contenga la palabra
     *       "FACTURA" / "Nº" / "INVOICE".</li>
     *   <li>En esa línea o en las 2 siguientes, busca un token
     *       alfanumérico que parezca número (al menos un dígito,
     *       entre 3 y 40 chars).</li>
     *   <li>Descarta tokens que sean fechas (dd/mm/yyyy), CIFs,
     *       o palabras puras como "FACTURA".</li>
     * </ol>
     *
     * <p>Útil cuando la regex textual falla por:
     * <ul>
     *   <li>Carácter "º" que no es ni U+00BA ni U+00B0</li>
     *   <li>Etiqueta y valor en líneas separadas con > 1 newline</li>
     *   <li>Espacios irregulares entre etiqueta y número</li>
     * </ul>
     */
    private String guessInvoiceNumberByLayout(LayoutDocument layout) {
        if (layout == null || layout.pages().isEmpty()) return null;
        LayoutDocument.LayoutPage page = layout.pages().get(0);
        if (page == null || page.lines().isEmpty()) return null;

        int headLines = Math.min(20, page.lines().size());
        // Etiqueta de cabecera de factura.
        Pattern labelPat = Pattern.compile(
                "(?i)\\b(?:n[\\u00ba\\u00b0\\u2070]\\.?\\s*(?:factura|fact|fra|documento)?" +
                "|factura\\s*n[\\u00ba\\u00b0\\u2070]?" +
                "|invoice\\s*(?:no|#|number)?" +
                "|n[uú]mero\\s+factura" +
                // AMZ-NUM 2026-12-19: Amazon pone "Número de la factura
                // ES61KRQ8AEUD" (vendedor tercero) o "Número del documento
                // ES6N7VC7AEUS" (vende Amazon EU).
                "|n[uú]mero\\s+de\\s+la\\s+factura" +
                "|n[uú]mero\\s+del\\s+documento" +
                "|nro\\.?\\s*factura?" +
                "|num\\.?\\s*factura?" +
                ")\\b");
        // Candidato a nº de factura: empieza letra/dígito, acaba letra/dígito,
        // al menos un dígito, separadores típicos en medio.
        Pattern tokenPat = Pattern.compile(
                "\\b([A-Z0-9](?=[A-Z0-9\\-/_.]{1,38}[A-Z0-9])[A-Z0-9\\-/_.]{1,38}[A-Z0-9])\\b");
        // Patrón de fecha que descartamos (dd/mm/yyyy, dd-mm-yy, yyyy-mm-dd…)
        Pattern datePat = Pattern.compile(
                "^(\\d{1,4}[\\-/\\.]\\d{1,2}[\\-/\\.]\\d{1,4})$");

        // PDF-EXTRACT-2: etiquetas "Nº <cosa>" que NO son el nº de factura.
        // "Nº Cliente: 1391" (Forjados) devolvía 1391 como nº de factura.
        Pattern notInvoiceAfterLabel = Pattern.compile(
                "(?iu)^\\s*:?\\s*(?:de\\s+)?(?:cliente|cuenta|pedido|proveedor|" +
                // AMZ-NUM: "Nº de referencia de pago T6hw1Oy..." de Amazon NO
                // es el nº de factura (se cogía en todas las de Amazon).
                "referencia|colegiado|operaci[\\u00f3o]n|o\\.?\\s*r\\.?)\\b");
        Pattern albaranBefore = Pattern.compile("(?iu)albar[\\u00e1a]n\\s*$");
        // SCAN-2: "C/HERRERIA Nº59" — el "Nº" de una dirección (calle,
        // avenida, plaza...) no es el de la factura. Cogía el 59 (corto, se
        // descarta) y luego el código postal de la línea siguiente.
        Pattern streetBefore = Pattern.compile(
                "(?iu)(?:\\bc/|\\bcalle\\b|\\bavda\\b|\\bavenida\\b|\\bplaza\\b|\\bpza\\b|" +
                "\\bpaseo\\b|\\bctra\\b|\\bcarretera\\b|\\bcamino\\b|\\bpol[\\u00edi]gono\\b)[^\\n]*$");

        for (int i = 0; i < headLines; i++) {
            LayoutDocument.LayoutLine line = page.lines().get(i);
            String text = line.text();
            Matcher lm = labelPat.matcher(text);
            int labelEnd = -1;
            while (lm.find()) {
                // Saltar "Albarán nº ..." y "Nº Cliente/Cuenta/Pedido...".
                if (albaranBefore.matcher(text.substring(0, lm.start())).find()) continue;
                if (streetBefore.matcher(text.substring(0, lm.start())).find()) continue;
                if (notInvoiceAfterLabel.matcher(text.substring(lm.end())).find()) continue;
                labelEnd = lm.end();
                break;
            }
            // PDF-EXTRACT-2: cabecera "FACTURA <col>" a INICIO de línea (sin
            // "nº"): "FACTURA  Fecha" / "FACTURA: A-024". El valor va en la
            // misma línea o en la(s) siguiente(s). Anclado a inicio para no
            // disparar con "TOTAL FACTURA".
            if (labelEnd < 0) {
                Matcher bare = Pattern.compile("(?i)^\\s*factura\\b[:\\s]*").matcher(text);
                if (bare.find()) labelEnd = bare.end();
            }
            if (labelEnd < 0) continue;
            // 1) Tras la etiqueta, intenta matchear un token en la
            //    misma línea.
            String afterLabel = text.substring(labelEnd);
            String candidate = pickInvoiceNumberToken(afterLabel,
                    tokenPat, datePat);
            if (candidate != null) return candidate;
            // 2) Si la misma línea no tiene token, prueba las 2 líneas
            //    siguientes (caso etiqueta / valor en líneas distintas).
            for (int j = i + 1; j < Math.min(headLines, i + 3); j++) {
                String next = page.lines().get(j).text();
                candidate = pickInvoiceNumberToken(next, tokenPat, datePat);
                if (candidate != null) return candidate;
            }
        }
        return null;
    }

    /** Selecciona el primer token de la línea que parezca nº de factura. */
    private String pickInvoiceNumberToken(String text, Pattern tokenPat,
                                            Pattern datePat) {
        String up = text.toUpperCase();
        Matcher tm = tokenPat.matcher(up);
        while (tm.find()) {
            String cand = tm.group(1).trim();
            if (cand.length() < 3) continue;
            if (!cand.matches(".*\\d.*")) continue; // sin dígitos
            if (datePat.matcher(cand).matches()) continue; // fecha
            if (isInvoiceNumberNoise(cand)) continue; // palabra suelta
            // PDF-EXTRACT-2: nº partido por espacio tras el guion —
            // "A26- 628" (Forjados) tokeniza como "A26"; pegamos el resto
            // si lo que sigue es "- <dígitos>".
            Matcher glue = Pattern.compile("^\\s?-\\s?(\\d{2,8})(?!\\d)")
                    .matcher(up.substring(tm.end()));
            if (glue.find()) {
                String glued = cand + "-" + glue.group(1);
                if (!datePat.matcher(glued).matches()) return glued;
            }
            return cand;
        }
        return null;
    }

    private String[] guessReceiverByLayout(LayoutDocument layout, String emitterNif) {
        if (layout == null || layout.pages().isEmpty()) return null;
        LayoutDocument.LayoutPage page = layout.pages().get(0);
        if (page == null || page.lines().isEmpty()) return null;
        float pageWidth = page.width();
        if (pageWidth <= 0) return null;
        // 40% del ancho: pilla bloques de cliente algo corridos a la
        // izquierda. Bastante permisivo.
        float midX = pageWidth * 0.40f;

        // NIF tolerante a espacio entre dígitos y letra de control
        // ("24259998 N", "B1234567 8"…).
        Pattern nifPat = Pattern.compile(
                "\\b([XYZ]?\\d{7,8}\\s?[A-HJ-NP-TV-Z]|" +
                "[A-HJ-NP-SUVW]\\d{7}\\s?[0-9A-J])\\b");

        int totalLines = page.lines().size();
        int headLines = Math.min(35, totalLines);
        String emitterNifClean = emitterNif == null ? null : cleanNif(emitterNif);

        // 1) Buscar NOMBRE primero — más fácil porque la primera línea
        //    no vacía de la mitad derecha que parece nombre suele ser
        //    el cliente. Recorremos la cabecera desde arriba.
        String name = null;
        int nameLineIdx = -1;
        for (int i = 0; i < headLines; i++) {
            String s = collectRightHalf(page.lines().get(i), midX);
            if (isReceiverNameCandidate(s)) {
                name = trimName(s);
                nameLineIdx = i;
                break;
            }
        }

        // 2) Buscar NIF — el nombre del cliente es el ancla más fiable.
        //    Una vez localizado el nombre, el NIF SIEMPRE está en las
        //    siguientes 1-6 líneas (caso típico: nombre arriba, NIF
        //    debajo, dirección debajo del NIF).
        //
        //    IMPORTANTE: restringimos a la MITAD DERECHA (mismo midX
        //    que el nombre) para evitar pillar el NIF del emisor de
        //    la mitad izquierda cuando guessEmitterByLayout falló y
        //    el filtro por "emitterNifClean" no es fiable.
        String nif = null;
        if (nameLineIdx >= 0) {
            int end = Math.min(headLines, nameLineIdx + 8);
            for (int i = nameLineIdx; i < end; i++) {
                String rightLine = collectRightHalf(page.lines().get(i), midX);
                Matcher m = nifPat.matcher(rightLine);
                while (m.find()) {
                    String cand = cleanNif(m.group(1));
                    if (emitterNifClean != null
                            && cand.equalsIgnoreCase(emitterNifClean)) continue;
                    nif = cand;
                    break;
                }
                if (nif != null) break;
            }
        }
        // 3) Fallback: si no encontramos nombre o NIF por proximidad,
        //    rastreamos toda la cabecera en mitad derecha por NIF.
        if (nif == null) {
            for (int i = 0; i < headLines; i++) {
                LayoutDocument.LayoutLine line = page.lines().get(i);
                String rightLine = collectRightHalf(line, midX);
                Matcher m = nifPat.matcher(rightLine);
                while (m.find()) {
                    String cand = cleanNif(m.group(1));
                    if (emitterNifClean != null
                            && cand.equalsIgnoreCase(emitterNifClean)) continue;
                    nif = cand;
                    break;
                }
                if (nif != null) break;
            }
        }

        if (nif == null && name == null) return null;
        return new String[]{nif, name};
    }

    /** Concatena los spans de una línea cuya x >= midX. */
    private String collectRightHalf(LayoutDocument.LayoutLine line, float midX) {
        StringBuilder right = new StringBuilder();
        for (LayoutDocument.LayoutSpan span : line.spans()) {
            if (span.x() < midX) continue;
            if (right.length() > 0) right.append(' ');
            right.append(span.text());
        }
        return right.toString().trim();
    }

    /**
     * Decide si una línea de la mitad derecha puede ser el NOMBRE
     * del receptor. Descartamos:
     * <ul>
     *   <li>Etiquetas de cabecera ("Nº FACTURA", "Fecha", "Date",
     *       "Invoice no", "Página")</li>
     *   <li>Líneas con muchos dígitos (= número de factura, fecha, CP)</li>
     *   <li>Direcciones (C/, Avda., Calle, número de portal)</li>
     *   <li>Email, teléfono, web</li>
     *   <li>Etiquetas tipo "NIF:" / "CIF:" — vienen antes del valor</li>
     * </ul>
     */
    private boolean isReceiverNameCandidate(String s) {
        if (s == null || s.length() < 4) return false;
        String up = s.toUpperCase();
        // Cabeceras típicas en la mitad derecha de la página.
        if (up.matches(".*\\b(N[\\u00ba\\u00b0]?\\s*(FACTURA|FRA|FACT|DOCUMENTO|INVOICE|" +
                "OPERACI[OÓ]N))\\b.*")) return false;
        if (up.matches(".*\\b(FECHA|FECHA\\s+FACTURA|FECHA\\s+EMISI[OÓ]N|" +
                "DATE|INVOICE\\s+DATE|EMISI[OÓ]N)\\b.*")) return false;
        if (up.matches(".*\\b(PAGINA|P[ÁA]GINA|PAGE)\\b.*")) return false;
        if (up.matches(".*\\b(VENCIMIENTO|DUE\\s+DATE|FORMA\\s+DE\\s+PAGO|" +
                "MEDIO\\s+DE\\s+PAGO|PAYMENT)\\b.*")) return false;
        // Etiquetas de NIF/CIF (vienen antes del valor).
        if (up.matches("(?:NIF|CIF|NIE|TAX\\s+ID|VAT)\\s*:?\\s*$")) return false;
        // Direcciones obvias.
        if (up.matches("^(C/|C\\.|CALLE|AVDA\\.?|AVENIDA|PLAZA|PLZA\\.?|" +
                "PASEO|PASAJE|RONDA|TRAVES[ÍI]A|CTRA\\.?|CARRETERA)\\s.*")) return false;
        // Códigos postales (5 dígitos + ciudad).
        if (up.matches("^\\d{5}\\s+.*")) return false;
        // Email/web/tel.
        if (up.contains("@") || up.contains("HTTP") || up.contains("WWW.")) return false;
        if (up.matches(".*\\b(TEL[E]?F\\.?|TLF\\.?|TEL\\.?|M[OÓ]VIL|MOBILE|FAX)\\b.*")) return false;
        // Demasiados dígitos → no es un nombre.
        long digits = up.chars().filter(Character::isDigit).count();
        if (digits > 3) return false;
        // Al menos 2 palabras alfabéticas razonables (nombre + apellido)
        // — descarta "FACTURA", "España", líneas de una sola palabra.
        String[] words = s.trim().split("\\s+");
        int alphaWords = 0;
        for (String w : words) if (w.matches("[A-Za-z\\u00c0-\\u017f.'-]{2,}")) alphaWords++;
        if (alphaWords < 2) return false;
        return true;
    }

    private String trimName(String s) {
        String t = s.trim();
        // Quitar etiquetas tipo "Cliente:", "Razón social:" al principio.
        t = t.replaceFirst("(?i)^\\s*(?:cliente|destinatario|raz[\\u00f3o]n\\s+social|" +
                "facturar?\\s+a|para)\\s*:?\\s*", "");
        return t.length() > 120 ? t.substring(0, 120) : t;
    }

    /** Normaliza el NIF: quita espacios, puntos y guiones ("24.259.998-N" → "24259998N"). */
    private String cleanNif(String s) {
        if (s == null) return null;
        return s.replaceAll("[\\s.\\-]+", "").toUpperCase();
    }

    /**
     * Busca el NIF + nombre del DESTINATARIO de la factura.
     * Estrategia: localiza un label de receptor ("Cliente:", "Factura a:",
     * "Destinatario:"…) y a partir de su posición busca un NIF distinto
     * del emisor en una ventana corta. El nombre suele estar en la línea
     * inmediatamente posterior al label o pegado al NIF.
     *
     * @return {@code String[]{nif, name}} — cualquiera puede ser null.
     */
    private String[] guessReceiver(String text, List<String> allNifs,
                                     List<String> allEuVat, String emitterNif) {
        if (text == null || text.isBlank()) return new String[]{null, null};
        Matcher recv = RECEIVER_LABEL.matcher(text);
        if (!recv.find()) {
            // Sin etiqueta clara de receptor → NO inferimos.
            //
            // El fallback "segundo NIF distinto del emisor" parecía
            // razonable pero es peligroso: en facturas donde los datos
            // del cliente aparecen ARRIBA (formato común español),
            // guessEmitterNif se confunde y devuelve el NIF del
            // cliente como emisor. Entonces el fallback aquí
            // devolvería el NIF del emisor real como receptor, y la
            // UI acaba pintando al emisor (Benjamin) como cliente.
            //
            // Mejor dejar nulls: la UI muestra los campos vacíos y el
            // usuario los rellena en 5 segundos. Es preferible vacío
            // y correcto que auto-rellenado con el dato equivocado.
            return new String[]{null, null};
        }
        int start = recv.end();
        // Ventana de 400 chars tras el label: ahí debe estar el NIF y el
        // nombre del receptor.
        int end = Math.min(text.length(), start + 400);
        String window = text.substring(start, end);

        // 1) Buscar primer NIF en la ventana que NO sea el del emisor.
        String nif = null;
        Pattern nifPat = Pattern.compile(
                "\\b([XYZ0-9][0-9]{7}[A-Z]|[A-HJ-NP-SUVW][0-9]{7}[0-9A-J])\\b");
        Matcher m = nifPat.matcher(window);
        while (m.find()) {
            String candidate = m.group(1).toUpperCase();
            if (emitterNif == null || !candidate.equalsIgnoreCase(emitterNif)) {
                nif = candidate;
                break;
            }
        }

        // 2) Buscar nombre — primera línea no vacía tras el label, o tras
        //    el NIF si lo encontramos.
        String name = null;
        String afterLabel = window.replaceFirst("^\\s*:?\\s*", "");
        for (String line : afterLabel.split("\\r?\\n")) {
            String s = line.trim();
            if (s.isEmpty()) continue;
            // Saltar líneas que sean solo un NIF o números.
            if (nifPat.matcher(s).matches()) continue;
            if (s.matches("^[\\d\\s\\-/]+$")) continue;
            // Saltar líneas que contengan el emisor (evita falsos positivos).
            if (emitterNif != null && s.toUpperCase().contains(emitterNif)) continue;
            // Saltar etiquetas frecuentes.
            if (s.matches("(?i).*\\b(direccion|address|c\\.p\\.|cp|telef|tel|email|@|nif|cif).*")) continue;
            // Recortar al primer NIF inline si está presente.
            Matcher inline = nifPat.matcher(s);
            if (inline.find()) {
                s = s.substring(0, inline.start()).trim();
                if (s.isEmpty()) continue;
            }
            // Limitar a una longitud razonable.
            if (s.length() > 120) s = s.substring(0, 120);
            name = s;
            break;
        }
        // Fallback de nombre: si tenemos el NIF del receptor por la
        // ventana pero no pudimos extraer el nombre de la misma
        // ventana, lo buscamos en las líneas adyacentes al NIF en
        // TODO el documento. Esto es seguro porque el NIF lo
        // confirmamos dentro de la ventana de etiqueta — solo
        // extendemos la búsqueda del nombre.
        //
        // NO hacemos fallback del NIF a "primer NIF distinto del
        // emisor" porque si guessEmitterNif se equivocó, devolvemos
        // al emisor real como cliente.
        if (name == null && nif != null) name = guessNameNearNif(text, nif);
        return new String[]{nif, name};
    }

    /**
     * De la lista completa de NIFs detectados en el documento, devuelve
     * el primero que NO sea el emisor.
     *
     * <p>Reservado para uso futuro — actualmente NO se usa como fallback
     * porque si guessEmitterNif se equivocó (caso común cuando los
     * datos del cliente salen arriba), este "fallback" devuelve al
     * emisor real como cliente, lo que rompe el concepto generado.
     */
    @SuppressWarnings("unused")
    private String pickReceiverNifFromList(List<String> allNifs, String emitterNif) {
        if (allNifs == null) return null;
        for (String n : allNifs) {
            if (n == null) continue;
            if (emitterNif != null && n.equalsIgnoreCase(emitterNif)) continue;
            return n.toUpperCase();
        }
        return null;
    }

    /**
     * Busca un nombre razonable en las líneas que rodean a un NIF dado.
     * Útil cuando tenemos el NIF del receptor por fallback pero no
     * sabemos qué etiqueta lo precede.
     *
     * <p>Estrategia: el nombre suele estar 0-3 líneas ANTES del NIF
     * (cabecera del bloque cliente) o en la MISMA línea pegado al NIF.
     */
    private String guessNameNearNif(String text, String nif) {
        if (text == null || nif == null) return null;
        int idx = text.toUpperCase().indexOf(nif.toUpperCase());
        if (idx < 0) return null;

        // 1) Línea con el NIF inline: el nombre puede ir antes del NIF.
        int lineStart = Math.max(0, text.lastIndexOf('\n', idx - 1) + 1);
        int lineEnd = text.indexOf('\n', idx);
        if (lineEnd < 0) lineEnd = text.length();
        String sameLine = text.substring(lineStart, idx).trim();
        if (sameLine.length() >= 3 && looksLikeName(sameLine)) {
            return sameLine.length() > 120 ? sameLine.substring(0, 120) : sameLine;
        }

        // 2) 0-3 líneas anteriores: bloque de razón social arriba del NIF.
        String head = text.substring(0, lineStart);
        String[] prevLines = head.split("\\r?\\n");
        for (int i = prevLines.length - 1; i >= 0 && i >= prevLines.length - 4; i--) {
            String s = prevLines[i].trim();
            if (s.isEmpty()) continue;
            if (!looksLikeName(s)) continue;
            return s.length() > 120 ? s.substring(0, 120) : s;
        }
        return null;
    }

    /**
     * Heurística mínima para decidir si una línea parece un nombre /
     * razón social (no una dirección, código postal, teléfono…).
     */
    private boolean looksLikeName(String s) {
        if (s == null || s.length() < 3) return false;
        // Demasiados dígitos = código postal o ID.
        long digits = s.chars().filter(Character::isDigit).count();
        if (digits > s.length() / 3) return false;
        // Etiquetas frecuentes a descartar.
        if (s.matches("(?i).*\\b(direccion|address|c\\.?\\s*p\\.?|telef|tel\\.?|" +
                "email|@|nif|cif|d\\.?n\\.?i\\.?|iban|cuenta|web|http|www\\.)\\b.*")) return false;
        // Al menos una letra.
        if (!s.matches(".*[A-Za-z\\u00c0-\\u017f].*")) return false;
        return true;
    }

    /** Marcadores de dirección/contacto donde CORTAR un nombre que arrastra columnas. */
    private static final Pattern NAME_TRAILING_ADDRESS = Pattern.compile(
            "(?i)\\s+(C/|C\\.\\s|CALLE\\b|AVDA\\.?\\b|AVENIDA\\b|PLAZA\\b|PLZA\\.?\\b|" +
            "PASEO\\b|CTRA\\.?\\b|CARRETERA\\b|CMNO\\.?\\b|CAMINO\\b|POL[IÍ]G\\.?\\b|" +
            "TLF\\.?\\b|TEL[EÉ]?F?\\.?\\b|FAX\\b|EMAIL\\b|D\\.?N\\.?I\\.?\\b|NIF\\b|CIF\\b).*$");

    /**
     * PDF-EXTRACT-2 — nombre del proveedor buscándolo alrededor del NIF del
     * EMISOR. El NIF puede estar impreso con separadores ("24 259 998 N"),
     * así que se localiza con una regex flexible construida desde el NIF
     * limpio. El nombre es el prefijo de la misma línea o la primera línea
     * anterior que parezca nombre; se corta lo que sea dirección/contacto.
     */
    String findSupplierNameNearNif(String text, String emitterNif, OwnParty own) {
        if (text == null || emitterNif == null) return null;
        String clean = cleanNif(emitterNif);
        StringBuilder flex = new StringBuilder();
        for (int i = 0; i < clean.length(); i++) {
            if (i > 0) flex.append("[\\s.\\-]{0,2}");
            flex.append(Pattern.quote(String.valueOf(clean.charAt(i))));
        }
        Matcher m = Pattern.compile("(?i)" + flex).matcher(text);
        if (!m.find()) return null;
        int idx = m.start();
        int lineStart = Math.max(0, text.lastIndexOf('\n', idx - 1) + 1);
        // 1) Prefijo de la misma línea ("MIGUEL MARTIN D.N.I. 24 259 998 N").
        String sameLine = cleanupNameCandidate(text.substring(lineStart, idx));
        if (sameLine != null && looksLikeName(sameLine) && !isJunkSupplierName(sameLine, own)) {
            return sameLine;
        }
        // 2) 1-3 líneas anteriores.
        String head = text.substring(0, lineStart);
        String[] prev = head.split("\\r?\\n");
        for (int i = prev.length - 1; i >= 0 && i >= prev.length - 3; i--) {
            String cand = cleanupNameCandidate(prev[i]);
            if (cand != null && looksLikeName(cand) && !isJunkSupplierName(cand, own)) {
                return cand;
            }
        }
        return null;
    }

    /** Recorta dirección/contacto arrastrados por columnas y limita longitud. */
    private String cleanupNameCandidate(String s) {
        if (s == null) return null;
        String t = NAME_TRAILING_ADDRESS.matcher(s.trim()).replaceAll("");
        t = t.trim();
        if (t.length() < 4) return null;
        // Boilerplate mercantil o texto GLUEADO sin espacios (pie de Solred:
        // "SolredSA,inscritaenelReg.Merc.deMadrid...") — no es un nombre.
        if (t.matches("(?iu).*(inscrita|registro\\s+merc|reg\\.\\s*merc).*")) return null;
        // 40: deja pasar razones sociales largas legítimas (el vendedor chino
        // de Amazon "shenzhenshimoankejiyouxiangongsi", 32 chars) y sigue
        // tirando las líneas glueadas de verdad (>100 chars sin espacios).
        for (String tok : t.split("\\s+")) {
            if (tok.length() > 40) return null;
        }
        return t.length() > 120 ? t.substring(0, 120) : t;
    }

    /**
     * Busca el número de factura en estructura tabla:
     *   Número  Serie  Fecha  Cliente
     *   263274  1      31-05-2026  11755
     *
     * Devuelve el primer entero de la línea siguiente a la cabecera.
     */
    private String findInvoiceNumberInTable(String text) {
        Matcher h = INVOICE_NUMBER_TABLE_HEADER.matcher(text);
        if (!h.find()) return null;
        // Ventana de 200 chars tras la cabecera (puede haber un par de
        // saltos hasta la fila de datos).
        int from = h.end();
        String tail = text.substring(from, Math.min(text.length(), from + 200));
        // Saltar la primera línea (probablemente continuación de cabecera)
        // y buscar la primera línea que empiece por dígitos.
        String[] lines = tail.split("\\n");
        for (String raw : lines) {
            String line = raw.trim();
            Matcher digits = Pattern.compile("^(\\d{2,12})\\b").matcher(line);
            if (digits.find()) {
                return digits.group(1);
            }
        }
        return null;
    }

    /**
     * Detecta la fila de TOTALES bajo una cabecera tipo
     * "SUMA IMPORTES % DTO DTO BASE IMPONIBLE % IVA CUOTA TOTAL A PAGAR".
     *
     * Tras la cabecera (en las siguientes ~3 líneas), busca una línea
     * con varios números separados por espacios y los asigna a base /
     * %iva / cuota / total. La estrategia es robusta porque estos
     * datos siempre están en la última sección del documento y siguen
     * un orden estándar en facturas españolas.
     *
     * @return {@code null} si no hay match; un {@link TotalsRow} con
     *         los campos detectados si encaja.
     */
    private TotalsRow findTotalsTable(String text) {
        Matcher h = TOTALS_TABLE_HEADER.matcher(text);
        if (!h.find()) return null;
        int from = h.end();
        String tail = text.substring(from, Math.min(text.length(), from + 300));
        // La fila de datos suele estar en la primera línea no vacía tras
        // la cabecera. Iteramos por líneas.
        String[] lines = tail.split("\\n");
        for (String raw : lines) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            // Tokenizar todos los números de la línea
            List<String> tokens = new ArrayList<>();
            Matcher m = NUMBER_TOKEN.matcher(line);
            while (m.find()) tokens.add(m.group());
            if (tokens.size() < 3) continue;

            // Heurística: en facturas españolas con cabecera completa
            // (SUMA IMPORTES, % DTO, DTO, BASE IMPONIBLE, % IVA, CUOTA,
            // TOTAL A PAGAR), los campos clave son SIEMPRE los últimos:
            //   ... [N-4]=BASE  [N-3]=%IVA  [N-2]=CUOTA  [N-1]=TOTAL
            //
            // Si la línea tiene menos tokens (sin descuentos), el orden
            // es: BASE %IVA CUOTA TOTAL.
            TotalsRow row = new TotalsRow();
            int n = tokens.size();
            row.total = parseAmount(tokens.get(n - 1));
            row.vatAmount = parseAmount(tokens.get(n - 2));
            row.vatPercent = parseAmount(tokens.get(n - 3));
            row.base = parseAmount(tokens.get(n - 4));
            // Validar coherencia: total > 0 y total = base + vatAmount (±0,05)
            if (row.total == null || row.base == null) continue;
            if (row.total.signum() <= 0) continue;
            if (row.vatAmount != null) {
                BigDecimal sum = row.base.add(row.vatAmount);
                if (sum.subtract(row.total).abs()
                        .compareTo(new BigDecimal("0.05")) > 0) {
                    // Los 4 últimos números no son base/%iva/cuota/total.
                    // Probemos otra alineación (3 tokens BASE + CUOTA + TOTAL
                    // sin %).
                    if (n >= 3) {
                        BigDecimal t = parseAmount(tokens.get(n - 1));
                        BigDecimal q = parseAmount(tokens.get(n - 2));
                        BigDecimal b = parseAmount(tokens.get(n - 3));
                        if (t != null && q != null && b != null
                                && b.add(q).subtract(t).abs()
                                        .compareTo(new BigDecimal("0.05")) <= 0) {
                            row.base = b;
                            row.vatAmount = q;
                            row.total = t;
                            row.vatPercent = null;
                            return row;
                        }
                    }
                    continue;
                }
            }
            return row;
        }
        return null;
    }

    private static final class TotalsRow {
        BigDecimal base;
        BigDecimal vatPercent;
        BigDecimal vatAmount;
        BigDecimal total;
    }

    /**
     * Detector para facturas tipo Solred/Repsol (combustibles):
     *
     *   Total Factura en Euros   169,14   16,91   186,05
     *
     * Estos PDFs no traen cabecera "BASE IMPONIBLE" / "TOTAL". El
     * marcador único es la fila "Total Factura en Euros" con 3
     * importes: base, cuota IVA, total.
     */
    private TotalsRow findSolredTotalsRow(String text) {
        Pattern line = Pattern.compile(
                "(?i)total\\s+factura\\s+en\\s+euros\\s+" +
                "(-?\\d+(?:\\.\\d{3})*[,.]\\d{2})\\s+" +
                "(-?\\d+(?:\\.\\d{3})*[,.]\\d{2})\\s+" +
                "(-?\\d+(?:\\.\\d{3})*[,.]\\d{2})"
        );
        Matcher m = line.matcher(text);
        if (!m.find()) return null;
        TotalsRow row = new TotalsRow();
        row.base = parseAmount(m.group(1));
        row.vatAmount = parseAmount(m.group(2));
        row.total = parseAmount(m.group(3));
        return row;
    }

    /**
     * PDF-EXTRACT-1 — detector ARITMÉTICO de totales (último de la cascada
     * de tablas). No depende de etiquetas: busca la línea cuyos números
     * cumplen la aritmética de una factura. Cubre PDFs/OCR donde la fila de
     * etiquetas y la de valores se separan o se pierden:
     *   "42,31 21.00 51,20"          → base × (1+21/100) = total (SH Asesores)
     *   "588,84 123,66 0,00 712,50€" → base + cuota − ret = total (Forjados)
     *   "402.85 21.00 0.00 84.60 487.45" → base %iva dto cuota total (taller)
     * Recorre de ABAJO arriba (los totales viven al pie) y exige tolerancia
     * ±0,02. Un pct plausible es 0<pct≤30 (tipos de IVA españoles).
     *
     * <p>PDF-EXTRACT-2: los números deben llevar DECIMALES (",dd"/".dd") y
     * no ser fragmento de otro número. Sin eso, "18140, LAZUBIA ... 18140 LA
     * ZUBIA" (código postal, factura del taller) se troceaba en 181+40−181=40
     * y colaba como fila de totales.
     */
    private static final Pattern ARITHMETIC_NUM = Pattern.compile(
            "(?<![\\d.,])(-?\\d{1,3}(?:\\.\\d{3})*[,.]\\d{2})(?!\\d)");

    private TotalsRow findArithmeticTotalsRow(String text) {
        String[] lines = text.split("\\r?\\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String line = lines[i];
            // sin fechas (dd/mm/yyyy o dd-mm-yyyy) que parecerían números
            if (line.matches(".*\\d{1,2}[/-]\\d{1,2}[/-]\\d{2,4}.*")) continue;
            List<BigDecimal> nums = new ArrayList<>();
            Matcher m = ARITHMETIC_NUM.matcher(line);
            while (m.find()) {
                BigDecimal v = parseAmount(m.group(1));
                if (v != null) nums.add(v);
            }
            if (nums.size() < 3 || nums.size() > 5) continue;
            // [base, pct, total] — base×(1+pct/100)≈total
            if (nums.size() == 3) {
                BigDecimal base = nums.get(0), pct = nums.get(1), total = nums.get(2);
                if (pct.signum() > 0 && pct.compareTo(BigDecimal.valueOf(30)) <= 0
                        && base.signum() != 0
                        && approx(base.multiply(BigDecimal.ONE.add(
                                pct.divide(BigDecimal.valueOf(100), 6, java.math.RoundingMode.HALF_UP))), total)) {
                    TotalsRow row = new TotalsRow();
                    row.base = base; row.vatPercent = pct;
                    row.vatAmount = total.subtract(base); row.total = total;
                    return row;
                }
            }
            // [base, cuota, total] — base+cuota≈total (cuota < base)
            if (nums.size() == 3) {
                BigDecimal base = nums.get(0), cuota = nums.get(1), total = nums.get(2);
                if (base.signum() != 0 && cuota.abs().compareTo(base.abs()) < 0
                        && approx(base.add(cuota), total)) {
                    TotalsRow row = new TotalsRow();
                    row.base = base; row.vatAmount = cuota; row.total = total;
                    return row;
                }
            }
            // [base, cuota, ret, total] — base+cuota−ret≈total
            if (nums.size() == 4) {
                BigDecimal base = nums.get(0), cuota = nums.get(1),
                        ret = nums.get(2), total = nums.get(3);
                if (base.signum() != 0 && cuota.abs().compareTo(base.abs()) < 0
                        && ret.signum() >= 0
                        && approx(base.add(cuota).subtract(ret), total)) {
                    TotalsRow row = new TotalsRow();
                    row.base = base; row.vatAmount = cuota; row.total = total;
                    return row;
                }
            }
            // [base, %iva, dto, cuota, total] — fila completa de taller:
            //   base×pct/100≈cuota  Y  base+cuota−dto≈total
            if (nums.size() == 5) {
                BigDecimal base = nums.get(0), pct = nums.get(1), dto = nums.get(2),
                        cuota = nums.get(3), total = nums.get(4);
                if (pct.signum() > 0 && pct.compareTo(BigDecimal.valueOf(30)) <= 0
                        && base.signum() != 0 && dto.signum() >= 0
                        && approx(base.multiply(pct)
                                .divide(BigDecimal.valueOf(100), 2, java.math.RoundingMode.HALF_UP), cuota)
                        && approx(base.add(cuota).subtract(dto), total)) {
                    TotalsRow row = new TotalsRow();
                    row.base = base; row.vatPercent = pct;
                    row.vatAmount = cuota; row.total = total;
                    return row;
                }
            }
            // OCR-UPLOAD — fila [base, cuota IVA, cuota RE] con el TOTAL en la
            // línea siguiente (programas de tienda: "Base Imponible % IVA %
            // RE" / "140,00 21 29,40 0 0,00" / "169,40 Euros"). Solo vale si
            // la línea siguiente trae UN importe que cuadra con la suma.
            if (nums.size() >= 2 && nums.size() <= 3 && i + 1 < lines.length) {
                BigDecimal base = nums.get(0), cuota = nums.get(1);
                BigDecimal re = nums.size() == 3 ? nums.get(2) : BigDecimal.ZERO;
                boolean plausible = base.signum() > 0 && cuota.signum() > 0 && re.signum() >= 0
                        && cuota.compareTo(base.multiply(new BigDecimal("0.30"))) <= 0;
                if (plausible) {
                    for (int k = i + 1; k < lines.length && k <= i + 2; k++) {
                        List<BigDecimal> next = new ArrayList<>();
                        Matcher mn = ARITHMETIC_NUM.matcher(lines[k]);
                        while (mn.find()) {
                            BigDecimal v = parseAmount(mn.group(1));
                            if (v != null) next.add(v);
                        }
                        if (next.isEmpty()) continue;
                        if (next.size() == 1 && approx(base.add(cuota).add(re), next.get(0))) {
                            TotalsRow row = new TotalsRow();
                            row.base = base; row.vatAmount = cuota; row.total = next.get(0);
                            return row;
                        }
                        break;
                    }
                }
            }
        }
        return null;
    }

    /**
     * PDF-EXTRACT-2 — frase "Desglose de Impuestos: Impuesto 6,21 € al 21%
     * sobre 29,59 €" (Hermanos Arenas). El OCR corrompe la tabla de totales
     * ("s1€") pero esta frase trae cuota, % y base legibles. total = base+cuota.
     */
    private TotalsRow findDesgloseTotals(String text) {
        Pattern p = Pattern.compile(
                "(?i)impuestos?\\s+(-?\\d{1,3}(?:\\.\\d{3})*[,.]\\d{2})\\s*\\u20ac?" +
                "\\s+al\\s+(\\d{1,2}(?:[,.]\\d{1,2})?)\\s*%\\s*" +
                "sobre\\s+(-?\\d{1,3}(?:\\.\\d{3})*[,.]\\d{2})");
        Matcher m = p.matcher(text);
        if (!m.find()) return null;
        BigDecimal cuota = parseAmount(m.group(1));
        BigDecimal pct = parseAmount(m.group(2));
        BigDecimal base = parseAmount(m.group(3));
        if (cuota == null || base == null || base.signum() == 0) return null;
        // Sanidad: cuota ≈ base×pct/100 (±0,05 — el OCR redondea raro).
        if (pct != null && base.multiply(pct)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP)
                .subtract(cuota).abs().compareTo(new BigDecimal("0.05")) > 0) {
            return null;
        }
        TotalsRow row = new TotalsRow();
        row.base = base; row.vatPercent = pct; row.vatAmount = cuota;
        row.total = base.add(cuota);
        return row;
    }

    /**
     * PDF-EXTRACT-2 — totales en VERTICAL sin etiqueta de base (factura
     * artesanal tipo presupuesto: "TOTAL PRESUPUESTO ... 2.511,15 €" /
     * "10 % I.V.A ... 251,11 €" / "2.762,26 €" cada uno en su línea). Con la
     * CUOTA (por etiqueta) y opcionalmente el %, busca entre todos los
     * importes del documento un par (base, total) que cumpla:
     *   base × pct/100 ≈ cuota (si hay pct)   y   base + cuota ≈ total.
     */
    private TotalsRow findVerticalTotals(String text, BigDecimal vatAmount, BigDecimal vatPct) {
        // Sin cuota Y % conocidos no hay ancla fiable — cualquier par b+x=t
        // casual colaría. Con ambos, la doble condición es casi inequívoca.
        if (vatAmount == null || vatAmount.signum() == 0) return null;
        if (vatPct == null || vatPct.signum() <= 0) return null;
        List<BigDecimal> amounts = new ArrayList<>();
        Matcher m = ARITHMETIC_NUM.matcher(text);
        while (m.find()) {
            BigDecimal v = parseAmount(m.group(1));
            if (v != null && !amounts.contains(v)) amounts.add(v);
        }
        for (BigDecimal b : amounts) {
            if (b.signum() == 0 || b.abs().compareTo(vatAmount.abs()) <= 0) continue;
            if (vatPct != null && vatPct.signum() > 0) {
                BigDecimal expectedVat = b.multiply(vatPct)
                        .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
                if (expectedVat.subtract(vatAmount).abs()
                        .compareTo(new BigDecimal("0.02")) > 0) continue;
            }
            BigDecimal expectedTotal = b.add(vatAmount);
            for (BigDecimal t : amounts) {
                if (t == b) continue;
                if (expectedTotal.subtract(t).abs()
                        .compareTo(new BigDecimal("0.02")) <= 0) {
                    TotalsRow row = new TotalsRow();
                    row.base = b; row.vatPercent = vatPct;
                    row.vatAmount = vatAmount; row.total = t;
                    return row;
                }
            }
        }
        return null;
    }

    private static boolean approx(BigDecimal a, BigDecimal b) {
        return a.subtract(b).abs().compareTo(new BigDecimal("0.02")) <= 0;
    }

    /**
     * Detector alternativo de totales para facturas tipo Amazon:
     *
     *   IVA % Precio total
     *   (IVA excluido)
     *   IVA
     *   21% 21,73 € 4,56 €
     *   Total 21,73 € 4,56 €
     *   Total 26,29 €
     *
     * Estrategia:
     *   - Detectar cabecera "IVA % … Precio total … IVA" (con saltos).
     *   - Línea con "%" + 2 importes → %IVA, base, cuota.
     *   - Línea siguiente que empiece por "Total" y traiga UN solo
     *     importe → total final.
     */
    private TotalsRow findAmazonTotalsTable(String text) {
        // Estrategia A (anterior, frágil): localizar cabecera "IVA % Precio
        // total (IVA excluido)" y leer las líneas siguientes.
        Pattern header = Pattern.compile(
                "(?i)iva\\s*%[\\s\\S]{0,30}?precio\\s+total[\\s\\S]{0,30}?\\(?iva\\s+excluido"
        );
        Matcher h = header.matcher(text);
        if (h.find()) {
            int from = h.end();
            TotalsRow row = scanAmazonPctLine(text, from, 400);
            if (row != null) return row;
        }
        // Estrategia B (nueva): SIGNATURE — escanear TODAS las líneas en
        //   busca de "<pct>% <importe1> <importe2>" estricto + un
        //   "Total <importe>" cercano que cumpla base+iva ≈ total. Sirve
        //   incluso cuando el layout no preserva la cabecera (PDFs cuyas
        //   columnas se desordenan al extraer).
        return scanAmazonPctLine(text, 0, text.length());
    }

    /**
     * Escanea una ventana de texto buscando la firma de la fila de
     * totales tipo Amazon:
     *
     *   - Una línea cuyo contenido completo sea "<pct>% <base> [€] <iva> [€]"
     *     (3 tokens, estrictos, sin más).
     *   - En las 10 líneas siguientes, una línea "Total <importe> [€]"
     *     con UN solo importe. Si hay varias, nos quedamos con la mayor
     *     (el total final).
     *   - Validación: base + iva ≈ total (±0,10 €). Si no encaja, se
     *     descarta y se intenta la siguiente coincidencia — protege
     *     contra falsos positivos en líneas del cuerpo (descuentos, etc.).
     */
    private TotalsRow scanAmazonPctLine(String text, int fromOffset, int maxChars) {
        String slice = text.substring(fromOffset,
                Math.min(text.length(), fromOffset + maxChars));
        String[] lines = slice.split("\\n");
        Pattern pctLinePattern = Pattern.compile(
                "^(\\d{1,2}(?:[,.]\\d{1,2})?)\\s*%\\s+" +
                "(-?\\d+(?:[.,]\\d{3})*[,.]\\d{2})\\s*\\u20ac?\\s+" +
                "(-?\\d+(?:[.,]\\d{3})*[,.]\\d{2})\\s*\\u20ac?\\s*$"
        );
        // CLAVE: regex ESTRICTA — "Total" + UN solo importe + fin de
        // línea. Descarta filas tipo "Total 35,09 € 7,37 €" (subtotal
        // de la tabla de IVA, que tiene 2 importes) y se queda con la
        // fila "Total 42,46 €" / "Total 26,29 €" del total general.
        Pattern totalLinePattern = Pattern.compile(
                "(?i)^total(?:\\s+pendiente|\\s+factura(?:\\s+en\\s+euros)?|\\s+a\\s+pagar|\\s+general)?\\s+" +
                "(-?\\d+(?:[.,]\\d{3})*[,.]\\d{2})\\s*\\u20ac?\\s*$"
        );
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            Matcher pct = pctLinePattern.matcher(line);
            if (!pct.find()) continue;
            BigDecimal vatPct = parseAmount(pct.group(1));
            BigDecimal base = parseAmount(pct.group(2));
            BigDecimal vat = parseAmount(pct.group(3));
            if (base == null || vat == null) continue;
            // Coherencia interna: la cuota no puede ser mayor que la base
            // (descarta capturas del cuerpo tipo "1 12,99 21%" malalineadas).
            if (vat.compareTo(base) > 0) continue;

            BigDecimal expected = base.add(vat);
            // Buscar "Total <importe único>" en ±10 líneas (Amazon ES
            // a veces pone el total ARRIBA del bloque IVA, otras veces
            // ABAJO — depende del template). Buscamos en ambas
            // direcciones y nos quedamos con el candidato más cercano
            // a base+vat (±0,10 €).
            BigDecimal verifiedTotal = null;
            int from = Math.max(0, i - 10);
            int to = Math.min(lines.length, i + 11);
            for (int j = from; j < to; j++) {
                if (j == i) continue;
                String tline = lines[j].trim();
                Matcher tm = totalLinePattern.matcher(tline);
                if (!tm.find()) continue;
                BigDecimal cand = parseAmount(tm.group(1));
                if (cand == null) continue;
                if (cand.subtract(expected).abs()
                        .compareTo(new BigDecimal("0.10")) <= 0) {
                    verifiedTotal = cand;
                    break;
                }
            }

            TotalsRow row = new TotalsRow();
            row.vatPercent = vatPct;
            row.base = base;
            row.vatAmount = vat;
            // Si encontramos "Total" verificado, lo usamos (más
            // fidedigno al documento). Si no, base+vat es tautológico
            // pero correcto — la firma <pct>% <base> <vat> ya es muy
            // específica de por sí.
            row.total = verifiedTotal != null ? verifiedTotal : expected;
            return row;
        }
        return null;
    }

    // ====================================================================
    //  Heurísticas
    // ====================================================================

    /** Normaliza unicode + OCR fixes + colapsa multispace. */
    private String normalize(String text) {
        if (text == null) return "";
        String s = text;
        for (Pattern[] pair : OCR_FIXES) {
            s = pair[0].matcher(s).replaceAll(pair[1].pattern());
        }
        s = MULTI_SPACE.matcher(s).replaceAll(" ");
        s = s.replace("\r\n", "\n");
        return s;
    }

    private String trimToLines(String text, int maxLines) {
        String[] lines = text.split("\n");
        int n = Math.min(lines.length, maxLines);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(lines[i]).append('\n');
        return sb.toString();
    }

    private List<String> findAll(Pattern p, String text) {
        Set<String> seen = new LinkedHashSet<>();
        Matcher m = p.matcher(text);
        while (m.find()) {
            String v = m.group(1) != null ? m.group(1) : m.group();
            // Normalizamos quitando espacios/puntos/guiones internos para que
            // "24 259 998 N" y "24259998N" sean el mismo NIF en comparaciones.
            seen.add(v.replaceAll("[\\s.\\-]+", "").toUpperCase());
        }
        return new ArrayList<>(seen);
    }

    private String findFirstGroup(Pattern p, String text, int group) {
        Matcher m = p.matcher(text);
        return m.find() ? m.group(group) : null;
    }

    /**
     * Determina si un candidato a "número de factura" es en realidad
     * ruido (la palabra "FACTURA", "INVOICE", "Nº", "DE", "DEL"…). Un
     * número de factura real lleva siempre al menos un dígito.
     */
    private boolean isInvoiceNumberNoise(String s) {
        if (s == null) return true;
        String up = s.toUpperCase().trim();
        if (up.isBlank()) return true;
        // Sin dígitos = palabra, no número.
        if (!up.matches(".*\\d.*")) return true;
        // PDF-EXTRACT-2: una FECHA no es un número de factura. Caso real
        // Solred marzo: "Núm. Factura 01/03/2026 AL 31/03/2026" (el periodo
        // facturado) capturaba "01/03/2026"; el nº real va en la línea
        // siguiente ("Núm. Factura SMP260057590") y lo pilla el 2º pase.
        if (up.matches("\\d{1,4}[\\-/.]\\d{1,2}[\\-/.]\\d{1,4}")) return true;
        // Listas de palabras puramente alfabéticas que la regex puede
        // capturar por estar pegadas a "Nº" o a "Factura nº".
        switch (up) {
            case "FACTURA": case "INVOICE": case "RECIBO": case "TICKET":
            case "NUMERO": case "NÚMERO": case "NUM": case "FACT": case "FRA":
            case "DEL": case "DE": case "LA": case "EL":
                return true;
            default:
        }
        return false;
    }

    private String guessEmitterNif(String text, List<String> allNifs, List<String> allEuVat,
                                     OwnParty own) {
        // Determinar dónde aparece la etiqueta de receptor para descartar
        // NIFs que estén por debajo (esos son del cliente, no del emisor).
        Matcher recv = RECEIVER_LABEL.matcher(text);
        int receiverPos = recv.find() ? recv.start() : Integer.MAX_VALUE;

        // PRIORIDAD 1 (sucursal extranjera): si el documento contiene un
        //   EU VAT (LU, IE, FR…) Y ADEMÁS un NIF español etiquetado o un
        //   VAT con prefijo ES, preferimos el NIF español. Caso Amazon ES.
        //   Solo se aplica con EU VAT presente porque la regex de NIF
        //   español etiquetado es amplia y matchearía erróneamente "NIF:
        //   74668351R" del cliente en facturas nacionales sin VAT.
        if (!allEuVat.isEmpty()) {
            Matcher snif = SPANISH_NIF_LABELED_PATTERN.matcher(text);
            while (snif.find()) {
                if (snif.start() < receiverPos) {
                    return snif.group(1).toUpperCase();
                }
            }
            Matcher svat = SPANISH_VAT_PREFIX_PATTERN.matcher(text);
            while (svat.find()) {
                if (svat.start() < receiverPos) {
                    return svat.group(1).toUpperCase();
                }
            }
        }
        // PRIORIDAD 2: "CIF B12345678" explícito (pie español).
        Matcher cif = CIF_EXPLICIT_PATTERN.matcher(text);
        if (cif.find()) {
            return cif.group(1).toUpperCase();
        }
        // PRIORIDAD 3: "IVA LU20260743" etiquetado — para proveedores
        //   100% extranjeros (sin sucursal española).
        Matcher eu = EU_VAT_LABELED_PATTERN.matcher(text);
        if (eu.find()) {
            return eu.group(1).toUpperCase();
        }
        // PRIORIDAD 4: el primer NIF nacional antes del receptor.
        // PDF-EXTRACT-2: saltando el NIF PROPIO — en facturas artesanales
        // (A-024) el NIF del comprador va impreso ANTES que el del emisor
        // y este bucle lo devolvía (extract() lo anulaba sin reintentar).
        Matcher nifMatcher = NIF_PATTERN.matcher(text);
        while (nifMatcher.find()) {
            if (nifMatcher.start() >= receiverPos) break;
            String cand = nifMatcher.group(1).toUpperCase();
            if (isOwnNif(cleanNif(cand), own)) continue;
            return cand;
        }
        // PRIORIDAD 5: el primer VAT EU sin etiqueta.
        if (!allEuVat.isEmpty()) return allEuVat.get(0);
        // PRIORIDAD 6: el primer CIF (letra+8) en el texto. Empieza por
        // letra → más probable que sea sociedad emisora que persona física.
        for (String n : allNifs) {
            if (n.matches("^[A-HJ-NP-SUVW].*")) return n;
        }
        // Fallback: primer NIF detectado o null.
        return allNifs.isEmpty() ? null : allNifs.get(0);
    }

    /**
     * Heurística para razón social: primera línea no vacía de la
     * cabecera que no sea una etiqueta común ni contenga el NIF emisor.
     * Inspirada en cómo Claude lo razona en CONTENDO — aquí la
     * aproximamos con reglas duras.
     */
    private String guessSupplierName(String fullText, String head, String emitterNif) {
        // PRIORIDAD 1: bloque "Vendido por\n<razón social>" (Amazon).
        Matcher soldBy = SOLD_BY_PATTERN.matcher(fullText);
        if (soldBy.find()) {
            String candidate = soldBy.group(1).trim();
            // Descartar si es solo "Amazon" suelto sin S.à r.l. → preferimos
            // el match completo más abajo. Si el match es ≥ 8 chars, OK.
            if (candidate.length() >= 8) return candidate;
        }
        return guessSupplierNameFromHead(head, emitterNif);
    }

    /**
     * Palabras que aparecen como cabeceras de bloque en facturas y NO
     * son nombre de proveedor. Lista mantenible — añadir variantes
     * conforme aparecen casos reales.
     */
    private static final java.util.Set<String> HEADER_BLACKLIST = java.util.Set.of(
            "DIRECCIÓN DE CORRESPONDENCIA", "DIRECCION DE CORRESPONDENCIA",
            "DOMICILIO FISCAL", "DIRECCIÓN DE FACTURACIÓN", "DIRECCION DE FACTURACION",
            "DIRECCIÓN DE ENVÍO", "DIRECCION DE ENVIO",
            "BILLING ADDRESS", "SHIPPING ADDRESS", "INVOICE ADDRESS",
            "PAGADO", "PAID", "PENDIENTE", "TOTAL", "SUBTOTAL",
            "FACTURA", "INVOICE", "RECIBO", "ALBARAN", "ALBARÁN",
            "DESCARGA TUS FACTURAS DE FORMA",
            "FACTURACIÓN POR OPERACIONES REALIZADAS CON TARJETA SOLRED MÁS"
    );

    /** SCAN-2 — título "FACTURA" pegado al final de la línea del emisor (OCR). */
    private static final Pattern TRAILING_INVOICE_TITLE = Pattern.compile(
            // Basura OCR permitida antes: una minúscula suelta ("a") o signos.
            "(?:\\s+(?:[a-z]|[^\\p{L}\\d\\s]{1,2}))*\\s+(?i:F\\s?A\\s?C\\s?T\\s?U\\s?R\\s?A)\\s*$");

    /**
     * SCAN-2 — "Número" a secas con el valor detrás, típico de programas de
     * tienda; en escaneos el OCR lee los bordes de la tabla como "|" o "["
     * ("[Número | 26383 | Fecha"). Solo como último recurso.
     */
    private static final Pattern BARE_NUMERO_LABEL = Pattern.compile(
            "(?iu)(?<!\\p{L})n[u\\u00fa]mero[\\s|:\\[\\]]*([0-9][0-9A-Z\\-/]{2,19})(?![\\p{L}\\d])");

    private String guessSupplierNameFromHead(String head, String emitterNif) {
        if (head == null || head.isBlank()) return null;
        String[] lines = head.split("\n");
        for (String raw : lines) {
            String s = raw.trim();
            // SCAN-2: en facturas escaneadas el OCR junta en una línea el
            // nombre del emisor (izquierda) y el título "FACTURA" (derecha),
            // a veces partido por letras ("SERGIO RODRIGUEZ a F ACTU R A").
            // Se quita ese título del final y se sigue con el nombre.
            s = TRAILING_INVOICE_TITLE.matcher(s).replaceFirst("").trim();
            if (s.length() < 3 || s.length() > 120) continue;
            // SCAN-2: línea que empieza por código postal = dirección
            // ("18680-SALOBREÑA"), nunca la razón social.
            if (s.matches("^\\d{5}\\b.*")) continue;
            // Bloqueo por blacklist de cabeceras conocidas
            String upper = s.toUpperCase();
            boolean blacklisted = false;
            for (String b : HEADER_BLACKLIST) {
                if (upper.equals(b) || upper.startsWith(b)) { blacklisted = true; break; }
            }
            if (blacklisted) continue;
            if (s.matches("(?i).*\\b(factura|invoice|recibo|albaran)\\b.*")) continue;
            if (s.matches("(?i).*\\b(fecha|date|n\\u00ba|num|number)\\b.*")) continue;
            if (emitterNif != null && s.toUpperCase().contains(emitterNif)) continue;
            // Descartar líneas que sean obviamente direcciones (números + calle)
            if (s.matches("(?i).*\\b(c/|calle|cl|avda|avenida|c\\.p\\.|cp\\s+\\d{5})\\b.*")) continue;
            // Aceptar si tiene mayúscula inicial y letras (no solo dígitos)
            if (s.matches(".*[A-Z\\u00c0-\\u017f].*[a-z\\u00e0-\\u017f].*")
                    || s.matches("[A-Z\\u00c0-\\u017f0-9\\s,.&'\\-]{3,80}")) {
                return s;
            }
        }
        return null;
    }

    /**
     * Busca la fecha en una ventana de 80 chars tras "Fecha de la
     * factura", "Fecha factura", "Invoice date", "Fecha de emisión".
     * Prioritaria sobre cualquier otra fecha del documento porque a
     * menudo aparecen también "Fecha del pedido", "Fecha del albarán",
     * etc, que NO son la fecha que queremos.
     */
    private LocalDate findInvoiceDateLabeled(String text) {
        // Etiqueta acaba en la palabra "factura" — no consumimos lo que
        // venga después (puede ser "/Fecha de la entrega <fecha>" o solo
        // <fecha>). La ventana de 80 chars que sigue se queda con la
        // fecha objetivo.
        Pattern labels = Pattern.compile(
                "(?i)(?:fecha\\s+(?:de\\s+)?(?:la\\s+)?factura\\b|" +
                "fecha\\s+de\\s+emisi[\\u00f3o]n|" +
                // PDF-EXTRACT-2: "Lugar y Fecha  MADRID - 31/03/2026" (Solred).
                "lugar\\s+y\\s+fecha|" +
                "invoice\\s+date|date\\s+of\\s+invoice)\\s*:?"
        );
        Matcher l = labels.matcher(text);
        while (l.find()) {
            String tail = text.substring(l.end(),
                    Math.min(text.length(), l.end() + 80));
            // Probar nombre primero (formato europeo "11 abril 2026")
            LocalDate d = parseFirstNamedDate(tail);
            if (d != null) return d;
            d = parseFirstNumericDate(tail);
            if (d != null) return d;
        }
        return null;
    }

    private static LocalDate parseFirstNamedDate(String text) {
        Matcher m = DATE_SPANISH_NAMED_PATTERN.matcher(text);
        if (m.find()) {
            try {
                int d = Integer.parseInt(m.group(1));
                Integer mo = SPANISH_MONTHS.get(m.group(2).toLowerCase());
                int y = Integer.parseInt(m.group(3));
                if (mo != null && d >= 1 && d <= 31) {
                    return LocalDate.of(y, mo, d);
                }
            } catch (Exception ignored) {}
        }
        return parseFirstAbbrevDate(text);
    }

    /** PDF-EXTRACT-2: "24-mar.-2026" / "24 mar 26" → LocalDate. */
    private static LocalDate parseFirstAbbrevDate(String text) {
        Matcher m = DATE_SPANISH_ABBREV_PATTERN.matcher(text);
        while (m.find()) {
            try {
                int d = Integer.parseInt(m.group(1));
                Integer mo = SPANISH_MONTH_ABBREVS.get(m.group(2).toLowerCase());
                int y = Integer.parseInt(m.group(3));
                if (y < 100) y += 2000;
                if (mo == null || d < 1 || d > 31) continue;
                return LocalDate.of(y, mo, d);
            } catch (Exception ignored) { /* siguiente */ }
        }
        return null;
    }

    /**
     * PDF-EXTRACT-2 — último recurso: mes+año sueltos ("ASESORIA FISCAL Y
     * CONTABLE (enero 2026)"). Devuelve el día 1 de ese mes: no es la fecha
     * exacta de la factura, pero la sitúa en el mes (y trimestre) correcto y
     * el usuario la ajusta en el formulario. Solo se usa si NO hay ninguna
     * fecha completa en el documento.
     */
    private LocalDate findMonthYearFallback(String text) {
        Pattern p = Pattern.compile(
                "(?i)\\b" + MONTH_NAMES_REGEX + "\\s+(?:de\\s+)?(20\\d{2})\\b");
        Matcher m = p.matcher(text);
        while (m.find()) {
            Integer mo = SPANISH_MONTHS.get(m.group(1).toLowerCase());
            if (mo == null) continue;
            try {
                return LocalDate.of(Integer.parseInt(m.group(2)), mo, 1);
            } catch (Exception ignored) { /* siguiente */ }
        }
        return null;
    }

    private static LocalDate parseFirstNumericDate(String text) {
        Matcher m = DATE_PATTERN.matcher(text);
        while (m.find()) {
            try {
                if (m.group(1) != null) {
                    int d = Integer.parseInt(m.group(1));
                    int mo = Integer.parseInt(m.group(2));
                    int y = Integer.parseInt(m.group(3));
                    if (y < 100) y += 2000;
                    if (mo >= 1 && mo <= 12 && d >= 1 && d <= 31) {
                        return LocalDate.of(y, mo, d);
                    }
                } else if (m.group(4) != null) {
                    int y = Integer.parseInt(m.group(4));
                    int mo = Integer.parseInt(m.group(5));
                    int d = Integer.parseInt(m.group(6));
                    if (mo >= 1 && mo <= 12 && d >= 1 && d <= 31) {
                        return LocalDate.of(y, mo, d);
                    }
                }
            } catch (Exception ignored) {}
        }
        return null;
    }

    private LocalDate findFirstNamedDate(String text) {
        Matcher m = DATE_SPANISH_NAMED_PATTERN.matcher(text);
        while (m.find()) {
            try {
                int d = Integer.parseInt(m.group(1));
                Integer mo = SPANISH_MONTHS.get(m.group(2).toLowerCase());
                int y = Integer.parseInt(m.group(3));
                if (mo == null || d < 1 || d > 31) continue;
                return LocalDate.of(y, mo, d);
            } catch (Exception ignored) { /* siguiente */ }
        }
        return parseFirstAbbrevDate(text);
    }

    private LocalDate findFirstDate(String text) {
        Matcher m = DATE_PATTERN.matcher(text);
        while (m.find()) {
            try {
                if (m.group(1) != null) {
                    int d = Integer.parseInt(m.group(1));
                    int mo = Integer.parseInt(m.group(2));
                    int y = Integer.parseInt(m.group(3));
                    if (y < 100) y += 2000;
                    if (mo < 1 || mo > 12 || d < 1 || d > 31) continue;
                    return LocalDate.of(y, mo, d);
                } else if (m.group(4) != null) {
                    int y = Integer.parseInt(m.group(4));
                    int mo = Integer.parseInt(m.group(5));
                    int d = Integer.parseInt(m.group(6));
                    if (mo < 1 || mo > 12 || d < 1 || d > 31) continue;
                    return LocalDate.of(y, mo, d);
                }
            } catch (Exception ignored) { /* siguiente match */ }
        }
        return null;
    }

    /**
     * Busca el importe asociado a una etiqueta usando dos estrategias:
     *
     *   1) Con layout: busca todas las líneas que contengan la etiqueta;
     *      en esa línea (sus spans), el último span numérico a la derecha
     *      es el valor. Maneja perfectamente "Base imponible | | 1.234,56".
     *   2) Sin layout o si la estrategia 1 falla: ventana de 120 chars
     *      tras la etiqueta en el texto plano.
     *
     * El parámetro {@code preferLargestWhenMultiple} hace que, si la
     * misma etiqueta aparece varias veces (típico de TOTAL — uno por
     * línea + uno final), se quede con el mayor (el final).
     */
    private BigDecimal findAmountForLabel(LayoutDocument layout, String text,
                                           Pattern labelPattern,
                                           boolean preferLargestWhenMultiple) {
        List<BigDecimal> candidates = new ArrayList<>();

        if (layout != null) {
            for (LayoutDocument.LayoutPage page : layout.pages()) {
                for (LayoutDocument.LayoutLine line : page.lines()) {
                    String lineText = line.text();
                    // Filtro: si la línea es la CABECERA de la tabla de
                    // líneas ("CANT. DESCRIPCION P.UNIT. IVA TOTAL"),
                    // la palabra "TOTAL" no es el total final. La
                    // descartamos para no quedarnos con el primer
                    // importe que aparezca debajo (que sería un
                    // importe de línea, no el total).
                    if (isLineItemTableHeader(lineText)) continue;
                    Matcher m = labelPattern.matcher(lineText);
                    if (!m.find()) continue;
                    // Búsqueda en la propia línea, después de la etiqueta
                    String tail = lineText.substring(m.end());
                    Matcher a = AMOUNT_PATTERN.matcher(tail);
                    BigDecimal lastInLine = null;
                    while (a.find()) {
                        BigDecimal v = parseAmount(a.group(1));
                        if (v != null) lastInLine = v;
                    }
                    if (lastInLine != null) {
                        candidates.add(lastInLine);
                    }
                }
            }
        }

        // Fallback: estrategia v1 de "etiqueta + ventana de 120 chars".
        Matcher l = labelPattern.matcher(text);
        while (l.find()) {
            int end = l.end();
            String tail = text.substring(end, Math.min(text.length(), end + 120));
            Matcher a = AMOUNT_PATTERN.matcher(tail);
            if (a.find()) {
                BigDecimal v = parseAmount(a.group(1));
                if (v != null && !candidates.contains(v)) candidates.add(v);
            }
        }

        if (candidates.isEmpty()) return null;
        if (!preferLargestWhenMultiple) return candidates.get(0);
        // "Mayor" = mayor MAGNITUD ABSOLUTA, no mayor valor. En
        // rectificativas todos los candidatos son negativos
        // (-1.00, -181.50, -701.80) y el "mayor valor" sería el menos
        // negativo (-1.00). Lo que queremos es el de mayor magnitud
        // = -701.80 (el total real).
        BigDecimal best = candidates.get(0);
        BigDecimal bestAbs = best.abs();
        for (BigDecimal c : candidates) {
            if (c.abs().compareTo(bestAbs) > 0) {
                best = c;
                bestAbs = c.abs();
            }
        }
        return best;
    }

    /**
     * Detecta si la línea es la cabecera de la tabla de líneas de
     * factura (donde "TOTAL" es columna, no total final). Patrones
     * típicos: "CANT. DESCRIPCION P.UNIT. IVA TOTAL" o variantes en
     * inglés.
     */
    private boolean isLineItemTableHeader(String line) {
        if (line == null) return false;
        String up = line.toUpperCase();
        // Combinaciones típicas en cabecera de tabla de líneas. Al
        // menos 3 de estas palabras juntas en la misma línea con la
        // de "TOTAL" → es cabecera, no total final.
        int matches = 0;
        if (up.matches(".*\\bCANT(?:IDAD)?\\.?\\b.*")) matches++;
        if (up.matches(".*\\bDESCRIPCI[OÓ]N\\b.*")) matches++;
        if (up.matches(".*\\bDESCRIPTION\\b.*")) matches++;
        if (up.matches(".*\\bP\\.?\\s*UNIT(?:ARIO)?\\.?\\b.*")) matches++;
        if (up.matches(".*\\bUNIT\\s*PRICE\\b.*")) matches++;
        if (up.matches(".*\\bPRECIO\\s+UNIDAD\\b.*")) matches++;
        if (up.matches(".*\\bIMPORTE\\b.*")) matches++;
        if (up.matches(".*\\bQTY\\b.*")) matches++;
        if (up.matches(".*\\bQUANTITY\\b.*")) matches++;
        return matches >= 2;
    }

    private BigDecimal findVatPercent(String text) {
        // Ventana cerca de "IVA": 50 chars
        Matcher l = Pattern.compile("(?i)\\b(i\\.?\\s*v\\.?\\s*a\\.?|vat|tax)\\b").matcher(text);
        while (l.find()) {
            String window = text.substring(l.start(),
                    Math.min(text.length(), l.end() + 50));
            Matcher pct = VAT_PCT_PATTERN.matcher(window);
            while (pct.find()) {
                BigDecimal v = parseAmount(pct.group(1));
                if (v != null && v.compareTo(BigDecimal.ZERO) >= 0
                        && v.compareTo(BigDecimal.valueOf(50)) <= 0) {
                    return v;
                }
            }
        }
        // Fallback: primer % razonable (0-50)
        Matcher pct = VAT_PCT_PATTERN.matcher(text);
        while (pct.find()) {
            BigDecimal v = parseAmount(pct.group(1));
            if (v != null && v.compareTo(BigDecimal.valueOf(50)) <= 0) {
                return v;
            }
        }
        return null;
    }

    // ====================================================================
    //  PDF-EXTRACT-2 — CONCEPTO (primer concepto del detalle de líneas)
    // ====================================================================

    /** Longitud máxima del concepto extraído; el resto se recorta con "…". */
    private static final int CONCEPT_MAX_LEN = 80;

    /** Cabeceras de sección de detalle sin tabla ("Mano Obra", "Repuestos"). */
    private static final Pattern CONCEPT_SECTION_HEADER = Pattern.compile(
            "(?i)^\\s*(mano\\s+(?:de\\s+)?obra|repuestos|materiales|servicios|conceptos?)\\s*:?\\s*$");

    /** Run de números/importes al FINAL de una línea de detalle (cant/precio/importe). */
    private static final Pattern CONCEPT_TRAILING_NUMBERS = Pattern.compile(
            "(?:\\s+-?\\d[\\d.,]*\\s*(?:%|\\u20ac|EUR)?)+\\s*$");

    /** Código de artículo / nº de orden al INICIO ("12 ", "00470596 ", "1.1 "). */
    private static final Pattern CONCEPT_LEADING_CODE = Pattern.compile(
            "^\\s*\\d{1,10}(?:[.,]\\d{1,3})?\\s+");

    /** Líneas que jamás son un concepto aunque estén en la zona de detalle. */
    private static final Pattern CONCEPT_JUNK = Pattern.compile(
            "(?iu)\\b(qr|tributari[oa]|verif?actu|albar[\\u00e1a]n|p[\\u00e1a]gina|" +
            "identificaci[\\u00f3o]n|tel[\\u00e9e]fono|tlf|fax|email|iban|" +
            "n[\\u00ba\\u00b0]?\\.?\\s*(?:de\\s+)?(?:cliente|cuenta|pedido)|" +
            "forma\\s+de\\s+pago|vencimiento|domicilio|registro\\s+mercantil)\\b");

    /** Palabras de etiqueta fiscal: una línea compuesta SOLO por ellas no es concepto. */
    private static final java.util.Set<String> CONCEPT_LABEL_WORDS = java.util.Set.of(
            "BASE", "IMPONIBLE", "IVA", "I.V.A", "I.V.A.", "CUOTA", "TIPO", "TOTAL",
            "DTO", "DTO.", "RET", "RET.", "RETENCION", "IRPF", "IMPORTE", "IMPORTES",
            "CANTIDAD", "UNIDADES", "PRECIO", "CONCEPTO", "DESCRIPCION", "ARTICULO",
            "RESUMEN", "CODIGO", "FECHA", "FACTURA", "SERIE", "REF", "REF.", "DETALLE",
            "EUROS", "SUMA", "A", "DE", "DEL", "Y", "EN", "%", "PAGAR",
            // Sub-cabecera de la tabla Amazon: "(IVA excluido) (IVA incluido)".
            "EXCLUIDO", "INCLUIDO", "UNITARIO", "P", "P.", "CANT", "CANT.");

    /** ¿La línea es la cabecera de la tabla de detalle? (≥2 palabras de columna). */
    static boolean isConceptTableHeader(String line) {
        if (line == null || line.length() < 6) return false;
        String up = stripAccents(line).toUpperCase();
        int hits = 0;
        for (String k : new String[]{"CONCEPTO", "DESCRIPCION", "ARTICULO", "RESUMEN",
                "PRODUCTO", "CANTIDAD", "UNIDADES", "PRECIO", "IMPORTE", "DETALLE"}) {
            if (up.contains(k)) hits++;
        }
        if (up.matches(".*\\bREF\\.?\\b.*")) hits++;
        return hits >= 2;
    }

    /**
     * PDF-EXTRACT-2 — extrae el PRIMER concepto del detalle de líneas.
     *
     * Estrategia:
     *   1) Localizar la zona de detalle: cabecera de tabla ("Concepto |
     *      Cantidad | Importe", "Artículo ... Precio ... Importe", "CODIGO
     *      RESUMEN ...") o cabecera de sección ("Mano Obra", "Repuestos").
     *   2) Desde ahí, la primera línea que parezca descripción: se le quita
     *      el run de números del final (cant/precio/importe/%) y el código
     *      de artículo del principio, y debe conservar texto "humano".
     *   3) Sin cabecera reconocible (OCR sucio tipo SH), fallback: primera
     *      línea del documento con forma de línea de detalle (texto + ≥2
     *      importes con decimales al final).
     *   4) Si hay varios conceptos se toma el primero; >80 chars → "…".
     *
     * Robusto a OCR/escaneado/rotado porque trabaja sobre el texto ya
     * reconstruido (el mismo que el resto de heurísticas).
     */
    static String findConcept(String text, OwnParty own) {
        if (text == null || text.isBlank()) return null;
        String[] lines = text.split("\\r?\\n");
        // 1-2) Cabecera de tabla o sección + ventana de búsqueda.
        int budget = 0;
        boolean inZone = false;
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            if (isConceptTableHeader(line) || CONCEPT_SECTION_HEADER.matcher(line).matches()) {
                inZone = true;
                budget = 12; // ventana; otra cabecera la renueva
                continue;
            }
            if (!inZone) continue;
            if (budget-- <= 0) break;
            String concept = conceptCandidate(line, own);
            if (concept != null) return truncateConcept(appendContinuation(concept, lines, i, own));
        }
        // 3) Fallback sin cabecera: línea con forma de detalle (≥2 importes
        //    decimales al final + texto delante).
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i].trim();
            if (line.isEmpty()) continue;
            Matcher tail = CONCEPT_TRAILING_NUMBERS.matcher(line);
            if (!tail.find()) continue;
            long decimals = Pattern.compile("-?\\d[\\d.]*[,.]\\d{2}")
                    .matcher(tail.group()).results().count();
            if (decimals < 2) continue;
            String concept = conceptCandidate(line, own);
            if (concept != null) return truncateConcept(appendContinuation(concept, lines, i, own));
        }
        return null;
    }

    /** Marcadores de FIN de la descripción: totales y pie de factura. */
    private static final Pattern CONCEPT_STOP = Pattern.compile(
            "(?iu)^\\s*(subtotal|base\\s+imponible|iva\\b|i\\.v\\.a|total\\b|cuota|" +
            "descuento|dto\\b|suma|importe\\s+total|gracias)\\b");

    /**
     * PDF-EXTRACT-2b — añade las líneas de CONTINUACIÓN de la descripción
     * (facturas con concepto multilínea, p.ej. "COLOCACION… / TERRAZA, CERCA… /
     * EN C/IBIZA…") a partir de la línea del concepto, hasta un marcador de fin
     * (totales, forma de pago, junk) o hasta {@link #CONCEPT_MAX_LEN}. Una
     * continuación es texto humano SIN importes al final. El truncado final lo
     * hace {@link #truncateConcept}.
     */
    private static String appendContinuation(String first, String[] lines, int idx, OwnParty own) {
        StringBuilder sb = new StringBuilder(first);
        for (int j = idx + 1; j < lines.length && sb.length() < CONCEPT_MAX_LEN; j++) {
            String line = lines[j].trim();
            if (line.isEmpty()) continue;
            // Fin de la descripción: totales / junk / cabecera de tabla.
            if (CONCEPT_STOP.matcher(line).find()) break;
            if (CONCEPT_JUNK.matcher(line).find()) break;
            if (isConceptTableHeader(line)) break;
            // Otra línea de detalle (importe con decimales al final) → parar.
            Matcher tail = CONCEPT_TRAILING_NUMBERS.matcher(line);
            if (tail.find() && Pattern.compile("\\d[,.]\\d{2}").matcher(tail.group()).find()) break;
            // Validar como concepto (rechaza líneas de SOLO etiquetas fiscales
            // como "Base Cuota IVA Retención IRPF TOTAL FACTURA" → null → parar).
            String cand = conceptCandidate(line, own);
            if (cand == null || cand.isBlank()) break;
            sb.append(' ').append(cand);
        }
        return sb.toString();
    }

    /** Limpia una línea de la zona de detalle; null si no es un concepto. */
    private static String conceptCandidate(String line, OwnParty own) {
        if (CONCEPT_JUNK.matcher(line).find()) return null;
        // Quitar números del final y código del principio. El run del final
        // solo cuenta como "línea de detalle" si trae al menos UN importe con
        // decimales — un entero suelto ("HERRERIA, 59") es una dirección.
        Matcher tail = CONCEPT_TRAILING_NUMBERS.matcher(line);
        String t = line;
        boolean strippedNumbers = false;
        if (tail.find()) {
            // Sin lookahead de cierre: el OCR pega decimales de más
            // ("10,9917" en Hermanos Arenas) y sigue siendo un importe.
            boolean hasDecimalAmount = Pattern.compile("\\d[,.]\\d{2}")
                    .matcher(tail.group()).find();
            if (hasDecimalAmount) {
                t = line.substring(0, tail.start());
                strippedNumbers = true;
            }
        }
        // El código de artículo inicial solo se quita en líneas de DETALLE
        // (con importes al final). Sin importes, "18140 - LA ZUBIA (GRANADA)"
        // es un código postal y quitarle el 18140 lo convertía en "concepto".
        if (strippedNumbers) {
            t = CONCEPT_LEADING_CODE.matcher(t).replaceFirst("");
        }
        // Puntuación inicial arrastrada por un wrap de línea (", PROGRAMAR…").
        t = t.replaceFirst("^[\\s,;:.\\-]+", "");
        // Paréntesis abierto colgando al final ("(solo" — la cantidad y los
        // importes se comieron el cierre).
        t = t.replaceFirst("\\s*\\([^)]*$", "");
        t = t.trim();
        if (t.length() < 6) return null;
        // Solo etiquetas fiscales ("Imponible I.V.A. I.V.A.") → no es concepto.
        boolean allLabels = true;
        int letterWords = 0;
        for (String w : t.split("[\\s|\\[\\]():]+")) {
            if (w.isBlank()) continue;
            String wUp = stripAccents(w).toUpperCase().replaceAll("[^A-Z0-9.%]", "");
            if (wUp.isBlank()) continue;
            if (!CONCEPT_LABEL_WORDS.contains(wUp)) allLabels = false;
            if (wUp.matches(".*[A-Z].*")) letterWords++;
        }
        if (allLabels) return null;
        // Texto humano mínimo: ≥4 letras y ratio de dígitos contenido.
        long letters = t.chars().filter(Character::isLetter).count();
        if (letters < 4) return null;
        long digits = t.chars().filter(Character::isDigit).count();
        if (digits > letters) return null;
        // Dirección/valor suelto: sin importes recortados, con dígitos y
        // ≤3 palabras ("HERRERIA, 59") → no es concepto.
        if (!strippedNumbers && digits > 0 && letterWords <= 3) return null;
        // Código postal / línea que empieza por número largo.
        if (t.matches("^\\d{4,}.*")) return null;
        // Fechas sueltas.
        if (t.matches(".*\\d{1,2}[/.\\-]\\d{1,2}[/.\\-]\\d{2,4}.*")) return null;
        // El nombre de la propia empresa o basura de tabla.
        if (isJunkSupplierName(t, own)) return null;
        return t;
    }

    /** Recorta el concepto a {@link #CONCEPT_MAX_LEN} con "…" en límite de palabra. */
    private static String truncateConcept(String s) {
        if (s.length() <= CONCEPT_MAX_LEN) return s;
        String cut = s.substring(0, CONCEPT_MAX_LEN - 1);
        int lastSpace = cut.lastIndexOf(' ');
        if (lastSpace > 40) cut = cut.substring(0, lastSpace);
        return cut + "…";
    }

    /**
     * Compara base + iva (- retención) ≈ total con tolerancia de 0,02 €.
     * Si encaja, confianza HIGH; si los 3 existen pero no encajan, LOW;
     * si faltan campos, MEDIUM.
     */
    private Confidence crossCheck(BigDecimal base, BigDecimal vat,
                                    BigDecimal total, BigDecimal retention) {
        if (base == null || vat == null || total == null) return Confidence.MEDIUM;
        BigDecimal sum = base.add(vat);
        if (retention != null) sum = sum.subtract(retention);
        BigDecimal diff = sum.subtract(total).abs();
        return diff.compareTo(new BigDecimal("0.02")) <= 0
                ? Confidence.HIGH
                : Confidence.LOW;
    }

    /**
     * Convierte "1.234,56" / "1,234.56" / "1234,56" / "1234.56" a BigDecimal.
     * Heurística: el último separador (, o .) seguido de 2 cifras es el
     * decimal; el otro es separador de miles.
     */
    static BigDecimal parseAmount(String raw) {
        if (raw == null) return null;
        String s = raw.replace(" ", "").replace("€", "")
                .replace("EUR", "").replace("EURO", "");
        if (s.isEmpty()) return null;
        int lastComma = s.lastIndexOf(',');
        int lastDot = s.lastIndexOf('.');
        String cleaned;
        if (lastComma > -1 && lastDot > -1) {
            // Ambos: el último es decimal
            if (lastComma > lastDot) {
                cleaned = s.replace(".", "").replace(",", ".");
            } else {
                cleaned = s.replace(",", "");
            }
        } else if (lastComma > -1) {
            // Solo coma: asumir decimal europeo (1234,56)
            cleaned = s.replace(",", ".");
        } else {
            cleaned = s;
        }
        try {
            return new BigDecimal(cleaned).setScale(2, RoundingMode.HALF_UP);
        } catch (NumberFormatException ex) {
            return null;
        }
    }

    /** SHA-256 del PDF para que el caller pueda detectar duplicados. */
    private String hashOf(byte[] bytes) {
        if (bytes == null || bytes.length == 0) return null;
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(md.digest(bytes));
        } catch (NoSuchAlgorithmException ex) {
            return null;
        }
    }

    // ====================================================================
    //  Salida
    // ====================================================================

    public enum Confidence { HIGH, MEDIUM, LOW }

    public record ExtractionResult(
            List<String> allDetectedNifs,
            String emitterNif,
            String supplierName,
            String invoiceNumber,
            LocalDate invoiceDate,
            BigDecimal baseAmount,
            BigDecimal vatPercent,
            BigDecimal vatAmount,
            BigDecimal totalAmount,
            String documentSha256,
            Confidence confidence,
            String rawTextHead,
            /** NIF del destinatario (en facturas de venta es el cliente). */
            String receiverNif,
            /** Nombre del destinatario. */
            String receiverName,
            /** TRUE si el PDF contiene marcadores de "RECTIFICATIVA". */
            boolean rectifying,
            /** Si es rectificativa, nº de la factura que rectifica (si se detecta). */
            String rectifiedInvoiceNumber,
            /**
             * PDF-EXTRACT-2: primer concepto de la tabla de líneas del
             * documento ("DIESEL E+ NEOTECH (L)", "Reforma de cocina en…").
             * Si hay varios se toma el primero; si es muy largo se recorta
             * con "…". Puede ser null si el documento no tiene detalle
             * reconocible.
             */
            String concept
    ) {
        public String invoiceDateIso() {
            return invoiceDate == null ? null : invoiceDate.format(DateTimeFormatter.ISO_LOCAL_DATE);
        }
        /** Backwards-compat para callers viejos. */
        public ExtractionResult(List<String> allDetectedNifs, String emitterNif,
                                  String supplierName, String invoiceNumber,
                                  LocalDate invoiceDate, BigDecimal baseAmount,
                                  BigDecimal vatPercent, BigDecimal vatAmount,
                                  BigDecimal totalAmount, String documentSha256,
                                  Confidence confidence, String rawTextHead) {
            this(allDetectedNifs, emitterNif, supplierName, invoiceNumber,
                    invoiceDate, baseAmount, vatPercent, vatAmount, totalAmount,
                    documentSha256, confidence, rawTextHead,
                    null, null, false, null, null);
        }
    }
}
