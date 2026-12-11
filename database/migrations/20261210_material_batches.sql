-- Hạn sử dụng nguyên liệu: đơn vị tính dùng chung, quy cách đóng gói theo nguyên liệu, nhập kho theo lô,
-- tiêu hao theo lô (lô đang tiêu hao chọn cho từng nguyên liệu), cảnh báo sắp hết hạn theo số ngày riêng từng nguyên liệu.
--   * materials.quantity = tổng số còn lại của các lô (app-core giữ khớp; không sửa tay được nữa)
--   * mỗi lô: quy cách (chụp lại tên + dung tích lúc nhập) × số gói, một hạn sử dụng chung cho cả lô
--   * bắt đầu pha đơn → trừ lô đang tiêu hao trước, thiếu thì lấy các lô hạn gần nhất; ghi lại từng lần trừ
--     (material_batch_movements) để hủy đơn trả đúng về lô đã lấy
-- Chạy tay trên Neon TRƯỚC khi deploy app-core mới (an toàn khi chạy lại).
BEGIN;

-- Đơn vị tính dùng chung cho mọi nguyên liệu (materials.unit giữ tên đơn vị, phải có trong bảng này)
CREATE TABLE IF NOT EXISTS units (
    id         BIGSERIAL PRIMARY KEY,
    name       VARCHAR(20)  NOT NULL,
    created_by VARCHAR(50)  NOT NULL DEFAULT 'system',
    created_at TIMESTAMP    NOT NULL DEFAULT now(),
    updated_by VARCHAR(50),
    updated_at TIMESTAMP,
    del_flag   BOOLEAN      NOT NULL DEFAULT FALSE,
    del_user   VARCHAR(50)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_units_name ON units (lower(name)) WHERE NOT del_flag;
INSERT INTO units (name)
SELECT u FROM (SELECT unnest(ARRAY['g', 'kg', 'ml', 'l', 'quả', 'gói', 'hộp', 'chai']) AS u
               UNION SELECT DISTINCT unit FROM materials WHERE NOT del_flag) x
WHERE NOT EXISTS (SELECT 1 FROM units WHERE lower(units.name) = lower(x.u) AND NOT units.del_flag);

-- Quy cách đóng gói: 1 gói = size đơn vị tính của nguyên liệu (vd. "Túi 1kg" = 1000 g)
CREATE TABLE IF NOT EXISTS material_packages (
    id          BIGSERIAL PRIMARY KEY,
    material_id BIGINT        NOT NULL REFERENCES materials (id),
    name        VARCHAR(50)   NOT NULL,
    size        NUMERIC(12,2) NOT NULL CHECK (size > 0),
    created_by VARCHAR(50)  NOT NULL DEFAULT 'system',
    created_at TIMESTAMP    NOT NULL DEFAULT now(),
    updated_by VARCHAR(50),
    updated_at TIMESTAMP,
    del_flag   BOOLEAN      NOT NULL DEFAULT FALSE,
    del_user   VARCHAR(50)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_material_packages_name ON material_packages (material_id, lower(name)) WHERE NOT del_flag;

-- Lô nguyên liệu: mỗi dòng nhập kho = 1 lô. package_* chụp lại quy cách lúc nhập (NULL ở lô tồn đầu chuyển từ số lượng cũ).
CREATE TABLE IF NOT EXISTS material_batches (
    id            BIGSERIAL PRIMARY KEY,
    code          VARCHAR(20)   NOT NULL,
    receipt_code  VARCHAR(20),                                   -- phiếu nhập (các lô nhập cùng lần)
    material_id   BIGINT        NOT NULL REFERENCES materials (id),
    package_id    BIGINT        REFERENCES material_packages (id),
    package_name  VARCHAR(50),
    package_size  NUMERIC(12,2) CHECK (package_size > 0),
    package_count NUMERIC(12,2) CHECK (package_count > 0),
    quantity      NUMERIC(12,2) NOT NULL CHECK (quantity >= 0),  -- nhập vào, theo đơn vị tính
    remaining     NUMERIC(12,2) NOT NULL CHECK (remaining >= 0),
    expiry_date   DATE,                                          -- hạn sử dụng chung của cả lô
    received_date DATE          NOT NULL DEFAULT CURRENT_DATE,
    note          VARCHAR(255),
    created_by VARCHAR(50)  NOT NULL DEFAULT 'system',
    created_at TIMESTAMP    NOT NULL DEFAULT now(),
    updated_by VARCHAR(50),
    updated_at TIMESTAMP,
    del_flag   BOOLEAN      NOT NULL DEFAULT FALSE,
    del_user   VARCHAR(50)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_material_batches_code ON material_batches (code) WHERE NOT del_flag;
CREATE INDEX IF NOT EXISTS idx_material_batches_material ON material_batches (material_id) WHERE remaining > 0;
CREATE INDEX IF NOT EXISTS idx_material_batches_expiry ON material_batches (expiry_date) WHERE remaining > 0;

-- Biến động lô: CONSUME (đơn bắt đầu pha), RESTORE (đơn hủy / từ chối trả lại), DISPOSE (xuất hủy)
CREATE TABLE IF NOT EXISTS material_batch_movements (
    id         BIGSERIAL PRIMARY KEY,
    batch_id   BIGINT        NOT NULL REFERENCES material_batches (id),
    order_id   BIGINT        REFERENCES orders (id),
    kind       VARCHAR(20)   NOT NULL CHECK (kind IN ('CONSUME', 'RESTORE', 'DISPOSE')),
    quantity   NUMERIC(12,2) NOT NULL CHECK (quantity > 0),
    note       VARCHAR(255),
    created_by VARCHAR(50)  NOT NULL DEFAULT 'system',
    created_at TIMESTAMP    NOT NULL DEFAULT now(),
    updated_by VARCHAR(50),
    updated_at TIMESTAMP,
    del_flag   BOOLEAN      NOT NULL DEFAULT FALSE,
    del_user   VARCHAR(50)
);
CREATE INDEX IF NOT EXISTS idx_material_batch_movements_batch ON material_batch_movements (batch_id);
CREATE INDEX IF NOT EXISTS idx_material_batch_movements_order ON material_batch_movements (order_id) WHERE order_id IS NOT NULL;

ALTER TABLE materials ADD COLUMN IF NOT EXISTS expiry_warning_days INT NOT NULL DEFAULT 7
    CHECK (expiry_warning_days BETWEEN 0 AND 365);                                  -- còn ≤ N ngày là cảnh báo
ALTER TABLE materials ADD COLUMN IF NOT EXISTS consuming_batch_id BIGINT REFERENCES material_batches (id); -- lô đang tiêu hao

-- Số lượng cũ → 1 lô "tồn đầu" chưa rõ hạn để tổng các lô khớp materials.quantity
INSERT INTO material_batches (code, material_id, quantity, remaining, note)
SELECT 'TD-' || m.id, m.id, m.quantity, m.quantity, 'Tồn đầu (chưa có hạn sử dụng)'
FROM materials m
WHERE NOT m.del_flag AND m.quantity > 0
  AND NOT EXISTS (SELECT 1 FROM material_batches b WHERE b.material_id = m.id);
UPDATE materials m SET consuming_batch_id = b.id
FROM material_batches b
WHERE b.material_id = m.id AND b.code = 'TD-' || m.id AND m.consuming_batch_id IS NULL;

UPDATE permissions SET description = 'Thêm/sửa/xóa nguyên liệu, đơn vị tính, quy cách; nhập kho; chọn lô tiêu hao; xuất hủy'
WHERE code = 'materials.edit';

COMMIT;
