package com.haulbox.fleet.grpc;

import com.haulbox.fleet.domain.TrailerEntity;
import com.haulbox.fleet.service.FleetDomainService;
import com.haulbox.proto.fleet.v1.DockTelemetryEvent;
import com.haulbox.proto.fleet.v1.DockTelemetryRequest;
import com.haulbox.proto.fleet.v1.FleetServiceGrpc;
import com.haulbox.proto.fleet.v1.GetTrailerStatusRequest;
import com.haulbox.proto.fleet.v1.ReleaseCapacityRequest;
import com.haulbox.proto.fleet.v1.ReleaseCapacityResponse;
import com.haulbox.proto.fleet.v1.ReserveCapacityRequest;
import com.haulbox.proto.fleet.v1.ReserveCapacityResponse;
import com.haulbox.proto.fleet.v1.TrailerStatusResponse;
import io.grpc.Status;
import io.grpc.stub.ServerCallStreamObserver;
import io.grpc.stub.StreamObserver;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.Optional;

@Service
public class FleetGrpcService extends FleetServiceGrpc.FleetServiceImplBase {

    private static final Logger log = LoggerFactory.getLogger(FleetGrpcService.class);

    private final FleetDomainService fleetDomainService;

    public FleetGrpcService(FleetDomainService fleetDomainService) {
        this.fleetDomainService = fleetDomainService;
    }

    @Override
    public void reserveOutboundCapacity(
            ReserveCapacityRequest request,
            StreamObserver<ReserveCapacityResponse> responseObserver
    ) {
        log.info("gRPC ReserveOutboundCapacity parcel={} dest={} weightKg={}",
                request.getTrackingNumber(), request.getDestinationHub(), request.getWeightKg());

        Optional<TrailerEntity> reserved = fleetDomainService.reserveOutboundCapacity(
                request.getDestinationHub(),
                request.getWeightKg()
        );

        ReserveCapacityResponse.Builder response = ReserveCapacityResponse.newBuilder();
        if (reserved.isPresent()) {
            TrailerEntity trailer = reserved.get();
            response.setReserved(true)
                    .setTrailerId(trailer.getId())
                    .setTrailerCode(trailer.getTrailerCode())
                    .setOutboundDockDoor(trailer.getDockDoor() != null ? trailer.getDockDoor() : "YARD")
                    .setEstimatedDepartureIso(
                            trailer.getEstimatedDeparture() != null ? trailer.getEstimatedDeparture().toString() : ""
                    )
                    .setMessage("Reserved capacity on outbound trailer " + trailer.getTrailerCode());
        } else {
            response.setReserved(false)
                    .setMessage("No active outbound trailer with available capacity for destination " + request.getDestinationHub());
        }

        responseObserver.onNext(response.build());
        responseObserver.onCompleted();
    }

    @Override
    public void releaseOutboundCapacity(
            ReleaseCapacityRequest request,
            StreamObserver<ReleaseCapacityResponse> responseObserver
    ) {
        boolean released = fleetDomainService.releaseOutboundCapacity(request.getTrailerId(), request.getWeightKg());
        responseObserver.onNext(ReleaseCapacityResponse.newBuilder()
                .setReleased(released)
                .setMessage(released ? "Capacity released" : "Trailer not found")
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void getTrailerStatus(
            GetTrailerStatusRequest request,
            StreamObserver<TrailerStatusResponse> responseObserver
    ) {
        Optional<TrailerEntity> maybeTrailer = fleetDomainService.findTrailer(request.getTrailerId());
        if (maybeTrailer.isEmpty()) {
            responseObserver.onError(Status.NOT_FOUND
                    .withDescription("Trailer not found: " + request.getTrailerId())
                    .asRuntimeException());
            return;
        }

        TrailerEntity t = maybeTrailer.get();
        responseObserver.onNext(TrailerStatusResponse.newBuilder()
                .setTrailerId(t.getId())
                .setTrailerCode(t.getTrailerCode())
                .setDirection(t.getDirection().name())
                .setStatus(t.getStatus().name())
                .setDockDoor(t.getDockDoor() != null ? t.getDockDoor() : "")
                .setDestinationHub(t.getDestinationHub())
                .setParcelCount(t.getParcelCount())
                .setMaxParcelCapacity(t.getMaxParcelCapacity())
                .setCurrentWeightKg(t.getCurrentWeightKg())
                .setMaxWeightKg(t.getMaxWeightKg())
                .build());
        responseObserver.onCompleted();
    }

    @Override
    public void streamDockTelemetry(
            DockTelemetryRequest request,
            StreamObserver<DockTelemetryEvent> responseObserver
    ) {
        ServerCallStreamObserver<DockTelemetryEvent> serverObserver =
                (ServerCallStreamObserver<DockTelemetryEvent>) responseObserver;

        Runnable unregister = fleetDomainService.registerTelemetryListener(event -> {
            if (!serverObserver.isCancelled()) {
                serverObserver.onNext(DockTelemetryEvent.newBuilder()
                        .setEventId(event.eventId())
                        .setTrailerId(event.trailerId())
                        .setTrailerCode(event.trailerCode())
                        .setDockDoor(event.dockDoor() != null ? event.dockDoor() : "")
                        .setStatus(event.status())
                        .setTimestampEpochMs(event.occurredAt().toEpochMilli())
                        .build());
            }
        });

        serverObserver.setOnCancelHandler(unregister);
    }
}
