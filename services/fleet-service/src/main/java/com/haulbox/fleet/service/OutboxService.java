package com.haulbox.fleet.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.haulbox.common.event.OsdClaimEvent;
import com.haulbox.fleet.domain.OutboxEventEntity;
import com.haulbox.fleet.repository.OutboxEventRepository;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Transactional Outbox implementation:
 * - Writes domain events into PostgreSQL outbox_events within the SAME ACID transaction as state changes
 * - Asynchronous relay worker polls PENDING events and publishes them to Kafka keyed by freightId
 * - Eliminates dual-write phantom events and prevents Kafka broker latency from holding DB locks
 */
@Service
public class OutboxService {

    private static final Logger log = LoggerFactory.getLogger(OutboxService.class);
    private static final int MAX_RETRIES = 5;

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final ObjectMapper objectMapper;
    private final boolean kafkaEnabled;
    private final boolean outboxEnabled;
    private final Counter outboxPublishedCounter;
    private final Counter outboxFailedCounter;

    public OutboxService(
            OutboxEventRepository outboxEventRepository,
            KafkaTemplate<String, Object> kafkaTemplate,
            ObjectMapper objectMapper,
            MeterRegistry meterRegistry,
            @Value("${haulbox.kafka.enabled:true}") boolean kafkaEnabled,
            @Value("${haulbox.outbox.enabled:true}") boolean outboxEnabled
    ) {
        this.outboxEventRepository = outboxEventRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;
        this.kafkaEnabled = kafkaEnabled;
        this.outboxEnabled = outboxEnabled;
        this.outboxPublishedCounter = Counter.builder("haulbox.outbox.published")
                .description("Outbox events relayed to Kafka")
                .register(meterRegistry);
        this.outboxFailedCounter = Counter.builder("haulbox.outbox.failed")
                .description("Outbox relay failures")
                .register(meterRegistry);
    }

    /**
     * Enqueues an outbox event inside the caller's existing database transaction.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public OutboxEventEntity enqueue(
            String aggregateType,
            String aggregateId,
            String topic,
            String partitionKey,
            String eventType,
            Object eventPayload
    ) {
        OutboxEventEntity entity = new OutboxEventEntity();
        entity.setAggregateType(aggregateType);
        entity.setAggregateId(aggregateId);
        entity.setTopic(topic);
        entity.setPartitionKey(partitionKey);
        entity.setEventType(eventType);
        entity.setStatus("PENDING");
        try {
            entity.setPayload(objectMapper.writeValueAsString(eventPayload));
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox event payload", ex);
        }
        return outboxEventRepository.save(entity);
    }

    @Scheduled(fixedDelayString = "${haulbox.outbox.poll-interval-ms:250}")
    public void scheduledRelay() {
        if (!outboxEnabled) {
            return;
        }
        relayPendingBatch();
    }

    /**
     * Pipelined batch relay: dispatches up to 200 pending outbox events concurrently to Kafka
     * (preserving per-partition ordering via max.in.flight=5 + idempotence) and batch-updates status.
     */
    public int relayPendingBatch() {
        List<OutboxEventEntity> pending = outboxEventRepository.findTop200ByStatusOrderByCreatedAtAsc("PENDING");
        if (pending.isEmpty()) {
            return 0;
        }

        List<CompletableFuture<OutboxEventEntity>> inFlight = new ArrayList<>(pending.size());
        for (OutboxEventEntity event : pending) {
            if (!kafkaEnabled) {
                event.setStatus("PUBLISHED");
                event.setPublishedAt(Instant.now());
                event.setLastError(null);
                inFlight.add(CompletableFuture.completedFuture(event));
                continue;
            }
            try {
                Object payloadObject = OsdClaimEvent.TOPIC.equals(event.getTopic())
                        ? objectMapper.readValue(event.getPayload(), OsdClaimEvent.class)
                        : objectMapper.readValue(event.getPayload(), Object.class);

                CompletableFuture<OutboxEventEntity> future = kafkaTemplate
                        .send(event.getTopic(), event.getPartitionKey(), payloadObject)
                        .orTimeout(3, TimeUnit.SECONDS)
                        .handle((result, ex) -> {
                            if (ex == null) {
                                event.setStatus("PUBLISHED");
                                event.setPublishedAt(Instant.now());
                                event.setLastError(null);
                                outboxPublishedCounter.increment();
                            } else {
                                markRetryFailure(event, ex.getMessage());
                            }
                            return event;
                        });
                inFlight.add(future);
            } catch (Exception ex) {
                markRetryFailure(event, ex.getMessage());
                inFlight.add(CompletableFuture.completedFuture(event));
            }
        }

        CompletableFuture.allOf(inFlight.toArray(CompletableFuture[]::new)).join();
        List<OutboxEventEntity> updated = inFlight.stream().map(CompletableFuture::join).toList();
        outboxEventRepository.saveAll(updated);

        return (int) updated.stream().filter(e -> "PUBLISHED".equals(e.getStatus())).count();
    }

    private void markRetryFailure(OutboxEventEntity event, String errorMessage) {
        int retries = event.getRetryCount() + 1;
        event.setRetryCount(retries);
        event.setLastError(errorMessage);
        if (retries >= MAX_RETRIES) {
            event.setStatus("FAILED");
        }
        outboxFailedCounter.increment();
        log.warn("Outbox relay failed for event {} (retry {}): {}", event.getId(), retries, errorMessage);
    }

    public OutboxSnapshot getSnapshot() {
        return new OutboxSnapshot(
                outboxEventRepository.countByStatus("PENDING"),
                outboxEventRepository.countByStatus("PUBLISHED"),
                outboxEventRepository.countByStatus("FAILED"),
                kafkaEnabled,
                outboxEventRepository.findTop50ByOrderByCreatedAtDesc()
        );
    }

    public record OutboxSnapshot(
            long pendingCount,
            long publishedCount,
            long failedCount,
            boolean kafkaEnabled,
            List<OutboxEventEntity> recentEvents
    ) {}
}
