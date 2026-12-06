package com.haulbox.parcel.service;

import com.haulbox.common.event.ParcelEvent;
import com.haulbox.common.event.ShipmentUpdateEvent;
import com.haulbox.parcel.domain.ParcelEntity;
import com.haulbox.parcel.domain.ParcelStatus;
import com.haulbox.parcel.domain.ShipmentTimelineEntity;
import com.haulbox.parcel.repository.ParcelRepository;
import com.haulbox.parcel.repository.ShipmentTimelineRepository;
import com.haulbox.parcel.sse.ShipmentSseBroadcaster;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;

/**
 * Manages parcel persistence, timeline auditing, Kafka event publication, and SSE fan-out.
 */
@Service
public class ParcelStateService {

    private static final Logger log = LoggerFactory.getLogger(ParcelStateService.class);

    private final ParcelRepository parcelRepository;
    private final ShipmentTimelineRepository timelineRepository;
    private final ShipmentSseBroadcaster sseBroadcaster;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final String facilityCode;
    private final boolean kafkaEnabled;
    private final Counter parcelTransitionsCounter;

    public ParcelStateService(
            ParcelRepository parcelRepository,
            ShipmentTimelineRepository timelineRepository,
            ShipmentSseBroadcaster sseBroadcaster,
            KafkaTemplate<String, Object> kafkaTemplate,
            MeterRegistry meterRegistry,
            @Value("${haulbox.facility-code:HUB-ORD-01}") String facilityCode,
            @Value("${haulbox.kafka.enabled:true}") boolean kafkaEnabled
    ) {
        this.parcelRepository = parcelRepository;
        this.timelineRepository = timelineRepository;
        this.sseBroadcaster = sseBroadcaster;
        this.kafkaTemplate = kafkaTemplate;
        this.facilityCode = facilityCode;
        this.kafkaEnabled = kafkaEnabled;
        this.parcelTransitionsCounter = Counter.builder("haulbox.parcel.state.transitions")
                .description("Parcel cross-dock state transitions")
                .register(meterRegistry);
    }

    @Transactional
    public ParcelEntity createParcel(
            String trackingNumber,
            String customerName,
            String originHub,
            String destinationHub,
            double weightKg,
            String priority,
            String inboundDockDoor,
            String workflowId
    ) {
        ParcelEntity parcel = new ParcelEntity();
        parcel.setTrackingNumber(trackingNumber);
        parcel.setCustomerName(customerName);
        parcel.setOriginHub(originHub);
        parcel.setDestinationHub(destinationHub);
        parcel.setDestinationCity(DeliveryAnalyticsService.resolveHubCity(destinationHub));
        parcel.setWeightKg(weightKg);
        parcel.setPriority(priority != null && !priority.isBlank() ? priority : "STANDARD");
        parcel.setInboundDockDoor(inboundDockDoor != null && !inboundDockDoor.isBlank() ? inboundDockDoor : "IN-01");
        parcel.setStatus(ParcelStatus.RECEIVED);
        parcel.setWorkflowId(workflowId);

        ParcelEntity saved = parcelRepository.save(parcel);
        recordTimelineAndBroadcast(
                saved,
                "Parcel received at " + facilityCode + " (Dock " + saved.getInboundDockDoor() + ")"
        );
        return saved;
    }

    @Transactional
    public ParcelEntity transitionParcel(
            String parcelId,
            ParcelStatus newStatus,
            String outboundTrailerId,
            String outboundTrailerCode,
            String outboundDockDoor,
            Instant estimatedDeparture,
            String message
    ) {
        ParcelEntity parcel = parcelRepository.findById(parcelId)
                .orElseThrow(() -> new IllegalArgumentException("Parcel not found: " + parcelId));

        parcel.setStatus(newStatus);
        if (newStatus == ParcelStatus.DELIVERED && parcel.getDeliveredAt() == null) {
            parcel.setDeliveredAt(Instant.now());
        }
        if (outboundTrailerId != null) {
            parcel.setOutboundTrailerId(outboundTrailerId);
        }
        if (outboundTrailerCode != null) {
            parcel.setOutboundTrailerCode(outboundTrailerCode);
        }
        if (outboundDockDoor != null) {
            parcel.setOutboundDockDoor(outboundDockDoor);
        }
        if (estimatedDeparture != null) {
            parcel.setEstimatedDeparture(estimatedDeparture);
        }

        ParcelEntity saved = parcelRepository.save(parcel);
        parcelTransitionsCounter.increment();
        recordTimelineAndBroadcast(saved, message);
        return saved;
    }

    @Transactional
    public int dispatchParcelsForTrailer(String trailerId, String trailerCode) {
        List<ParcelEntity> loaded = parcelRepository.findByOutboundTrailerIdAndStatus(
                trailerId, ParcelStatus.LOADED_ON_TRAILER
        );
        for (ParcelEntity parcel : loaded) {
            parcel.setStatus(ParcelStatus.DISPATCHED);
            ParcelEntity saved = parcelRepository.save(parcel);
            recordTimelineAndBroadcast(
                    saved,
                    "Dispatched from " + facilityCode + " aboard trailer " + trailerCode
                            + " toward " + parcel.getDestinationHub()
            );
        }
        return loaded.size();
    }

    private void recordTimelineAndBroadcast(ParcelEntity parcel, String message) {
        String activeDock = parcel.getOutboundDockDoor() != null
                ? parcel.getOutboundDockDoor()
                : parcel.getInboundDockDoor();

        ShipmentTimelineEntity entry = new ShipmentTimelineEntity();
        entry.setTrackingNumber(parcel.getTrackingNumber());
        entry.setStatus(parcel.getStatus().name());
        entry.setFacility(facilityCode);
        entry.setDockDoor(activeDock);
        entry.setTrailerCode(parcel.getOutboundTrailerCode());
        entry.setMessage(message);
        timelineRepository.save(entry);

        ShipmentUpdateEvent updateEvent = ShipmentUpdateEvent.of(
                parcel.getTrackingNumber(),
                parcel.getStatus().name(),
                facilityCode,
                activeDock,
                parcel.getOutboundTrailerCode(),
                message,
                parcel.getEstimatedDeparture()
        );

        // Immediate real-time SSE fan-out
        sseBroadcaster.publish(updateEvent);

        // Publish Kafka domain & shipment events
        if (kafkaEnabled) {
            ParcelEvent parcelEvent = ParcelEvent.of(
                    "PARCEL_" + parcel.getStatus().name(),
                    parcel.getId(),
                    parcel.getTrackingNumber(),
                    parcel.getStatus().name(),
                    parcel.getOriginHub(),
                    parcel.getDestinationHub(),
                    parcel.getInboundDockDoor(),
                    parcel.getOutboundDockDoor(),
                    parcel.getOutboundTrailerCode(),
                    parcel.getWorkflowId()
            );
            kafkaTemplate.send(ParcelEvent.TOPIC, parcel.getId(), parcelEvent)
                    .whenComplete((r, err) -> {
                        if (err != null) {
                            log.warn("Kafka parcel event publish failed: {}", err.getMessage());
                        }
                    });
            kafkaTemplate.send(ShipmentUpdateEvent.TOPIC, parcel.getTrackingNumber(), updateEvent)
                    .whenComplete((r, err) -> {
                        if (err != null) {
                            log.warn("Kafka shipment update publish failed: {}", err.getMessage());
                        }
                    });
        }
    }
}
