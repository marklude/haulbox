package com.haulbox.parcel.workflow;

import io.temporal.workflow.QueryMethod;
import io.temporal.workflow.SignalMethod;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

/**
 * Durable Temporal workflow orchestrating parcel cross-docking from inbound intake
 * to outbound trailer capacity reservation (via mTLS gRPC) and physical load confirmation.
 */
@WorkflowInterface
public interface CrossDockWorkflow {

    @WorkflowMethod
    CrossDockResult execute(CrossDockRequest request);

    @SignalMethod
    void confirmPhysicalLoad(String operatorId);

    @SignalMethod
    void cancelCrossDock(String reason);

    @QueryMethod
    String currentStage();

    record CrossDockRequest(
            String parcelId,
            String trackingNumber,
            String originHub,
            String destinationHub,
            String inboundDockDoor,
            double weightKg
    ) {}

    record CrossDockResult(
            String parcelId,
            String trackingNumber,
            String finalStatus,
            String outboundTrailerId,
            String outboundTrailerCode,
            String outboundDockDoor
    ) {}
}
