package com.coffeeshop.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.LocalDateTime;

/** Zalo của khách nối với số điện thoại đặt đơn: khách nhắn {@code code} cho bot thì biết {@code chatId} để gửi tin. */
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "zalo_bot_links")
public class ZaloBotLink {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    /** 84xxxxxxxxx */
    @Column(nullable = false, length = 15, unique = true)
    private String phone;
    /** null: chưa nối */
    @Column(name = "chat_id", length = 64)
    private String chatId;
    /** 6 số, dùng một lần */
    @Column(length = 6, unique = true)
    private String code;
    @Column(name = "code_expires_at")
    private LocalDateTime codeExpiresAt;
    @Column(name = "linked_at")
    private LocalDateTime linkedAt;
}
