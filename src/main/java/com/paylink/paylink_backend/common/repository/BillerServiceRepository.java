package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.BillerService;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BillerServiceRepository extends JpaRepository<BillerService, Integer> {

    List<BillerService> findByBillerId(Integer billerId);

    boolean existsByBiller_IdAndCodeIgnoreCase(Integer billerId, String code);
}
