ALTER TABLE voucher_details DROP CONSTRAINT IF EXISTS voucher_details_status_check;
ALTER TABLE voucher_details DROP CONSTRAINT IF EXISTS vouchers_status_check;

ALTER TABLE voucher_details
    ADD CONSTRAINT voucher_details_status_check
    CHECK (status IN ('UNISSUED', 'ISSUED', 'USED', 'EXPIRED', 'REVOKED', 'ENDED'));
