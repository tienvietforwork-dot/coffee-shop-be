-- Run after migrate_crm_referrals_data_rights.sql.
-- Customer 360 merge support: keep merged profiles traceable and accept old referral codes.
BEGIN;

CREATE TABLE IF NOT EXISTS public.crm_customer_merge_aliases (
    merged_customer_id BIGINT PRIMARY KEY REFERENCES public.customers(id),
    canonical_customer_id BIGINT NOT NULL REFERENCES public.customers(id),
    merged_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT ck_crm_customer_merge_not_self CHECK (merged_customer_id <> canonical_customer_id)
);
CREATE INDEX IF NOT EXISTS idx_crm_customer_merge_canonical
    ON public.crm_customer_merge_aliases(canonical_customer_id);

CREATE OR REPLACE FUNCTION public.crm_canonical_customer_id(input_id BIGINT)
RETURNS BIGINT
LANGUAGE SQL
STABLE
AS $$
    SELECT COALESCE(
        (SELECT canonical_customer_id FROM public.crm_customer_merge_aliases WHERE merged_customer_id = input_id),
        input_id
    )
$$;

CREATE TABLE IF NOT EXISTS public.crm_referral_code_aliases (
    code VARCHAR(24) PRIMARY KEY,
    customer_id BIGINT NOT NULL REFERENCES public.customers(id),
    source_referral_code_id BIGINT NOT NULL REFERENCES public.crm_referral_codes(id),
    created_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_crm_referral_code_alias_customer
    ON public.crm_referral_code_aliases(customer_id);

COMMIT;
