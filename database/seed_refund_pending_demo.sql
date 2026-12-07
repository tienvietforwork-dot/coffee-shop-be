-- Dữ liệu mẫu cho khung "Chờ hoàn tiền thủ công" (Admin → Đối soát thanh toán): 3 đơn khách đã chuyển khoản qua VNPAY
-- rồi bị từ chối / hủy, VNPAY không hoàn được → khoản thanh toán REFUND_PENDING, có giao dịch PAY thành công + giao
-- dịch REFUND thất bại để màn đối soát gắn cờ "Hoàn tiền thất bại — cần hoàn tay".
-- Chạy sau refund_pending.sql. Chạy lại được: bộ mẫu cũ bị ẩn (del_flag) rồi tạo bộ mới. Mã đơn: HTDEMO-<lần chạy>-XX.
-- Gỡ hết: UPDATE payments SET del_flag = true WHERE order_id IN (SELECT id FROM orders WHERE order_code LIKE 'HTDEMO-%');
--         UPDATE orders   SET del_flag = true WHERE order_code LIKE 'HTDEMO-%';
BEGIN;

UPDATE payments SET del_flag = true, del_user = 'demo-seed'
WHERE order_id IN (SELECT id FROM orders WHERE order_code LIKE 'HTDEMO-%') AND NOT del_flag;
UPDATE orders SET del_flag = true, del_user = 'demo-seed' WHERE order_code LIKE 'HTDEMO-%' AND NOT del_flag;

-- một đơn đã trả qua VNPAY rồi bị đóng; p_refund_code NULL = VNPAY không phản hồi khi hoàn
CREATE OR REPLACE FUNCTION pg_temp.refund_demo(p_code TEXT, p_status TEXT, p_type TEXT, p_customer BIGINT, p_ordered TIMESTAMP,
                                               p_items TEXT[], p_reason TEXT, p_bank TEXT, p_txn_no TEXT, p_refund_code TEXT)
RETURNS VOID AS $$
DECLARE oid BIGINT; pid BIGINT; total NUMERIC := 0; it TEXT; c RECORD;
        paid_at TIMESTAMP; closed_at TIMESTAMP; err TEXT; ref TEXT := p_code || '-1';
BEGIN
  -- tham số là giờ Việt Nam; cột TIMESTAMP lưu UTC (app-core: hibernate.jdbc.time_zone = UTC)
  paid_at   := ((p_ordered + interval '1 minute') AT TIME ZONE 'Asia/Ho_Chi_Minh') AT TIME ZONE 'UTC';
  closed_at := ((p_ordered + interval '6 minute') AT TIME ZONE 'Asia/Ho_Chi_Minh') AT TIME ZONE 'UTC';
  INSERT INTO orders (order_code, customer_id, order_type, channel, status, cancel_reason, ordered_at, created_by, created_at)
  VALUES (p_code, p_customer, p_type, 'ONLINE', p_status, p_reason,
          (p_ordered AT TIME ZONE 'Asia/Ho_Chi_Minh') AT TIME ZONE 'UTC', 'demo-seed',
          (p_ordered AT TIME ZONE 'Asia/Ho_Chi_Minh') AT TIME ZONE 'UTC')
  RETURNING id INTO oid;
  FOREACH it IN ARRAY p_items LOOP -- 'SP001x2'
    SELECT id, price INTO c FROM coffees WHERE code = split_part(it, 'x', 1) AND NOT del_flag;
    INSERT INTO order_items (order_id, coffee_id, quantity, list_price, unit_price, line_total)
    VALUES (oid, c.id, split_part(it, 'x', 2)::INT, c.price, c.price, c.price * split_part(it, 'x', 2)::INT);
    total := total + c.price * split_part(it, 'x', 2)::INT;
  END LOOP;
  UPDATE orders SET subtotal = total, total_amount = total WHERE id = oid;

  err := CASE WHEN p_refund_code IS NULL THEN 'VNPAY không phản hồi khi hoàn tiền'
              WHEN p_refund_code = '91' THEN 'VNPAY không hoàn tiền được: Không tìm thấy giao dịch'
              WHEN p_refund_code = '94' THEN 'VNPAY không hoàn tiền được: Yêu cầu bị trùng / đang xử lý'
              ELSE 'VNPAY không hoàn tiền được: Lỗi khác (' || p_refund_code || ')' END;
  INSERT INTO payments (order_id, method, amount, status, transaction_code, paid_at, refund_note, created_by, created_at)
  VALUES (oid, 'BANK_TRANSFER', total, 'REFUND_PENDING', 'VNPAY-' || p_txn_no, paid_at,
          err || ' — cần chuyển khoản trả khách ' || trim_scale(total)::TEXT || 'đ', 'demo-seed', paid_at)
  RETURNING id INTO pid;

  INSERT INTO payment_transactions (payment_id, provider, type, txn_ref, amount, status, bank_code, provider_txn_no,
                                    response_code, transaction_status, gateway_date, completed_at, ipn_count, created_at)
  VALUES (pid, 'VNPAY', 'PAY', ref, total, 'SUCCESS', p_bank, p_txn_no, '00', '00',
          to_char(p_ordered, 'YYYYMMDDHH24MISS'), paid_at, 1, paid_at - interval '1 minute');
  INSERT INTO payment_transactions (payment_id, provider, type, txn_ref, amount, status, bank_code, response_code,
                                    transaction_status, gateway_date, completed_at, raw_response, created_at)
  VALUES (pid, 'VNPAY', 'REFUND', ref || '-R1', total, 'FAILED', p_bank, p_refund_code,
          CASE WHEN p_refund_code IS NULL THEN NULL ELSE '02' END,
          to_char(p_ordered + interval '6 minute', 'YYYYMMDDHH24MISS'), closed_at,
          CASE WHEN p_refund_code IS NULL THEN NULL ELSE 'demo refund ' || p_refund_code END, closed_at);

  INSERT INTO order_status_history (order_id, from_status, to_status, note, created_by, created_at)
  VALUES (oid, NULL, 'PENDING', 'Dữ liệu mẫu', 'demo-seed', paid_at - interval '1 minute'),
         (oid, 'PENDING', p_status, p_reason, 'demo-seed', closed_at);
END $$ LANGUAGE plpgsql;

DO $$
DECLARE
  now_vn TIMESTAMP := date_trunc('minute', now() AT TIME ZONE 'Asia/Ho_Chi_Minh');
  run    TEXT := to_char(now() AT TIME ZONE 'Asia/Ho_Chi_Minh', 'DDHH24MISS');
  c1 BIGINT; c2 BIGINT; c3 BIGINT;
BEGIN
  SELECT id INTO c1 FROM customers WHERE phone = '0912345678' AND NOT del_flag ORDER BY id LIMIT 1;
  IF c1 IS NULL THEN INSERT INTO customers (full_name, phone) VALUES ('Đặng Hoài Nam', '0912345678') RETURNING id INTO c1; END IF;
  SELECT id INTO c2 FROM customers WHERE phone = '0987654321' AND NOT del_flag ORDER BY id LIMIT 1;
  IF c2 IS NULL THEN INSERT INTO customers (full_name, phone) VALUES ('Bùi Ngọc Lan', '0987654321') RETURNING id INTO c2; END IF;
  SELECT id INTO c3 FROM customers WHERE phone = '0908447799' AND NOT del_flag ORDER BY id LIMIT 1;
  IF c3 IS NULL THEN INSERT INTO customers (full_name, phone) VALUES ('Kiều Văn Lộc', '0908447799') RETURNING id INTO c3; END IF;

  -- quán từ chối: hết nguyên liệu; VNPAY báo yêu cầu hoàn bị trùng / đang xử lý
  PERFORM pg_temp.refund_demo('HTDEMO-' || run || '-01', 'REJECTED', 'TAKE_AWAY', c1, now_vn - interval '2 hour',
                              ARRAY['SP001x2', 'SP006x1'], 'Hết sữa tươi, không pha được món', 'VNBANK', '14' || run || '01', '94');
  -- khách hủy đơn; gọi VNPAY hoàn bị timeout
  PERFORM pg_temp.refund_demo('HTDEMO-' || run || '-02', 'CANCELLED', 'TAKE_AWAY', c2, now_vn - interval '1 day 3 hour',
                              ARRAY['SP004x3'], 'Khách đổi ý, hủy đơn', 'VNBANK', '14' || run || '02', NULL);
  -- quán từ chối: ngoài giờ nhận đơn; VNPAY không tìm thấy giao dịch gốc
  PERFORM pg_temp.refund_demo('HTDEMO-' || run || '-03', 'REJECTED', 'TAKE_AWAY', c3, now_vn - interval '2 day 5 hour',
                              ARRAY['SP008x1', 'SP012x2'], 'Quán sắp đóng cửa, không kịp phục vụ', 'VNBANK', '14' || run || '03', '91');
END $$;

COMMIT;
