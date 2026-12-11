-- Số thứ tự đơn theo ngày: đơn đầu tiên của ngày là 1, rồi 2, 3… (mọi kênh). Dùng để gọi số, in phiếu / tem ly /
-- hóa đơn; thay cho số "ưu tiên" tính lại liên tục trên màn điều phối.
-- Chạy tay trên Neon TRƯỚC khi deploy app-core mới (an toàn khi chạy lại).
BEGIN;

ALTER TABLE orders ADD COLUMN IF NOT EXISTS daily_no INT;

-- đơn cũ: đánh số theo giờ đặt trong từng ngày
UPDATE orders o SET daily_no = x.n
FROM (SELECT id, row_number() OVER (PARTITION BY ordered_at::date ORDER BY ordered_at, id) AS n FROM orders) x
WHERE o.id = x.id AND o.daily_no IS NULL;

CREATE TABLE IF NOT EXISTS order_daily_counters (
    order_date DATE PRIMARY KEY,
    last_no INT  NOT NULL DEFAULT 0
);
INSERT INTO order_daily_counters (order_date, last_no)
SELECT ordered_at::date, max(daily_no) FROM orders GROUP BY ordered_at::date
ON CONFLICT (order_date) DO UPDATE SET last_no = GREATEST(order_daily_counters.last_no, EXCLUDED.last_no);

CREATE INDEX IF NOT EXISTS idx_orders_daily_no ON orders ((ordered_at::date), daily_no);

COMMIT;
