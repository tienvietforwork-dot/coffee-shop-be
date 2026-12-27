-- Toạ độ địa chỉ giao: khách chấm / xác nhận trên bản đồ nhỏ ở trang đặt hàng. Dùng để đo km, vẽ tuyến và dẫn đường
-- ở "Giao hàng của tôi" thay vì tra lại địa chỉ theo chữ. Địa chỉ cũ để null (vẫn tra theo chữ như trước).
ALTER TABLE customer_addresses ADD COLUMN IF NOT EXISTS lat DOUBLE PRECISION;
ALTER TABLE customer_addresses ADD COLUMN IF NOT EXISTS lng DOUBLE PRECISION;
