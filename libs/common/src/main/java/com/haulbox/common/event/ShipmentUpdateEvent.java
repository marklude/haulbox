package com.haulbox.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Customer-facing shipment visibility event published to Kafka and fanned out over SSE.
 */
public record ShipmentUpdateEvent(
        String eventId,
        String trackingNumber,
        String status,
        String facility,
        String dockDoor,
        String trailerCode,
        String message,
        Instant estimatedDeparture,
        Instant occurredAt
) {
    public static final String TOPIC = "haulbox.shipment.updates";

    public static ShipmentUpdateEvent of(
            String trackingNumber,
            String status,
            String facility,
            String dockDoor,
            String trailerCode,
            String message,
            Instant estimatedDeparture
    ) {
        return new ShipmentUpdateEvent(
                UUID.randomUUID().toString(),
                trackingNumber,
                status,
                facility,
                dockDoor,
                trailerCode,
                message,
                estimatedDeparture,
                Instant.now()
        );
    }
}
