package com.benjagest.ui.screens;

import com.benjagest.ui.model.YearParams.Block;
import com.benjagest.ui.model.YearParams.Column;
import com.benjagest.ui.service.LaborApiClient;
import com.benjagest.ui.support.RefreshBus;
import com.benjagest.ui.support.Router;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import javafx.concurrent.Task;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;

/**
 * PAR — "Parámetros por año": una sola pantalla para todos los valores legales
 * que cambian cada año. El backend dice qué bloques y columnas hay; aquí solo se
 * pintan, así que un bloque nuevo no necesita pantalla nueva (solo sus textos en
 * {@code YearParamsTexts}). Sustituye a las pestañas de tipos, bases, escala,
 * indemnización y tramos RETA.
 */
public class YearParamsScreen extends ScreenBase {

    private final LaborApiClient api;

    private final ComboBox<Integer> yearCombo = new ComboBox<>();
    private final ListView<Block> blockList = new ListView<>();
    private final Label title = new Label();
    private final Label hint = new Label();
    private final Label banner = new Label();
    private final Label status = new Label();
    private final Button saveBtn = new Button();
    private final Button undoBtn = new Button();
    private final Button cloneBtn = new Button();
    private final Button addRowBtn = new Button();
    private final ScrollPane editorScroll = new ScrollPane();

    /** Bloque que sale abierto al entrar; null = el primero. */
    private String startBlock;
    private List<Column> columns = List.of();
    private Integer year;
    private Block block;
    /** Filas tal como las dio el backend, para saber si hay cambios. */
    private List<Map<String, String>> loaded = List.of();
    private final List<Map<String, Cell>> cells = new ArrayList<>();
    private boolean restoring;
    /** Descarta respuestas que llegan tarde, cuando ya se está mirando otra cosa. */
    private int request;

    public YearParamsScreen(LaborApiClient api, Function<String, String> tt, Router router) {
        super(tt, router);
        this.api = api;
    }

    private String p(String key) { return t("yearparams." + key); }

    public Node build() { return build(null); }

    /** Abre la pantalla con {@code start} ya elegido en la lista. */
    public Node build(String start) {
        this.startBlock = start;
        Label intro = new Label(p("hint"));
        intro.setWrapText(true);
        intro.getStyleClass().add("settings-hint");
        // Sin esto, en ventana baja el texto se corta en vez de saltar de línea.
        for (Label l : List.of(intro, hint, banner)) l.setMinHeight(Region.USE_PREF_SIZE);

        yearCombo.setPrefWidth(110);
        cloneBtn.setText(p("clone"));
        cloneBtn.setGraphic(icon("fas-copy"));
        cloneBtn.getStyleClass().add("button-secondary");
        cloneBtn.setOnAction(e -> askClone());
        saveBtn.setText(p("save"));
        saveBtn.setGraphic(icon("fas-save"));
        saveBtn.getStyleClass().add("button-primary");
        saveBtn.setOnAction(e -> save());
        undoBtn.setText(p("undo"));
        undoBtn.setGraphic(icon("fas-undo"));
        undoBtn.getStyleClass().add("button-secondary");
        undoBtn.setOnAction(e -> render(loaded));
        addRowBtn.setText(p("add_row"));
        addRowBtn.setGraphic(icon("fas-plus"));
        addRowBtn.getStyleClass().add("button-secondary");
        addRowBtn.setOnAction(e -> addRow());
        status.getStyleClass().add("settings-hint");

        var actions = actionFlow(new Label(p("year")), yearCombo, saveBtn, undoBtn, addRowBtn, cloneBtn, status);
        title.getStyleClass().add("settings-section-title");
        hint.setWrapText(true);
        hint.getStyleClass().add("settings-hint");
        banner.setWrapText(true);
        banner.getStyleClass().add("holiday-warning-body");
        banner.setMaxWidth(Double.MAX_VALUE);
        editorScroll.setFitToWidth(true);
        editorScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        editorScroll.getStyleClass().add("year-params-scroll");
        editorScroll.setPrefViewportHeight(420);
        editorScroll.setMinHeight(160);

        VBox editor = new VBox(8, title, hint, banner, editorScroll);
        VBox.setVgrow(editorScroll, Priority.ALWAYS);
        HBox.setHgrow(editor, Priority.ALWAYS);
        HBox body = new HBox(16);
        blockList.setMinWidth(230);
        blockList.setPrefWidth(270);
        blockList.setCellFactory(lv -> new BlockCell());
        body.getChildren().addAll(blockList, editor);

        VBox content = new VBox(10, intro, actions, body);
        content.setPadding(new Insets(16));
        VBox.setVgrow(body, Priority.ALWAYS);

        yearCombo.valueProperty().addListener((o, old, now) -> {
            if (restoring || now == null || now.equals(year)) return;
            if (!canLeave()) {
                restore(() -> yearCombo.setValue(old));
                return;
            }
            year = now;
            loadBlocks();
        });
        blockList.getSelectionModel().selectedItemProperty().addListener((o, old, now) -> {
            if (restoring || now == null || (block != null && now.code().equals(block.code()))) return;
            if (!canLeave()) {
                restore(() -> blockList.getSelectionModel().select(old));
                return;
            }
            block = now;
            loadRows();
        });
        RefreshBus.subscribe(RefreshBus.TOPIC_YEAR_PARAMS, () -> {
            if (!isDirty()) loadYears(year);
        }, content);

        updateButtons();
        loadYears(java.time.Year.now().getValue());
        return content;
    }

    private void restore(Runnable r) {
        restoring = true;
        try { r.run(); } finally { restoring = false; }
    }

    // ------------------------------------------------------------- Carga

    private record Head(List<Integer> years, List<Column> columns) {}

    private void loadYears(Integer wanted) {
        run(null, () -> new Head(api.yearParamYears(),
                columns.isEmpty() ? api.yearParamColumns() : columns), head -> {
            columns = head.columns();
            List<Integer> years = new ArrayList<>(head.years());
            int current = java.time.Year.now().getValue();
            if (!years.contains(current)) years.add(current);
            years.sort(java.util.Comparator.reverseOrder());
            year = wanted != null && years.contains(wanted) ? wanted : current;
            restore(() -> {
                yearCombo.getItems().setAll(years);
                yearCombo.setValue(year);
            });
            loadBlocks();
        }, "load.failed");
    }

    private void loadBlocks() {
        int y = year;
        run(null, () -> api.yearParamBlocks(y), blocks -> {
            if (y != year || blocks.isEmpty()) return;
            String code = block != null ? block.code() : startBlock != null ? startBlock : blocks.get(0).code();
            block = blocks.stream().filter(b -> b.code().equals(code)).findFirst().orElse(blocks.get(0));
            restore(() -> {
                blockList.getItems().setAll(blocks);
                blockList.getSelectionModel().select(block);
            });
            loadRows();
        }, "load.failed");
    }

    private void loadRows() {
        int y = year;
        Block b = block;
        int id = ++request;
        run(null, () -> api.yearParamRows(y, b.code(), columnsOf(b)), rows -> {
            if (id != request) return;
            loaded = rows;
            render(rows);
            loaded = typed(); // un año sin valores pinta campos vacíos: no son cambios
            updateButtons();
        }, "load.failed");
    }

    private List<Column> columnsOf(Block b) {
        return columns.stream().filter(c -> c.block().equals(b.code())).toList();
    }

    // ------------------------------------------------------------ Pintado

    private void render(List<Map<String, String>> rows) {
        if (block == null) return;
        cells.clear();
        title.setText(p("block." + block.code()) + " · " + year);
        hint.setText(p("hint." + block.code()));
        boolean inherited = !block.own() && block.sourceYear() > 0;
        banner.setText(p("inherited.banner").replace("{y}", String.valueOf(year))
                .replace("{s}", String.valueOf(block.sourceYear())));
        banner.setVisible(inherited);
        banner.setManaged(inherited);
        editorScroll.setContent("ONE".equals(block.rows()) ? form(rows) : table(rows));
        addRowBtn.setVisible("LIST".equals(block.rows()));
        addRowBtn.setManaged(addRowBtn.isVisible());
        status.setText("");
        updateButtons();
    }

    /** Ficha: dos parejas etiqueta + campo por fila, que se reparten todo el ancho. */
    private Node form(List<Map<String, String>> rows) {
        Map<String, String> values = rows.isEmpty() ? Map.of() : rows.get(0);
        Map<String, Cell> row = new LinkedHashMap<>();
        cells.add(row);
        GridPane grid = grid();
        for (int i = 0; i < 4; i++) {
            ColumnConstraints cc = new ColumnConstraints();
            cc.setPercentWidth(i % 2 == 0 ? 30 : 20);
            cc.setFillWidth(true);
            grid.getColumnConstraints().add(cc);
        }
        int line = 0;
        int side = 0;
        for (Column c : columnsOf(block)) {
            String sectionKey = "yearparams.section." + block.code() + "." + c.code();
            String section = t(sectionKey);
            boolean wide = "TEXT".equals(c.type());
            if (side == 1 && (wide || !section.equals(sectionKey))) { line++; side = 0; }
            if (!section.equals(sectionKey)) {
                Label s = new Label(section);
                s.getStyleClass().add("settings-section-title");
                GridPane.setMargin(s, new Insets(line == 0 ? 0 : 10, 0, 0, 0));
                grid.add(s, 0, line++, 4, 1);
            }
            Cell cell = new Cell(c, values.getOrDefault(c.code(), ""));
            row.put(c.code(), cell);
            Label l = header(c);
            grid.add(l, side * 2, line);
            grid.add(cell.node, side * 2 + 1, line, wide ? 3 : 1, 1);
            if (wide || side == 1) { line++; side = 0; } else { side = 1; }
        }
        return grid;
    }

    /** Tabla editable con cabeceras; las columnas crecen con la ventana. */
    private Node table(List<Map<String, String>> rows) {
        GridPane grid = grid();
        List<Column> cols = columnsOf(block);
        boolean list = "LIST".equals(block.rows());
        for (int i = 0; i < cols.size(); i++) {
            Column c = cols.get(i);
            ColumnConstraints cc = new ColumnConstraints();
            boolean small = "FLAG".equals(c.type()) || "KEY".equals(c.type());
            cc.setMinWidth(small ? 70 : 100);
            cc.setPrefWidth("TEXT".equals(c.type()) ? 260 : small ? 100 : 160);
            cc.setHgrow(small ? Priority.SOMETIMES : Priority.ALWAYS);
            cc.setFillWidth(true);
            grid.getColumnConstraints().add(cc);
            Label l = header(c);
            if (c.numeric()) GridPane.setHalignment(l, HPos.RIGHT);
            grid.add(l, i, 0);
        }
        for (int r = 0; r < rows.size(); r++) {
            Map<String, Cell> row = new LinkedHashMap<>();
            cells.add(row);
            for (int i = 0; i < cols.size(); i++) {
                Column c = cols.get(i);
                Cell cell = new Cell(c, rows.get(r).getOrDefault(c.code(), ""));
                row.put(c.code(), cell);
                grid.add(cell.node, i, r + 1);
            }
            if (list) {
                Button del = new Button();
                del.setGraphic(icon("fas-trash"));
                del.getStyleClass().add("row-icon-button");
                del.setTooltip(new javafx.scene.control.Tooltip(p("remove_row")));
                del.setAccessibleText(p("remove_row"));
                del.setOnAction(e -> {
                    List<Map<String, String>> now = typed();
                    now.remove(cells.indexOf(row));
                    redraw(now);
                });
                grid.add(del, cols.size(), r + 1);
            }
        }
        return grid;
    }

    private GridPane grid() {
        GridPane grid = new GridPane();
        grid.setHgap(12);
        grid.setVgap(8);
        grid.setPadding(new Insets(6, 14, 14, 2));
        grid.setMaxWidth(Double.MAX_VALUE);
        return grid;
    }

    private Label header(Column c) {
        String unit = switch (c.type()) {
            case "PERCENT" -> " (%)";
            case "MONEY" -> " (€)";
            default -> "";
        };
        Label l = new Label(p("col." + block.code() + "." + c.code()) + unit);
        l.setWrapText(true);
        l.setMinHeight(Region.USE_PREF_SIZE);
        return l;
    }

    private void addRow() {
        List<Map<String, String>> now = typed();
        now.add(new LinkedHashMap<>());
        redraw(now);
        cells.get(cells.size() - 1).values().iterator().next().node.requestFocus();
    }

    private void redraw(List<Map<String, String>> rows) {
        cells.clear();
        editorScroll.setContent(table(rows));
        updateButtons();
    }

    /** Lo que hay escrito ahora, sin validar: lo ilegible se conserva tal cual. */
    private List<Map<String, String>> typed() {
        List<Map<String, String>> out = new ArrayList<>();
        for (Map<String, Cell> row : cells) {
            Map<String, String> m = new LinkedHashMap<>();
            row.forEach((k, c) -> m.put(k, c.typed()));
            out.add(m);
        }
        return out;
    }

    private boolean isDirty() {
        return block != null && !typed().equals(loaded);
    }

    private void updateButtons() {
        boolean dirty = isDirty();
        saveBtn.setDisable(!dirty);
        undoBtn.setDisable(!dirty);
        cloneBtn.setDisable(dirty);
        status.setText(dirty ? p("dirty") : "");
    }

    /** false si hay cambios sin guardar y el usuario prefiere seguir. */
    public boolean canLeave() {
        if (!isDirty()) return true;
        ButtonType ok = new ButtonType(p("discard.ok"), ButtonBar.ButtonData.OK_DONE);
        Alert a = new Alert(Alert.AlertType.CONFIRMATION, p("discard.body"), ok, ButtonType.CANCEL);
        a.setTitle(p("discard.title"));
        a.setHeaderText(p("discard.title"));
        a.getDialogPane().setPrefWidth(480);
        a.initOwner(yearCombo.getScene().getWindow());
        return a.showAndWait().orElse(ButtonType.CANCEL) == ok;
    }

    // ----------------------------------------------------------- Acciones

    private void save() {
        boolean bad = false;
        for (Map<String, Cell> row : cells) {
            for (Cell c : row.values()) bad |= !c.check();
        }
        if (bad) {
            showError(p("save.failed"), p("invalid"));
            return;
        }
        int y = year;
        Block b = block;
        List<Map<String, String>> rows = typed();
        saveBtn.setDisable(true);
        run("yearparams-save", () -> {
            api.saveYearParamRows(y, b.code(), columnsOf(b), rows);
            return null;
        }, ok -> {
            loaded = rows; // ya no hay cambios pendientes: el aviso recarga esta pantalla
            toast(p("saved"));
            RefreshBus.emit(RefreshBus.TOPIC_YEAR_PARAMS);
        }, "save.failed");
    }

    private void askClone() {
        int next = yearCombo.getItems().stream().mapToInt(Integer::intValue).max()
                .orElse(java.time.Year.now().getValue()) + 1;
        TextInputDialog ask = new TextInputDialog(String.valueOf(next));
        ask.setTitle(p("clone"));
        ask.setHeaderText(p("clone.explain"));
        ask.setContentText(p("clone.prompt"));
        ask.initOwner(yearCombo.getScene().getWindow());
        ask.getDialogPane().setPrefWidth(520);
        ask.setResizable(true);
        ask.showAndWait().ifPresent(s -> {
            if (!s.trim().matches("20\\d\\d")) {
                showError(p("clone.failed"), p("clone.bad_year"));
                return;
            }
            int target = Integer.parseInt(s.trim());
            run("yearparams-clone", () -> api.cloneYearParams(target), created -> {
                toast(p("clone.done").replace("{y}", String.valueOf(target))
                        .replace("{n}", String.valueOf(created)));
                year = target;
                RefreshBus.emit(RefreshBus.TOPIC_YEAR_PARAMS);
            }, "clone.failed");
        });
    }

    /**
     * Las cargas van sin nombre: con él, el shell descarta la segunda si la
     * primera sigue en marcha, y al cambiar rápido de bloque se quedaría el viejo.
     */
    private <T> void run(String name, Callable<T> work, Consumer<T> done, String errorKey) {
        Task<T> task = new Task<>() {
            @Override protected T call() throws Exception { return work.call(); }
        };
        task.setOnSucceeded(e -> done.accept(task.getValue()));
        task.setOnFailed(e -> {
            updateButtons();
            showError(p(errorKey), task.getException() == null ? "" : task.getException().getMessage());
        });
        start(task, name);
    }

    // ------------------------------------------------------------- Piezas

    private final class BlockCell extends ListCell<Block> {
        @Override protected void updateItem(Block b, boolean empty) {
            super.updateItem(b, empty);
            setText(null);
            if (empty || b == null) { setGraphic(null); return; }
            Label name = new Label(p("block." + b.code()));
            Label from = new Label(b.sourceYear() <= 0 ? p("none")
                    : p(b.own() ? "own" : "inherited").replace("{y}", String.valueOf(b.sourceYear())));
            from.getStyleClass().add("settings-hint");
            setGraphic(new VBox(1, name, from));
        }
    }

    /** Un valor editable. Por dentro va en texto plano ("1300.50"); en pantalla, "1.300,50". */
    private final class Cell {
        final Column column;
        final Node node;
        private final Supplier<String> typed;

        Cell(Column column, String value) {
            this.column = column;
            switch (column.type()) {
                case "FLAG" -> {
                    CheckBox box = new CheckBox();
                    box.setSelected("true".equals(value));
                    box.selectedProperty().addListener((o, a, b) -> updateButtons());
                    node = box;
                    typed = () -> String.valueOf(box.isSelected());
                }
                case "KEY" -> {
                    node = new Label(value);
                    typed = () -> value;
                }
                case "TEXT" -> {
                    TextField f = field(value);
                    node = f;
                    typed = () -> f.getText() == null ? "" : f.getText().trim();
                }
                default -> {
                    TextField f = field(display(value, column.type()));
                    f.setAlignment(Pos.CENTER_RIGHT);
                    // Al salir del campo se ve cómo se ha entendido el número.
                    f.focusedProperty().addListener((o, a, focused) -> {
                        String plain = parseNumber(f.getText(), column.type());
                        if (!focused && plain != null) f.setText(display(plain, column.type()));
                    });
                    node = f;
                    typed = () -> {
                        String plain = parseNumber(f.getText(), column.type());
                        if (plain == null) return f.getText() == null ? "" : f.getText();
                        // Mismo número que el cargado → mismo texto, para no marcar cambios falsos.
                        return !value.isEmpty() && same(plain, value) ? value : plain;
                    };
                }
            }
        }

        private TextField field(String text) {
            TextField f = new TextField(text);
            f.setMaxWidth(Double.MAX_VALUE);
            f.textProperty().addListener((o, a, b) -> {
                f.getStyleClass().remove("field-error");
                updateButtons();
            });
            return f;
        }

        String typed() { return typed.get(); }

        boolean check() {
            if (!column.numeric()) return true;
            boolean ok = parseNumber(((TextField) node).getText(), column.type()) != null;
            node.getStyleClass().remove("field-error");
            if (!ok) node.getStyleClass().add("field-error");
            return ok;
        }
    }

    private static boolean same(String a, String b) {
        try {
            return new BigDecimal(a).compareTo(new BigDecimal(b)) == 0;
        } catch (NumberFormatException ex) {
            return false;
        }
    }

    /**
     * Número escrito a la española → texto plano, o null si no se entiende. Con
     * coma, los puntos son de millar. Sin coma, "1.300" es mil trescientos en
     * euros y días, pero "0.125" es un decimal en porcentajes y factores.
     */
    static String parseNumber(String raw, String type) {
        String s = raw == null ? "" : raw.replace("€", "").replace("%", "").replaceAll("[\\s\\u00A0]", "");
        boolean grouped = s.matches("\\d{1,3}(\\.\\d{3})+(,\\d+)?");
        boolean amount = type.equals("MONEY") || type.equals("INTEGER");
        if (grouped && (s.contains(",") || amount)) s = s.replace(".", "");
        s = s.replace(',', '.');
        return s.matches("\\d+(\\.\\d+)?") ? s : null;
    }

    static String display(String plain, String type) {
        if (plain == null || plain.isBlank()) return "";
        DecimalFormatSymbols es = new DecimalFormatSymbols(Locale.ROOT);
        es.setDecimalSeparator(',');
        es.setGroupingSeparator('.');
        String pattern = switch (type) {
            case "MONEY" -> "#,##0.00";
            case "PERCENT" -> "0.00#";
            case "FACTOR" -> "0.00##";
            default -> "0";
        };
        try {
            BigDecimal v = new BigDecimal(plain);
            // Más decimales de los que se enseñan: se dejan a la vista para que se corrijan.
            DecimalFormat f = new DecimalFormat(pattern, es);
            f.setMaximumFractionDigits(Math.max(f.getMaximumFractionDigits(), v.stripTrailingZeros().scale()));
            return f.format(v);
        } catch (NumberFormatException ex) {
            return plain;
        }
    }
}
