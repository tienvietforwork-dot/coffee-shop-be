-- Dữ liệu mẫu (giả) cho phần Nguyên liệu: quy cách đóng gói, lô nhập kho có hạn sử dụng, lô đang tiêu hao,
-- lịch sử biến động lô (CONSUME / RESTORE / DISPOSE) và số ngày cảnh báo hạn riêng từng nguyên liệu.
-- Chạy sau seed.sql (cần 12 nguyên liệu mẫu). Mọi ngày tính theo lúc chạy, nên luôn thấy đủ các trường hợp:
--   - lô đã quá hạn còn hàng (Hạt Arabica)
--   - lô sắp hết hạn trong số ngày cảnh báo (Sữa tươi, Trứng gà, Cam vàng, Sả cây, Cốt dừa, Sữa đặc, Robusta)
--   - lô đã dùng hết (Robusta lô cũ), lô bị xuất hủy (Trứng gà, Cam vàng, Sữa tươi)
--   - lô không có hạn sử dụng (Đá viên)
-- Chạy lại được: lô mẫu cũ (mã LD-...) và biến động của chúng bị xóa rồi tạo lại.
-- Gỡ hết: chạy phần "dọn dữ liệu mẫu cũ" bên dưới rồi cập nhật lại materials.quantity / consuming_batch_id.
BEGIN;

-- ===== dọn dữ liệu mẫu cũ =====
UPDATE materials SET consuming_batch_id = NULL
WHERE consuming_batch_id IN (SELECT id FROM material_batches WHERE code LIKE 'LD-%');
DELETE FROM material_batch_movements WHERE batch_id IN (SELECT id FROM material_batches WHERE code LIKE 'LD-%');
DELETE FROM material_batches WHERE code LIKE 'LD-%';

-- ===== đơn vị tính (bổ sung nếu thiếu) =====
INSERT INTO units (name)
SELECT u FROM unnest(ARRAY['g', 'kg', 'ml', 'l', 'quả', 'gói', 'hộp', 'chai', 'lon', 'bó', 'bao']) AS u
WHERE NOT EXISTS (SELECT 1 FROM units x WHERE lower(x.name) = lower(u) AND NOT x.del_flag);

-- ===== số ngày cảnh báo hạn theo từng nguyên liệu =====
UPDATE materials m SET expiry_warning_days = v.days, updated_by = 'demo-seed', updated_at = now()
FROM (VALUES
 ('Cà phê Robusta rang xay', 30), ('Hạt Arabica', 30), ('Sữa đặc', 14), ('Sữa tươi', 3),
 ('Đường', 30), ('Trứng gà', 2), ('Cốt dừa', 5), ('Cam vàng', 2),
 ('Đá viên', 0), ('Sả cây', 3), ('Whipping cream', 5), ('Muối', 30)
) AS v(material, days)
WHERE m.name = v.material AND NOT m.del_flag;

-- ===== quy cách đóng gói (thêm nếu chưa có; 1 gói = size đơn vị tính) =====
INSERT INTO material_packages (material_id, name, size, created_by)
SELECT m.id, v.pkg, v.size, 'demo-seed'
FROM (VALUES
 ('Cà phê Robusta rang xay', 'Túi 500g', 500), ('Cà phê Robusta rang xay', 'Túi 1kg', 1000), ('Cà phê Robusta rang xay', 'Bao 5kg', 5000),
 ('Hạt Arabica', 'Túi 250g', 250), ('Hạt Arabica', 'Túi 1kg', 1000),
 ('Sữa đặc', 'Lon 380ml', 380), ('Sữa đặc', 'Thùng 48 lon', 18240),
 ('Sữa tươi', 'Hộp 1 lít', 1000), ('Sữa tươi', 'Thùng 12 hộp', 12000),
 ('Đường', 'Túi 1kg', 1000), ('Đường', 'Bao 50kg', 50000),
 ('Trứng gà', 'Vỉ 10 quả', 10), ('Trứng gà', 'Khay 30 quả', 30),
 ('Cốt dừa', 'Lon 400ml', 400),
 ('Cam vàng', 'Túi 10 quả', 10),
 ('Đá viên', 'Bao 20kg', 20000),
 ('Sả cây', 'Bó 500g', 500),
 ('Whipping cream', 'Hộp 1 lít', 1000),
 ('Muối', 'Túi 500g', 500)
) AS v(material, pkg, size)
JOIN materials m ON m.name = v.material AND NOT m.del_flag
WHERE NOT EXISTS (SELECT 1 FROM material_packages p
                  WHERE p.material_id = m.id AND lower(p.name) = lower(v.pkg) AND NOT p.del_flag);

-- ===== lô nhập kho =====
-- recv / exp: số ngày so với hôm nay (exp NULL = không có hạn); remaining: còn lại sau các biến động bên dưới
CREATE TEMP TABLE demo_lots ON COMMIT DROP AS
SELECT * FROM (VALUES
 -- code,         phiếu nhập,  nguyên liệu,              quy cách,       số gói, recv, exp,  còn lại, hủy, trả lại, ghi chú
 ('LD-ROB-00', 'PN-DEMO-01', 'Cà phê Robusta rang xay', 'Túi 1kg',      3,   -120,  -20,      0,    0,    0, 'Lô cũ, đã dùng hết'),
 ('LD-ROB-01', 'PN-DEMO-02', 'Cà phê Robusta rang xay', 'Túi 1kg',      4,    -60,   20,   1250,    0,  150, 'NCC Cà phê Cầu Đất'),
 ('LD-ROB-02', 'PN-DEMO-05', 'Cà phê Robusta rang xay', 'Bao 5kg',      2,    -10,  170,  10000,    0,    0, 'NCC Cà phê Cầu Đất'),
 ('LD-ARA-01', 'PN-DEMO-01', 'Hạt Arabica',             'Túi 1kg',      2,    -90,   -3,    300,    0,    0, 'Quá hạn, chờ xử lý'),
 ('LD-ARA-02', 'PN-DEMO-06', 'Hạt Arabica',             'Túi 250g',     8,     -5,  175,   2000,    0,    0, NULL),
 ('LD-SDC-01', 'PN-DEMO-03', 'Sữa đặc',                 'Lon 380ml',   24,    -40,   12,   1520,    0,    0, NULL),
 ('LD-SDC-02', 'PN-DEMO-07', 'Sữa đặc',                 'Thùng 48 lon', 1,     -3,  300,  18240,    0,    0, NULL),
 ('LD-STU-01', 'PN-DEMO-04', 'Sữa tươi',                'Hộp 1 lít',    6,     -6,    1,   1800, 1000,    0, 'Hủy 1 hộp bị phồng'),
 ('LD-STU-02', 'PN-DEMO-08', 'Sữa tươi',                'Thùng 12 hộp', 1,     -1,    7,  12000,    0,    0, NULL),
 ('LD-DUO-01', 'PN-DEMO-02', 'Đường',                   'Túi 1kg',     10,    -30,  335,   6400,    0,    0, NULL),
 ('LD-TRU-01', 'PN-DEMO-04', 'Trứng gà',                'Khay 30 quả',  1,     -9,   -1,      0,    4,    0, 'Hết hạn, đã hủy 4 quả'),
 ('LD-TRU-02', 'PN-DEMO-07', 'Trứng gà',                'Vỉ 10 quả',    6,     -2,    1,     51,    0,    1, NULL),
 ('LD-CDU-01', 'PN-DEMO-03', 'Cốt dừa',                 'Lon 400ml',   12,    -15,    4,   2000,    0,    0, NULL),
 ('LD-CAM-01', 'PN-DEMO-06', 'Cam vàng',                'Túi 10 quả',   2,     -4,    2,      8,    2,    0, 'Hủy 2 quả bị dập'),
 ('LD-DAV-01', 'PN-DEMO-08', 'Đá viên',                 'Bao 20kg',     2,      0, NULL,  26000,    0,    0, 'Đá không có hạn sử dụng'),
 ('LD-SAC-01', 'PN-DEMO-06', 'Sả cây',                  'Bó 500g',      2,     -5,    2,    400,    0,    0, NULL),
 ('LD-WHI-01', 'PN-DEMO-02', 'Whipping cream',          'Hộp 1 lít',    3,    -20,   25,   2100,    0,    0, NULL),
 ('LD-MUO-01', 'PN-DEMO-01', 'Muối',                    'Túi 500g',     2,    -45,  500,    820,    0,    0, NULL)
) AS v(code, receipt, material, pkg, cnt, recv, exp, remaining, disposed, restored, note);

INSERT INTO material_batches (code, receipt_code, material_id, package_id, package_name, package_size, package_count,
                              quantity, remaining, expiry_date, received_date, note, created_by, created_at)
SELECT d.code, d.receipt, m.id, p.id, p.name, p.size, d.cnt, p.size * d.cnt, d.remaining,
       CURRENT_DATE + d.exp, CURRENT_DATE + d.recv, d.note, 'demo-seed', (CURRENT_DATE + d.recv) + TIME '08:30'
FROM demo_lots d
JOIN materials m ON m.name = d.material AND NOT m.del_flag
JOIN material_packages p ON p.material_id = m.id AND p.name = d.pkg AND NOT p.del_flag;

-- ===== lịch sử biến động =====
-- CONSUME: phần đã pha chia đều theo ngày từ lúc nhập tới hôm nay (đã dùng = nhập − còn lại − hủy + trả lại)
INSERT INTO material_batch_movements (batch_id, order_id, kind, quantity, note, created_by, created_at)
SELECT b.id, NULL, 'CONSUME', round(used.total / used.days, 2), 'Pha chế (dữ liệu mẫu)', 'demo-seed',
       (b.received_date + g.i) + TIME '10:00' + (g.i % 5) * INTERVAL '1 hour'
FROM material_batches b
JOIN demo_lots d ON d.code = b.code
CROSS JOIN LATERAL (SELECT b.quantity - d.remaining - d.disposed + d.restored AS total,
                           GREATEST(LEAST(CURRENT_DATE - b.received_date, 10), 1) AS days) used
CROSS JOIN LATERAL generate_series(0, used.days - 1) AS g(i)
WHERE used.total > 0;
-- sửa phần lẻ do làm tròn vào lần pha cuối để tổng khớp đúng
UPDATE material_batch_movements mv SET quantity = mv.quantity + diff.d
FROM (SELECT b.id AS batch_id,
             (b.quantity - d.remaining - d.disposed + d.restored)
             - (SELECT sum(x.quantity) FROM material_batch_movements x WHERE x.batch_id = b.id AND x.kind = 'CONSUME') AS d,
             (SELECT max(x.id) FROM material_batch_movements x WHERE x.batch_id = b.id AND x.kind = 'CONSUME') AS last_id
      FROM material_batches b JOIN demo_lots d ON d.code = b.code) diff
WHERE mv.id = diff.last_id AND diff.d <> 0;

-- RESTORE: đơn bị hủy trả lại đúng lô đã lấy
INSERT INTO material_batch_movements (batch_id, order_id, kind, quantity, note, created_by, created_at)
SELECT b.id, NULL, 'RESTORE', d.restored, 'Đơn bị hủy, trả lại nguyên liệu (dữ liệu mẫu)', 'demo-seed',
       CURRENT_DATE - 1 + TIME '15:20'
FROM material_batches b JOIN demo_lots d ON d.code = b.code
WHERE d.restored > 0;

-- DISPOSE: xuất hủy (hết hạn, hỏng)
INSERT INTO material_batch_movements (batch_id, order_id, kind, quantity, note, created_by, created_at)
SELECT b.id, NULL, 'DISPOSE', d.disposed, d.note, 'demo-seed',
       GREATEST(b.received_date + 1, CURRENT_DATE - 1) + TIME '21:00'
FROM material_batches b JOIN demo_lots d ON d.code = b.code
WHERE d.disposed > 0;

-- ===== số lượng tồn + lô đang tiêu hao =====
-- tồn = tổng còn lại của các lô
UPDATE materials m SET quantity = COALESCE(s.total, 0), updated_by = 'demo-seed', updated_at = now()
FROM (SELECT material_id, sum(remaining) AS total FROM material_batches WHERE NOT del_flag GROUP BY material_id) s
WHERE s.material_id = m.id;

-- lô đang tiêu hao = lô còn hàng, chưa quá hạn, hạn gần nhất (FEFO); lô quá hạn để chờ xuất hủy
UPDATE materials m SET consuming_batch_id = COALESCE((
    SELECT b.id FROM material_batches b
    WHERE b.material_id = m.id AND b.remaining > 0 AND NOT b.del_flag
      AND (b.expiry_date IS NULL OR b.expiry_date >= CURRENT_DATE)
    ORDER BY b.expiry_date ASC NULLS LAST, b.id ASC LIMIT 1), m.consuming_batch_id)
WHERE NOT m.del_flag
  AND EXISTS (SELECT 1 FROM material_batches d WHERE d.material_id = m.id AND d.code LIKE 'LD-%');

COMMIT;
