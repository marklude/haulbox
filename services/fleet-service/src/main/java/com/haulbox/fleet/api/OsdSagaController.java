package com.haulbox.fleet.api;

import com.haulbox.common.event.OsdClaimEvent;
import com.haulbox.common.event.TrailerEvent;
import com.haulbox.fleet.domain.IdempotencyKeyEntity;
import com.haulbox.fleet.domain.OsdClaimEntity;
import com.haulbox.fleet.domain.OsdClaimStage;
import com.haulbox.fleet.domain.RefundLedgerEntity;
import com.haulbox.fleet.service.OsdBenchmarkService;
import com.haulbox.fleet.service.OsdClaimSagaService;
import com.haulbox.fleet.service.OutboxService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@CrossOrigin(originPatterns = "*")
public class OsdSagaController {

    private final OsdClaimSagaService sagaService;
    private final OsdBenchmarkService benchmarkService;
    private final OutboxService outboxService;

    public OsdSagaController(
            OsdClaimSagaService sagaService,
            OsdBenchmarkService benchmarkService,
            OutboxService outboxService
    ) {
        this.sagaService = sagaService;
        this.benchmarkService = benchmarkService;
        this.outboxService = outboxService;
    }

    @GetMapping("/osd/claims")
    public OsdOverviewResponse listClaimsAndLedger() {
        return new OsdOverviewResponse(
                sagaService.listClaims(),
                sagaService.listLedger(),
                sagaService.recentIdempotencyKeys()
        );
    }

    @PostMapping("/osd/claims")
    public ResponseEntity<OsdClaimEntity> createClaim(@Valid @RequestBody CreateClaimRequest request) {
        OsdClaimEntity created = sagaService.createClaim(
                request.freightId(),
                request.trailerId(),
                request.claimType(),
                request.refundAmountUsd() != null ? request.refundAmountUsd() : 500.0,
                request.notes()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/osd/claims/{id}/transition")
    public OsdClaimSagaService.TransitionOutcome transitionClaim(
            @PathVariable String id,
            @Valid @RequestBody TransitionClaimRequest request
    ) {
        if (request.mode() == OsdClaimSagaService.ConcurrencyMode.UNSAFE_NO_LOCK) {
            throw new IllegalArgumentException("Unsafe transitions are only available in the benchmark");
        }
        return sagaService.transitionClaim(
                id,
                request.targetStage(),
                request.hubCode(),
                request.trailerCode(),
                request.liableParty(),
                request.refundAmountUsd(),
                request.notes(),
                request.idempotencyKey(),
                request.mode() != null ? request.mode() : OsdClaimSagaService.ConcurrencyMode.OPTIMISTIC_OUTBOX,
                Boolean.TRUE.equals(request.incrementScan())
        );
    }

    @PostMapping("/osd/claims/{id}/compensate")
    public OsdClaimSagaService.TransitionOutcome compensateClaim(
            @PathVariable String id,
            @RequestBody(required = false) CompensateRequest request
    ) {
        String reason = request != null ? request.reason() : "Saga compensated from Operations Lab";
        String key = request != null ? request.idempotencyKey() : null;
        return sagaService.compensateClaim(id, reason, key);
    }

    @PostMapping("/osd/claims/{id}/simulate-kafka-chaos")
    public OsdClaimSagaService.KafkaChaosReport simulateKafkaChaos(@PathVariable String id) {
        return sagaService.simulateKafkaChaos(id);
    }

    @PostMapping("/osd/benchmark")
    public OsdBenchmarkService.BenchmarkSuiteReport runBenchmark(
            @RequestBody(required = false) BenchmarkRequest request
    ) {
        int scans = request != null && request.scanBurstSize() != null
                ? request.scanBurstSize()
                : OsdBenchmarkService.DEFAULT_SCAN_BURST;
        int refunds = request != null && request.refundBurstSize() != null
                ? request.refundBurstSize()
                : OsdBenchmarkService.DEFAULT_REFUND_BURST;
        return benchmarkService.runFullComparison(scans, refunds);
    }

    @PostMapping("/osd/benchmark/{mode}")
    public OsdBenchmarkService.CandidateBenchmarkResult runSinglePhaseBenchmark(
            @PathVariable OsdClaimSagaService.ConcurrencyMode mode,
            @RequestBody(required = false) BenchmarkRequest request
    ) {
        int scans = request != null && request.scanBurstSize() != null
                ? request.scanBurstSize()
                : OsdBenchmarkService.DEFAULT_SCAN_BURST;
        int refunds = request != null && request.refundBurstSize() != null
                ? request.refundBurstSize()
                : OsdBenchmarkService.DEFAULT_REFUND_BURST;
        return benchmarkService.runSingleModeAndRecord(mode, scans, refunds);
    }

    @GetMapping("/osd/benchmark/latest")
    public ResponseEntity<OsdBenchmarkService.BenchmarkSuiteReport> latestBenchmark() {
        OsdBenchmarkService.BenchmarkSuiteReport report = benchmarkService.getLatestReport();
        if (report == null) {
            return ResponseEntity.ok(new OsdBenchmarkService.BenchmarkSuiteReport(
                    OsdBenchmarkService.DEFAULT_SCAN_BURST,
                    OsdBenchmarkService.DEFAULT_REFUND_BURST,
                    OsdBenchmarkService.P99_SLA_MS,
                    OsdBenchmarkService.LOCK_HOLD_SLA_MS,
                    "",
                    null,
                    List.of()
            ));
        }
        return ResponseEntity.ok(report);
    }

    @GetMapping("/outbox")
    public Map<String, Object> outboxStatus() {
        OutboxService.OutboxSnapshot snapshot = outboxService.getSnapshot();
        return Map.of(
                "pendingCount", snapshot.pendingCount(),
                "publishedCount", snapshot.publishedCount(),
                "failedCount", snapshot.failedCount(),
                "kafkaEnabled", snapshot.kafkaEnabled(),
                "recentEvents", snapshot.recentEvents(),
                "kafkaTopology", Map.of(
                        "topics", List.of(OsdClaimEvent.TOPIC, OsdClaimEvent.DLT_TOPIC, TrailerEvent.TOPIC),
                        "partitionsPerTopic", 3,
                        "partitionKey", "freightId",
                        "producerIdempotence", true,
                        "producerAcks", "all",
                        "consumerAckMode", "MANUAL_IMMEDIATE",
                        "consumerConcurrency", 3,
                        "deadLetterTopic", OsdClaimEvent.DLT_TOPIC
                )
        );
    }

    @PostMapping("/outbox/flush")
    public Map<String, Object> flushOutbox() {
        int relayed = outboxService.relayPendingBatch();
        return Map.of(
                "relayedCount", relayed,
                "snapshot", outboxService.getSnapshot()
        );
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleConflict(IllegalStateException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", ex.getMessage()));
    }

    public record OsdOverviewResponse(
            List<OsdClaimEntity> claims,
            List<RefundLedgerEntity> ledger,
            List<IdempotencyKeyEntity> idempotencyKeys
    ) {}

    public record CreateClaimRequest(
            @NotBlank String freightId,
            String trailerId,
            String claimType,
            Double refundAmountUsd,
            String notes
    ) {}

    public record TransitionClaimRequest(
            OsdClaimStage targetStage,
            String hubCode,
            String trailerCode,
            String liableParty,
            Double refundAmountUsd,
            String notes,
            String idempotencyKey,
            OsdClaimSagaService.ConcurrencyMode mode,
            Boolean incrementScan
    ) {}

    public record CompensateRequest(String reason, String idempotencyKey) {}

    public record BenchmarkRequest(Integer scanBurstSize, Integer refundBurstSize) {}
}
