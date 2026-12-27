package com.coffeeshop.service;

import com.coffeeshop.dto.response.VoucherResponse;
import com.coffeeshop.entity.Customer;
import com.coffeeshop.entity.Voucher;
import com.coffeeshop.entity.VoucherDetail;
import com.coffeeshop.entity.enums.VoucherStatus;
import com.coffeeshop.entity.enums.VoucherTypeStatus;
import com.coffeeshop.repository.CustomerRepository;
import com.coffeeshop.repository.VoucherDetailRepository;
import com.coffeeshop.repository.VoucherRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

/** Trạng thái voucher do app-promotions ghi (UNISSUED, ENDED) phải đọc được ở app-core. */
@SpringBootTest
@ActiveProfiles("test")
@Transactional
class VoucherStatusTest {
    @Autowired VoucherRepository voucherRepository;
    @Autowired VoucherDetailRepository voucherDetailRepository;
    @Autowired CustomerRepository customerRepository;
    @Autowired JdbcTemplate jdbc;
    @Autowired jakarta.persistence.EntityManager em;

    @Test
    void readsStatusesWrittenByPromotions() {
        Customer c = customerRepository.save(Customer.builder().fullName("T").phone("0999999999").build());
        Voucher v = voucherRepository.save(Voucher.builder().name("v").discountValue(BigDecimal.TEN).quantity(5).build());
        Long id = voucherDetailRepository.save(VoucherDetail.builder().voucher(v).customer(c).code("ST-1").build()).getId();
        for (String status : new String[]{"UNISSUED", "ENDED"}) {
            em.flush();
            em.clear();
            jdbc.update("update voucher_details set status=? where id=?", status, id);
            assertThat(voucherDetailRepository.findByCustomerIdOrderByIssuedAtDesc(c.getId()))
                    .extracting(d -> d.getStatus().name()).containsExactly(status);
            assertThat(voucherDetailRepository.countTakenSlots(v.getId(), LocalDateTime.now()))
                    .isEqualTo(status.equals("UNISSUED") ? 1 : 0);
        }
        assertThat(VoucherResponse.from(voucherDetailRepository.findById(id).orElseThrow()).status())
                .isEqualTo(VoucherStatus.EXPIRED);
    }

    @Test
    void cancelledOrderGivesVoucherBackByTypeStatus() {
        assertThat(afterReturn(VoucherTypeStatus.ACTIVE)).isEqualTo(VoucherStatus.ISSUED);
        assertThat(afterReturn(VoucherTypeStatus.PAUSED)).isEqualTo(VoucherStatus.UNISSUED);
        assertThat(afterReturn(VoucherTypeStatus.ENDED)).isEqualTo(VoucherStatus.ENDED);
    }

    private static VoucherStatus afterReturn(VoucherTypeStatus type) {
        VoucherDetail d = VoucherDetail.builder().voucher(Voucher.builder().status(type).build()).build();
        return ReflectionTestUtils.invokeMethod(OrderService.class, "statusAfterReturn", d);
    }
}
