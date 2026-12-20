-- Tầng / khu vực thành bảng riêng (thêm, sửa, xóa được; có tầng trống), bàn trỏ tới qua floor_id / area_id.
-- Chuyển dữ liệu từ hai cột chữ dining_tables.floor / area cũ. Giữ lại hai cột cũ (app không đọc nữa) để đối chiếu,
-- xóa ở đợt sau. Chạy tay trên Neon TRƯỚC khi deploy app-core mới (an toàn khi chạy lại).
BEGIN;

CREATE TABLE IF NOT EXISTS table_floors (
    id         BIGSERIAL PRIMARY KEY,
    name       VARCHAR(50) NOT NULL,
    sort_order INT         NOT NULL DEFAULT 0,
    created_by VARCHAR(50) NOT NULL DEFAULT 'system',
    created_at TIMESTAMP   NOT NULL DEFAULT now(),
    updated_by VARCHAR(50),
    updated_at TIMESTAMP,
    del_flag   BOOLEAN     NOT NULL DEFAULT FALSE,
    del_user   VARCHAR(50)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_table_floors_name ON table_floors (lower(name)) WHERE NOT del_flag;

CREATE TABLE IF NOT EXISTS table_areas (
    id         BIGSERIAL PRIMARY KEY,
    floor_id   BIGINT      NOT NULL REFERENCES table_floors (id),
    name       VARCHAR(50) NOT NULL,
    sort_order INT         NOT NULL DEFAULT 0,
    created_by VARCHAR(50) NOT NULL DEFAULT 'system',
    created_at TIMESTAMP   NOT NULL DEFAULT now(),
    updated_by VARCHAR(50),
    updated_at TIMESTAMP,
    del_flag   BOOLEAN     NOT NULL DEFAULT FALSE,
    del_user   VARCHAR(50)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_table_areas_name ON table_areas (floor_id, lower(name)) WHERE NOT del_flag;

ALTER TABLE dining_tables ADD COLUMN IF NOT EXISTS floor_id BIGINT REFERENCES table_floors (id);
ALTER TABLE dining_tables ADD COLUMN IF NOT EXISTS area_id  BIGINT REFERENCES table_areas (id);

-- tầng: theo thứ tự bàn nhỏ nhất của tầng (giống sơ đồ bàn trước đây)
INSERT INTO table_floors (name, sort_order)
SELECT x.name, row_number() OVER (ORDER BY x.first_no)
FROM (SELECT trim(floor) AS name, min(table_no) AS first_no FROM dining_tables
      WHERE NOT del_flag AND nullif(trim(floor), '') IS NOT NULL GROUP BY trim(floor)) x
WHERE NOT EXISTS (SELECT 1 FROM table_floors f WHERE NOT f.del_flag AND lower(f.name) = lower(x.name));

-- bàn có khu vực mà không có tầng: gom vào tầng "Chưa xếp tầng" (khu vực bắt buộc thuộc một tầng)
INSERT INTO table_floors (name, sort_order)
SELECT 'Chưa xếp tầng', 999
WHERE EXISTS (SELECT 1 FROM dining_tables WHERE NOT del_flag AND nullif(trim(floor), '') IS NULL AND nullif(trim(area), '') IS NOT NULL)
  AND NOT EXISTS (SELECT 1 FROM table_floors WHERE NOT del_flag AND name = 'Chưa xếp tầng');

UPDATE dining_tables d SET floor_id = f.id
FROM table_floors f
WHERE d.floor_id IS NULL AND NOT f.del_flag
  AND lower(f.name) = lower(coalesce(nullif(trim(d.floor), ''), CASE WHEN nullif(trim(d.area), '') IS NOT NULL THEN 'Chưa xếp tầng' END));

INSERT INTO table_areas (floor_id, name, sort_order)
SELECT x.floor_id, x.name, row_number() OVER (PARTITION BY x.floor_id ORDER BY x.first_no)
FROM (SELECT floor_id, trim(area) AS name, min(table_no) AS first_no FROM dining_tables
      WHERE NOT del_flag AND floor_id IS NOT NULL AND nullif(trim(area), '') IS NOT NULL GROUP BY floor_id, trim(area)) x
WHERE NOT EXISTS (SELECT 1 FROM table_areas a WHERE NOT a.del_flag AND a.floor_id = x.floor_id AND lower(a.name) = lower(x.name));

UPDATE dining_tables d SET area_id = a.id
FROM table_areas a
WHERE d.area_id IS NULL AND NOT a.del_flag AND a.floor_id = d.floor_id AND lower(a.name) = lower(trim(d.area));

COMMIT;
