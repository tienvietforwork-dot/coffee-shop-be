-- Xử lý sự cố đơn: khách bùng, làm lại món, hao hụt nguyên liệu, hoàn tiền một phần, chặn khách hay bùng.
--   * orders.status thêm NO_SHOW ("Khách bùng"): đồ đã pha mà khách không nhận / không trả tiền.
--     Không tính doanh thu phần chưa thu; nguyên liệu đã trừ ghi thành hao hụt (không trả về lô).
--   * material_batch_movements.kind thêm WASTE (hao hụt do sự cố: khách bùng, làm đổ / làm sai phải làm lại).
--   * incidents: hành động xử lý (làm lại / hoàn tiền một phần / đánh dấu khách bùng), số tiền hoàn, món làm lại.
--   * delivery_settings.no_show_limit: khách đã bùng ≥ N đơn thì đặt online / QR phải thanh toán trước (0 = tắt).
-- Chạy tay trên Neon TRƯỚC khi deploy app-core mới (an toàn khi chạy lại).
BEGIN;

ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_status_check;
ALTER TABLE orders ADD CONSTRAINT orders_status_check CHECK (status IN
    ('PENDING', 'CONFIRMED', 'PREPARING', 'READY', 'DELIVERING', 'COMPLETED', 'REJECTED', 'CANCELLED', 'NO_SHOW'));

ALTER TABLE material_batch_movements DROP CONSTRAINT IF EXISTS material_batch_movements_kind_check;
ALTER TABLE material_batch_movements ADD CONSTRAINT material_batch_movements_kind_check
    CHECK (kind IN ('CONSUME', 'RESTORE', 'DISPOSE', 'WASTE'));

ALTER TABLE incidents ADD COLUMN IF NOT EXISTS action VARCHAR(20)
    CHECK (action IN ('NONE', 'REMAKE', 'REFUND', 'NO_SHOW'));                  -- hành động khi xử lý
ALTER TABLE incidents ADD COLUMN IF NOT EXISTS refund_amount NUMERIC(12,2) CHECK (refund_amount >= 0);
ALTER TABLE incidents ADD COLUMN IF NOT EXISTS remake_note TEXT;              -- "2 × Latte, 1 × Bạc xỉu"

ALTER TABLE delivery_settings ADD COLUMN IF NOT EXISTS no_show_limit INT NOT NULL DEFAULT 2
    CHECK (no_show_limit >= 0);

CREATE INDEX IF NOT EXISTS idx_orders_no_show ON orders (customer_id) WHERE status = 'NO_SHOW';

COMMIT;
