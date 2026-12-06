package com.paylink.paylink_backend.common.repository;

import com.paylink.paylink_backend.common.entity.User;
import com.paylink.paylink_backend.common.entity.VerificationLevel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;

public interface UserRepository extends JpaRepository<User, Integer> {

    Optional<User> findByEmail(String email);

    boolean existsByEmail(String email);

    boolean existsByPhone(String phone);

    @Query("SELECT u.verificationLevel FROM User u WHERE u.userId = :userId")
    Optional<VerificationLevel> findVerificationLevelByUserId(@Param("userId") Integer userId);}