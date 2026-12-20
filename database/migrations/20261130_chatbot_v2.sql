-- Chatbot (đợt 2): khách đánh giá câu trả lời, đo tỉ lệ chuyển đổi (món bot gợi ý → thêm vào giỏ → đặt đơn),
-- gợi ý câu hỏi thường gặp mới do job đêm gom từ các câu bot chưa trả lời được. Chạy lại được.
BEGIN;

-- 1 = hữu ích (👍), -1 = chưa hữu ích (👎); chỉ tin BOT
ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS rating SMALLINT CHECK (rating IN (-1, 1));
-- khách bấm thêm món bot gợi ý vào giỏ: giỏ nào (carts.session_code) — để đối chiếu đơn đặt từ giỏ đó
ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS added_to_cart BOOLEAN NOT NULL DEFAULT FALSE;
ALTER TABLE chat_messages ADD COLUMN IF NOT EXISTS cart_code VARCHAR(40);

-- câu hỏi khách hỏi mà bot chưa trả lời tốt (không hiểu / bị đánh dấu sai / khách 👎), gom theo nội dung
CREATE TABLE IF NOT EXISTS chatbot_faq_suggestions (
    id            BIGSERIAL PRIMARY KEY,
    question      VARCHAR(500) NOT NULL,
    question_key  VARCHAR(500) NOT NULL,          -- nội dung đã bỏ dấu / chữ thường, để gom câu giống nhau
    ask_count     INT          NOT NULL DEFAULT 1,
    reason        VARCHAR(20)  NOT NULL CHECK (reason IN ('FALLBACK', 'FLAGGED', 'DISLIKED')),
    first_asked   TIMESTAMP    NOT NULL,
    last_asked    TIMESTAMP    NOT NULL,
    status        VARCHAR(10)  NOT NULL DEFAULT 'PENDING' CHECK (status IN ('PENDING', 'ADDED', 'IGNORED')),
    faq_id        BIGINT       REFERENCES chatbot_faqs (id),
    created_by VARCHAR(50)  NOT NULL DEFAULT 'system',
    created_at TIMESTAMP    NOT NULL DEFAULT now(),
    updated_by VARCHAR(50),
    updated_at TIMESTAMP,
    del_flag   BOOLEAN      NOT NULL DEFAULT FALSE,
    del_user   VARCHAR(50)
);
CREATE UNIQUE INDEX IF NOT EXISTS uq_chatbot_faq_suggestions_key ON chatbot_faq_suggestions (question_key) WHERE NOT del_flag;

COMMIT;
