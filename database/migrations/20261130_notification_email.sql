-- Thông báo đơn qua Email (kênh miễn phí, gửi bằng SMTP) song song với Zalo ZNS / SMS.
-- Chỉ thêm cột / nới cột: an toàn khi chạy lại, không ảnh hưởng app khác.
BEGIN;

-- tin email: ghi địa chỉ nhận; channel = 'EMAIL'
ALTER TABLE notification_messages ADD COLUMN IF NOT EXISTS email VARCHAR(150);
-- nội dung email giữ dấu tiếng Việt nên có thể dài hơn bản SMS không dấu
ALTER TABLE notification_messages ALTER COLUMN content TYPE VARCHAR(1000);

-- bật / tắt gửi email theo từng mẫu (mặc định bật)
ALTER TABLE notification_templates ADD COLUMN IF NOT EXISTS email_enabled BOOLEAN NOT NULL DEFAULT TRUE;

COMMIT;
