package com.coffeeshop.repository;

import com.coffeeshop.entity.OrderDailyCounter;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDate;
import java.util.Optional;

public interface OrderDailyCounterRepository extends JpaRepository<OrderDailyCounter, LocalDate> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from OrderDailyCounter c where c.day = :day")
    Optional<OrderDailyCounter> lock(LocalDate day);
}
