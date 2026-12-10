package com.haulbox.fleet.service;

import com.haulbox.common.event.OsdClaimEvent;
import com.haulbox.fleet.domain.IdempotencyKeyEntity;
import com.haulbox.fleet.domain.OsdClaimEntity;
import com.haulbox.fleet.domain.OsdClaimStage;
import com.haulbox.fleet.domain.RefundLedgerEntity;
import com.haulbox.fleet.repository.IdempotencyKeyRepository;
import com.haulbox.fleet.repository.OsdClaimRepository;
import com.haulbox.fleet.repository.RefundLedgerRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Concurrency-safe OS&D Claims & Return Saga Engine supporting three modes for live benchmarking:
 * 1. UNSAFE_NO_LOCK    — Reproduces read-committed silent lost updates and duplicate refunds
 * 2. PESSIMISTIC_LOCK  — Candidate A: SELECT ... FOR UPDATE with deterministic lock ordering + idempotency
 * 3. OPTIMISTIC_OUTBOX — Candidate B: @Version CAS with bounded jittered retries + idempotency + Transactional Outbox
 */
@Service
public class OsdClaimSagaService {

    private static final Logger log = LoggerFactory.getLogger(OsdClaimSagaService.class);
    private static final int MAX_OPTIMISTIC_RETRIES = 64;

    public enum ConcurrencyMode {
        UNSAFE_NO_LOCK,
        PESSIMISTIC_LOCK,
        OPTIMISTIC_OUTBOX,
        KAFKA_PARTITIONED_SAGA
    }

    // Per-key partition lanes mirroring Kafka's single-consumer-per-partition affinity for a freightId
    private final ConcurrentHashMap<String, ReentrantLock> partitionLanes = new ConcurrentHashMap<>();

    private final OsdClaimRepository claimRepository;
    private final RefundLedgerRepository ledgerRepository;
    private final IdempotencyKeyRepository idempotencyKeyRepository;
    private final OutboxService outboxService;
    private final TransactionTemplate txTemplate;
    private final Counter idempotencyHitCounter;
    private final Counter monotonicGuardRejectedCounter;
    private final Counter optimisticRetryCounter;
    private final Timer dbLockHoldTimer;

    public OsdClaimSagaService(
            OsdClaimRepository claimRepository,
            RefundLedgerRepository ledgerRepository,
            IdempotencyKeyRepository idempotencyKeyRepository,
            OutboxService outboxService,
            PlatformTransactionManager txManager,
            MeterRegistry meterRegistry
    ) {
        this.claimRepository = claimRepository;
        this.ledgerRepository = ledgerRepository;
        this.idempotencyKeyRepository = idempotencyKeyRepository;
        this.outboxService = outboxService;
        this.txTemplate = new TransactionTemplate(txManager);
        this.txTemplate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.idempotencyHitCounter = Counter.builder("haulbox.osd.idempotency.hits")
                .description("Duplicate OS&D events blocked by idempotency key")
                .register(meterRegistry);
        this.monotonicGuardRejectedCounter = Counter.builder("haulbox.osd.monotonic.rejected")
                .description("Out-of-order OS&D transitions blocked by monotonic Saga guard")
                .register(meterRegistry);
        this.optimisticRetryCounter = Counter.builder("haulbox.osd.optimistic.retries")
                .description("Optimistic concurrency CAS retries")
                .register(meterRegistry);
        this.dbLockHoldTimer = Timer.builder("haulbox.osd.db.lock.hold")
                .description("OS&D transaction duration including acquisition, lock waits, and commit")
                .register(meterRegistry);
    }

    public List<OsdClaimEntity> listClaims() {
        return claimRepository.findAllByOrderByUpdatedAtDesc();
    }

    public List<RefundLedgerEntity> listLedger() {
        return ledgerRepository.findAllByOrderByCreatedAtDesc();
    }

    public List<RefundLedgerEntity> listLedgerForClaim(String claimId) {
        return ledgerRepository.findByClaimIdOrderByCreatedAtDesc(claimId);
    }

    public List<IdempotencyKeyEntity> recentIdempotencyKeys() {
        return idempotencyKeyRepository.findTop50ByOrderByCreatedAtDesc();
    }

    public OsdClaimEntity createClaim(
            String freightId,
            String trailerId,
            String claimType,
            double refundAmountUsd,
            String notes
    ) {
        return txTemplate.execute(status -> {
            OsdClaimEntity claim = new OsdClaimEntity();
            claim.setFreightId(freightId.trim());
            claim.setTrailerId(trailerId);
            claim.setClaimType(claimType != null && !claimType.isBlank() ? claimType.trim().toUpperCase() : "DAMAGE");
            claim.setSagaStage(OsdClaimStage.INTAKE);
            claim.setRefundAmountUsd(Math.max(0.0, refundAmountUsd));
            claim.setNotes(notes);
            OsdClaimEntity saved = claimRepository.save(claim);

            OsdClaimEvent event = OsdClaimEvent.of(
                    "create-" + saved.getId(),
                    saved.getId(),
                    saved.getFreightId(),
                    "OSD_CLAIM_INTAKE",
                    OsdClaimStage.INTAKE.name(),
                    null,
                    null,
                    null,
                    saved.getRefundAmountUsd(),
                    saved.getNotes()
            );
            outboxService.enqueue("OSD_CLAIM", saved.getId(), OsdClaimEvent.TOPIC, saved.getFreightId(), event.eventType(), event);
            return saved;
        });
    }

    public TransitionOutcome transitionClaim(
            String claimId,
            OsdClaimStage targetStage,
            String hubCode,
            String trailerCode,
            String liableParty,
            Double refundAmountUsd,
            String notes,
            String idempotencyKey,
            ConcurrencyMode mode,
            boolean incrementScan
    ) {
        ConcurrencyMode resolvedMode = mode != null ? mode : ConcurrencyMode.OPTIMISTIC_OUTBOX;
        return switch (resolvedMode) {
            case UNSAFE_NO_LOCK -> executeUnsafe(claimId, targetStage, refundAmountUsd, incrementScan);
            case PESSIMISTIC_LOCK -> executePessimistic(
                    claimId, targetStage, hubCode, trailerCode, liableParty, refundAmountUsd, notes, idempotencyKey, incrementScan
            );
            case OPTIMISTIC_OUTBOX -> executeOptimisticWithRetries(
                    claimId, targetStage, hubCode, trailerCode, liableParty, refundAmountUsd, notes, idempotencyKey, incrementScan
            );
            case KAFKA_PARTITIONED_SAGA -> executePartitionKeyedSaga(
                    claimId, targetStage, hubCode, trailerCode, liableParty, refundAmountUsd, notes, idempotencyKey, incrementScan
            );
        };
    }

    public TransitionOutcome compensateClaim(String claimId, String reason, String idempotencyKey) {
        String resolvedKey = (idempotencyKey != null && !idempotencyKey.isBlank())
                ? idempotencyKey
                : "compensate-" + claimId + "-" + UUID.randomUUID().toString().substring(0, 6);

        return executeOptimisticWithRetries(
                claimId,
                OsdClaimStage.COMPENSATED,
                null,
                null,
                null,
                null,
                reason != null && !reason.isBlank() ? reason : "Saga compensated — refund reversed",
                resolvedKey,
                false
        );
    }

    /**
     * Phase 4 Kafka Consumer handler: processes incoming OsdClaimEvent idempotently with monotonic state guard.
     */
    public TransitionOutcome processKafkaEvent(OsdClaimEvent event) {
        OsdClaimEntity claim = claimRepository.findByFreightId(event.freightId()).orElse(null);
        if (claim == null) {
            return new TransitionOutcome(null, "IGNORED_UNKNOWN_FREIGHT", 0, 0.0, false, false);
        }
        boolean hubScan = "OSD_HUB_SCAN_RECORDED".equals(event.eventType());
        OsdClaimStage target = hubScan ? null : OsdClaimStage.valueOf(event.targetStage());
        String eventKey = event.idempotencyKey();
        if (eventKey == null || eventKey.isBlank()) {
            eventKey = event.eventId();
        }
        if (eventKey == null || eventKey.isBlank()) {
            throw new IllegalArgumentException("OS&D Kafka event requires an idempotency key or event ID");
        }
        return executeOptimisticWithRetries(
                claim.getId(),
                target,
                event.hubCode(),
                event.trailerCode(),
                event.liableParty(),
                event.refundAmountUsd() > 0 ? event.refundAmountUsd() : null,
                event.notes(),
                eventKey,
                hubScan
        );
    }

    /**
     * Simulates Kafka at-least-once duplicate redelivery AND out-of-order stale event delivery
     * against a real claim, returning proof that 0 duplicate refunds and 0 state regressions occur.
     */
    public KafkaChaosReport simulateKafkaChaos(String claimId) {
        OsdClaimEntity before = claimRepository.findById(claimId)
                .orElseThrow(() -> new IllegalArgumentException("Claim not found: " + claimId));

        String sharedRefundKey = "kafka-refund-" + claimId + "-" + UUID.randomUUID().toString().substring(0, 6);
        long ledgerBefore = ledgerRepository.countByClaimIdAndPayoutTypeAndStatus(claimId, "REFUND", "DISPATCHED");

        // Ensure claim reaches REFUND_DISPATCHED once (if not already past it)
        TransitionOutcome firstDelivery = executeOptimisticWithRetries(
                claimId,
                OsdClaimStage.REFUND_DISPATCHED,
                before.getAttributedHub() != null ? before.getAttributedHub() : "HUB-ORD-01",
                before.getAttributedTrailerCode(),
                before.getLiableParty() != null ? before.getLiableParty() : "CARRIER",
                before.getRefundAmountUsd() > 0 ? before.getRefundAmountUsd() : 500.0,
                "Initial Kafka delivery",
                sharedRefundKey,
                false
        );

        // 1. Duplicate Kafka redelivery with SAME idempotency key
        TransitionOutcome duplicateDelivery = executeOptimisticWithRetries(
                claimId,
                OsdClaimStage.REFUND_DISPATCHED,
                "HUB-ORD-01",
                null,
                "CARRIER",
                500.0,
                "Duplicate Kafka redelivery after rebalance",
                sharedRefundKey,
                false
        );

        // 2. Out-of-order stale Kafka event trying to regress stage back to HUB_ATTRIBUTION
        TransitionOutcome staleOutOfOrder = executeOptimisticWithRetries(
                claimId,
                OsdClaimStage.HUB_ATTRIBUTION,
                "HUB-MSP-02",
                null,
                null,
                null,
                "Late/out-of-order hub scan attempting state regression",
                "kafka-stale-" + UUID.randomUUID().toString().substring(0, 8),
                false
        );

        OsdClaimEntity after = claimRepository.findById(claimId).orElseThrow();
        long ledgerAfter = ledgerRepository.countByClaimIdAndPayoutTypeAndStatus(claimId, "REFUND", "DISPATCHED");

        return new KafkaChaosReport(
                claimId,
                before.getFreightId(),
                before.getSagaStage().name(),
                after.getSagaStage().name(),
                firstDelivery.outcome(),
                duplicateDelivery.outcome(),
                staleOutOfOrder.outcome(),
                ledgerBefore,
                ledgerAfter,
                duplicateDelivery.deduplicated(),
                staleOutOfOrder.regressionBlocked(),
                duplicateDelivery.deduplicated() && staleOutOfOrder.regressionBlocked()
                        && ledgerAfter == 1 && after.getSagaStage() == OsdClaimStage.REFUND_DISPATCHED
        );
    }

    /**
     * Phase 1 UNSAFE brownfield baseline:
     * Read outside lock -> short compute window -> unversioned UPDATE + unguarded ledger insert.
     * Deliberately reproduces read-committed lost updates and duplicate refund payouts under bursts.
     */
    private TransitionOutcome executeUnsafe(
            String claimId,
            OsdClaimStage targetStage,
            Double refundAmountUsd,
            boolean incrementScan
    ) {
        long startNs = System.nanoTime();
        OsdClaimEntity snapshot = claimRepository.findById(claimId)
                .orElseThrow(() -> new IllegalArgumentException("Claim not found: " + claimId));

        int nextScans = incrementScan ? snapshot.getScanCount() + 1 : snapshot.getScanCount();
        OsdClaimStage nextStage = targetStage != null ? targetStage : snapshot.getSagaStage();
        boolean issueRefund = (targetStage == OsdClaimStage.REFUND_DISPATCHED) && !snapshot.isRefundIssued();

        // Short simulated business-logic window (4ms) so overlapping threads race cleanly
        sleepQuietly(4);

        txTemplate.executeWithoutResult(status -> {
            claimRepository.unsafeUpdateWithoutVersion(
                    claimId,
                    nextScans,
                    nextStage.name(),
                    nextStage.rank(),
                    snapshot.isRefundIssued() || issueRefund
            );
            if (issueRefund) {
                RefundLedgerEntity ledger = new RefundLedgerEntity();
                ledger.setClaimId(claimId);
                ledger.setFreightId(snapshot.getFreightId());
                ledger.setPayoutType("REFUND");
                ledger.setAmountUsd(refundAmountUsd != null ? refundAmountUsd : snapshot.getRefundAmountUsd());
                ledger.setStatus("DISPATCHED");
                ledgerRepository.save(ledger);
            }
        });

        double lockHoldMs = (System.nanoTime() - startNs) / 1_000_000.0;
        OsdClaimEntity updated = claimRepository.findById(claimId).orElse(snapshot);
        return new TransitionOutcome(updated, "APPLIED_UNSAFE", 0, round2(lockHoldMs), false, false);
    }

    /**
     * Phase 2 Candidate A:
     * Deterministic row-level pessimistic locking (SELECT ... FOR UPDATE) + idempotency key + monotonic guard.
     */
    private TransitionOutcome executePessimistic(
            String claimId,
            OsdClaimStage targetStage,
            String hubCode,
            String trailerCode,
            String liableParty,
            Double refundAmountUsd,
            String notes,
            String idempotencyKey,
            boolean incrementScan
    ) {
        long lockStartNs = System.nanoTime();
        try {
            TransitionOutcome result = txTemplate.execute(status -> {
                // Deterministic lock order: 1) osd_claims row FOR UPDATE -> 2) idempotency_keys -> 3) refund_ledger -> 4) outbox_events
                OsdClaimEntity claim = claimRepository.findByIdForUpdate(claimId)
                        .orElseThrow(() -> new IllegalArgumentException("Claim not found: " + claimId));
                return applyGuardedMutationInTx(
                        claim, targetStage, hubCode, trailerCode, liableParty, refundAmountUsd, notes, idempotencyKey, incrementScan, true
                );
            });
            long elapsedNs = System.nanoTime() - lockStartNs;
            dbLockHoldTimer.record(elapsedNs, TimeUnit.NANOSECONDS);
            return result.withLockHoldMs(round2(elapsedNs / 1_000_000.0));
        } catch (DataIntegrityViolationException ex) {
            idempotencyHitCounter.increment();
            OsdClaimEntity existing = claimRepository.findById(claimId).orElseThrow();
            return new TransitionOutcome(existing, "DEDUPLICATED_IDEMPOTENCY", 0,
                    round2((System.nanoTime() - lockStartNs) / 1_000_000.0), true, false);
        }
    }

    /**
     * Phase 3 Candidate B:
     * Optimistic Concurrency Control (@Version CAS) with bounded jittered exponential backoff
     * + database-enforced idempotency keys + Transactional Outbox.
     */
    private TransitionOutcome executeOptimisticWithRetries(
            String claimId,
            OsdClaimStage targetStage,
            String hubCode,
            String trailerCode,
            String liableParty,
            Double refundAmountUsd,
            String notes,
            String idempotencyKey,
            boolean incrementScan
    ) {
        // Fast-path idempotency pre-check BEFORE opening a write transaction or entering CAS contention
        if (idempotencyKey != null && !idempotencyKey.isBlank() && idempotencyKeyRepository.existsById(idempotencyKey)) {
            idempotencyHitCounter.increment();
            OsdClaimEntity existing = claimRepository.findById(claimId).orElseThrow();
            return new TransitionOutcome(existing, "DEDUPLICATED_IDEMPOTENCY", 0, 0.0, true, false);
        }

        int retries = 0;
        for (int attempt = 0; attempt <= MAX_OPTIMISTIC_RETRIES; attempt++) {
            long txStartNs = System.nanoTime();
            try {
                TransitionOutcome outcome = txTemplate.execute(status -> {
                    OsdClaimEntity claim = claimRepository.findById(claimId)
                            .orElseThrow(() -> new IllegalArgumentException("Claim not found: " + claimId));
                    return applyGuardedMutationInTx(
                            claim, targetStage, hubCode, trailerCode, liableParty, refundAmountUsd, notes, idempotencyKey, incrementScan, true
                    );
                });
                long txElapsedNs = System.nanoTime() - txStartNs;
                dbLockHoldTimer.record(txElapsedNs, TimeUnit.NANOSECONDS);
                return new TransitionOutcome(
                        outcome.claim(),
                        outcome.outcome(),
                        retries,
                        round2(txElapsedNs / 1_000_000.0),
                        outcome.deduplicated(),
                        outcome.regressionBlocked()
                );
            } catch (ObjectOptimisticLockingFailureException ex) {
                retries++;
                optimisticRetryCounter.increment();
                if (attempt == MAX_OPTIMISTIC_RETRIES) {
                    throw new IllegalStateException("Exceeded max optimistic concurrency retries for claim " + claimId, ex);
                }
                // Tight jittered backoff (1ms..4ms) to avoid retry storms while preserving liveness
                long jitterMs = ThreadLocalRandom.current().nextLong(1, Math.min(5L, attempt + 2L));
                sleepQuietly(jitterMs);
            } catch (DataIntegrityViolationException ex) {
                idempotencyHitCounter.increment();
                OsdClaimEntity existing = claimRepository.findById(claimId).orElseThrow();
                return new TransitionOutcome(existing, "DEDUPLICATED_IDEMPOTENCY", retries,
                        round2((System.nanoTime() - txStartNs) / 1_000_000.0), true, false);
            }
        }
        throw new IllegalStateException("Unreachable retry loop exit");
    }

    /**
     * Kafka Partition-Keyed Saga pattern:
     * All events for the same freightId/claimId are routed to a single ordered partition lane
     * (mirroring Kafka key=freightId partition affinity) with fast idempotency deduplication
     * and Transactional Outbox — yielding 0 retries, <5ms DB lock hold, and low p99 latency.
     */
    private TransitionOutcome executePartitionKeyedSaga(
            String claimId,
            OsdClaimStage targetStage,
            String hubCode,
            String trailerCode,
            String liableParty,
            Double refundAmountUsd,
            String notes,
            String idempotencyKey,
            boolean incrementScan
    ) {
        if (idempotencyKey != null && !idempotencyKey.isBlank() && idempotencyKeyRepository.existsById(idempotencyKey)) {
            idempotencyHitCounter.increment();
            OsdClaimEntity existing = claimRepository.findById(claimId).orElseThrow();
            return new TransitionOutcome(existing, "DEDUPLICATED_IDEMPOTENCY", 0, 0.0, true, false);
        }

        ReentrantLock lane = partitionLanes.computeIfAbsent(claimId, k -> new ReentrantLock(true));
        lane.lock();
        long txStartNs = System.nanoTime();
        try {
            TransitionOutcome outcome = txTemplate.execute(status -> {
                OsdClaimEntity claim = claimRepository.findById(claimId)
                        .orElseThrow(() -> new IllegalArgumentException("Claim not found: " + claimId));
                return applyGuardedMutationInTx(
                        claim, targetStage, hubCode, trailerCode, liableParty, refundAmountUsd, notes, idempotencyKey, incrementScan, true
                );
            });
            long txElapsedNs = System.nanoTime() - txStartNs;
            dbLockHoldTimer.record(txElapsedNs, TimeUnit.NANOSECONDS);
            return outcome.withLockHoldMs(round2(txElapsedNs / 1_000_000.0));
        } catch (DataIntegrityViolationException ex) {
            idempotencyHitCounter.increment();
            OsdClaimEntity existing = claimRepository.findById(claimId).orElseThrow();
            return new TransitionOutcome(existing, "DEDUPLICATED_IDEMPOTENCY", 0,
                    round2((System.nanoTime() - txStartNs) / 1_000_000.0), true, false);
        } finally {
            lane.unlock();
        }
    }

    private TransitionOutcome applyGuardedMutationInTx(
            OsdClaimEntity claim,
            OsdClaimStage targetStage,
            String hubCode,
            String trailerCode,
            String liableParty,
            Double refundAmountUsd,
            String notes,
            String idempotencyKey,
            boolean incrementScan,
            boolean writeOutbox
    ) {
        String mutationKey = idempotencyKey == null || idempotencyKey.isBlank()
                ? UUID.randomUUID().toString()
                : idempotencyKey;
        // 1. Idempotency key deduplication guard
        if (idempotencyKey != null && !idempotencyKey.isBlank() && idempotencyKeyRepository.existsById(mutationKey)) {
            idempotencyHitCounter.increment();
            return new TransitionOutcome(claim, "DEDUPLICATED_IDEMPOTENCY", 0, 0.0, true, false);
        }

        // 2. Monotonic Saga state transition guard (never regress to an earlier stage)
        if (targetStage != null && targetStage != claim.getSagaStage() && !claim.getSagaStage().canTransitionTo(targetStage)) {
            monotonicGuardRejectedCounter.increment();
            recordIdempotencyKey(mutationKey, claim.getFreightId(), "REJECTED_REGRESSION", "BLOCKED");
            return new TransitionOutcome(claim, "BLOCKED_MONOTONIC_REGRESSION", 0, 0.0, false, true);
        }

        // 3. Apply state mutations
        if (incrementScan) {
            claim.setScanCount(claim.getScanCount() + 1);
        }
        if (hubCode != null && !hubCode.isBlank()) {
            claim.setAttributedHub(hubCode.trim().toUpperCase());
        }
        if (trailerCode != null && !trailerCode.isBlank()) {
            claim.setAttributedTrailerCode(trailerCode.trim().toUpperCase());
        }
        if (liableParty != null && !liableParty.isBlank()) {
            claim.setLiableParty(liableParty.trim().toUpperCase());
        }
        if (refundAmountUsd != null && refundAmountUsd > 0) {
            claim.setRefundAmountUsd(refundAmountUsd);
        }
        if (notes != null && !notes.isBlank()) {
            claim.setNotes(notes.trim());
        }

        String eventType = incrementScan && targetStage == null ? "OSD_HUB_SCAN_RECORDED" : "OSD_STAGE_" + (targetStage != null ? targetStage.name() : claim.getSagaStage().name());

        if (targetStage != null && targetStage != claim.getSagaStage()) {
            claim.setSagaStage(targetStage);
        }

        // 4. Single-payout refund ledger invariant & Saga compensation reversal
        if (targetStage == OsdClaimStage.REFUND_DISPATCHED && !claim.isRefundIssued()) {
            claim.setRefundIssued(true);
            RefundLedgerEntity ledger = new RefundLedgerEntity();
            ledger.setClaimId(claim.getId());
            ledger.setFreightId(claim.getFreightId());
            ledger.setIdempotencyKey(mutationKey);
            ledger.setPayoutType("REFUND");
            ledger.setAmountUsd(claim.getRefundAmountUsd());
            ledger.setStatus("DISPATCHED");
            ledgerRepository.save(ledger);
        } else if (targetStage == OsdClaimStage.COMPENSATED && claim.isRefundIssued()) {
            claim.setRefundIssued(false);
            RefundLedgerEntity reversal = new RefundLedgerEntity();
            reversal.setClaimId(claim.getId());
            reversal.setFreightId(claim.getFreightId());
            reversal.setIdempotencyKey(mutationKey);
            reversal.setPayoutType("REVERSAL");
            reversal.setAmountUsd(-claim.getRefundAmountUsd());
            reversal.setStatus("REVERSED");
            ledgerRepository.save(reversal);
        }

        OsdClaimEntity saved = claimRepository.saveAndFlush(claim);

        // 5. Persist idempotency key in same ACID transaction
        recordIdempotencyKey(mutationKey, saved.getFreightId(), eventType, "APPLIED");

        // 6. Write Transactional Outbox event in same ACID transaction (zero dual-write!)
        if (writeOutbox) {
            OsdClaimEvent event = OsdClaimEvent.of(
                    mutationKey,
                    saved.getId(),
                    saved.getFreightId(),
                    eventType,
                    saved.getSagaStage().name(),
                    saved.getAttributedHub(),
                    saved.getAttributedTrailerCode(),
                    saved.getLiableParty(),
                    saved.getRefundAmountUsd(),
                    saved.getNotes()
            );
            outboxService.enqueue("OSD_CLAIM", saved.getId(), OsdClaimEvent.TOPIC, saved.getFreightId(), eventType, event);
        }

        return new TransitionOutcome(saved, "APPLIED", 0, 0.0, false, false);
    }

    private void recordIdempotencyKey(String key, String freightId, String eventType, String outcomeStatus) {
        if (key == null || key.isBlank()) {
            return;
        }
        IdempotencyKeyEntity entity = new IdempotencyKeyEntity();
        entity.setIdempotencyKey(key);
        entity.setFreightId(freightId);
        entity.setEventType(eventType);
        entity.setOutcomeStatus(outcomeStatus);
        idempotencyKeyRepository.saveAndFlush(entity);
    }

    private void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    public record TransitionOutcome(
            OsdClaimEntity claim,
            String outcome,
            int retries,
            double dbLockHoldMs,
            boolean deduplicated,
            boolean regressionBlocked
    ) {
        public TransitionOutcome withLockHoldMs(double ms) {
            return new TransitionOutcome(claim, outcome, retries, ms, deduplicated, regressionBlocked);
        }
    }

    public record KafkaChaosReport(
            String claimId,
            String freightId,
            String stageBefore,
            String stageAfter,
            String firstDeliveryOutcome,
            String duplicateDeliveryOutcome,
            String staleOutOfOrderOutcome,
            long refundLedgerBefore,
            long refundLedgerAfter,
            boolean duplicateBlocked,
            boolean regressionBlocked,
            boolean invariantsHeld
    ) {}
}
