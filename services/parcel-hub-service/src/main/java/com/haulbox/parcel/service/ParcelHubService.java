package com.haulbox.parcel.service;

import com.haulbox.parcel.domain.ParcelEntity;
import com.haulbox.parcel.domain.ParcelStatus;
import com.haulbox.parcel.domain.ShipmentTimelineEntity;
import com.haulbox.parcel.repository.ParcelRepository;
import com.haulbox.parcel.repository.ShipmentTimelineRepository;
import com.haulbox.parcel.workflow.CrossDockWorkflow;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
public class ParcelHubService {

    private static final Logger log = LoggerFactory.getLogger(ParcelHubService.class);

    private final ParcelRepository parcelRepository;
    private final ShipmentTimelineRepository timelineRepository;
    private final ParcelStateService parcelStateService;
    private final String taskQueue;
    private final WorkflowClient workflowClient;

    public ParcelHubService(
            ParcelRepository parcelRepository,
            ShipmentTimelineRepository timelineRepository,
            ParcelStateService parcelStateService,
            @Value("${haulbox.temporal.task-queue:HAULBOX_CROSSDOCK_QUEUE}") String taskQueue,
            @Autowired(required = false) WorkflowClient workflowClient
    ) {
        this.parcelRepository = parcelRepository;
        this.timelineRepository = timelineRepository;
        this.parcelStateService = parcelStateService;
        this.taskQueue = taskQueue;
        this.workflowClient = workflowClient;
    }

    public List<ParcelEntity> listParcels() {
        return parcelRepository.findAllByOrderByUpdatedAtDesc();
    }

    public Optional<ParcelEntity> findByTrackingNumber(String trackingNumber) {
        return parcelRepository.findByTrackingNumber(trackingNumber);
    }

    public List<ShipmentTimelineEntity> getTimeline(String trackingNumber) {
        return timelineRepository.findByTrackingNumberOrderByOccurredAtDesc(trackingNumber);
    }

    public ParcelEntity intakeParcel(
            String trackingNumber,
            String customerName,
            String originHub,
            String destinationHub,
            double weightKg,
            String priority,
            String inboundDockDoor
    ) {
        String normalizedTracking = (trackingNumber == null || trackingNumber.isBlank())
                ? "HBX-2026-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase()
                : trackingNumber.trim().toUpperCase();

        String workflowId = "crossdock-" + normalizedTracking;
        ParcelEntity parcel = parcelStateService.createParcel(
                normalizedTracking,
                customerName,
                originHub,
                destinationHub,
                weightKg,
                priority,
                inboundDockDoor,
                workflowId
        );

        if (workflowClient != null) {
            CrossDockWorkflow workflow = workflowClient.newWorkflowStub(
                    CrossDockWorkflow.class,
                    WorkflowOptions.newBuilder()
                            .setWorkflowId(workflowId)
                            .setTaskQueue(taskQueue)
                            .build()
            );
            WorkflowClient.start(workflow::execute, new CrossDockWorkflow.CrossDockRequest(
                    parcel.getId(),
                    parcel.getTrackingNumber(),
                    parcel.getOriginHub(),
                    parcel.getDestinationHub(),
                    parcel.getInboundDockDoor(),
                    parcel.getWeightKg()
            ));
            log.info("Started Temporal CrossDockWorkflow id={} for tracking={}", workflowId, normalizedTracking);
        }

        return parcel;
    }

    public ParcelEntity confirmLoad(String parcelId, String operatorId) {
        ParcelEntity parcel = parcelRepository.findById(parcelId)
                .orElseThrow(() -> new IllegalArgumentException("Parcel not found: " + parcelId));

        if (workflowClient != null && parcel.getWorkflowId() != null) {
            try {
                CrossDockWorkflow stub = workflowClient.newWorkflowStub(CrossDockWorkflow.class, parcel.getWorkflowId());
                stub.confirmPhysicalLoad(operatorId);
                log.info("Signalled confirmPhysicalLoad on workflow {}", parcel.getWorkflowId());
                return parcelRepository.findById(parcelId).orElse(parcel);
            } catch (Exception ex) {
                log.warn("Workflow signal failed for {} (falling back to direct transition): {}",
                        parcel.getWorkflowId(), ex.getMessage());
            }
        }

        return parcelStateService.transitionParcel(
                parcel.getId(),
                ParcelStatus.LOADED_ON_TRAILER,
                parcel.getOutboundTrailerId(),
                parcel.getOutboundTrailerCode(),
                parcel.getOutboundDockDoor(),
                parcel.getEstimatedDeparture(),
                "Physically scanned & loaded onto outbound trailer "
                        + (parcel.getOutboundTrailerCode() != null ? parcel.getOutboundTrailerCode() : "TBD")
                        + " by " + (operatorId != null ? operatorId : "DOCK-OP")
        );
    }

    public ParcelEntity cancelCrossDock(String parcelId, String reason) {
        ParcelEntity parcel = parcelRepository.findById(parcelId)
                .orElseThrow(() -> new IllegalArgumentException("Parcel not found: " + parcelId));

        if (workflowClient != null && parcel.getWorkflowId() != null) {
            try {
                CrossDockWorkflow stub = workflowClient.newWorkflowStub(CrossDockWorkflow.class, parcel.getWorkflowId());
                stub.cancelCrossDock(reason);
                log.info("Signalled cancelCrossDock on workflow {}", parcel.getWorkflowId());
                return parcelRepository.findById(parcelId).orElse(parcel);
            } catch (Exception ex) {
                log.warn("Workflow cancel signal failed for {}: {}", parcel.getWorkflowId(), ex.getMessage());
            }
        }

        return parcelStateService.transitionParcel(
                parcel.getId(),
                ParcelStatus.CANCELLED,
                null,
                null,
                null,
                null,
                reason != null ? reason : "Cancelled by operator"
        );
    }
}
