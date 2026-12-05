package com.haulbox.common.event;

import java.time.Instant;
import java.util.UUID;

/**
 * Domain event emitted by parcel-hub-service on parcel intake, cross-dock sortation, and loading.
 */
public record ParcelEvent(
        String eventId,
        String eventType,
        String parcelId,
        String trackingNumber,
        String status,
        String originHub,
        String destinationHub,
        String inboundDockDoor,
        String outboundDockDoor,
        String outboundTrailerCode,
        String workflowId,
        Instant occurredAt
) {
    public static final String TOPIC = "haulbox.parcel.events";

    public static ParcelEvent of(
            String eventType,
            String parcelId,
            String trackingNumber,
            String status,
            String originHub,
            String destinationHub,
            String inboundDockDoor,
            String outboundDockDoor,
            String outboundTrailerCode,
            String workflowId
    ) {
        return new ParcelEvent(
                UUID.randomUUID().toString(),
                eventType,
                parcelId,
                trackingNumber,
                status,
                originHub,
                destinationHub,
                inboundDockDoor,
                outboundDockDoor,
                outboundTrailerCode,
                workflowId,
                Instant.now()
        );
    }
}
