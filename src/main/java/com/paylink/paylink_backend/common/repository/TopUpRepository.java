package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.TopUp;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TopUpRepository extends JpaRepository<TopUp, Long> {

    List<TopUp> findByWalletIdOrderByCreatedAtDesc(Integer walletId);
}