package com.haulbox.fleet;

import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 4-Phase Concurrency & Distributed-Systems Verification Suite:
 * - Phase 1: Reproduces silent lost updates & duplicate refund payouts in UNSAFE_NO_LOCK mode
 * - Phase 2: Benchmarks Candidate A (Pessimistic Row Locking SELECT ... FOR UPDATE — proves DB lock-hold > 20ms)
 * - Phase 3: Benchmarks Candidate B (Optimistic @Version CAS + Bounded Jittered Retries + Transactional Outbox)
 * - Phase 4: Benchmarks Winning Partition-Keyed Saga (< 150ms p99 AND < 20ms DB lock-hold, 0 retries)
 *            and verifies monotonic guards, Kafka duplicate/out-of-order resilience, and Saga compensation.
 *
 * When Docker fleet-service is running on http://localhost:8081, each phase executes against the live
 * PostgreSQL fleet-service API so results appear immediately in the Haulbox Hub Control Web UI and Grafana.
 * Otherwise it falls back cleanly to the local in-memory H2 Spring Boot context.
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

    private static final String LIVE_FLEET_BASE_URL = System.getProperty("haulbox.fleet.url", "http://localhost:8081");
    private static final boolean ALLOW_LIVE_SYNC = Boolean.parseBoolean(System.getProperty("haulbox.benchmark.live", "true"));
    private static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofMillis(400))
            .build();

    @Autowired
    private OsdBenchmarkService benchmarkService;

    @Autowired
    private OsdClaimSagaService sagaService;

    @Autowired
    private OutboxService outboxService;

    @Autowired
    private ObjectMapper objectMapper;

    @Test
    @Order(1)
    void phase1_reproducesSilentLostUpdatesAndDuplicateRefundsUnderUnsafeMode() {
        BenchmarkExecution exec = runPhaseBenchmark(OsdClaimSagaService.ConcurrencyMode.UNSAFE_NO_LOCK);
        OsdBenchmarkService.CandidateBenchmarkResult unsafe = exec.result();

        printPhaseSummary("PHASE 1 - UNSAFE BASELINE", exec.target(), unsafe);

        assertThat(unsafe.dataSafe()).isFalse();
        assertThat(unsafe.lostUpdates()).isGreaterThan(0);
        assertThat(unsafe.duplicateRefunds()).isGreaterThan(0);

        OsdClaimEntity claim = sagaService.createClaim("FRT-UNSAFE-ORDER", null, "DAMAGE", 425.00, null);
        OsdClaimSagaService.TransitionOutcome premature = sagaService.transitionClaim(
                claim.getId(), OsdClaimStage.REFUND_DISPATCHED, null, null, null, null, null,
                "unsafe-premature-refund", OsdClaimSagaService.ConcurrencyMode.UNSAFE_NO_LOCK, false
        );
        assertThat(premature.claim().getSagaStage()).isEqualTo(OsdClaimStage.REFUND_DISPATCHED);
        assertThat(sagaService.listLedgerForClaim(claim.getId())).hasSize(1);
        System.out.println("[PHASE 1 - UNSAFE BASELINE] Out-of-order bug reproduced: INTAKE jumped directly to REFUND_DISPATCHED");
    }

    @Test
    @Order(2)
    void phase2_candidateA_pessimisticLockingEliminatesLostUpdatesAndDuplicateRefunds() {
        BenchmarkExecution exec = runPhaseBenchmark(OsdClaimSagaService.ConcurrencyMode.PESSIMISTIC_LOCK);
        OsdBenchmarkService.CandidateBenchmarkResult pessimistic = exec.result();

        printPhaseSummary("PHASE 2 - CANDIDATE A (PESSIMISTIC LOCK)", exec.target(), pessimistic);

        assertThat(pessimistic.dataSafe()).isTrue();
        assertThat(pessimistic.lostUpdates()).isZero();
        assertThat(pessimistic.duplicateRefunds()).isZero();
        assertThat(pessimistic.refundLedgerEntries()).isEqualTo(1L);
        assertThat(pessimistic.optimisticRetries()).isZero();
        // Under 64-way hot-key burst, SELECT ... FOR UPDATE queues threads in DB and breaches the 20ms lock-hold budget
        assertThat(pessimistic.maxLockHoldMs()).isGreaterThan(OsdBenchmarkService.LOCK_HOLD_SLA_MS);
    }

    @Test
    @Order(3)
    void phase3_candidateB_optimisticConcurrencyAndOutboxMeetsLatencyAndSafetyTargets() {
        BenchmarkExecution exec = runPhaseBenchmark(OsdClaimSagaService.ConcurrencyMode.OPTIMISTIC_OUTBOX);
        OsdBenchmarkService.CandidateBenchmarkResult optimistic = exec.result();

        printPhaseSummary("PHASE 3 - CANDIDATE B (OPTIMISTIC + OUTBOX)", exec.target(), optimistic);

        assertThat(optimistic.dataSafe()).isTrue();
        assertThat(optimistic.lostUpdates()).isZero();
        assertThat(optimistic.duplicateRefunds()).isZero();
        assertThat(optimistic.refundLedgerEntries()).isEqualTo(1L);
        assertThat(optimistic.errors()).isZero();
        // Proves CAS contention shifts from DB lock wait (<20ms avg) into application retries (>0)
        assertThat(optimistic.optimisticRetries()).isGreaterThan(0);
        assertThat(optimistic.avgLockHoldMs()).isLessThan(OsdBenchmarkService.LOCK_HOLD_SLA_MS);

        // Verify Transactional Outbox captured events atomically and relays them cleanly in local context
        OsdClaimEntity outboxClaim = sagaService.createClaim("FRT-OUTBOX-P3", "trl-in-101", "DAMAGE", 500.0, "Outbox check");
        OutboxService.OutboxSnapshot beforeFlush = outboxService.getSnapshot();
        assertThat(beforeFlush.pendingCount()).isGreaterThan(0);

        int relayed = outboxService.relayPendingBatch();
        assertThat(relayed).isGreaterThan(0);
        assertThat(outboxClaim.getId()).isNotBlank();
    }

    @Test
    @Order(4)
    void phase4_sagaMonotonicGuardsKafkaRedeliveryChaosAndCompensation() {
        BenchmarkExecution exec = runPhaseBenchmark(OsdClaimSagaService.ConcurrencyMode.KAFKA_PARTITIONED_SAGA);
        OsdBenchmarkService.CandidateBenchmarkResult partitioned = exec.result();

        printPhaseSummary("PHASE 4 - PARTITION-KEYED SAGA (WINNER)", exec.target(), partitioned);

        assertThat(partitioned.dataSafe()).isTrue();
        assertThat(partitioned.lostUpdates()).isZero();
        assertThat(partitioned.duplicateRefunds()).isZero();
        assertThat(partitioned.refundLedgerEntries()).isEqualTo(1L);
        assertThat(partitioned.optimisticRetries()).isZero();
        assertThat(partitioned.p99LatencyMs()).isLessThan(OsdBenchmarkService.P99_SLA_MS);
        assertThat(partitioned.maxLockHoldMs()).isLessThan(OsdBenchmarkService.LOCK_HOLD_SLA_MS);
        assertThat(partitioned.passedSla()).isTrue();
        assertThat(partitioned.benchmarkScore()).isGreaterThanOrEqualTo(90.0);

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
        System.out.printf("[PHASE 4 - SAGA INVARIANTS] premature=%s, duplicateScan=%s, duplicateRefund=%s, stale=%s, ledger=[REFUND, REVERSAL]%n",
                premature.outcome(), repeatedScan.outcome(), chaos.duplicateDeliveryOutcome(), chaos.staleOutOfOrderOutcome());
    }

    private BenchmarkExecution runPhaseBenchmark(OsdClaimSagaService.ConcurrencyMode mode) {
        if (ALLOW_LIVE_SYNC && isLiveFleetServiceUp()) {
            try {
                String body = "{\"scanBurstSize\":" + OsdBenchmarkService.DEFAULT_SCAN_BURST
                        + ",\"refundBurstSize\":" + OsdBenchmarkService.DEFAULT_REFUND_BURST + "}";
                HttpRequest req = HttpRequest.newBuilder()
                        .uri(URI.create(LIVE_FLEET_BASE_URL + "/api/v1/osd/benchmark/" + mode.name()))
                        .timeout(Duration.ofSeconds(30))
                        .header("Content-Type", "application/json")
                        .POST(HttpRequest.BodyPublishers.ofString(body))
                        .build();
                HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (resp.statusCode() == 200) {
                    OsdBenchmarkService.CandidateBenchmarkResult liveResult = objectMapper.readValue(
                            resp.body(), OsdBenchmarkService.CandidateBenchmarkResult.class
                    );
                    return new BenchmarkExecution("LIVE_POSTGRES (" + LIVE_FLEET_BASE_URL + ")", liveResult);
                }
            } catch (Exception ignored) {
                // Fall back to local H2 context if live service disappears mid-call
            }
        }
        OsdBenchmarkService.CandidateBenchmarkResult localResult = benchmarkService.runSingleModeAndRecord(
                mode, OsdBenchmarkService.DEFAULT_SCAN_BURST, OsdBenchmarkService.DEFAULT_REFUND_BURST
        );
        return new BenchmarkExecution("LOCAL_H2", localResult);
    }

    private boolean isLiveFleetServiceUp() {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(LIVE_FLEET_BASE_URL + "/actuator/health"))
                    .timeout(Duration.ofMillis(400))
                    .GET()
                    .build();
            HttpResponse<String> resp = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() == 200 && resp.body().contains("UP");
        } catch (Exception ex) {
            return false;
        }
    }

    private void printPhaseSummary(String label, String target, OsdBenchmarkService.CandidateBenchmarkResult r) {
        String p99Status = r.p99WithinSla() ? "<150ms PASS" : ">150ms BREACH";
        String lockStatus = r.lockHoldWithinSla() ? "<20ms PASS" : ">20ms BREACH";
        System.out.printf(
                "[%s | %s] score=%.1f/100 (%s) | scans=%d/%d, lostUpdates=%d, duplicateRefunds=%d (ledger=%d), retries=%d, errors=%d | p99=%.2fms (%s), dbLockHold(avg/max)=%.2f/%.2fms (%s), throughput=%.1f req/s | dataSafe=%s, passedSLA=%s%n",
                label, target,
                r.benchmarkScore(), r.benchmarkGrade(),
                r.actualScans(), r.expectedScans(), r.lostUpdates(),
                r.duplicateRefunds(), r.refundLedgerEntries(),
                r.optimisticRetries(), r.errors(),
                r.p99LatencyMs(), p99Status,
                r.avgLockHoldMs(), r.maxLockHoldMs(), lockStatus,
                r.throughputRps(), r.dataSafe(), r.passedSla()
        );
    }

    private record BenchmarkExecution(String target, OsdBenchmarkService.CandidateBenchmarkResult result) {}
}
