package com.coffeeshop.service;

import com.coffeeshop.entity.OrderDailyCounter;
import com.coffeeshop.repository.OrderDailyCounterRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDate;

/**
 * Số thứ tự đơn theo ngày: đơn đầu tiên của ngày là 1, rồi 2, 3… (mọi kênh: quầy, QR bàn, online, gói định kỳ).
 * Lấy số trong giao dịch tạo đơn và khóa dòng đếm của ngày, nên hai đơn cùng lúc không trùng số.
 */
@Service
public class OrderNumberService {

    private final OrderDailyCounterRepository counterRepository;
    /** tạo dòng đếm của ngày trong giao dịch riêng: hai đơn đầu ngày cùng lúc thì một bên tạo, bên kia dùng lại */
    private final TransactionTemplate newTx;

    public OrderNumberService(OrderDailyCounterRepository counterRepository, PlatformTransactionManager txManager) {
        this.counterRepository = counterRepository;
        this.newTx = new TransactionTemplate(txManager);
        this.newTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public int next(LocalDate day) {
        OrderDailyCounter counter = counterRepository.lock(day).orElseGet(() -> {
            try {
                newTx.executeWithoutResult(s -> counterRepository.saveAndFlush(new OrderDailyCounter(day, 0)));
            } catch (DataIntegrityViolationException alreadyCreated) {
                // đơn khác vừa tạo dòng của ngày
            }
            return counterRepository.lock(day).orElseThrow();
        });
        counter.setLastNo(counter.getLastNo() + 1);
        return counter.getLastNo();
    }
}
