-- Chatbot tư vấn & tra cứu đơn (khách) + Quản lý chatbot (quản lý).
-- chatbot_faqs: kiến thức của quán do quản lý nhập — bot trả lời theo đây (chế độ FAQ) và đưa vào ngữ cảnh cho AI.
-- chat_messages: lịch sử hội thoại theo phiên (session_code của trình duyệt khách), để khách xem lại / xóa và quản lý rà soát.
-- Chạy lại được.
BEGIN;

CREATE TABLE IF NOT EXISTS chatbot_faqs (
    id          BIGSERIAL PRIMARY KEY,
    question    VARCHAR(255) NOT NULL,
    answer      TEXT         NOT NULL,
    keywords    VARCHAR(500),                       -- từ khóa cách nhau bởi dấu phẩy, dùng khi không có AI
    category    VARCHAR(50),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    sort_order  INT          NOT NULL DEFAULT 0,
    hit_count   INT          NOT NULL DEFAULT 0,     -- số lần bot dùng câu này để trả lời
    created_by VARCHAR(50)  NOT NULL DEFAULT 'system',
    created_at TIMESTAMP    NOT NULL DEFAULT now(),
    updated_by VARCHAR(50),
    updated_at TIMESTAMP,
    del_flag   BOOLEAN      NOT NULL DEFAULT FALSE,
    del_user   VARCHAR(50)
);

CREATE TABLE IF NOT EXISTS chat_messages (
    id            BIGSERIAL PRIMARY KEY,
    session_code  VARCHAR(40)  NOT NULL,
    customer_id   BIGINT       REFERENCES customers (id),
    role          VARCHAR(10)  NOT NULL CHECK (role IN ('USER', 'BOT')),
    content       TEXT         NOT NULL,
    -- cách bot trả lời: AI (Claude), FAQ (khớp câu hỏi thường gặp), ORDER (tra đơn), MENU (tìm món), FALLBACK (không hiểu)
    source        VARCHAR(10)  CHECK (source IN ('AI', 'FAQ', 'ORDER', 'MENU', 'FALLBACK')),
    faq_id        BIGINT       REFERENCES chatbot_faqs (id),
    order_code    VARCHAR(30),
    coffee_ids    VARCHAR(200),                     -- món bot gợi ý, "1,4,7"
    flagged       BOOLEAN      NOT NULL DEFAULT FALSE,   -- quản lý đánh dấu bot trả lời sai
    flag_note     VARCHAR(255),
    input_tokens  INT,
    output_tokens INT,
    created_by VARCHAR(50)  NOT NULL DEFAULT 'system',
    created_at TIMESTAMP    NOT NULL DEFAULT now(),
    updated_by VARCHAR(50),
    updated_at TIMESTAMP,
    del_flag   BOOLEAN      NOT NULL DEFAULT FALSE,
    del_user   VARCHAR(50)
);
CREATE INDEX IF NOT EXISTS idx_chat_messages_session ON chat_messages (session_code);
CREATE INDEX IF NOT EXISTS idx_chat_messages_created ON chat_messages (created_at);

-- quyền màn Quản lý chatbot: Quản lý
INSERT INTO permissions (code, name, path, module, description, sort_order)
SELECT 'chatbot', 'Chatbot', '/admin/chatbot', 'core', 'Câu hỏi thường gặp của chatbot, lịch sử hội thoại, thống kê', 96
WHERE NOT EXISTS (SELECT 1 FROM permissions p WHERE p.code = 'chatbot' AND NOT p.del_flag);

INSERT INTO role_permissions (role_id, permission_id)
SELECT r.id, p.id FROM roles r JOIN permissions p ON p.code = 'chatbot' AND NOT p.del_flag
WHERE r.code = 'ADMIN'
  AND NOT EXISTS (SELECT 1 FROM role_permissions rp WHERE rp.role_id = r.id AND rp.permission_id = p.id AND NOT rp.del_flag);

-- bộ câu hỏi thường gặp mẫu (chỉ thêm khi bảng còn trống)
INSERT INTO chatbot_faqs (question, answer, keywords, category, sort_order)
SELECT * FROM (VALUES
  ('Quán mở cửa lúc mấy giờ?', 'Coffeeholic mở cửa từ 7:00 đến 22:00 tất cả các ngày trong tuần, kể cả cuối tuần và ngày lễ.',
   'giờ mở cửa, mấy giờ, mở cửa, đóng cửa, giờ giấc', 'Cửa hàng', 1),
  ('Quán có wifi không?', 'Có ạ. Wifi: Coffeeholic, mật khẩu được in trên mã QR ở mỗi bàn — bạn hỏi nhân viên nếu không thấy nhé.',
   'wifi, mật khẩu, internet, mạng', 'Cửa hàng', 2),
  ('Quán có giao hàng không?', 'Có ạ. Bạn đặt trên web, chọn "Giao hàng" và nhập địa chỉ; phí ship và thời gian giao hiện ngay khi nhập địa chỉ. Quán tự giao trong các phường đã mở giao.',
   'giao hàng, ship, phí ship, giao tận nơi, delivery', 'Giao hàng', 3),
  ('Thanh toán bằng những cách nào?', 'Bạn trả tiền mặt khi nhận / tại quầy, hoặc thanh toán online qua VNPAY (thẻ ngân hàng, QR) khi đặt trên web.',
   'thanh toán, trả tiền, chuyển khoản, vnpay, thẻ, tiền mặt', 'Thanh toán', 4),
  ('Tích điểm như thế nào?', 'Mỗi 10.000đ trên đơn đã hoàn tất được 1 điểm, tích theo số điện thoại bạn nhập khi đặt món.',
   'tích điểm, điểm, thành viên, loyalty', 'Ưu đãi', 5),
  ('Có xuất hóa đơn VAT không?', 'Có ạ. Mọi đơn hoàn tất đều có hóa đơn điện tử; cần xuất cho công ty thì mở trang theo dõi đơn và nhập thông tin xuất hóa đơn.',
   'hóa đơn, vat, xuất hóa đơn, công ty, mã số thuế', 'Thanh toán', 6),
  ('Đặt món tại bàn bằng QR thế nào?', 'Bạn quét mã QR trên bàn, chọn món và gửi đơn — đồ uống sẽ được mang ra tận bàn, không cần ra quầy.',
   'qr, quét mã, gọi món tại bàn, order tại bàn', 'Đặt món', 7),
  ('Có hủy đơn được không?', 'Bạn hủy được khi đơn còn "Chờ xác nhận" ngay trên trang theo dõi đơn. Đơn đã pha thì liên hệ nhân viên giúp mình nhé; tiền đã trả online sẽ được hoàn lại.',
   'hủy đơn, huỷ, đổi ý, hoàn tiền', 'Đặt món', 8)
) AS v(question, answer, keywords, category, sort_order)
WHERE NOT EXISTS (SELECT 1 FROM chatbot_faqs);

COMMIT;
