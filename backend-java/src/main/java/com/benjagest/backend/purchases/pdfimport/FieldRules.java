package com.benjagest.backend.purchases.pdfimport;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import java.math.BigDecimal;
import java.text.Normalizer;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * APR (2027-01-02) — reglas aprendidas de las correcciones del usuario.
 *
 * El nº de factura, la fecha y los importes cambian en cada factura: no se
 * guarda el VALOR corregido sino DÓNDE estaba en el documento (junto a qué
 * etiqueta, bajo qué cabecera o en qué sitio de la página) y, para el número,
 * qué forma tenía.
 *
 * Garantía: una regla solo se aprende si, aplicada al mismo documento, devuelve
 * exactamente el valor corregido. Si el valor no está en el texto no hay regla.
 */
final class FieldRules {

    private FieldRules() {}

    enum Field {
        NUMBER(List.of("factura", "fra", "documento", "numero", "num", "invoice", "ref", "n"),
                List.of("cliente", "pedido", "albaran", "cuenta", "telefono", "tel", "nif", "cif")),
        DATE(List.of("fecha", "date", "emision"),
                List.of("vencimiento", "vto", "pedido", "albaran", "entrega", "pago")),
        BASE(List.of("base", "imponible", "subtotal", "neto"), List.of()),
        VAT(List.of("iva", "i.v.a", "cuota", "impuesto", "impuestos", "igic"), List.of()),
        TOTAL(List.of("total", "pagar"), List.of("base", "iva", "cuota", "subtotal"));

        final List<String> good;
        final List<String> bad;

        Field(List<String> good, List<String> bad) {
            this.good = good;
            this.bad = bad;
        }
    }

    /**
     * @param kind       LEFT (etiqueta en la misma línea), HEADER (cabecera de su
     *                   columna), ROW (línea de cabecera + orden en la fila) o
     *                   POSITION (sitio de la página)
     * @param occurrence 1 = primera aparición de la etiqueta en el documento
     * @param shape      forma del nº de factura (expresión regular); null en el resto
     * @param compact    true si el usuario escribió el nº sin los espacios del PDF
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    @JsonIgnoreProperties(ignoreUnknown = true)
    record Rule(String kind, String label, Integer occurrence, Integer column,
                String shape, Boolean compact, Integer page, Float x, Float y) {}

    // ------------------------------------------------------------------
    //  API
    // ------------------------------------------------------------------

    /** Regla que encuentra {@code value} en el documento, o null si no la hay. */
    static Rule learn(LayoutDocument doc, Field field, Object value) {
        if (doc == null || value == null) return null;
        List<Line> lines = lines(doc);
        String shape = null;
        Boolean compact = null;
        Object wanted = value;
        if (field == Field.NUMBER) {
            String typed = clean(value.toString()).trim();
            String printed = findPrinted(lines, typed);
            if (printed == null) return null;
            shape = shapeOf(printed);
            if (squash(printed).length() != printed.length()
                    && typed.length() == squash(typed).length()) compact = true;
            wanted = squash(typed);
        }
        Rule best = null;
        int bestScore = Integer.MAX_VALUE;
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            for (Tok tok : tokens(line, field, shape)) {
                if (!same(field, tok.value, wanted)) continue;
                for (Rule draft : drafts(doc, lines, i, tok, field, shape, compact)) {
                    List<Object> found = matches(doc, lines, field, draft);
                    int at = -1;
                    for (int k = 0; k < found.size() && at < 0; k++) {
                        if (same(field, found.get(k), wanted)) at = k;
                    }
                    if (at < 0) continue;
                    int score = score(field, draft) + (found.size() > 1 ? 4 : 0) + Math.min(at, 20);
                    if (score < bestScore) {
                        bestScore = score;
                        best = new Rule(draft.kind, draft.label, at + 1, draft.column, shape,
                                compact, draft.page, draft.x, draft.y);
                    }
                }
            }
        }
        return best;
    }

    /** Valor que la regla encuentra en este documento (String, LocalDate o BigDecimal). */
    static Object find(LayoutDocument doc, Field field, Rule rule) {
        if (doc == null || rule == null || rule.kind == null) return null;
        List<Object> found;
        try {
            found = matches(doc, lines(doc), field, rule);
        } catch (java.util.regex.PatternSyntaxException ex) {
            return null;
        }
        int idx = (rule.occurrence == null ? 1 : rule.occurrence) - 1;
        if (idx < 0 || idx >= found.size()) return null;
        Object v = found.get(idx);
        if (field == Field.NUMBER) {
            String s = v.toString().replaceAll("\\s+", " ").trim();
            return Boolean.TRUE.equals(rule.compact) ? s.replace(" ", "") : s;
        }
        return v;
    }

    /** ¿Aparece este NIF impreso en el documento (con o sin separadores)? */
    static boolean containsNif(LayoutDocument doc, String nif) {
        String wanted = compactNif(nif);
        if (doc == null || wanted.length() < 8) return false;
        for (LayoutDocument.LayoutLine l : doc.allLines()) {
            if (l.text().toUpperCase().replaceAll("[^A-Z0-9]", "").contains(wanted)) return true;
        }
        return false;
    }

    /** NIF en mayúsculas, sin separadores ni prefijo ES. */
    static String compactNif(String nif) {
        if (nif == null) return "";
        String s = nif.toUpperCase().replaceAll("[^A-Z0-9]", "");
        return s.length() == 11 && s.startsWith("ES") ? s.substring(2) : s;
    }

    /** Dos números de factura son el mismo salvo espacios y mayúsculas. */
    static String squash(String s) {
        return s == null ? "" : clean(s).replaceAll("\\s+", "").toUpperCase();
    }

    // ------------------------------------------------------------------
    //  Búsqueda
    // ------------------------------------------------------------------

    private static List<Object> matches(LayoutDocument doc, List<Line> lines, Field field, Rule r) {
        List<Object> out = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            Line line = lines.get(i);
            switch (r.kind) {
                case "LEFT" -> {
                    for (Tok t : tokens(line, field, r.shape)) {
                        if (endsWithLabel(line.folded.substring(0, t.start), r.label)) out.add(t.value);
                    }
                }
                case "HEADER" -> {
                    if (doc.fromOcr()) continue;
                    for (Cell c : cells(line)) {
                        if (!c.label.equals(r.label)) continue;
                        Tok t = firstBelow(lines, i, c, field, r.shape);
                        if (t != null) out.add(t.value);
                    }
                }
                case "ROW" -> {
                    if (!collapse(line.folded).equals(r.label)) continue;
                    for (int j = i + 1; j < lines.size() && j <= i + 3
                            && lines.get(j).page == line.page; j++) {
                        List<Tok> toks = tokens(lines.get(j), field, r.shape);
                        if (toks.isEmpty()) continue;
                        if (r.column != null && r.column <= toks.size()) {
                            out.add(toks.get(r.column - 1).value);
                        }
                        break;
                    }
                }
                case "POSITION" -> {
                    if (doc.fromOcr() || r.page == null || r.x == null || r.y == null
                            || line.page != r.page || Math.abs(line.y - r.y) > 8f) continue;
                    for (Tok t : tokens(line, field, r.shape)) {
                        if (Math.abs(line.x[t.start] - r.x) <= 12f) out.add(t.value);
                    }
                }
                default -> { }
            }
        }
        return out;
    }

    private static Tok firstBelow(List<Line> lines, int header, Cell c, Field field, String shape) {
        for (int j = header + 1; j < lines.size() && j <= header + 4
                && lines.get(j).page == lines.get(header).page; j++) {
            Line below = lines.get(j);
            for (Tok t : tokens(below, field, shape)) {
                if (below.x[t.start] <= c.x1 + 4f && below.x[t.end] >= c.x0 - 4f) return t;
            }
        }
        return null;
    }

    private static List<Rule> drafts(LayoutDocument doc, List<Line> lines, int i, Tok tok,
                                     Field field, String shape, Boolean compact) {
        List<Rule> out = new ArrayList<>();
        Line line = lines.get(i);
        String left = leftLabel(line.folded.substring(0, tok.start));
        if (!left.isEmpty()) out.add(new Rule("LEFT", left, 1, null, shape, compact, null, null, null));
        for (int j = i - 1; j >= 0 && j >= i - 4 && lines.get(j).page == line.page; j--) {
            Line above = lines.get(j);
            if (!doc.fromOcr()) {
                for (Cell c : cells(above)) {
                    if (line.x[tok.start] <= c.x1 + 4f && line.x[tok.end] >= c.x0 - 4f) {
                        out.add(new Rule("HEADER", c.label, 1, null, shape, compact, null, null, null));
                    }
                }
            }
            String whole = collapse(above.folded);
            if (i - j <= 3 && letters(whole) >= 4 && !hasDigit(whole)) {
                int column = 1;
                for (Tok t : tokens(line, field, shape)) {
                    if (t.start == tok.start) break;
                    column++;
                }
                out.add(new Rule("ROW", whole, 1, column, shape, compact, null, null, null));
            }
        }
        if (field == Field.NUMBER && !doc.fromOcr()) {
            out.add(new Rule("POSITION", null, 1, null, shape, compact,
                    line.page, line.x[tok.start], line.y));
        }
        return out;
    }

    private static int score(Field field, Rule r) {
        int s = switch (r.kind) {
            case "LEFT" -> 0;
            case "HEADER" -> 10;
            case "ROW" -> 20;
            default -> 60;
        };
        if (r.label == null) return s;
        List<String> words = List.of(r.label.split("[^\\p{L}.]+"));
        boolean good = false;
        boolean bad = false;
        for (String w : words) {
            String word = w.replaceAll("^\\.+|\\.+$", "");
            good |= field.good.contains(word);
            // En una línea de cabecera completa salen también las otras columnas.
            bad |= !"ROW".equals(r.kind) && field.bad.contains(word);
        }
        return s + (good ? 0 : 15) + (bad ? 30 : 0);
    }

    // ------------------------------------------------------------------
    //  Etiquetas
    // ------------------------------------------------------------------

    private static final Pattern TRAILING_SEPARATORS =
            Pattern.compile("(?:[\\s:.#€=ºª°|_]|-\\s)+$");
    private static final Pattern CELL_GAP = Pattern.compile("\\s{2,}|\\s*\\|\\s*");

    private static String stripSeparators(String s) {
        return TRAILING_SEPARATORS.matcher(s).replaceFirst("");
    }

    /** Hasta 4 palabras sin cifras pegadas a la izquierda del valor. */
    private static String leftLabel(String prefix) {
        String s = stripSeparators(prefix);
        Matcher gap = CELL_GAP.matcher(s);
        int from = 0;
        while (gap.find()) from = gap.end();
        List<String> words = new ArrayList<>();
        for (String w : s.substring(from).trim().split("\\s+")) {
            if (hasDigit(w)) words.clear();
            else if (!w.isBlank()) words.add(w);
        }
        if (words.size() > 4) words = words.subList(words.size() - 4, words.size());
        String label = String.join(" ", words);
        return letters(label) == 0 ? "" : label;
    }

    private static boolean endsWithLabel(String prefix, String label) {
        if (label == null || label.isBlank()) return false;
        String s = collapse(stripSeparators(prefix));
        if (!s.endsWith(label)) return false;
        int at = s.length() - label.length();
        return at == 0 || !Character.isLetterOrDigit(s.charAt(at - 1));
    }

    private static List<Cell> cells(Line line) {
        List<Cell> out = new ArrayList<>();
        Matcher gap = CELL_GAP.matcher(line.folded);
        int from = 0;
        while (from <= line.folded.length()) {
            boolean more = gap.find();
            int to = more ? gap.start() : line.folded.length();
            String label = collapse(stripSeparators(line.folded.substring(from, to)));
            if (letters(label) >= 1 && !hasDigit(label)) {
                out.add(new Cell(label, line.x[from], line.x[to]));
            }
            if (!more) break;
            from = gap.end();
        }
        return out;
    }

    private static String collapse(String s) {
        return s.replaceAll("\\s+", " ").trim();
    }

    private static boolean hasDigit(String s) {
        return s.chars().anyMatch(Character::isDigit);
    }

    private static long letters(String s) {
        return s.chars().filter(Character::isLetter).count();
    }

    // ------------------------------------------------------------------
    //  Valores dentro de una línea
    // ------------------------------------------------------------------

    private static final Pattern AMOUNT = Pattern.compile(
            "(?<![\\d.,/])(" + InvoiceFieldsExtractor.AMOUNT_NUMBER + ")(?![\\d/]|[.,]\\d|\\s*%)");

    private static List<Tok> tokens(Line line, Field field, String shape) {
        List<Tok> out = new ArrayList<>();
        switch (field) {
            case NUMBER -> {
                if (shape == null) return out;
                Matcher m = bounded(shape).matcher(line.text);
                while (m.find()) {
                    if (hasDigit(m.group()) && !isRealDate(m.group())) {
                        out.add(new Tok(m.start(), m.end(), m.group()));
                    }
                }
            }
            case DATE -> {
                for (Pattern p : InvoiceFieldsExtractor.DATE_TOKENS) {
                    Matcher m = p.matcher(line.text);
                    while (m.find()) {
                        LocalDate d = InvoiceFieldsExtractor.parseDateToken(m.group());
                        int s = m.start();
                        if (d != null && out.stream().noneMatch(t -> t.start == s)) {
                            out.add(new Tok(s, m.end(), d));
                        }
                    }
                }
                out.sort(java.util.Comparator.comparingInt(Tok::start));
            }
            default -> {
                Matcher m = AMOUNT.matcher(line.text);
                while (m.find()) {
                    BigDecimal v = InvoiceFieldsExtractor.parseAmount(m.group(1));
                    if (v != null) out.add(new Tok(m.start(1), m.end(1), v));
                }
            }
        }
        return out;
    }

    /** Una fecha completa no es un nº de factura. "26/01/0012" sí puede serlo. */
    private static boolean isRealDate(String s) {
        if (!s.trim().matches("\\d{1,4}[/.\\-]\\d{1,2}[/.\\-]\\d{1,4}")) return false;
        if (!s.matches(".*(?:19|20)\\d{2}.*")) return false;
        return InvoiceFieldsExtractor.parseDateToken(s.trim()) != null;
    }

    private static boolean same(Field field, Object a, Object b) {
        if (a == null || b == null) return false;
        return switch (field) {
            case NUMBER -> squash(a.toString()).equals(squash(b.toString()));
            case DATE -> a.equals(b);
            default -> ((BigDecimal) a).compareTo((BigDecimal) b) == 0;
        };
    }

    /** El valor entero, no un trozo de otro más largo ("2026" en "2026-0012"). */
    private static Pattern bounded(String regex) {
        return Pattern.compile("(?i)(?<![\\p{L}\\d/\\-&&[^ºª]])(?<!\\d[.,])(?:" + regex
                + ")(?![\\p{L}\\d/\\-]|[.,]\\d)");
    }

    /** El nº tal como está impreso (con sus espacios), o null si no aparece. */
    private static String findPrinted(List<Line> lines, String typed) {
        String s = squash(typed);
        if (s.isEmpty() || !hasDigit(s)) return null;
        StringBuilder rx = new StringBuilder();
        for (char c : s.toCharArray()) {
            if (rx.length() > 0) rx.append("\\s?");
            rx.append(Pattern.quote(String.valueOf(c)));
        }
        Pattern p = bounded(rx.toString());
        for (Line l : lines) {
            Matcher m = p.matcher(l.text);
            while (m.find()) if (!isRealDate(m.group())) return m.group();
        }
        return null;
    }

    /** "F2026-0012" → letras + cifras + "-" + cifras, con margen para crecer. */
    static String shapeOf(String printed) {
        StringBuilder out = new StringBuilder();
        Matcher m = Pattern.compile("[A-Za-z\\d]+|\\s+|[^A-Za-z\\d\\s]").matcher(printed.trim());
        while (m.find()) {
            String chunk = m.group();
            if (chunk.isBlank()) {
                out.append("\\s+");
            } else if (!chunk.matches("[A-Za-z\\d]+")) {
                out.append(Pattern.quote(chunk));
            } else {
                List<String> runs = new ArrayList<>();
                Matcher r = Pattern.compile("\\d+|[A-Za-z]+").matcher(chunk);
                while (r.find()) runs.add(r.group());
                if (runs.size() > 3) {
                    out.append("[A-Za-z\\d]").append(span(chunk.length(), 2));
                } else {
                    for (String run : runs) {
                        boolean digits = Character.isDigit(run.charAt(0));
                        out.append(digits ? "\\d" : "[A-Za-z]").append(span(run.length(), digits ? 2 : 1));
                    }
                }
            }
        }
        return out.toString();
    }

    private static String span(int n, int margin) {
        return "{" + Math.max(1, n - margin) + "," + (n + margin) + "}";
    }

    // ------------------------------------------------------------------
    //  Líneas del documento
    // ------------------------------------------------------------------

    private record Tok(int start, int end, Object value) {}

    private record Cell(String label, float x0, float x1) {}

    /** {@code text} y {@code folded} miden lo mismo; {@code x} tiene una posición más. */
    private record Line(int page, float y, String text, String folded, float[] x) {}

    private static List<Line> lines(LayoutDocument doc) {
        List<Line> out = new ArrayList<>();
        int page = 0;
        for (LayoutDocument.LayoutPage p : doc.pages()) {
            page++;
            for (LayoutDocument.LayoutLine l : p.lines()) {
                String text = l.text();
                float[] x = new float[text.length() + 1];
                int pos = 0;
                float end = 0;
                for (LayoutDocument.LayoutSpan s : l.spans()) {
                    int at = text.indexOf(s.text(), pos);
                    if (at < 0) continue;
                    for (int k = pos; k < at; k++) x[k] = end;
                    int n = s.text().length();
                    for (int k = 0; k < n; k++) x[at + k] = s.x() + s.width() * k / n;
                    pos = at + n;
                    end = s.x() + s.width();
                }
                for (int k = pos; k < x.length; k++) x[k] = end;
                String cleaned = clean(text);
                out.add(new Line(page, l.y(), cleaned, fold(cleaned), x));
            }
        }
        return out;
    }

    /** Guiones, comillas y espacios raros, sin cambiar la longitud. */
    private static String clean(String s) {
        return s.replace('\u00a0', ' ').replace('\t', ' ')
                .replace('\u2013', '-').replace('\u2014', '-')
                .replace('\u2018', '\'').replace('\u2019', '\'');
    }

    /** Minúsculas y sin tildes, carácter a carácter (misma longitud). */
    private static String fold(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
            out.append(Character.toLowerCase(d.charAt(0)));
        }
        return out.toString();
    }
}
