-- Mỗi lượt đăng ký / mua gói voucher là một dòng: doanh thu gói tính theo ngày bán thật (trước đây theo updated_at)
-- và mỗi khách chỉ tự đăng ký một gói miễn phí một lần. Chạy TRƯỚC khi deploy app-promotions. Chạy lại được.
BEGIN;

CREATE TABLE IF NOT EXISTS voucher_bundle_registrations (
    id                BIGSERIAL PRIMARY KEY,
    voucher_bundle_id BIGINT        NOT NULL REFERENCES voucher_bundles (id),
    customer_id       BIGINT        REFERENCES customers (id),   -- null = lượt bán cũ, không rõ khách
    price             NUMERIC(12,2) NOT NULL CHECK (price >= 0),
    registered_at     TIMESTAMP     NOT NULL,
    created_by VARCHAR(50)  NOT NULL DEFAULT 'system',
    created_at TIMESTAMP    NOT NULL DEFAULT now(),
    updated_by VARCHAR(50),
    updated_at TIMESTAMP,
    del_flag   BOOLEAN      NOT NULL DEFAULT FALSE,
    del_user   VARCHAR(50)
);
CREATE INDEX IF NOT EXISTS idx_vb_registrations_bundle ON voucher_bundle_registrations (voucher_bundle_id, customer_id);
CREATE INDEX IF NOT EXISTS idx_vb_registrations_time ON voucher_bundle_registrations (registered_at);

-- Lượt bán cũ: không còn ngày bán thật nên giữ đúng ngày báo cáo đang dùng (updated_at).
INSERT INTO voucher_bundle_registrations (voucher_bundle_id, price, registered_at, created_by)
SELECT b.id, b.price, COALESCE(b.updated_at, b.created_at), 'migration'
FROM voucher_bundles b CROSS JOIN LATERAL generate_series(1, b.quantity)
WHERE NOT b.del_flag
  AND NOT EXISTS (SELECT 1 FROM voucher_bundle_registrations);

-- Giá trị gói = số tiền tối đa được giảm (trước đây tính nhầm thành số tiền còn phải trả).
UPDATE voucher_bundle_items i
SET bundle_item_value = ROUND(CASE WHEN v.discount_type = 'PERCENTAGE' THEN v.max_order_value * v.discount_value / 100
                                   ELSE v.discount_value END * i.quantity_per_bundle, 2)
FROM vouchers v
WHERE v.id = i.voucher_id;

UPDATE voucher_bundles b
SET bundle_value = COALESCE((SELECT SUM(i.bundle_item_value) FROM voucher_bundle_items i
                             WHERE i.voucher_bundle_id = b.id AND NOT i.del_flag), 0);

COMMIT;
