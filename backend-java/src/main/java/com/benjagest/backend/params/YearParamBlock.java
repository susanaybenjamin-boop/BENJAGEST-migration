package com.benjagest.backend.params;

import static com.benjagest.backend.params.YearParamBlock.Column.factor;
import static com.benjagest.backend.params.YearParamBlock.Column.flag;
import static com.benjagest.backend.params.YearParamBlock.Column.integer;
import static com.benjagest.backend.params.YearParamBlock.Column.key;
import static com.benjagest.backend.params.YearParamBlock.Column.money;
import static com.benjagest.backend.params.YearParamBlock.Column.percent;
import static com.benjagest.backend.params.YearParamBlock.Column.text;

import java.util.List;

/**
 * PAR — Catálogo de los bloques de valores legales que cambian cada año. Añadir
 * uno nuevo es añadir una entrada aquí (y sus textos en la UI): leer, editar,
 * validar y clonar salen solos.
 *
 * <p>Tablas y columnas son constantes de este archivo, nunca datos del usuario,
 * así que {@link YearParamsService} puede montar el SQL con ellas.
 */
enum YearParamBlock {

    SS_RATES("ss_contribution_rates", "year", Rows.ONE, false,
            percent("ee_common", 2), percent("er_common", 2),
            percent("ee_unemployment", 2), percent("er_unemployment", 2),
            percent("ee_unemployment_temporal", 2), percent("er_unemployment_temporal", 2),
            percent("ee_training", 2), percent("er_training", 2),
            percent("ee_mei", 2), percent("er_mei", 2),
            percent("er_fogasa", 2), percent("default_at_ep", 2),
            money("base_max_monthly"), money("base_min_monthly"), text("legal_reference", 200)),

    SS_GROUPS("ss_contribution_group_bases", "year_number", Rows.FIXED, true,
            key("cotiz_group"), text("label", 120), money("base_min"), money("base_max"),
            flag("is_daily"), flag("pending_validation")),

    SOLIDARITY("ss_solidarity_rates", "year", Rows.LIST, false,
            percent("from_pct", 2), percent("employer_rate", 3), percent("employee_rate", 3)),

    OVERTIME("overtime_contribution_rates", "year", Rows.ONE, false,
            percent("structural_employer", 3), percent("structural_employee", 3),
            percent("normal_employer", 3), percent("normal_employee", 3), text("legal_reference", 200)),

    ALTERNANCIA("formacion_alternancia_quotas", "year", Rows.ONE, false,
            money("employee_monthly"), money("employer_monthly"), money("mei_monthly"),
            text("legal_reference", 200)),

    RETA("reta_tramos", "year_number", Rows.LIST, true,
            text("label", 60), money("income_max_monthly"), money("base_min"), money("base_max"),
            money("quota_min")),

    IRPF_SCALE("irpf_retention_brackets", "year", Rows.LIST, false,
            money("lower_limit"), percent("rate", 3)),

    IRPF_PARAMS("irpf_retention_params", "year", Rows.ONE, false,
            money("personal_min"), money("personal_over65"), money("personal_over75"),
            money("descendant_1"), money("descendant_2"), money("descendant_3"),
            money("descendant_4plus"), money("descendant_under3"),
            money("ascendant_over65"), money("ascendant_over75"),
            money("disability_33"), money("disability_65"), money("disability_mobility"),
            money("expense_deduction"),
            money("work_reduction_max"), money("work_reduction_threshold1"),
            factor("work_reduction_factor"), money("work_reduction_threshold2"),
            money("work_reduction_max2"), factor("work_reduction_factor2"),
            money("work_reduction_threshold3"), money("reduction_more_than_2_desc"),
            money("smi_reduction_max"), money("smi_reduction_threshold1"),
            factor("smi_reduction_factor"), money("smi_reduction_threshold2"),
            percent("limit_rate", 3), money("limit_income_cap"),
            money("mortgage_income_limit"), percent("mortgage_rate", 3),
            percent("short_contract_min_rate", 3), text("legal_reference", 200)),

    IRPF_EXEMPT("irpf_exempt_thresholds", "year", Rows.FIXED, false,
            key("situation"), key("children"), money("threshold")),

    SEVERANCE("severance_params", "year_number", Rows.ONE, true,
            factor("unfair_days_per_year", 2), integer("unfair_cap_days"),
            factor("unfair_pre2012_days_per_year", 2), integer("unfair_pre2012_cap_days"),
            factor("objective_days_per_year", 2), integer("objective_cap_days"),
            factor("end_contract_days_per_year", 2), money("irpf_exempt_cap"),
            text("legal_reference", 255)),

    MODEL130("tax_model130_params", "year", Rows.ONE, false,
            percent("hard_expense_pct", 3), money("hard_expense_cap"),
            percent("q4_hard_expense_pct", 3), money("q4_hard_expense_cap"),
            percent("rate", 3), percent("reduced_rate", 3), money("reduced_turnover_limit"),
            text("legal_reference", 200)),

    CORPORATE("tax_corporate_params", "year", Rows.ONE, false,
            percent("general_rate", 3), money("micro_turnover_limit"), money("micro_first_band"),
            percent("micro_first_rate", 3), percent("micro_rest_rate", 3),
            money("small_turnover_limit"), percent("small_rate", 3), text("legal_reference", 200)),

    OTHER("tax_other_params", "year", Rows.ONE, false,
            money("m347_threshold"), money("simplified_invoice_limit"),
            percent("arrears_irpf_rate", 3),
            percent("retention_professional", 3), percent("retention_new_professional", 3),
            percent("retention_rent", 3),
            percent("reta_generic_pct", 3), percent("reta_generic_corporate_pct", 3),
            text("legal_reference", 200));

    /** ONE = una ficha; FIXED = filas que no se añaden ni se quitan; LIST = tramos libres. */
    enum Rows { ONE, FIXED, LIST }

    enum Type { PERCENT, MONEY, FACTOR, INTEGER, TEXT, FLAG, KEY }

    record Column(String name, Type type, int scale, int maxLength) {
        static Column percent(String n, int scale) { return new Column(n, Type.PERCENT, scale, 0); }
        static Column money(String n) { return new Column(n, Type.MONEY, 2, 0); }
        static Column factor(String n) { return factor(n, 4); }
        static Column factor(String n, int scale) { return new Column(n, Type.FACTOR, scale, 0); }
        static Column integer(String n) { return new Column(n, Type.INTEGER, 0, 0); }
        static Column text(String n, int max) { return new Column(n, Type.TEXT, 0, max); }
        static Column flag(String n) { return new Column(n, Type.FLAG, 0, 0); }
        static Column key(String n) { return new Column(n, Type.KEY, 0, 0); }
    }

    final String table;
    final String yearColumn;
    final Rows rows;
    final boolean hasId;
    final List<Column> columns;

    YearParamBlock(String table, String yearColumn, Rows rows, boolean hasId, Column... columns) {
        this.table = table;
        this.yearColumn = yearColumn;
        this.rows = rows;
        this.hasId = hasId;
        this.columns = List.of(columns);
    }

    /** Orden de las filas: RETA lleva el suyo propio; el resto, por la primera columna. */
    String orderBy() {
        return switch (this) {
            case RETA -> "ord";
            case IRPF_EXEMPT -> "situation, children";
            default -> columns.get(0).name();
        };
    }
}
