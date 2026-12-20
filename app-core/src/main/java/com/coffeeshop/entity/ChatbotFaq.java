package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLRestriction;

/** Câu hỏi thường gặp của quán: chatbot trả lời theo đây (chế độ FAQ) và đưa vào ngữ cảnh khi dùng AI. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "chatbot_faqs")
@SQLRestriction("del_flag = false")
public class ChatbotFaq extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @Column(nullable = false, length = 255)
    private String question;
    @Column(nullable = false, columnDefinition = "TEXT")
    private String answer;
    /** từ khóa cách nhau bởi dấu phẩy */
    @Column(length = 500)
    private String keywords;
    @Column(length = 50)
    private String category;
    @Builder.Default
    @Column(nullable = false)
    private boolean active = true;
    @Builder.Default
    @Column(name = "sort_order", nullable = false)
    private int sortOrder = 0;
    @Builder.Default
    @Column(name = "hit_count", nullable = false)
    private int hitCount = 0;
}
