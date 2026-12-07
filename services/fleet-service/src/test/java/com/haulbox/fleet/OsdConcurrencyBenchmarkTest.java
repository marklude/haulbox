package com.haulbox.fleet;

import com.haulbox.common.event.OsdClaimEvent;
import com.haulbox.fleet.domain.OsdClaimEntity;
import com.haulbox.fleet.domain.OsdClaimStage;
import com.haulbox.fleet.domain.RefundLedgerEntity;
import com.haulbox.fleet.service.OsdBenchmarkService;
import com.haulbox.fleet.service.OsdClaimSagaService;
import com.haulbox.fleet.service.OutboxService;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4-Phase Concurrency & Distributed-Systems Verification Suite:
 * - Phase 1: Reproduces silent lost updates & duplicate refund payouts in UNSAFE_NO_LOCK mode
 * - Phase 2: Benchmarks Candidate A (Pessimistic Row Locking SELECT ... FOR UPDATE)
 * - Phase 3: Benchmarks Candidate B (Optimistic @Version CAS + Bounded Jittered Retries + Transactional Outbox)
 * - Phase 4: Verifies OS&D Saga monotonic guards, Kafka duplicate/out-of-order resilience, and Saga compensation
 */
@SpringBootTest
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:osd_bench;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
        "spring.datasource.driver-class-name=org.h2.Driver",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        "spring.jpa.hibernate.ddl-auto=create-drop",
        "spring.flyway.enabled=false",
        "haulbox.kafka.enabled=false",
        "haulbox.outbox.enabled=false",
        "haulbox.grpc.port=0"
})
class OsdConcurrencyBenchmarkTest {

    @Autowired
    private OsdBenchmarkService benchmarkService;

    @Autowired
    private OsdClaimSagaService sagaService;

    @Autowired
    private OutboxService outboxService;

    @Test
    @Order(1)
    void phase1_reproducesSilentLostUpdatesAndDuplicateRefundsUnderUnsafeMode() {
        OsdBenchmarkService.CandidateBenchmarkResult unsafe = benchmarkService.runCandidate(
                OsdClaimSagaService.ConcurrencyMode.UNSAFE_NO_LOCK, 20, 8
        );

        System.out.printf("[PHASE 1 - UNSAFE] lostUpdates=%d/%d, duplicateRefunds=%d (ledger=%d), p99=%.2fms%n",
                unsafe.lostUpdates(), unsafe.expectedScans(), unsafe.duplicateRefunds(),
                unsafe.refundLedgerEntries(), unsafe.p99LatencyMs());

        assertThat(unsafe.dataSafe()).isFalse();
        assertThat(unsafe.lostUpdates() > 0 || unsafe.duplicateRefunds() > 0).isTrue();

        OsdClaimEntity claim = sagaService.createClaim("FRT-UNSAFE-ORDER", null, "DAMAGE", 425.00, null);
        OsdClaimSagaService.TransitionOutcome premature = sagaService.transitionClaim(
                claim.getId(), OsdClaimStage.REFUND_DISPATCHED, null, null, null, null, null,
                "unsafe-premature-refund", OsdClaimSagaService.ConcurrencyMode.UNSAFE_NO_LOCK, false
        );
        assertThat(premature.claim().getSagaStage()).isEqualTo(OsdClaimStage.REFUND_DISPATCHED);
        assertThat(sagaService.listLedgerForClaim(claim.getId())).hasSize(1);
        System.out.println("[PHASE 1 - UNSAFE] INTAKE jumped directly to REFUND_DISPATCHED");
    }

    @Test
    @Order(2)
    void phase2_candidateA_pessimisticLockingEliminatesLostUpdatesAndDuplicateRefunds() {
        OsdBenchmarkService.CandidateBenchmarkResult pessimistic = benchmarkService.runCandidate(
                OsdClaimSagaService.ConcurrencyMode.PESSIMISTIC_LOCK, 20, 8
        );

        System.out.printf("[PHASE 2 - CANDIDATE A PESSIMISTIC] lostUpdates=%d, duplicateRefunds=%d, p99=%.2fms, avgTransaction=%.2fms, throughput=%.1f req/s%n",
                pessimistic.lostUpdates(), pessimistic.duplicateRefunds(),
                pessimistic.p99LatencyMs(), pessimistic.avgLockHoldMs(), pessimistic.throughputRps());

        assertThat(pessimistic.lostUpdates()).isZero();
        assertThat(pessimistic.duplicateRefunds()).isZero();
        assertThat(pessimistic.refundLedgerEntries()).isEqualTo(1L);
        assertThat(pessimistic.dataSafe()).isTrue();
    }

    @Test
    @Order(3)
    void phase3_candidateB_optimisticConcurrencyAndOutboxMeetsLatencyAndSafetyTargets() {
        OsdBenchmarkService.CandidateBenchmarkResult optimistic = benchmarkService.runCandidate(
                OsdClaimSagaService.ConcurrencyMode.OPTIMISTIC_OUTBOX, 20, 8
        );

        System.out.printf("[PHASE 3 - CANDIDATE B OPTIMISTIC+OUTBOX] lostUpdates=%d, duplicateRefunds=%d, retries=%d, p99=%.2fms, avgTransaction=%.2fms, throughput=%.1f req/s%n",
                optimistic.lostUpdates(), optimistic.duplicateRefunds(), optimistic.optimisticRetries(),
                optimistic.p99LatencyMs(), optimistic.avgLockHoldMs(), optimistic.throughputRps());

        assertThat(optimistic.lostUpdates()).isZero();
        assertThat(optimistic.duplicateRefunds()).isZero();
        assertThat(optimistic.refundLedgerEntries()).isEqualTo(1L);
        assertThat(optimistic.dataSafe()).isTrue();
        assertThat(optimistic.p99LatencyMs()).isLessThan(OsdBenchmarkService.P99_SLA_MS);

        // Verify Transactional Outbox captured events atomically and relays them cleanly
        OutboxService.OutboxSnapshot beforeFlush = outboxService.getSnapshot();
        assertThat(beforeFlush.pendingCount()).isGreaterThan(0);

        int relayed = outboxService.relayPendingBatch();
        assertThat(relayed).isGreaterThan(0);
    }

    @Test
    @Order(4)
    void phase4_sagaMonotonicGuardsKafkaRedeliveryChaosAndCompensation() {
        OsdClaimEntity claim = sagaService.createClaim(
                "FRT-SAGA-P4", "trl-in-101", "DAMAGE", 750.00, "Phase 4 Saga verification"
        );

        OsdClaimSagaService.TransitionOutcome premature = sagaService.transitionClaim(
                claim.getId(), OsdClaimStage.REFUND_DISPATCHED, null, null, null, null, null,
                "p4-premature-refund", OsdClaimSagaService.ConcurrencyMode.OPTIMISTIC_OUTBOX, false
        );
        assertThat(premature.regressionBlocked()).isTrue();
        assertThat(premature.claim().getSagaStage()).isEqualTo(OsdClaimStage.INTAKE);
        assertThat(sagaService.listLedgerForClaim(claim.getId())).isEmpty();

        // Ordered forward progression: INTAKE -> HUB_ATTRIBUTION -> LIABILITY_RESOLVED
        sagaService.transitionClaim(
                claim.getId(), OsdClaimStage.HUB_ATTRIBUTION, "HUB-ORD-01", "HBX-TRL-4821", null,
                null, "Attributed at Dock IN-01", "p4-attr-1", OsdClaimSagaService.ConcurrencyMode.OPTIMISTIC_OUTBOX, true
        );
        sagaService.transitionClaim(
                claim.getId(), OsdClaimStage.LIABILITY_RESOLVED, "HUB-ORD-01", "HBX-TRL-4821", "CARRIER",
                750.00, "Carrier liable", "p4-liab-1", OsdClaimSagaService.ConcurrencyMode.OPTIMISTIC_OUTBOX, false
        );

        OsdClaimEvent hubScan = OsdClaimEvent.of(
                "p4-kafka-scan-1", claim.getId(), claim.getFreightId(), "OSD_HUB_SCAN_RECORDED",
                OsdClaimStage.LIABILITY_RESOLVED.name(), "HUB-ORD-01", null, null, 0.0, null
        );
        assertThat(sagaService.processKafkaEvent(hubScan).claim().getScanCount()).isEqualTo(2);
        OsdClaimSagaService.TransitionOutcome repeatedScan = sagaService.processKafkaEvent(hubScan);
        assertThat(repeatedScan.deduplicated()).isTrue();
        assertThat(repeatedScan.claim().getScanCount()).isEqualTo(2);

        // Simulate duplicate Kafka refund redelivery + stale out-of-order hub scan regression
        OsdClaimSagaService.KafkaChaosReport chaos = sagaService.simulateKafkaChaos(claim.getId());
        assertThat(chaos.duplicateBlocked()).isTrue();
        assertThat(chaos.regressionBlocked()).isTrue();
        assertThat(chaos.invariantsHeld()).isTrue();
        assertThat(chaos.refundLedgerAfter()).isEqualTo(1L);
        assertThat(chaos.stageAfter()).isEqualTo("REFUND_DISPATCHED");

        // Execute Saga Compensation -> reverses refund ledger & transitions to COMPENSATED
        OsdClaimSagaService.TransitionOutcome compensated = sagaService.compensateClaim(
                claim.getId(), "Carrier disputed damage — reversed payout", "p4-comp-1"
        );
        assertThat(compensated.claim().getSagaStage()).isEqualTo(OsdClaimStage.COMPENSATED);
        assertThat(compensated.claim().isRefundIssued()).isFalse();

        List<RefundLedgerEntity> ledger = sagaService.listLedgerForClaim(claim.getId());
        assertThat(ledger).extracting(RefundLedgerEntity::getPayoutType)
                .containsExactlyInAnyOrder("REFUND", "REVERSAL");
        System.out.printf("[PHASE 4 - SAGA] premature=%s, duplicateScan=%s, duplicateRefund=%s, stale=%s, ledger=[REFUND, REVERSAL]%n",
                premature.outcome(), repeatedScan.outcome(), chaos.duplicateDeliveryOutcome(), chaos.staleOutOfOrderOutcome());
    }
}
