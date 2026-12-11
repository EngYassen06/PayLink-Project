-- Allow DUPLICATE_ENTRY in reconciliation_difference.difference_type
ALTER TABLE reconciliation_difference
    DROP CHECK CK_reconciliation_difference_type,
ADD CONSTRAINT CK_reconciliation_difference_type CHECK (difference_type IN
        ('STATUS_MISMATCH', 'AMOUNT_MISMATCH', 'MISSING_IN_SETTLEMENT', 'MISSING_IN_PAYLINK', 'DUPLICATE_ENTRY'));