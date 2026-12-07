package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.OsdClaimEntity;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface OsdClaimRepository extends JpaRepository<OsdClaimEntity, String> {

    Optional<OsdClaimEntity> findByFreightId(String freightId);

    List<OsdClaimEntity> findAllByOrderByUpdatedAtDesc();

    /**
     * Candidate A: Pessimistic row-level lock (SELECT ... FOR UPDATE).
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM OsdClaimEntity c WHERE c.id = :id")
    Optional<OsdClaimEntity> findByIdForUpdate(@Param("id") String id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT c FROM OsdClaimEntity c WHERE c.freightId = :freightId")
    Optional<OsdClaimEntity> findByFreightIdForUpdate(@Param("freightId") String freightId);

    /**
     * Phase 1 brownfield reproduction: unversioned UPDATE that simulates missing concurrency control,
     * allowing concurrent read-modify-write transactions to silently overwrite scan_count and stage.
     */
    @Modifying
    @Query(value = """
            UPDATE osd_claims
            SET scan_count = :scanCount,
                saga_stage = :sagaStage,
                stage_rank = :stageRank,
                refund_issued = :refundIssued,
                updated_at = CURRENT_TIMESTAMP
            WHERE id = :id
            """, nativeQuery = true)
    int unsafeUpdateWithoutVersion(
            @Param("id") String id,
            @Param("scanCount") int scanCount,
            @Param("sagaStage") String sagaStage,
            @Param("stageRank") int stageRank,
            @Param("refundIssued") boolean refundIssued
    );
}
