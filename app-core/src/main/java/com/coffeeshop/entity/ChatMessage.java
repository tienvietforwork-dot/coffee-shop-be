package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLRestriction;

/** Một tin trong hội thoại chatbot (theo phiên trình duyệt của khách). */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "chat_messages")
@SQLRestriction("del_flag = false")
public class ChatMessage extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(name = "session_code", nullable = false, length = 40)
    private String sessionCode;
    @Column(name = "customer_id")
    private Long customerId;
    /** USER | BOT */
    @Column(nullable = false, length = 10)
    private String role;
    @Column(nullable = false, columnDefinition = "TEXT")
    private String content;
    /** AI | FAQ | ORDER | MENU | FALLBACK (chỉ tin BOT) */
    @Column(length = 10)
    private String source;
    @Column(name = "faq_id")
    private Long faqId;
    @Column(name = "order_code", length = 30)
    private String orderCode;
    /** món bot gợi ý: "1,4,7" */
    @Column(name = "coffee_ids", length = 200)
    private String coffeeIds;
    @Column(nullable = false)
    private boolean flagged;
    @Column(name = "flag_note", length = 255)
    private String flagNote;
    /** khách đánh giá: 1 = hữu ích, -1 = chưa hữu ích */
    private Short rating;
    /** khách đã bấm thêm món bot gợi ý vào giỏ */
    @Column(name = "added_to_cart", nullable = false)
    private boolean addedToCart;
    /** giỏ (carts.session_code) nhận món — đối chiếu đơn đặt sau đó */
    @Column(name = "cart_code", length = 40)
    private String cartCode;
    @Column(name = "input_tokens")
    private Integer inputTokens;
    @Column(name = "output_tokens")
    private Integer outputTokens;
}
