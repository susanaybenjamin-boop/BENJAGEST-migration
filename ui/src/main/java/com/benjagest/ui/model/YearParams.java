package com.benjagest.ui.model;

/** PAR — Lo que describe el backend de "Parámetros por año" (/api/year-params). */
public final class YearParams {

    private YearParams() {}

    /** {@code rows}: ONE (ficha), FIXED (filas fijas) o LIST (tramos que se añaden y quitan). */
    public record Block(String code, String rows, int sourceYear, boolean own) {}

    /** {@code type}: PERCENT, MONEY, FACTOR, INTEGER, TEXT, FLAG o KEY. */
    public record Column(String block, String code, String type) {
        public boolean numeric() {
            return !type.equals("TEXT") && !type.equals("FLAG") && !type.equals("KEY");
        }
    }
}
