-- Option B: transition platform finance to Commission-only (keep deposit_rate for contract deposits)
-- Remove VAT rate, TNCN rate, and TNCN withholding threshold from finance settings and invoice snapshots,
-- and fold refund allocations into the 3-bucket commission-only structure.

ALTER TABLE inspection_finance_settings
    DROP CONSTRAINT IF EXISTS ck_inspection_finance_settings_vat,
    DROP CONSTRAINT IF EXISTS ck_inspection_finance_settings_tncn,
    DROP CONSTRAINT IF EXISTS ck_inspection_finance_settings_tncn_threshold;

ALTER TABLE inspection_finance_settings
    DROP COLUMN IF EXISTS vat_rate,
    DROP COLUMN IF EXISTS tncn_rate,
    DROP COLUMN IF EXISTS tncn_threshold_amount;

ALTER TABLE service_invoices
    DROP CONSTRAINT IF EXISTS ck_service_invoices_tncn_threshold;

ALTER TABLE service_invoices
    DROP COLUMN IF EXISTS vat_rate,
    DROP COLUMN IF EXISTS tncn_rate,
    DROP COLUMN IF EXISTS tncn_threshold_amount;

ALTER TABLE service_refunds
    DROP CONSTRAINT IF EXISTS ck_service_refunds_allocation_sum,
    DROP CONSTRAINT IF EXISTS service_refunds_tncn_adjustment_check,
    DROP CONSTRAINT IF EXISTS service_refunds_vat_adjustment_check;

UPDATE service_refunds
SET platform_absorbed_amount =
        platform_absorbed_amount + COALESCE(vat_adjustment, 0) + COALESCE(tncn_adjustment, 0)
WHERE inspector_payout_reduction IS NOT NULL
  AND (COALESCE(vat_adjustment, 0) <> 0 OR COALESCE(tncn_adjustment, 0) <> 0);

ALTER TABLE service_refunds
    DROP COLUMN IF EXISTS vat_adjustment,
    DROP COLUMN IF EXISTS tncn_adjustment;

ALTER TABLE service_refunds
    ADD CONSTRAINT ck_service_refunds_allocation_sum CHECK (
        (
            (inspector_payout_reduction IS NULL)
            AND (platform_commission_adjustment IS NULL)
            AND (platform_absorbed_amount IS NULL)
            AND (allocation_reconciled_by_user_id IS NULL)
            AND (allocation_reconciliation_reference IS NULL)
            AND (allocation_reconciliation_note IS NULL)
            AND (allocation_reconciled_at IS NULL)
        )
        OR (
            (inspector_payout_reduction IS NOT NULL)
            AND (platform_commission_adjustment IS NOT NULL)
            AND (platform_absorbed_amount IS NOT NULL)
            AND (((inspector_payout_reduction + platform_commission_adjustment) + platform_absorbed_amount) = amount)
            AND (
                (
                    (allocation_reconciled_by_user_id IS NULL)
                    AND (allocation_reconciliation_reference IS NULL)
                    AND (allocation_reconciliation_note IS NULL)
                    AND (allocation_reconciled_at IS NULL)
                )
                OR (
                    (allocation_reconciled_by_user_id IS NOT NULL)
                    AND (allocation_reconciliation_reference IS NOT NULL)
                    AND (allocation_reconciliation_note IS NOT NULL)
                    AND (allocation_reconciled_at IS NOT NULL)
                )
            )
        )
    );
