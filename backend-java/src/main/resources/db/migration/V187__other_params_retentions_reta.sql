-- PAR-3 (2027-01-02) — Dos grupos de cifras legales que faltaban en Parámetros
-- por año: las retenciones de las facturas y los gastos genéricos del autónomo.
-- Aditiva: las filas existentes toman el valor vigente como valor por defecto.
ALTER TABLE tax_other_params
    ADD COLUMN IF NOT EXISTS retention_professional DECIMAL(6,3) NOT NULL DEFAULT 15,
    ADD COLUMN IF NOT EXISTS retention_new_professional DECIMAL(6,3) NOT NULL DEFAULT 7,
    ADD COLUMN IF NOT EXISTS retention_rent DECIMAL(6,3) NOT NULL DEFAULT 19,
    ADD COLUMN IF NOT EXISTS reta_generic_pct DECIMAL(6,3) NOT NULL DEFAULT 7,
    ADD COLUMN IF NOT EXISTS reta_generic_corporate_pct DECIMAL(6,3) NOT NULL DEFAULT 3;
