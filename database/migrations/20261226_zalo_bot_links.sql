-- Khách nối Zalo với số điện thoại đặt đơn (Zalo Bot). Chỉ thêm bảng mới, chạy lại được. Chạy trước khi đặt ZALO_BOT_TOKEN.
CREATE TABLE IF NOT EXISTS zalo_bot_links (
    id              BIGSERIAL PRIMARY KEY,
    phone           VARCHAR(15) NOT NULL UNIQUE,                -- 84xxxxxxxxx
    chat_id         VARCHAR(64),                                -- null = chưa nối
    code            VARCHAR(6)  UNIQUE,                         -- mã khách nhắn cho bot, dùng một lần
    code_expires_at TIMESTAMP,
    linked_at       TIMESTAMP
);
CREATE INDEX IF NOT EXISTS idx_zalo_bot_links_chat ON zalo_bot_links (chat_id);
