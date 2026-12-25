package com.coffeeshop.repository;

import com.coffeeshop.entity.ZaloBotLink;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ZaloBotLinkRepository extends JpaRepository<ZaloBotLink, Long> {

    Optional<ZaloBotLink> findByPhone(String phone);

    Optional<ZaloBotLink> findByCode(String code);

    boolean existsByCode(String code);

    List<ZaloBotLink> findByChatId(String chatId);
}
