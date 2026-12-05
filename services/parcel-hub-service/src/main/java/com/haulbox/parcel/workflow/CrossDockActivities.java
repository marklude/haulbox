package com.haulbox.parcel.workflow;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

@ActivityInterface
public interface CrossDockActivities {

    @ActivityMethod
    void recordIntakeAndSort(String parcelId, String trackingNumber, String inboundDockDoor, String destinationHub);

    @ActivityMethod
    ReservationOutcome reserveOutboundTrailer(String parcelId, String trackingNumber, String destinationHub, double weightKg);

    @ActivityMethod
    void releaseOutboundTrailer(String parcelId, String trailerId, double weightKg);

    @ActivityMethod
    void markLoadedOnTrailer(
            String parcelId,
            String trackingNumber,
            String trailerId,
            String trailerCode,
            String outboundDockDoor,
            String operatorId
    );

    @ActivityMethod
    void markTerminalException(String parcelId, String trackingNumber, String status, String reason);

    record ReservationOutcome(
            boolean reserved,
            String trailerId,
            String trailerCode,
            String outboundDockDoor,
            String estimatedDepartureIso,
            String message
    ) {}
}
