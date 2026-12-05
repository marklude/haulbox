package com.haulbox.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event emitted by fleet-service on trailer lifecycle & dock transitions.
 */
public record TrailerEvent(
        String eventId,
        String eventType,
        String trailerId,
        String trailerCode,
        String carrier,
        String direction,
        String status,
        String dockDoor,
        String destinationHub,
        int parcelCount,
        int maxParcelCapacity,
        double currentWeightKg,
        double maxWeightKg,
        Instant occurredAt
) {
    public static final String TOPIC = "haulbox.trailer.events";

    public static TrailerEvent of(
            String eventType,
            String trailerId,
            String trailerCode,
            String carrier,
            String direction,
            String status,
            String dockDoor,
            String destinationHub,
            int parcelCount,
            int maxParcelCapacity,
            double currentWeightKg,
            double maxWeightKg
    ) {
        return new TrailerEvent(
                UUID.randomUUID().toString(),
                eventType,
                trailerId,
                trailerCode,
                carrier,
                direction,
                status,
                dockDoor,
                destinationHub,
                parcelCount,
                maxParcelCapacity,
                currentWeightKg,
                maxWeightKg,
                Instant.now()
        );
    }
}
