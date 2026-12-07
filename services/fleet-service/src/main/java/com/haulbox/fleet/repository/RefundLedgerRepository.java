package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.RefundLedgerEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface RefundLedgerRepository extends JpaRepository<RefundLedgerEntity, String> {

    List<RefundLedgerEntity> findByClaimIdOrderByCreatedAtDesc(String claimId);

    List<RefundLedgerEntity> findAllByOrderByCreatedAtDesc();

    long countByClaimIdAndPayoutTypeAndStatus(String claimId, String payoutType, String status);
}
