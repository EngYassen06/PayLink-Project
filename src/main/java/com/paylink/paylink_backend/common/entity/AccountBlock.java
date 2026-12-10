package com.paylink.paylink_backend.common.entity;

import jakarta.persistence.*;
import java.time.Instant;

@Entity
@Table(name = "account_block")
public class AccountBlock {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    @Column(name = "block_id")
    private Integer blockId;

    @Column(name = "user_id", nullable = false)
    private Integer userId;

    @Column(name = "blocked_by")
    private Integer blockedBy;

    @Column(name = "unblocked_by")
    private Integer unblockedBy;

    @Column(name = "block_type", nullable = false, length = 10)
    private String blockType;

    @Column(name = "reason", nullable = false, length = 500)
    private String reason;

    @Column(name = "blocked_at", nullable = false, updatable = false)
    private Instant blockedAt;

    @Column(name = "blocked_until")
    private Instant blockedUntil;

    @Column(name = "unblocked_at")
    private Instant unblockedAt;

    public AccountBlock() {
    }

    @PrePersist
    protected void onCreate() {
        if (this.blockedAt == null) {
            this.blockedAt = Instant.now();
        }
    }

    // Getters and setters

    public Integer getBlockId() { return blockId; }
    public void setBlockId(Integer blockId) { this.blockId = blockId; }

    public Integer getUserId() { return userId; }
    public void setUserId(Integer userId) { this.userId = userId; }

    public Integer getBlockedBy() { return blockedBy; }
    public void setBlockedBy(Integer blockedBy) { this.blockedBy = blockedBy; }

    public Integer getUnblockedBy() { return unblockedBy; }
    public void setUnblockedBy(Integer unblockedBy) { this.unblockedBy = unblockedBy; }

    public String getBlockType() { return blockType; }
    public void setBlockType(String blockType) { this.blockType = blockType; }

    public String getReason() { return reason; }
    public void setReason(String reason) { this.reason = reason; }

    public Instant getBlockedAt() { return blockedAt; }
    public void setBlockedAt(Instant blockedAt) { this.blockedAt = blockedAt; }

    public Instant getBlockedUntil() { return blockedUntil; }
    public void setBlockedUntil(Instant blockedUntil) { this.blockedUntil = blockedUntil; }

    public Instant getUnblockedAt() { return unblockedAt; }
    public void setUnblockedAt(Instant unblockedAt) { this.unblockedAt = unblockedAt; }
}