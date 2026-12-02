package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.Biller;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BillerRepository extends JpaRepository<Biller, Integer> {

    boolean existsByCodeIgnoreCase(@NotBlank(message = "Biller code is required") @Size(max = 30, message = "Biller code must not exceed 30 characters") String code);

    boolean existsByCodeIgnoreCaseAndIdNot(String code, Integer id);

    List<Biller> findByIsActiveTrue();
}
