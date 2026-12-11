-- Dữ liệu mẫu cho thống kê "lượt khách" ở màn Bàn & mã QR: 30 ngày gần nhất (tính cả hôm nay tới giờ chạy),
-- mỗi bàn vài lượt / ngày, dồn vào giờ cao điểm (sáng, trưa, chiều, tối). Mỗi lượt có 1 đơn, đôi khi khách gọi thêm
-- đơn thứ 2; ngồi ở sân vườn / bàn đông người lâu hơn. Đơn đã hoàn tất, thu tiền lúc khách rời bàn (đa số) hoặc trả
-- trước qua QR. Mọi đơn mẫu không gắn khách (không cộng điểm), mã TBL-MMDD-xxxxx.
-- Chạy lại được: bộ cũ bị ẩn (del_flag) rồi tạo bộ mới.
-- Gỡ hết: UPDATE orders SET del_flag = true, del_user = 'demo-seed' WHERE order_code LIKE 'TBL-%';
BEGIN;

UPDATE orders SET del_flag = true, del_user = 'demo-seed' WHERE order_code LIKE 'TBL-%' AND NOT del_flag;

SELECT setseed(0.4242);

DO $$
DECLARE
  -- giờ Việt Nam; cột TIMESTAMP lưu UTC (app-core: hibernate.jdbc.time_zone = UTC)
  now_vn   TIMESTAMP := (now() AT TIME ZONE 'Asia/Ho_Chi_Minh');
  t        RECORD;
  d        DATE;
  n        INT;
  i        INT;
  k        INT;
  seq      INT := 0;
  start_at TIMESTAMP;
  served   TIMESTAMP;
  leave_at TIMESTAMP;
  sit_min  INT;
  orders_n INT;
  o_at     TIMESTAMP;
  oid      BIGINT;
  total    NUMERIC;
  qty      INT;
  c        RECORD;
  prepaid  BOOLEAN;
  chan     TEXT;
  -- giờ khách hay vào (lặp = trọng số)
  hours    INT[] := ARRAY[7,7,8,8,8,9,9,10,11,11,12,12,12,13,14,15,15,16,16,17,18,19,19,20,20,20,21];
  utc      TEXT := 'Asia/Ho_Chi_Minh';
BEGIN
  FOR d IN SELECT generate_series(now_vn::date - 29, now_vn::date, interval '1 day')::date LOOP
    FOR t IN SELECT d.id, d.capacity, a.name AS area FROM dining_tables d LEFT JOIN table_areas a ON a.id = d.area_id
             WHERE NOT d.del_flag AND d.status <> 'INACTIVE' ORDER BY d.id LOOP
      -- cuối tuần đông hơn
      n := 1 + floor(random() * (CASE WHEN extract(isodow FROM d) >= 6 THEN 5 ELSE 3 END))::INT;
      FOR i IN 1..n LOOP
        start_at := d + make_interval(hours => hours[1 + floor(random() * array_length(hours, 1))::INT],
                                      mins => floor(random() * 60)::INT);
        -- thời gian ngồi: 15–55 phút, sân vườn / bàn 6 chỗ ngồi lâu hơn
        sit_min := 15 + floor(random() * 40)::INT
                   + CASE WHEN t.area ILIKE 'sân%' THEN 12 ELSE 0 END
                   + CASE WHEN coalesce(t.capacity, 2) >= 6 THEN 10 ELSE 0 END;
        leave_at := start_at + make_interval(mins => sit_min);
        CONTINUE WHEN leave_at > now_vn - interval '5 minute';
        -- lượt của cùng bàn không chồng nhau: bỏ nếu trùng lượt đã tạo
        CONTINUE WHEN EXISTS (
          SELECT 1 FROM orders o WHERE o.table_id = t.id AND o.order_code LIKE 'TBL-%' AND NOT o.del_flag
            AND (o.ordered_at AT TIME ZONE 'UTC' AT TIME ZONE utc) BETWEEN start_at - interval '70 minute' AND leave_at + interval '20 minute');

        prepaid := random() < 0.25;                       -- trả trước qua QR
        chan := CASE WHEN prepaid OR random() < 0.4 THEN 'QR' ELSE 'COUNTER' END;
        orders_n := CASE WHEN sit_min > 30 AND random() < 0.3 THEN 2 ELSE 1 END;  -- gọi thêm món

        FOR k IN 1..orders_n LOOP
          o_at := CASE WHEN k = 1 THEN start_at ELSE start_at + make_interval(mins => 10 + floor(random() * (sit_min - 20))::INT) END;
          served := o_at + make_interval(mins => 5 + floor(random() * 8)::INT);
          seq := seq + 1;
          INSERT INTO orders (order_code, table_id, order_type, channel, status, note, ordered_at, stock_deducted, created_by, created_at)
          VALUES ('TBL-' || to_char(d, 'MMDD') || '-' || lpad(seq::TEXT, 5, '0'), t.id, 'DINE_IN', chan, 'COMPLETED',
                  'Dữ liệu mẫu lượt khách', (o_at AT TIME ZONE utc) AT TIME ZONE 'UTC', TRUE, 'demo-seed',
                  (o_at AT TIME ZONE utc) AT TIME ZONE 'UTC')
          RETURNING id INTO oid;
          total := 0;
          -- số ly ~ số người: 1 → sức chứa của bàn (đơn gọi thêm 1–2 ly)
          FOR qty IN 1..(CASE WHEN k = 1 THEN 1 + floor(random() * coalesce(t.capacity, 2))::INT ELSE 1 + floor(random() * 2)::INT END) LOOP
            SELECT id, price INTO c FROM coffees WHERE NOT del_flag AND status = 'AVAILABLE' ORDER BY random() LIMIT 1;
            INSERT INTO order_items (order_id, coffee_id, quantity, list_price, unit_price, line_total)
            VALUES (oid, c.id, 1, c.price, c.price, c.price);
            total := total + c.price;
          END LOOP;
          UPDATE orders SET subtotal = total, total_amount = total WHERE id = oid;
          INSERT INTO payments (order_id, method, amount, status, paid_at, created_by, created_at)
          VALUES (oid, CASE WHEN prepaid THEN 'BANK_TRANSFER' ELSE 'CASH' END, total, 'PAID',
                  ((CASE WHEN prepaid THEN o_at ELSE leave_at END) AT TIME ZONE utc) AT TIME ZONE 'UTC', 'demo-seed',
                  (o_at AT TIME ZONE utc) AT TIME ZONE 'UTC');
          INSERT INTO order_status_history (order_id, from_status, to_status, note, created_by, created_at) VALUES
            (oid, NULL, 'PENDING', 'Dữ liệu mẫu', 'demo-seed', (o_at AT TIME ZONE utc) AT TIME ZONE 'UTC'),
            (oid, 'PENDING', 'COMPLETED', 'Đã phục vụ', 'demo-seed',
             ((CASE WHEN prepaid AND k = orders_n THEN leave_at ELSE served END) AT TIME ZONE utc) AT TIME ZONE 'UTC');
        END LOOP;
      END LOOP;
    END LOOP;
  END LOOP;
  RAISE NOTICE 'Đã tạo % đơn mẫu tại bàn', seq;
END $$;

COMMIT;
