-- ===========================================================================
-- V186 — PAR: todos los valores legales que cambian cada año, en tablas por año.
--
-- Aditiva. Lo que el usuario ya haya introducido NO se toca: las filas de 2027
-- solo se crean si ese año no existe, y los tramos RETA de 2026 solo se corrigen
-- si siguen exactamente como los sembró V117 (estaban mal).
--
-- Fuentes: Orden PJC/297/2026 (BOE-A-2026-7296); RDL 38/2026 (BOE-A-2026-24120);
-- RDL 43/2026 (BOE-A-2026-24701); RDL 46/2026 (BOE-A-2026-26373); Ley 27/2014,
-- art. 29 y DT 44. Lo marcado "provisional" sale del proyecto de orden de
-- cotización de 2027, pendiente de publicarse.
-- ===========================================================================

-- --- Cuota de solidaridad (art. 19 bis y DT 42 LGSS) ------------------------
-- from_pct = % por ENCIMA de la base máxima donde empieza el tramo: la ley lo
-- define así, de modo que al cambiar la base máxima los tramos se mueven solos.
CREATE TABLE IF NOT EXISTS ss_solidarity_rates (
    year INT NOT NULL,
    from_pct DECIMAL(7,2) NOT NULL,
    employer_rate DECIMAL(6,3) NOT NULL,
    employee_rate DECIMAL(6,3) NOT NULL,
    CONSTRAINT pk_ss_solidarity_rates PRIMARY KEY (year, from_pct)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO ss_solidarity_rates (year, from_pct, employer_rate, employee_rate) VALUES
 (2026,  0, 0.96, 0.19), (2026, 10, 1.04, 0.21), (2026, 50, 1.22, 0.24),
 (2027,  0, 1.15, 0.23), (2027, 10, 1.25, 0.25), (2027, 50, 1.46, 0.29);

-- --- Modelo 130 -------------------------------------------------------------
-- El 4T va aparte porque en 2026 la ley cambió el porcentaje solo para él.
CREATE TABLE IF NOT EXISTS tax_model130_params (
    year INT NOT NULL,
    hard_expense_pct DECIMAL(6,3) NOT NULL,
    hard_expense_cap DECIMAL(12,2) NOT NULL,
    q4_hard_expense_pct DECIMAL(6,3) NOT NULL,
    q4_hard_expense_cap DECIMAL(12,2) NOT NULL,
    rate DECIMAL(6,3) NOT NULL,
    reduced_rate DECIMAL(6,3) NOT NULL,
    reduced_turnover_limit DECIMAL(14,2) NOT NULL DEFAULT 0, -- 0 = no hay tipo reducido
    legal_reference VARCHAR(200) NULL,
    CONSTRAINT pk_tax_model130_params PRIMARY KEY (year)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO tax_model130_params VALUES
 (2015, 5, 2000,  5, 2000, 20, 20,      0, 'RIRPF art. 30 y 110'),
 (2023, 7, 2000,  7, 2000, 20, 20,      0, 'LIRPF DA 56'),
 (2024, 5, 2000,  5, 2000, 20, 20,      0, 'RIRPF art. 30 y 110'),
 (2026, 5, 2000, 10, 3000, 20, 20,      0, 'RDL 43/2026: 4T al 10 %, tope 3.000'),
 (2027, 5, 2000,  5, 2000, 20, 19, 250000, 'LIRPF art. 101.11 (RDL 43/2026)');

-- --- Impuesto sobre Sociedades (estimación de cierre) -----------------------
CREATE TABLE IF NOT EXISTS tax_corporate_params (
    year INT NOT NULL,
    general_rate DECIMAL(6,3) NOT NULL,
    micro_turnover_limit DECIMAL(14,2) NOT NULL,
    micro_first_band DECIMAL(14,2) NOT NULL,
    micro_first_rate DECIMAL(6,3) NOT NULL,
    micro_rest_rate DECIMAL(6,3) NOT NULL,
    small_turnover_limit DECIMAL(14,2) NOT NULL,
    small_rate DECIMAL(6,3) NOT NULL,
    legal_reference VARCHAR(200) NULL,
    CONSTRAINT pk_tax_corporate_params PRIMARY KEY (year)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO tax_corporate_params VALUES
 (2015, 25, 1000000, 50000, 25, 25, 10000000, 25, 'LIS art. 29'),
 (2023, 25, 1000000, 50000, 23, 23, 10000000, 25, 'LIS art. 29 (Ley 31/2022)'),
 (2025, 25, 1000000, 50000, 21, 22, 10000000, 24, 'LIS DT 44 (Ley 7/2024)'),
 (2026, 25, 1000000, 50000, 19, 21, 10000000, 23, 'LIS DT 44 (Ley 7/2024)'),
 (2027, 25, 1000000, 50000, 17, 20, 10000000, 22, 'LIS art. 29 y DT 44 (Ley 7/2024)');

-- --- Otros límites ----------------------------------------------------------
CREATE TABLE IF NOT EXISTS tax_other_params (
    year INT NOT NULL,
    m347_threshold DECIMAL(12,2) NOT NULL,
    simplified_invoice_limit DECIMAL(12,2) NOT NULL,
    arrears_irpf_rate DECIMAL(6,3) NOT NULL,
    legal_reference VARCHAR(200) NULL,
    CONSTRAINT pk_tax_other_params PRIMARY KEY (year)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT IGNORE INTO tax_other_params VALUES
 (2015, 3005.06, 400, 15, 'RD 1065/2007 art. 33; RD 1619/2012 art. 4; LIRPF art. 101.1'),
 (2027, 3005.06, 400, 15, 'RD 1065/2007 art. 33; RD 1619/2012 art. 4; LIRPF art. 101.1');

-- --- IRPF: reducción para sueldos bajos y valores que estaban en el código --
ALTER TABLE irpf_retention_params
    ADD COLUMN IF NOT EXISTS smi_reduction_max DECIMAL(14,2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS smi_reduction_threshold1 DECIMAL(14,2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS smi_reduction_factor DECIMAL(8,4) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS smi_reduction_threshold2 DECIMAL(14,2) NOT NULL DEFAULT 0,
    ADD COLUMN IF NOT EXISTS mortgage_income_limit DECIMAL(14,2) NOT NULL DEFAULT 33007.20,
    ADD COLUMN IF NOT EXISTS mortgage_rate DECIMAL(6,3) NOT NULL DEFAULT 2.000,
    ADD COLUMN IF NOT EXISTS short_contract_min_rate DECIMAL(6,3) NOT NULL DEFAULT 2.000;

-- 2027: copia de 2026 (la escala y los mínimos no cambian) + la reducción nueva.
INSERT IGNORE INTO irpf_retention_brackets (year, lower_limit, rate)
SELECT 2027, b.lower_limit, b.rate FROM irpf_retention_brackets b
 WHERE b.year = 2026
   AND NOT EXISTS (SELECT 1 FROM irpf_retention_brackets x WHERE x.year = 2027);
INSERT IGNORE INTO irpf_exempt_thresholds (year, situation, children, threshold)
SELECT 2027, e.situation, e.children, e.threshold FROM irpf_exempt_thresholds e
 WHERE e.year = 2026
   AND NOT EXISTS (SELECT 1 FROM irpf_exempt_thresholds x WHERE x.year = 2027);
INSERT IGNORE INTO irpf_retention_params
    (year, personal_min, personal_over65, personal_over75, descendant_1, descendant_2,
     descendant_3, descendant_4plus, descendant_under3, ascendant_over65, ascendant_over75,
     disability_33, disability_65, disability_mobility, expense_deduction,
     work_reduction_max, work_reduction_threshold1, work_reduction_threshold2,
     work_reduction_factor, work_reduction_max2, work_reduction_threshold3,
     work_reduction_factor2, reduction_more_than_2_desc, limit_rate, limit_income_cap,
     legal_reference)
SELECT 2027, personal_min, personal_over65, personal_over75, descendant_1, descendant_2,
     descendant_3, descendant_4plus, descendant_under3, ascendant_over65, ascendant_over75,
     disability_33, disability_65, disability_mobility, expense_deduction,
     work_reduction_max, work_reduction_threshold1, work_reduction_threshold2,
     work_reduction_factor, work_reduction_max2, work_reduction_threshold3,
     work_reduction_factor2, reduction_more_than_2_desc, limit_rate, limit_income_cap,
     'RIRPF art. 80-89 y 85.3 (RDL 38/2026)'
  FROM irpf_retention_params WHERE year = 2026;
-- Las columnas son nuevas: aquí siempre están a 0, no hay edición que pisar.
UPDATE irpf_retention_params
   SET smi_reduction_max = 1033.58, smi_reduction_threshold1 = 18004,
       smi_reduction_factor = 0.20, smi_reduction_threshold2 = 23171.89
 WHERE year = 2027;

-- --- Seguridad Social 2027 (base máxima y bases por grupo: provisionales) ---
INSERT IGNORE INTO ss_contribution_rates
    (year, ee_common, ee_unemployment, ee_unemployment_temporal, ee_training, ee_mei,
     er_common, er_unemployment, er_unemployment_temporal, er_fogasa, er_training, er_mei,
     default_at_ep, base_max_monthly, base_min_monthly, legal_reference)
SELECT 2027, ee_common, ee_unemployment, ee_unemployment_temporal, ee_training, 0.17,
     er_common, er_unemployment, er_unemployment_temporal, er_fogasa, er_training, 0.83,
     default_at_ep, 5341.20, base_min_monthly,
     'RDL 46/2026; base máx. provisional (proyecto de orden 2027)'
  FROM ss_contribution_rates WHERE year = 2026;

INSERT INTO ss_contribution_group_bases
    (id, year_number, cotiz_group, label, base_min, base_max, is_daily, pending_validation)
SELECT UUID(), 2027, g.cotiz_group, g.label,
       CASE WHEN g.is_daily THEN 50.01
            ELSE CASE g.cotiz_group WHEN 1 THEN 2095.20 WHEN 2 THEN 1737.60 WHEN 3 THEN 1511.70 ELSE 1500.30 END END,
       CASE WHEN g.is_daily THEN 178.04 ELSE 5341.20 END, g.is_daily, TRUE
  FROM ss_contribution_group_bases g
 WHERE g.year_number = 2026
   AND NOT EXISTS (SELECT 1 FROM ss_contribution_group_bases x WHERE x.year_number = 2027);

INSERT IGNORE INTO overtime_contribution_rates
    (year, structural_employer, structural_employee, normal_employer, normal_employee, legal_reference)
SELECT 2027, structural_employer, structural_employee, normal_employer, normal_employee, legal_reference
  FROM overtime_contribution_rates WHERE year = 2026;

INSERT IGNORE INTO formacion_alternancia_quotas
    (year, employee_monthly, employer_monthly, mei_monthly, legal_reference)
VALUES (2027, 38.21, 171.03, 15.00, 'Provisional: proyecto de orden de cotización 2027');

INSERT INTO severance_params
    (id, year_number, unfair_days_per_year, unfair_cap_days, unfair_pre2012_days_per_year,
     unfair_pre2012_cap_days, objective_days_per_year, objective_cap_days,
     end_contract_days_per_year, irpf_exempt_cap, legal_reference)
SELECT UUID(), 2027, s.unfair_days_per_year, s.unfair_cap_days, s.unfair_pre2012_days_per_year,
     s.unfair_pre2012_cap_days, s.objective_days_per_year, s.objective_cap_days,
     s.end_contract_days_per_year, s.irpf_exempt_cap, s.legal_reference
  FROM severance_params s
 WHERE s.year_number = (SELECT MAX(y.year_number) FROM severance_params y WHERE y.year_number <= 2026)
   AND NOT EXISTS (SELECT 1 FROM severance_params x WHERE x.year_number = 2027);

-- --- RETA -------------------------------------------------------------------
-- 2026: V117 traía cifras equivocadas. Solo se corrigen si nadie las ha tocado.
SET @reta_sin_tocar := (
    SELECT COUNT(*) = 15 AND SUM(income_max_monthly) = 43066 AND SUM(base_min) = 15920.66
           AND SUM(base_max) = 27555.63 AND SUM(quota_min) = 7062.42
      FROM reta_tramos WHERE year_number = 2026);
UPDATE reta_tramos r
  JOIN (SELECT 0 o, 670.00 inc, 653.59 bmin, 718.94 bmax, 205.88 q
UNION ALL SELECT 1 o, 900.00 inc, 718.95 bmin, 900.00 bmax, 226.47 q
UNION ALL SELECT 2 o, 1166.70 inc, 849.67 bmin, 1166.70 bmax, 267.65 q
UNION ALL SELECT 3 o, 1300.00 inc, 950.98 bmin, 1300.00 bmax, 299.56 q
UNION ALL SELECT 4 o, 1500.00 inc, 960.78 bmin, 1500.00 bmax, 302.65 q
UNION ALL SELECT 5 o, 1700.00 inc, 960.78 bmin, 1700.00 bmax, 302.65 q
UNION ALL SELECT 6 o, 1850.00 inc, 1143.79 bmin, 1850.00 bmax, 360.29 q
UNION ALL SELECT 7 o, 2030.00 inc, 1209.15 bmin, 2030.00 bmax, 380.88 q
UNION ALL SELECT 8 o, 2330.00 inc, 1274.51 bmin, 2330.00 bmax, 401.47 q
UNION ALL SELECT 9 o, 2760.00 inc, 1356.21 bmin, 2760.00 bmax, 427.21 q
UNION ALL SELECT 10 o, 3190.00 inc, 1437.91 bmin, 3190.00 bmax, 452.94 q
UNION ALL SELECT 11 o, 3620.00 inc, 1519.61 bmin, 3620.00 bmax, 478.68 q
UNION ALL SELECT 12 o, 4050.00 inc, 1601.31 bmin, 4050.00 bmax, 504.41 q
UNION ALL SELECT 13 o, 6000.00 inc, 1732.03 bmin, 5101.20 bmax, 545.59 q
UNION ALL SELECT 14 o, 9999.00 inc, 1928.10 bmin, 5101.20 bmax, 607.35 q) o ON o.o = r.ord
   SET r.income_max_monthly = o.inc, r.base_min = o.bmin, r.base_max = o.bmax, r.quota_min = o.q
 WHERE r.year_number = 2026 AND @reta_sin_tocar = 1;

INSERT INTO reta_tramos
    (id, year_number, ord, label, income_max_monthly, base_min, base_max, quota_min)
SELECT UUID(), 2027, n.o, n.l, n.inc, n.bmin, n.bmax, n.q
  FROM (SELECT 0 o, 'Tramo 1 reducida' l, 670.00 inc, 653.59 bmin, 718.94 bmax, 206.53 q
UNION ALL SELECT 1 o, 'Tramo 2 reducida' l, 900.00 inc, 718.95 bmin, 900.00 bmax, 227.19 q
UNION ALL SELECT 2 o, 'Tramo 3 reducida' l, 1166.70 inc, 849.67 bmin, 1166.70 bmax, 268.50 q
UNION ALL SELECT 3 o, 'Tramo 1 general' l, 1300.00 inc, 950.98 bmin, 1300.00 bmax, 300.51 q
UNION ALL SELECT 4 o, 'Tramo 2 general' l, 1500.00 inc, 960.78 bmin, 1500.00 bmax, 303.61 q
UNION ALL SELECT 5 o, 'Tramo 3 general' l, 1700.00 inc, 960.78 bmin, 1700.00 bmax, 303.61 q
UNION ALL SELECT 6 o, 'Tramo 4 general' l, 1850.00 inc, 1143.79 bmin, 1850.00 bmax, 361.44 q
UNION ALL SELECT 7 o, 'Tramo 5 general' l, 2030.00 inc, 1209.15 bmin, 2030.00 bmax, 382.09 q
UNION ALL SELECT 8 o, 'Tramo 6 general' l, 2330.00 inc, 1274.51 bmin, 2330.00 bmax, 402.75 q
UNION ALL SELECT 9 o, 'Tramo 7 general' l, 2760.00 inc, 1356.21 bmin, 2760.00 bmax, 428.56 q
UNION ALL SELECT 10 o, 'Tramo 8 general' l, 3190.00 inc, 1437.91 bmin, 3190.00 bmax, 454.38 q
UNION ALL SELECT 11 o, 'Tramo 9 general' l, 3620.00 inc, 1519.61 bmin, 3620.00 bmax, 480.20 q
UNION ALL SELECT 12 o, 'Tramo 10 general' l, 4050.00 inc, 1601.31 bmin, 4050.00 bmax, 506.01 q
UNION ALL SELECT 13 o, 'Tramo 11 general' l, 6000.00 inc, 1732.03 bmin, 5341.20 bmax, 547.32 q
UNION ALL SELECT 14 o, 'Tramo 12 general' l, 9999.00 inc, 1928.10 bmin, 5341.20 bmax, 609.28 q) n
 WHERE NOT EXISTS (SELECT 1 FROM reta_tramos x WHERE x.year_number = 2027);
