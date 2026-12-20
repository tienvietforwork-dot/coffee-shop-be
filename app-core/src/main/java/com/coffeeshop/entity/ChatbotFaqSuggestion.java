package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLRestriction;

import java.time.LocalDateTime;

/** Câu khách hỏi mà bot chưa trả lời tốt — job đêm gom lại để quản lý thêm thành câu hỏi thường gặp. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "chatbot_faq_suggestions")
@SQLRestriction("del_flag = false")
public class ChatbotFaqSuggestion extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 500)
    private String question;
    /** bỏ dấu, chữ thường — gom câu giống nhau */
    @Column(name = "question_key", nullable = false, length = 500)
    private String questionKey;
    @Column(name = "ask_count", nullable = false)
    private int askCount;
    /** FALLBACK (bot không hiểu) | FLAGGED (quản lý đánh dấu sai) | DISLIKED (khách 👎) */
    @Column(nullable = false, length = 20)
    private String reason;
    @Column(name = "first_asked", nullable = false)
    private LocalDateTime firstAsked;
    @Column(name = "last_asked", nullable = false)
    private LocalDateTime lastAsked;
    /** PENDING | ADDED | IGNORED */
    @Column(nullable = false, length = 10)
    private String status;
    @Column(name = "faq_id")
    private Long faqId;
}
