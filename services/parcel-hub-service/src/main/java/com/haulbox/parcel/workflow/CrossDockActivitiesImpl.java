package com.haulbox.parcel.workflow;

import com.haulbox.parcel.domain.ParcelStatus;
import com.haulbox.parcel.grpc.FleetGrpcClient;
import com.haulbox.parcel.service.ParcelStateService;
import com.haulbox.proto.fleet.v1.ReserveCapacityResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.Instant;

@Component
public class CrossDockActivitiesImpl implements CrossDockActivities {

    private static final Logger log = LoggerFactory.getLogger(CrossDockActivitiesImpl.class);

    private final ParcelStateService parcelStateService;
    private final FleetGrpcClient fleetGrpcClient;

    public CrossDockActivitiesImpl(ParcelStateService parcelStateService, FleetGrpcClient fleetGrpcClient) {
        this.parcelStateService = parcelStateService;
        this.fleetGrpcClient = fleetGrpcClient;
    }

    @Override
    public void recordIntakeAndSort(String parcelId, String trackingNumber, String inboundDockDoor, String destinationHub) {
        log.info("Activity recordIntakeAndSort parcel={} tracking={} dest={}", parcelId, trackingNumber, destinationHub);
        parcelStateService.transitionParcel(
                parcelId,
                ParcelStatus.SORTING,
                null,
                null,
                null,
                null,
                "Sorted on cross-dock conveyor from " + inboundDockDoor + " toward destination " + destinationHub
        );
    }

    @Override
    public ReservationOutcome reserveOutboundTrailer(
            String parcelId,
            String trackingNumber,
            String destinationHub,
            double weightKg
    ) {
        log.info("Activity reserveOutboundTrailer calling fleet-service gRPC for tracking={} dest={}",
                trackingNumber, destinationHub);

        ReserveCapacityResponse response = fleetGrpcClient.reserveOutboundCapacity(
                parcelId,
                trackingNumber,
                destinationHub,
                weightKg
        );

        if (response.getReserved()) {
            Instant eta = response.getEstimatedDepartureIso().isBlank()
                    ? null
                    : Instant.parse(response.getEstimatedDepartureIso());
            parcelStateService.transitionParcel(
                    parcelId,
                    ParcelStatus.CROSS_DOCK_ASSIGNED,
                    response.getTrailerId(),
                    response.getTrailerCode(),
                    response.getOutboundDockDoor(),
                    eta,
                    "Cross-dock route reserved on outbound trailer " + response.getTrailerCode()
                            + " at Dock " + response.getOutboundDockDoor()
            );
        }

        return new ReservationOutcome(
                response.getReserved(),
                response.getTrailerId(),
                response.getTrailerCode(),
                response.getOutboundDockDoor(),
                response.getEstimatedDepartureIso(),
                response.getMessage()
        );
    }

    @Override
    public void releaseOutboundTrailer(String parcelId, String trailerId, double weightKg) {
        log.info("Saga compensation: releasing outbound trailer {} capacity for parcel {}", trailerId, parcelId);
        fleetGrpcClient.releaseOutboundCapacity(parcelId, trailerId, weightKg);
    }

    @Override
    public void markLoadedOnTrailer(
            String parcelId,
            String trackingNumber,
            String trailerId,
            String trailerCode,
            String outboundDockDoor,
            String operatorId
    ) {
        parcelStateService.transitionParcel(
                parcelId,
                ParcelStatus.LOADED_ON_TRAILER,
                trailerId,
                trailerCode,
                outboundDockDoor,
                null,
                "Physically scanned & loaded onto outbound trailer " + trailerCode
                        + " at Dock " + outboundDockDoor + " by " + operatorId
        );
    }

    @Override
    public void markTerminalException(String parcelId, String trackingNumber, String status, String reason) {
        ParcelStatus parsed = ParcelStatus.valueOf(status);
        parcelStateService.transitionParcel(parcelId, parsed, null, null, null, null, reason);
    }
}
