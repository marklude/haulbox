package com.haulbox.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event published via Transactional Outbox to Kafka (keyed by freightId for per-key ordering).
 */
public record OsdClaimEvent(
        String eventId,
        String idempotencyKey,
        String claimId,
        String freightId,
        String eventType,
        String targetStage,
        String hubCode,
        String trailerCode,
        String liableParty,
        double refundAmountUsd,
        String notes,
        Instant occurredAt
) {
    public static final String TOPIC = "haulbox.osd.events";
    public static final String DLT_TOPIC = "haulbox.osd.events.DLT";

    public static OsdClaimEvent of(
            String idempotencyKey,
            String claimId,
            String freightId,
            String eventType,
            String targetStage,
            String hubCode,
            String trailerCode,
            String liableParty,
            double refundAmountUsd,
            String notes
    ) {
        return new OsdClaimEvent(
                UUID.randomUUID().toString(),
                idempotencyKey != null ? idempotencyKey : UUID.randomUUID().toString(),
                claimId,
                freightId,
                eventType,
                targetStage,
                hubCode,
                trailerCode,
                liableParty,
                refundAmountUsd,
                notes,
                Instant.now()
        );
    }
}
