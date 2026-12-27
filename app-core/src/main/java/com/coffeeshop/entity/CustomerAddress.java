package com.coffeeshop.entity;

import com.coffeeshop.entity.enums.*;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.SQLDelete;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
@Entity
@Table(name = "customer_addresses")
// No @SQLRestriction: past shipments keep pointing to an address the customer later removed from the address book;
// the address-book queries filter del_flag themselves.
@SQLDelete(sql = "UPDATE customer_addresses SET del_flag = true WHERE id = ?")
public class CustomerAddress extends BaseEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "customer_id", nullable = false)
    private Customer customer;
    @Column(length = 30)
    private String label;
    @Column(name = "recipient_name", nullable = false, length = 100)
    private String recipientName;
    @Column(name = "recipient_phone", nullable = false, length = 15)
    private String recipientPhone;
    @Column(nullable = false, length = 255)
    private String address;
    /** điểm khách chấm / xác nhận trên bản đồ (null = địa chỉ cũ, tra theo chữ) */
    private Double lat;
    private Double lng;
    @Column(name = "is_default", nullable = false)
    private boolean defaultAddress;
}
