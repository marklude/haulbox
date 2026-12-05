package com.haulbox.parcel.workflow;

import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.workflow.Saga;
import io.temporal.workflow.Workflow;

import java.time.Duration;

/**
 * Durable Temporal workflow implementing cross-docking with automatic retries,
 * signal-driven physical load verification, and Saga compensation if cancelled or timed out.
 */
public class CrossDockWorkflowImpl implements CrossDockWorkflow {

    private final CrossDockActivities activities = Workflow.newActivityStub(
            CrossDockActivities.class,
            ActivityOptions.newBuilder()
                    .setStartToCloseTimeout(Duration.ofSeconds(30))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setInitialInterval(Duration.ofSeconds(1))
                            .setBackoffCoefficient(2.0)
                            .setMaximumAttempts(4)
                            .build())
                    .build()
    );

    private String stage = "RECEIVED";
    private boolean loadConfirmed = false;
    private boolean cancelled = false;
    private String confirmedByOperator = "SYSTEM";
    private String cancelReason = "";

    @Override
    public CrossDockResult execute(CrossDockRequest request) {
        Saga saga = new Saga(new Saga.Options.Builder().setParallelCompensation(false).build());

        try {
            stage = "SORTING";
            activities.recordIntakeAndSort(
                    request.parcelId(),
                    request.trackingNumber(),
                    request.inboundDockDoor(),
                    request.destinationHub()
            );

            stage = "RESERVING_OUTBOUND_TRAILER";
            CrossDockActivities.ReservationOutcome reservation = activities.reserveOutboundTrailer(
                    request.parcelId(),
                    request.trackingNumber(),
                    request.destinationHub(),
                    request.weightKg()
            );

            if (!reservation.reserved()) {
                stage = "HOLD_NO_CAPACITY";
                activities.markTerminalException(
                        request.parcelId(),
                        request.trackingNumber(),
                        "HOLD_NO_CAPACITY",
                        reservation.message()
                );
                return new CrossDockResult(
                        request.parcelId(),
                        request.trackingNumber(),
                        "HOLD_NO_CAPACITY",
                        null,
                        null,
                        null
                );
            }

            // Register Saga compensation: if workflow is cancelled or times out, release trailer capacity via gRPC
            saga.addCompensation(
                    activities::releaseOutboundTrailer,
                    request.parcelId(),
                    reservation.trailerId(),
                    request.weightKg()
            );

            stage = "AWAITING_PHYSICAL_LOAD_SCAN";
            boolean signalReceived = Workflow.await(
                    Duration.ofHours(6),
                    () -> loadConfirmed || cancelled
            );

            if (cancelled || !signalReceived) {
                String reason = cancelled ? cancelReason : "Cross-dock load scan SLA expired (6h)";
                stage = "COMPENSATING";
                saga.compensate();
                stage = "CANCELLED";
                activities.markTerminalException(
                        request.parcelId(),
                        request.trackingNumber(),
                        "CANCELLED",
                        reason
                );
                return new CrossDockResult(
                        request.parcelId(),
                        request.trackingNumber(),
                        "CANCELLED",
                        null,
                        null,
                        null
                );
            }

            stage = "LOADED_ON_TRAILER";
            activities.markLoadedOnTrailer(
                    request.parcelId(),
                    request.trackingNumber(),
                    reservation.trailerId(),
                    reservation.trailerCode(),
                    reservation.outboundDockDoor(),
                    confirmedByOperator
            );

            return new CrossDockResult(
                    request.parcelId(),
                    request.trackingNumber(),
                    "LOADED_ON_TRAILER",
                    reservation.trailerId(),
                    reservation.trailerCode(),
                    reservation.outboundDockDoor()
            );
        } catch (Exception ex) {
            saga.compensate();
            throw ex;
        }
    }

    @Override
    public void confirmPhysicalLoad(String operatorId) {
        this.confirmedByOperator = (operatorId != null && !operatorId.isBlank()) ? operatorId : "DOCK-OP";
        this.loadConfirmed = true;
    }

    @Override
    public void cancelCrossDock(String reason) {
        this.cancelReason = (reason != null && !reason.isBlank()) ? reason : "Cancelled by hub operator";
        this.cancelled = true;
    }

    @Override
    public String currentStage() {
        return stage;
    }
}
