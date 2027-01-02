package com.benjagest.ui.i18n;

import com.benjagest.ui.model.Language;
import java.util.HashMap;
import java.util.Map;

/**
 * PAR — Textos de "Parámetros por año", en una tabla {@code clave | ES | EN}: el
 * par va en la misma línea, así que no puede faltar un idioma. Las columnas se
 * buscan como {@code yearparams.col.BLOQUE.columna} y, si no, sin el bloque.
 */
final class YearParamsTexts {

    private YearParamsTexts() {}

    static final String PREFIX = "yearparams.";

    private static final String TABLE = """
            title | Parámetros por año | Yearly parameters
            hint | Valores legales que cambian cada año. Clona el año, cambia las cifras que publique el BOE y guarda: nóminas, modelos e informes las usan desde ese momento. | Legal values that change every year. Clone the year, type in the figures published in the BOE and save: payroll, tax forms and reports use them from then on.
            year | Año | Year
            clone | Clonar año completo | Clone whole year
            clone.prompt | Año que quieres preparar: | Year you want to prepare:
            clone.explain | Se copian los valores del último año anterior. Solo se crean los bloques que ese año todavía no tenga: lo que ya exista no se cambia. | Values are copied from the latest earlier year. Only the blocks that year does not have yet are created: existing ones are not changed.
            clone.done | Año {y} preparado: {n} bloques copiados. Revisa las cifras nuevas. | Year {y} ready: {n} blocks copied. Check the new figures.
            clone.bad_year | Escribe un año de cuatro cifras, por ejemplo 2028. | Type a four-digit year, for example 2028.
            clone.failed | No se ha podido clonar el año | The year could not be cloned
            save | Guardar | Save
            undo | Deshacer cambios | Undo changes
            saved | Guardado | Saved
            save.failed | No se ha podido guardar | Could not save
            load.failed | No se han podido cargar los parámetros | The parameters could not be loaded
            invalid | Revisa los campos marcados: hay números vacíos o mal escritos. Si algo no se aplica, pon 0. | Check the highlighted fields: some numbers are empty or mistyped. If something does not apply, type 0.
            dirty | Hay cambios sin guardar | There are unsaved changes
            discard.title | Cambios sin guardar | Unsaved changes
            discard.body | Si sigues, se pierden los cambios que has hecho en este bloque. | If you continue, the changes made in this block will be lost.
            discard.ok | Descartar cambios | Discard changes
            own | Valores propios de {y} | Own values for {y}
            inherited | Usa los valores de {y} | Uses the {y} values
            inherited.banner | {y} no tiene valores propios y usa los de {s}. Si cambias algo y guardas, {y} tendrá los suyos y {s} no se toca. | {y} has no values of its own and uses those of {s}. If you change something and save, {y} gets its own and {s} is left untouched.
            none | Sin valores | No values
            add_row | Añadir tramo | Add bracket
            remove_row | Quitar este tramo | Remove this bracket
            block.SS_RATES | Cotización: tipos y topes | Contributions: rates and caps
            block.SS_GROUPS | Bases por grupo | Bases by group
            block.SOLIDARITY | Cuota de solidaridad | Solidarity contribution
            block.OVERTIME | Horas extra | Overtime
            block.ALTERNANCIA | Formación en alternancia | Work-study training
            block.RETA | Tramos de autónomos | Self-employed brackets
            block.IRPF_SCALE | Escala de IRPF | Income tax scale
            block.IRPF_PARAMS | IRPF: mínimos y reducciones | Income tax: allowances and reductions
            block.IRPF_EXEMPT | IRPF: sueldo sin retención | Income tax: salary without withholding
            block.SEVERANCE | Indemnización por despido | Severance pay
            block.MODEL130 | Modelo 130 | Form 130
            block.CORPORATE | Impuesto de Sociedades | Corporate tax
            block.OTHER | Otros límites | Other limits
            hint.SS_RATES | Porcentajes de Seguridad Social de la nómina y topes generales de la base. | Social Security percentages used in payroll and general base caps.
            hint.SS_GROUPS | Base mínima y máxima de cada grupo. En los grupos 8 a 11 la base es diaria. Marca "Provisional" mientras no esté publicada la orden definitiva. | Minimum and maximum base of each group. Groups 8 to 11 use a daily base. Tick "Provisional" until the final order is published.
            hint.SOLIDARITY | Lo que se paga por la parte del sueldo que supera la base máxima. Cada tramo empieza en un porcentaje por encima de esa base. | Paid on the part of the salary above the maximum base. Each bracket starts at a percentage above that base.
            hint.OVERTIME | Cotización aparte de las horas extra. Las estructurales o de fuerza mayor pagan menos. | Separate contribution on overtime. Structural or force majeure hours pay less.
            hint.ALTERNANCIA | Cuota fija mensual de los contratos de formación en alternancia (421 y 521). | Fixed monthly fee of work-study training contracts (421 and 521).
            hint.RETA | Tramos mensuales de los autónomos, de menor a mayor. En el último tramo pon 9999 como rendimiento. | Monthly self-employed brackets, from lowest to highest. Use 9999 as income in the last bracket.
            hint.IRPF_SCALE | Escala que aplica la retención de las nóminas. El primer tramo empieza en 0. | Scale used for payroll withholding. The first bracket starts at 0.
            hint.IRPF_PARAMS | Cantidades que se usan para calcular la retención con los datos del modelo 145. | Amounts used to work out the withholding from the form 145 data.
            hint.IRPF_EXEMPT | Sueldo anual hasta el que no se retiene. Situación 1: soltero, viudo o separado con hijos. Situación 2: cónyuge a cargo. Situación 3: el resto. | Yearly salary up to which nothing is withheld. Situation 1: single, widowed or separated with children. Situation 2: dependent spouse. Situation 3: everyone else.
            hint.SEVERANCE | Días por año trabajado y topes que usa el cálculo del cese. | Days per year worked and caps used when working out a termination.
            hint.MODEL130 | Pago trimestral de autónomos. El 4T va aparte porque la ley puede cambiarlo solo para ese trimestre. El tipo reducido se aplica si dos años antes se facturó menos del límite; con límite 0 no se usa. | Quarterly payment for the self-employed. Q4 is separate because the law can change it for that quarter only. The reduced rate applies when turnover two years earlier was below the limit; a limit of 0 disables it.
            hint.CORPORATE | Solo para las estimaciones de cierre: el tipo depende de lo facturado el año anterior. | Only for year-end estimates: the rate depends on the previous year's turnover.
            hint.OTHER | Límites y porcentajes que usan los modelos, las facturas, las nóminas de atrasos y la revisión de autónomos. | Limits and percentages used by tax forms, invoices, back-pay payslips and the self-employed review.
            section.OTHER.retention_professional | Retenciones en facturas | Invoice withholdings
            section.OTHER.reta_generic_pct | Autónomos: gastos genéricos | Self-employed: generic expenses
            section.SS_RATES.ee_common | Porcentajes (trabajador y empresa) | Percentages (employee and company)
            section.SS_RATES.base_max_monthly | Topes de la base | Base caps
            section.IRPF_PARAMS.personal_min | Mínimos personales y familiares | Personal and family allowances
            section.IRPF_PARAMS.expense_deduction | Gastos y reducción por trabajo | Expenses and employment reduction
            section.IRPF_PARAMS.smi_reduction_max | Reducción para sueldos bajos | Low-salary reduction
            section.IRPF_PARAMS.limit_rate | Límites de la retención | Withholding limits
            section.SEVERANCE.unfair_days_per_year | Despido improcedente | Unfair dismissal
            section.SEVERANCE.objective_days_per_year | Otros ceses | Other terminations
            col.legal_reference | Referencia legal | Legal reference
            col.ee_common | Trabajador: contingencias comunes | Employee: common contingencies
            col.er_common | Empresa: contingencias comunes | Company: common contingencies
            col.ee_unemployment | Trabajador: desempleo, indefinidos | Employee: unemployment, permanent
            col.er_unemployment | Empresa: desempleo, indefinidos | Company: unemployment, permanent
            col.ee_unemployment_temporal | Trabajador: desempleo, temporales | Employee: unemployment, temporary
            col.er_unemployment_temporal | Empresa: desempleo, temporales | Company: unemployment, temporary
            col.ee_training | Trabajador: formación | Employee: training
            col.er_training | Empresa: formación | Company: training
            col.ee_mei | Trabajador: MEI | Employee: MEI
            col.er_mei | Empresa: MEI | Company: MEI
            col.er_fogasa | Empresa: FOGASA | Company: FOGASA
            col.default_at_ep | Accidentes de trabajo, por defecto | Work accidents, default
            col.base_max_monthly | Base máxima mensual | Maximum monthly base
            col.base_min_monthly | Base mínima mensual | Minimum monthly base
            col.cotiz_group | Grupo | Group
            col.SS_GROUPS.label | Categoría | Category
            col.base_min | Base mínima | Minimum base
            col.base_max | Base máxima | Maximum base
            col.is_daily | Base diaria | Daily base
            col.pending_validation | Provisional | Provisional
            col.from_pct | Desde, sobre la base máxima | From, above the maximum base
            col.employer_rate | Empresa | Company
            col.employee_rate | Trabajador | Employee
            col.structural_employer | Estructurales: empresa | Structural: company
            col.structural_employee | Estructurales: trabajador | Structural: employee
            col.normal_employer | Normales: empresa | Ordinary: company
            col.normal_employee | Normales: trabajador | Ordinary: employee
            col.employee_monthly | Cuota del trabajador | Employee fee
            col.employer_monthly | Cuota de la empresa | Company fee
            col.mei_monthly | MEI | MEI
            col.RETA.label | Tramo | Bracket
            col.income_max_monthly | Rendimiento mensual hasta | Monthly income up to
            col.quota_min | Cuota mínima | Minimum fee
            col.lower_limit | Desde | From
            col.IRPF_SCALE.rate | Retención | Withholding
            col.personal_min | Mínimo del trabajador | Employee allowance
            col.personal_over65 | Más de 65 años | Over 65
            col.personal_over75 | Más de 75 años | Over 75
            col.descendant_1 | Primer hijo | First child
            col.descendant_2 | Segundo hijo | Second child
            col.descendant_3 | Tercer hijo | Third child
            col.descendant_4plus | Cuarto hijo y siguientes | Fourth child and beyond
            col.descendant_under3 | Hijo menor de 3 años | Child under 3
            col.ascendant_over65 | Ascendiente de más de 65 | Dependent parent over 65
            col.ascendant_over75 | Ascendiente de más de 75 | Dependent parent over 75
            col.disability_33 | Discapacidad del 33 % | 33% disability
            col.disability_65 | Discapacidad del 65 % | 65% disability
            col.disability_mobility | Discapacidad: ayuda o movilidad reducida | Disability: assistance or reduced mobility
            col.expense_deduction | Otros gastos deducibles | Other deductible expenses
            col.work_reduction_max | Reducción máxima | Maximum reduction
            col.work_reduction_threshold1 | Reducción completa hasta | Full reduction up to
            col.work_reduction_factor | Factor del segundo tramo | Second bracket factor
            col.work_reduction_threshold2 | Segundo tramo hasta | Second bracket up to
            col.work_reduction_max2 | Reducción del tercer tramo | Third bracket reduction
            col.work_reduction_factor2 | Factor del tercer tramo | Third bracket factor
            col.work_reduction_threshold3 | Sin reducción desde | No reduction from
            col.reduction_more_than_2_desc | Más de dos hijos | More than two children
            col.smi_reduction_max | Reducción máxima de la cuota | Maximum tax reduction
            col.smi_reduction_threshold1 | Completa hasta un sueldo de | In full up to a salary of
            col.smi_reduction_factor | Factor de bajada | Reduction factor
            col.smi_reduction_threshold2 | Sin reducción desde | No reduction from
            col.limit_rate | Límite sobre lo que pasa del mínimo | Cap on the excess over the exempt salary
            col.limit_income_cap | Ese límite se aplica hasta | That cap applies up to
            col.mortgage_income_limit | Hipoteca anterior a 2013: sueldo hasta | Pre-2013 mortgage: salary up to
            col.mortgage_rate | Hipoteca anterior a 2013: rebaja | Pre-2013 mortgage: discount
            col.short_contract_min_rate | Mínimo en contratos de menos de un año | Minimum for contracts under one year
            col.situation | Situación familiar | Family situation
            col.children | Hijos | Children
            col.threshold | Sueldo anual sin retención | Yearly salary without withholding
            col.unfair_days_per_year | Días por año | Days per year
            col.unfair_cap_days | Tope en días | Cap in days
            col.unfair_pre2012_days_per_year | Días por año antes de 2012 | Days per year before 2012
            col.unfair_pre2012_cap_days | Tope en días antes de 2012 | Cap in days before 2012
            col.objective_days_per_year | Despido objetivo: días por año | Objective dismissal: days per year
            col.objective_cap_days | Despido objetivo: tope en días | Objective dismissal: cap in days
            col.end_contract_days_per_year | Fin de contrato temporal: días por año | End of temporary contract: days per year
            col.irpf_exempt_cap | Indemnización sin IRPF hasta | Severance free of income tax up to
            col.hard_expense_pct | Gastos de difícil justificación, 1T a 3T | Hard-to-justify expenses, Q1 to Q3
            col.hard_expense_cap | Tope, 1T a 3T | Cap, Q1 to Q3
            col.q4_hard_expense_pct | Gastos de difícil justificación, 4T | Hard-to-justify expenses, Q4
            col.q4_hard_expense_cap | Tope, 4T | Cap, Q4
            col.MODEL130.rate | Tipo general | General rate
            col.reduced_rate | Tipo reducido | Reduced rate
            col.reduced_turnover_limit | Tipo reducido si facturó menos de | Reduced rate if turnover was below
            col.general_rate | Tipo general | General rate
            col.micro_turnover_limit | Microempresa: factura menos de | Micro company: turnover below
            col.micro_first_band | Microempresa: primer tramo hasta | Micro company: first bracket up to
            col.micro_first_rate | Microempresa: tipo del primer tramo | Micro company: first bracket rate
            col.micro_rest_rate | Microempresa: tipo del resto | Micro company: rate on the rest
            col.small_turnover_limit | Pequeña empresa: factura menos de | Small company: turnover below
            col.small_rate | Pequeña empresa: tipo | Small company: rate
            col.m347_threshold | Modelo 347: declarar desde | Form 347: report from
            col.simplified_invoice_limit | Factura simplificada: importe máximo | Simplified invoice: maximum amount
            col.retention_professional | Profesionales | Professionals
            col.retention_new_professional | Nuevos profesionales | New professionals
            col.retention_rent | Alquileres | Rentals
            col.reta_generic_pct | Autónomo | Self-employed
            col.reta_generic_corporate_pct | Autónomo societario | Company-owner self-employed
            col.arrears_irpf_rate | IRPF de los atrasos | Income tax on back pay
            m130.income | Ingresos acumulados | Accumulated income
            m130.expenses | Gastos acumulados | Accumulated expenses
            m130.withheld | Retenciones soportadas | Tax withheld
            m130.previous | Pagos fraccionados previos | Previous instalments
            m130.hard | Gastos de difícil justificación ({p} %, tope {c}) | Hard-to-justify expenses ({p}%, cap {c})
            m130.rate | Tipo del pago (%) | Payment rate (%)
            m130.net | Rendimiento neto | Net profit
            m130.quota | Cuota | Tax
            m130.pay | Pago fraccionado a ingresar | Instalment to pay
            m130.why.general | En {y} facturó {t}: no baja de {l}, así que se aplica el {p} %. | Turnover in {y} was {t}: not below {l}, so {p}% applies.
            m130.why.reduced | En {y} facturó {t}: menos de {l}, así que se aplica el {p} %. Cámbialo si aquí no está toda su facturación de ese año. | Turnover in {y} was {t}: below {l}, so {p}% applies. Change it if not all of that year's turnover is recorded here.
            m130.why.saved | Se mantiene el tipo usado en un trimestre anterior de este año. | The rate used in an earlier quarter of this year is kept.
            m130.loading | Calculando... | Calculating...
            """;

    private static final Map<String, String[]> TEXTS = parse();

    private static Map<String, String[]> parse() {
        Map<String, String[]> out = new HashMap<>();
        for (String line : TABLE.split("\n")) {
            String[] p = line.split(" \\| ", -1);
            if (p.length != 3 || out.put(p[0].trim(), new String[] {p[1].trim(), p[2].trim()}) != null) {
                throw new IllegalStateException("Texto mal definido: " + line);
            }
        }
        return out;
    }

    static String get(Language lang, String key) {
        String k = key.substring(PREFIX.length());
        String[] v = TEXTS.get(k);
        // col.BLOQUE.columna → col.columna
        if (v == null && k.startsWith("col.") && k.indexOf('.', 4) > 0) {
            v = TEXTS.get("col." + k.substring(k.indexOf('.', 4) + 1));
        }
        return v == null ? key : v[lang == Language.EN ? 1 : 0];
    }
}
