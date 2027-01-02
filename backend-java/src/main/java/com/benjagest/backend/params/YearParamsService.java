package com.benjagest.backend.params;

import com.benjagest.backend.params.YearParamBlock.Column;
import com.benjagest.backend.params.YearParamBlock.Rows;
import com.benjagest.backend.params.YearParamBlock.Type;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * PAR — Lee, edita y clona los valores legales por año de {@link YearParamBlock}.
 * Único sitio que escribe en esas tablas; los motores de cálculo solo las leen.
 */
@Service
public class YearParamsService {

    /** Las filas viajan como texto plano (punto decimal) para no perder decimales. */
    public record BlockInfo(String code, String rows, Integer sourceYear, boolean own) {}

    public record ColumnInfo(String block, String code, String type) {}

    private final JdbcTemplate jdbc;

    public YearParamsService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public List<ColumnInfo> columns() {
        List<ColumnInfo> out = new ArrayList<>();
        for (YearParamBlock b : YearParamBlock.values()) {
            for (Column c : b.columns) out.add(new ColumnInfo(b.name(), c.name(), c.type().name()));
        }
        return out;
    }

    /** Años con algún valor propio, del más nuevo al más antiguo. */
    public List<Integer> years() {
        TreeSet<Integer> years = new TreeSet<>();
        for (YearParamBlock b : YearParamBlock.values()) {
            years.addAll(jdbc.queryForList(
                    "SELECT DISTINCT " + b.yearColumn + " FROM " + b.table, Integer.class));
        }
        return new ArrayList<>(years.descendingSet());
    }

    /** Para cada bloque, de qué año salen los valores que se usan en {@code year}. */
    public List<BlockInfo> blocks(int year) {
        List<BlockInfo> out = new ArrayList<>();
        for (YearParamBlock b : YearParamBlock.values()) {
            Integer source = sourceYear(b, year);
            out.add(new BlockInfo(b.name(), b.rows.name(), source, source != null && source == year));
        }
        return out;
    }

    public List<Map<String, String>> rows(int year, String blockCode) {
        YearParamBlock b = block(blockCode);
        Integer source = sourceYear(b, year);
        return source == null ? List.of() : read(b, source);
    }

    /** Reemplaza los valores de un bloque en un año. Si el año los heredaba, pasa a tener propios. */
    @Transactional
    public List<Map<String, String>> save(int year, String blockCode, List<Map<String, String>> rows) {
        requireYear(year);
        YearParamBlock b = block(blockCode);
        if (rows == null || rows.isEmpty()) throw bad("No hay valores que guardar.");
        if (b.rows == Rows.ONE && rows.size() != 1) throw bad("Este bloque lleva una sola ficha.");
        List<Object[]> values = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) values.add(parse(b, rows.get(i), i + 1));
        validate(b, year, values);
        jdbc.update("DELETE FROM " + b.table + " WHERE " + b.yearColumn + " = ?", year);
        insert(b, year, values);
        return read(b, year);
    }

    /**
     * Crea en {@code year} los bloques que aún no tenga, copiando los del último
     * año anterior. Lo que ya exista no se toca. Devuelve los bloques creados.
     */
    @Transactional
    public List<String> cloneInto(int year) {
        requireYear(year);
        List<String> created = new ArrayList<>();
        for (YearParamBlock b : YearParamBlock.values()) {
            Integer source = sourceYear(b, year);
            if (source == null || source == year) continue;
            List<Object[]> values = new ArrayList<>();
            List<Map<String, String>> rows = read(b, source);
            for (int i = 0; i < rows.size(); i++) {
                Map<String, String> row = new LinkedHashMap<>(rows.get(i));
                row.computeIfPresent("legal_reference", (k, v) -> "Copiado de " + source + ", sin revisar");
                row.computeIfPresent("pending_validation", (k, v) -> "true");
                values.add(parse(b, row, i + 1));
            }
            insert(b, year, values);
            created.add(b.name());
        }
        if (created.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "El año " + year + " ya tiene todos sus valores. No se ha cambiado nada.");
        }
        return created;
    }

    // ------------------------------------------------------------------ SQL

    private Integer sourceYear(YearParamBlock b, int year) {
        return jdbc.queryForObject("SELECT MAX(" + b.yearColumn + ") FROM " + b.table
                + " WHERE " + b.yearColumn + " <= ?", Integer.class, year);
    }

    private List<Map<String, String>> read(YearParamBlock b, int year) {
        String cols = b.columns.stream().map(Column::name).collect(Collectors.joining(", "));
        return jdbc.query("SELECT " + cols + " FROM " + b.table + " WHERE " + b.yearColumn
                + " = ? ORDER BY " + b.orderBy(), (rs, n) -> {
                    Map<String, String> row = new LinkedHashMap<>();
                    for (Column c : b.columns) {
                        String v = switch (c.type()) {
                            case TEXT -> rs.getString(c.name());
                            case FLAG -> String.valueOf(rs.getBoolean(c.name()));
                            default -> plain(rs.getBigDecimal(c.name()), c);
                        };
                        row.put(c.name(), v == null ? "" : v);
                    }
                    return row;
                }, year);
    }

    private void insert(YearParamBlock b, int year, List<Object[]> values) {
        boolean ord = b == YearParamBlock.RETA;
        String cols = (b.hasId ? "id, " : "") + b.yearColumn + (ord ? ", ord" : "") + ", "
                + b.columns.stream().map(Column::name).collect(Collectors.joining(", "));
        int count = b.columns.size() + 1 + (b.hasId ? 1 : 0) + (ord ? 1 : 0);
        String marks = String.join(", ", java.util.Collections.nCopies(count, "?"));
        for (int i = 0; i < values.size(); i++) {
            List<Object> args = new ArrayList<>();
            if (b.hasId) args.add(UUID.randomUUID().toString());
            args.add(year);
            if (ord) args.add(i);
            args.addAll(java.util.Arrays.asList(values.get(i)));
            jdbc.update("INSERT INTO " + b.table + " (" + cols + ") VALUES (" + marks + ")", args.toArray());
        }
    }

    // ---------------------------------------------------------- Validación

    private static Object[] parse(YearParamBlock b, Map<String, String> row, int line) {
        Object[] out = new Object[b.columns.size()];
        for (int i = 0; i < out.length; i++) {
            Column c = b.columns.get(i);
            String raw = row.get(c.name()) == null ? "" : row.get(c.name()).trim();
            out[i] = switch (c.type()) {
                case TEXT -> {
                    if (raw.length() > c.maxLength()) throw bad("Fila " + line + ": texto demasiado largo.");
                    if (raw.isEmpty() && "label".equals(c.name())) throw bad("Fila " + line + ": falta el nombre.");
                    yield raw.isEmpty() ? null : raw;
                }
                case FLAG -> Boolean.parseBoolean(raw);
                default -> number(c, raw, line);
            };
        }
        return out;
    }

    private static BigDecimal number(Column c, String raw, int line) {
        if (raw.isEmpty()) throw bad("Fila " + line + ": hay un número vacío. Si no se aplica, pon 0.");
        BigDecimal v;
        try {
            v = new BigDecimal(raw);
        } catch (NumberFormatException ex) {
            throw bad("Fila " + line + ": \"" + raw + "\" no es un número.");
        }
        if (v.signum() < 0) throw bad("Fila " + line + ": no puede haber números negativos.");
        if (c.type() == Type.PERCENT && v.compareTo(BigDecimal.valueOf(100)) > 0) {
            throw bad("Fila " + line + ": un porcentaje no puede pasar de 100.");
        }
        if (v.compareTo(new BigDecimal("999999999")) > 0) throw bad("Fila " + line + ": número demasiado grande.");
        if (v.stripTrailingZeros().scale() > c.scale()) {
            throw bad("Fila " + line + ": \"" + raw + "\" tiene demasiados decimales (máximo " + c.scale() + ").");
        }
        return v;
    }

    private void validate(YearParamBlock b, int year, List<Object[]> values) {
        switch (b) {
            case IRPF_SCALE, SOLIDARITY -> {
                Set<BigDecimal> seen = new HashSet<>();
                boolean zero = false;
                for (Object[] v : values) {
                    BigDecimal from = ((BigDecimal) v[0]).stripTrailingZeros();
                    if (!seen.add(from)) throw bad("Hay dos tramos que empiezan en " + from.toPlainString() + ".");
                    zero |= from.signum() == 0;
                }
                if (!zero) throw bad("El primer tramo tiene que empezar en 0.");
            }
            case RETA -> {
                BigDecimal prev = null;
                for (int i = 0; i < values.size(); i++) {
                    BigDecimal income = (BigDecimal) values.get(i)[1];
                    if (prev != null && income.compareTo(prev) <= 0) {
                        throw bad("Fila " + (i + 1) + ": los rendimientos tienen que ir de menor a mayor.");
                    }
                    prev = income;
                    requireMinMax(values.get(i), 2, 3, i + 1);
                }
            }
            case SS_GROUPS -> {
                for (int i = 0; i < values.size(); i++) requireMinMax(values.get(i), 2, 3, i + 1);
            }
            default -> { }
        }
        if (b.rows == Rows.FIXED) {
            Integer source = sourceYear(b, year);
            if (source != null && !keys(b, values).equals(keys(b, read(b, source).stream()
                    .map(r -> parse(b, r, 0)).toList()))) {
                throw bad("En este bloque no se pueden añadir ni quitar filas.");
            }
        }
    }

    private static List<String> keys(YearParamBlock b, List<Object[]> values) {
        return values.stream().map(v -> {
            StringBuilder k = new StringBuilder();
            for (int i = 0; i < v.length; i++) {
                if (b.columns.get(i).type() == Type.KEY) k.append(((BigDecimal) v[i]).intValue()).append('/');
            }
            return k.toString();
        }).sorted().toList();
    }

    private static void requireMinMax(Object[] v, int min, int max, int line) {
        if (((BigDecimal) v[min]).compareTo((BigDecimal) v[max]) > 0) {
            throw bad("Fila " + line + ": la base mínima es mayor que la máxima.");
        }
    }

    private static String plain(BigDecimal v, Column c) {
        if (v == null) return null;
        BigDecimal s = v.stripTrailingZeros();
        int scale = c.type() == Type.KEY || c.type() == Type.INTEGER ? 0 : Math.max(2, s.scale());
        return s.setScale(scale, java.math.RoundingMode.UNNECESSARY).toPlainString();
    }

    private static YearParamBlock block(String code) {
        try {
            return YearParamBlock.valueOf(code);
        } catch (IllegalArgumentException ex) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Bloque desconocido.");
        }
    }

    private static void requireYear(int year) {
        if (year < 2000 || year > 2100) throw bad("Año fuera de rango.");
    }

    private static ResponseStatusException bad(String message) {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST, message);
    }
}
