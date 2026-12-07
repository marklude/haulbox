package com.haulbox.fleet.service;

import com.haulbox.common.concurrency.VirtualThreadExecutors;
import com.haulbox.fleet.domain.OsdClaimEntity;
import com.haulbox.fleet.domain.OsdClaimStage;
import com.haulbox.fleet.repository.OsdClaimRepository;
import com.haulbox.fleet.repository.RefundLedgerRepository;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Multi-threaded concurrency reproduction & latency benchmark harness for Phases 1–3:
 * Fires overlapping hub scans + concurrent refund triggers for the SAME freightId across:
 * - Phase 1: UNSAFE_NO_LOCK    (reproduces silent lost updates & duplicate refund payouts)
 * - Phase 2: PESSIMISTIC_LOCK  (Candidate A: SELECT ... FOR UPDATE)
 * - Phase 3: OPTIMISTIC_OUTBOX (Candidate B: @Version CAS + bounded jittered retries + Transactional Outbox)
 */
@Service
public class OsdBenchmarkService {

    public static final double P99_SLA_MS = 150.0;
    public static final double LOCK_HOLD_SLA_MS = 20.0;

    private final OsdClaimSagaService sagaService;
    private final OsdClaimRepository claimRepository;
    private final RefundLedgerRepository ledgerRepository;

    public OsdBenchmarkService(
            OsdClaimSagaService sagaService,
            OsdClaimRepository claimRepository,
            RefundLedgerRepository ledgerRepository
    ) {
        this.sagaService = sagaService;
        this.claimRepository = claimRepository;
        this.ledgerRepository = ledgerRepository;
    }

    public BenchmarkSuiteReport runFullComparison(int scanBurstSize, int refundBurstSize) {
        int scans = Math.max(8, Math.min(60, scanBurstSize));
        int refunds = Math.max(4, Math.min(20, refundBurstSize));

        CandidateBenchmarkResult unsafe = runCandidate(OsdClaimSagaService.ConcurrencyMode.UNSAFE_NO_LOCK, scans, refunds);
        CandidateBenchmarkResult pessimistic = runCandidate(OsdClaimSagaService.ConcurrencyMode.PESSIMISTIC_LOCK, scans, refunds);
        CandidateBenchmarkResult optimistic = runCandidate(OsdClaimSagaService.ConcurrencyMode.OPTIMISTIC_OUTBOX, scans, refunds);
        CandidateBenchmarkResult partitioned = runCandidate(OsdClaimSagaService.ConcurrencyMode.KAFKA_PARTITIONED_SAGA, scans, refunds);

        String recommended = selectWinner(pessimistic, optimistic, partitioned);
        return new BenchmarkSuiteReport(
                scans,
                refunds,
                P99_SLA_MS,
                LOCK_HOLD_SLA_MS,
                recommended,
                List.of(unsafe, pessimistic, optimistic, partitioned)
        );
    }

    public CandidateBenchmarkResult runCandidate(
            OsdClaimSagaService.ConcurrencyMode mode,
            int scanBurstSize,
            int refundBurstSize
    ) {
        String freightId = "FRT-BENCH-" + mode.name().substring(0, 3) + "-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();
        OsdClaimEntity claim = sagaService.createClaim(
                freightId,
                "trl-in-101",
                "DAMAGE",
                425.00,
                "Concurrency benchmark (" + mode.name() + ")"
        );
        sagaService.transitionClaim(
                claim.getId(), OsdClaimStage.HUB_ATTRIBUTION, "HUB-ORD-01", "HBX-TRL-4821", null,
                null, null, "bench-attribution-" + claim.getId(), OsdClaimSagaService.ConcurrencyMode.PESSIMISTIC_LOCK, false
        );
        // Advance through attribution before making refund triggers concurrent.
        sagaService.transitionClaim(
                claim.getId(), OsdClaimStage.LIABILITY_RESOLVED, "HUB-ORD-01", "HBX-TRL-4821", "CARRIER",
                425.00, "Benchmark ready", "bench-prep-" + claim.getId(), OsdClaimSagaService.ConcurrencyMode.PESSIMISTIC_LOCK, false
        );

        int totalRequests = scanBurstSize + refundBurstSize;
        CountDownLatch startGate = new CountDownLatch(1);
        List<Double> latenciesMs = Collections.synchronizedList(new ArrayList<>(totalRequests));
        List<Double> lockHoldsMs = Collections.synchronizedList(new ArrayList<>(totalRequests));
        AtomicInteger totalRetries = new AtomicInteger();
        AtomicInteger idempotencyHits = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();

        long suiteStartNs = System.nanoTime();
        try (ExecutorService vt = VirtualThreadExecutors.newNamedVirtualExecutor("osd-bench-" + mode.name().toLowerCase())) {
            List<CompletableFuture<Void>> tasks = new ArrayList<>(totalRequests);

            // Concurrent hub scan updates on the SAME freightId
            for (int i = 0; i < scanBurstSize; i++) {
                final int idx = i;
                tasks.add(CompletableFuture.runAsync(() -> {
                    awaitLatch(startGate);
                    long t0 = System.nanoTime();
                    try {
                        OsdClaimSagaService.TransitionOutcome res = sagaService.transitionClaim(
                                claim.getId(),
                                null,
                                "HUB-ORD-01",
                                null,
                                null,
                                null,
                                null,
                                "bench-scan-" + claim.getId() + "-" + idx,
                                mode,
                                true
                        );
                        totalRetries.addAndGet(res.retries());
                        if (res.deduplicated()) idempotencyHits.incrementAndGet();
                        lockHoldsMs.add(res.dbLockHoldMs());
                    } catch (Exception ex) {
                        failures.incrementAndGet();
                    } finally {
                        latenciesMs.add((System.nanoTime() - t0) / 1_000_000.0);
                    }
                }, vt));
            }

            // Concurrent refund triggers on the SAME freightId (simulating bursty duplicate refund signals)
            String sharedRefundKey = "bench-refund-" + claim.getId();
            for (int i = 0; i < refundBurstSize; i++) {
                tasks.add(CompletableFuture.runAsync(() -> {
                    awaitLatch(startGate);
                    long t0 = System.nanoTime();
                    try {
                        OsdClaimSagaService.TransitionOutcome res = sagaService.transitionClaim(
                                claim.getId(),
                                OsdClaimStage.REFUND_DISPATCHED,
                                "HUB-ORD-01",
                                null,
                                "CARRIER",
                                425.00,
                                "Concurrent refund burst",
                                sharedRefundKey,
                                mode,
                                false
                        );
                        totalRetries.addAndGet(res.retries());
                        if (res.deduplicated()) idempotencyHits.incrementAndGet();
                        lockHoldsMs.add(res.dbLockHoldMs());
                    } catch (Exception ex) {
                        failures.incrementAndGet();
                    } finally {
                        latenciesMs.add((System.nanoTime() - t0) / 1_000_000.0);
                    }
                }, vt));
            }

            // Release all threads simultaneously for maximum lock/race contention
            startGate.countDown();
            CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).join();
        }
        double totalDurationMs = (System.nanoTime() - suiteStartNs) / 1_000_000.0;

        OsdClaimEntity finalClaim = claimRepository.findById(claim.getId()).orElseThrow();
        long refundEntries = ledgerRepository.countByClaimIdAndPayoutTypeAndStatus(claim.getId(), "REFUND", "DISPATCHED");
        int actualScans = finalClaim.getScanCount();
        int lostUpdates = Math.max(0, scanBurstSize - actualScans);
        long duplicateRefunds = Math.max(0, refundEntries - 1);

        List<Double> sortedLatencies = new ArrayList<>(latenciesMs);
        Collections.sort(sortedLatencies);
        double p50 = percentile(sortedLatencies, 0.50);
        double p95 = percentile(sortedLatencies, 0.95);
        double p99 = percentile(sortedLatencies, 0.99);

        double avgLockHold = lockHoldsMs.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double maxLockHold = lockHoldsMs.stream().mapToDouble(Double::doubleValue).max().orElse(0.0);
        double throughputRps = totalDurationMs > 0 ? (totalRequests / (totalDurationMs / 1000.0)) : 0.0;

        boolean dataSafe = actualScans == scanBurstSize && refundEntries == 1 && failures.get() == 0
                && finalClaim.getSagaStage() == OsdClaimStage.REFUND_DISPATCHED && finalClaim.isRefundIssued();
        boolean passedSla = dataSafe && p99 < P99_SLA_MS && maxLockHold < LOCK_HOLD_SLA_MS;

        // Clean up temporary benchmark claim row so the main claims table stays tidy
        claimRepository.deleteById(claim.getId());

        return new CandidateBenchmarkResult(
                mode.name(),
                scanBurstSize,
                actualScans,
                lostUpdates,
                refundBurstSize,
                refundEntries,
                duplicateRefunds,
                totalRetries.get(),
                idempotencyHits.get(),
                failures.get(),
                round2(p50),
                round2(p95),
                round2(p99),
                round2(avgLockHold),
                round2(maxLockHold),
                round1(throughputRps),
                dataSafe,
                passedSla
        );
    }

    private String selectWinner(
            CandidateBenchmarkResult pessimistic,
            CandidateBenchmarkResult optimistic,
            CandidateBenchmarkResult partitioned
    ) {
        if (partitioned.passedSla()) {
            return "KAFKA_PARTITIONED_SAGA (in-process per-claim lane met the local benchmark thresholds)";
        }
        if (optimistic.passedSla() && (!pessimistic.passedSla() || optimistic.avgLockHoldMs() <= pessimistic.avgLockHoldMs())) {
            return "OPTIMISTIC_OUTBOX (Lower DB lock-hold & atomic Kafka outbox)";
        }
        if (pessimistic.passedSla()) {
            return "PESSIMISTIC_LOCK (Zero retries under extreme single-key contention)";
        }
        return "No candidate met both local benchmark thresholds";
    }

    private void awaitLatch(CountDownLatch latch) {
        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private double percentile(List<Double> sorted, double pct) {
        if (sorted.isEmpty()) return 0.0;
        int idx = (int) Math.ceil(pct * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(sorted.size() - 1, idx)));
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    public record CandidateBenchmarkResult(
            String mode,
            int expectedScans,
            int actualScans,
            int lostUpdates,
            int refundAttempts,
            long refundLedgerEntries,
            long duplicateRefunds,
            int optimisticRetries,
            int idempotencyHits,
            int errors,
            double p50LatencyMs,
            double p95LatencyMs,
            double p99LatencyMs,
            double avgLockHoldMs,
            double maxLockHoldMs,
            double throughputRps,
            boolean dataSafe,
            boolean passedSla
    ) {}

    public record BenchmarkSuiteReport(
            int scanBurstSize,
            int refundBurstSize,
            double p99SlaMs,
            double lockHoldSlaMs,
            String recommendedWinner,
            List<CandidateBenchmarkResult> results
    ) {}
}
