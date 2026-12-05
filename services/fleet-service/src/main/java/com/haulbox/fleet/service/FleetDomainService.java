package com.haulbox.fleet.service;

import com.haulbox.common.event.TrailerEvent;
import com.haulbox.fleet.domain.DockDoorEntity;
import com.haulbox.fleet.domain.TrailerDirection;
import com.haulbox.fleet.domain.TrailerEntity;
import com.haulbox.fleet.domain.TrailerStatus;
import com.haulbox.fleet.repository.DockDoorRepository;
import com.haulbox.fleet.repository.TrailerRepository;
import com.haulbox.fleet.websocket.YardWebSocketHandler;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

@Service
public class FleetDomainService {

    private static final Logger log = LoggerFactory.getLogger(FleetDomainService.class);

    private final TrailerRepository trailerRepository;
    private final DockDoorRepository dockDoorRepository;
    private final KafkaTemplate<String, Object> kafkaTemplate;
    private final YardWebSocketHandler yardWebSocketHandler;
    private final boolean kafkaEnabled;
    private final Counter capacityReservedCounter;
    private final Counter trailerCheckInCounter;
    private final List<Consumer<TrailerEvent>> telemetryListeners = new CopyOnWriteArrayList<>();

    public FleetDomainService(
            TrailerRepository trailerRepository,
            DockDoorRepository dockDoorRepository,
            KafkaTemplate<String, Object> kafkaTemplate,
            YardWebSocketHandler yardWebSocketHandler,
            MeterRegistry meterRegistry,
            @Value("${haulbox.kafka.enabled:true}") boolean kafkaEnabled
    ) {
        this.trailerRepository = trailerRepository;
        this.dockDoorRepository = dockDoorRepository;
        this.kafkaTemplate = kafkaTemplate;
        this.yardWebSocketHandler = yardWebSocketHandler;
        this.kafkaEnabled = kafkaEnabled;
        this.capacityReservedCounter = Counter.builder("haulbox.fleet.capacity.reserved")
                .description("Outbound trailer parcel capacity reservations")
                .register(meterRegistry);
        this.trailerCheckInCounter = Counter.builder("haulbox.fleet.trailers.checked_in")
                .description("Trailers checked into the hub")
                .register(meterRegistry);
    }

    public List<TrailerEntity> listTrailers(TrailerDirection direction) {
        return listTrailers(direction, null);
    }

    public List<TrailerEntity> listTrailers(TrailerDirection direction, String warehouseId) {
        if (warehouseId != null && !warehouseId.isBlank()) {
            List<TrailerEntity> byWarehouse = trailerRepository.findByWarehouseIdOrderByUpdatedAtDesc(warehouseId);
            if (direction != null) {
                return byWarehouse.stream().filter(t -> t.getDirection() == direction).toList();
            }
            return byWarehouse;
        }
        if (direction != null) {
            return trailerRepository.findByDirectionOrderByUpdatedAtDesc(direction);
        }
        return trailerRepository.findAllByOrderByUpdatedAtDesc();
    }

    public Optional<TrailerEntity> findTrailer(String trailerId) {
        return trailerRepository.findById(trailerId);
    }

    public List<DockDoorEntity> listDockDoors() {
        return listDockDoors(null);
    }

    public List<DockDoorEntity> listDockDoors(String warehouseId) {
        if (warehouseId != null && !warehouseId.isBlank()) {
            return dockDoorRepository.findByWarehouseIdOrderByDoorCodeAsc(warehouseId);
        }
        return dockDoorRepository.findAllByOrderByDoorCodeAsc();
    }

    @Transactional
    public TrailerEntity checkInTrailer(
            String trailerCode,
            String carrier,
            TrailerDirection direction,
            String originHub,
            String destinationHub,
            String requestedDockDoor,
            int maxParcelCapacity,
            double maxWeightKg
    ) {
        return checkInTrailer(
                trailerCode, carrier, direction, originHub, destinationHub,
                requestedDockDoor, null, maxParcelCapacity, maxWeightKg
        );
    }

    @Transactional
    public TrailerEntity checkInTrailer(
            String trailerCode,
            String carrier,
            TrailerDirection direction,
            String originHub,
            String destinationHub,
            String requestedDockDoor,
            String warehouseId,
            int maxParcelCapacity,
            double maxWeightKg
    ) {
        TrailerEntity trailer = new TrailerEntity();
        trailer.setTrailerCode(trailerCode);
        trailer.setCarrier(carrier);
        trailer.setDirection(direction);
        trailer.setOriginHub(originHub);
        trailer.setDestinationHub(destinationHub);
        trailer.setWarehouseId(warehouseId);
        trailer.setMaxParcelCapacity(maxParcelCapacity > 0 ? maxParcelCapacity : 500);
        trailer.setMaxWeightKg(maxWeightKg > 0 ? maxWeightKg : 18000.0);
        trailer.setScheduledArrival(Instant.now());
        trailer.setEstimatedDeparture(Instant.now().plus(4, ChronoUnit.HOURS));

        DockDoorEntity assignedDoor = assignDoorIfAvailable(direction, requestedDockDoor, warehouseId, null);
        if (assignedDoor != null) {
            trailer.setDockDoor(assignedDoor.getDoorCode());
            if (trailer.getWarehouseId() == null) {
                trailer.setWarehouseId(assignedDoor.getWarehouseId());
            }
            trailer.setStatus(TrailerStatus.DOCKED);
        } else {
            trailer.setStatus(TrailerStatus.ARRIVED);
        }

        TrailerEntity saved = trailerRepository.save(trailer);
        if (assignedDoor != null) {
            assignedDoor.setOccupied(true);
            assignedDoor.setCurrentTrailerId(saved.getId());
            dockDoorRepository.save(assignedDoor);
        }

        trailerCheckInCounter.increment();
        publishTrailerEvent("TRAILER_CHECKED_IN", saved);
        return saved;
    }

    public TrailerEntity updateTrailerStatus(String trailerId, TrailerStatus newStatus, String dockDoorCode) {
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                return updateTrailerStatusOnce(trailerId, newStatus, dockDoorCode);
            } catch (ObjectOptimisticLockingFailureException ex) {
                log.warn("Optimistic lock retry updating trailer {} status to {} (attempt {})",
                        trailerId, newStatus, attempt);
                if (attempt == 3) {
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Failed to update trailer status after retries: " + trailerId);
    }

    @Transactional
    protected TrailerEntity updateTrailerStatusOnce(String trailerId, TrailerStatus newStatus, String dockDoorCode) {
        TrailerEntity trailer = trailerRepository.findById(trailerId)
                .orElseThrow(() -> new IllegalArgumentException("Trailer not found: " + trailerId));

        if (dockDoorCode != null && !dockDoorCode.isBlank() && !dockDoorCode.equals(trailer.getDockDoor())) {
            releaseDoorIfHeld(trailer.getDockDoor(), trailer.getId());
            DockDoorEntity door = dockDoorRepository.findByDoorCode(dockDoorCode)
                    .orElseThrow(() -> new IllegalArgumentException("Dock door not found: " + dockDoorCode));
            if (door.isOccupied() && !trailer.getId().equals(door.getCurrentTrailerId())) {
                throw new IllegalStateException("Dock door " + dockDoorCode + " is already occupied");
            }
            door.setOccupied(true);
            door.setCurrentTrailerId(trailer.getId());
            dockDoorRepository.save(door);
            trailer.setDockDoor(door.getDoorCode());
        }

        trailer.setStatus(newStatus);
        if (newStatus == TrailerStatus.EMPTY) {
            trailer.setParcelCount(0);
            trailer.setCurrentWeightKg(0.0);
        } else if (newStatus == TrailerStatus.DEPARTED) {
            releaseDoorIfHeld(trailer.getDockDoor(), trailer.getId());
            trailer.setDockDoor(null);
        }

        TrailerEntity saved = trailerRepository.save(trailer);
        publishTrailerEvent("TRAILER_" + newStatus.name(), saved);
        return saved;
    }

    /**
     * Reserves outbound trailer capacity with optimistic locking retry for high-concurrency cross-docking.
     */
    public Optional<TrailerEntity> reserveOutboundCapacity(String destinationHub, double weightKg) {
        for (int attempt = 1; attempt <= 3; attempt++) {
            try {
                return reserveOutboundCapacityOnce(destinationHub, weightKg);
            } catch (ObjectOptimisticLockingFailureException ex) {
                log.warn("Optimistic lock contention reserving capacity for {} (attempt {})", destinationHub, attempt);
            }
        }
        return Optional.empty();
    }

    @Transactional
    protected Optional<TrailerEntity> reserveOutboundCapacityOnce(String destinationHub, double weightKg) {
        List<TrailerEntity> candidates = trailerRepository
                .findByDirectionAndStatusInAndDestinationHubOrderByEstimatedDepartureAsc(
                        TrailerDirection.OUTBOUND,
                        List.of(TrailerStatus.DOCKED, TrailerStatus.LOADING, TrailerStatus.EMPTY),
                        destinationHub
                );

        for (TrailerEntity trailer : candidates) {
            if (trailer.canAcceptParcel(weightKg)) {
                trailer.reserveParcel(weightKg);
                TrailerEntity saved = trailerRepository.save(trailer);
                capacityReservedCounter.increment();
                publishTrailerEvent("TRAILER_CAPACITY_RESERVED", saved);
                return Optional.of(saved);
            }
        }
        return Optional.empty();
    }

    @Transactional
    public boolean releaseOutboundCapacity(String trailerId, double weightKg) {
        Optional<TrailerEntity> maybeTrailer = trailerRepository.findById(trailerId);
        if (maybeTrailer.isEmpty()) {
            return false;
        }
        TrailerEntity trailer = maybeTrailer.get();
        trailer.releaseParcel(weightKg);
        TrailerEntity saved = trailerRepository.save(trailer);
        publishTrailerEvent("TRAILER_CAPACITY_RELEASED", saved);
        return true;
    }

    public Runnable registerTelemetryListener(Consumer<TrailerEvent> listener) {
        telemetryListeners.add(listener);
        return () -> telemetryListeners.remove(listener);
    }

    private DockDoorEntity assignDoorIfAvailable(
            TrailerDirection direction,
            String requestedDoor,
            String warehouseId,
            String trailerId
    ) {
        if (requestedDoor != null && !requestedDoor.isBlank()) {
            return dockDoorRepository.findByDoorCode(requestedDoor)
                    .filter(door -> !door.isOccupied() || (trailerId != null && trailerId.equals(door.getCurrentTrailerId())))
                    .orElse(null);
        }
        if (warehouseId != null && !warehouseId.isBlank()) {
            return dockDoorRepository
                    .findFirstByWarehouseIdAndDoorTypeAndOccupiedFalseOrderByDoorCodeAsc(warehouseId, direction.name())
                    .orElse(null);
        }
        return dockDoorRepository
                .findFirstByDoorTypeAndOccupiedFalseOrderByDoorCodeAsc(direction.name())
                .orElse(null);
    }

    private void releaseDoorIfHeld(String doorCode, String trailerId) {
        if (doorCode == null || doorCode.isBlank()) {
            return;
        }
        dockDoorRepository.findByDoorCode(doorCode).ifPresent(door -> {
            if (trailerId.equals(door.getCurrentTrailerId())) {
                door.setOccupied(false);
                door.setCurrentTrailerId(null);
                dockDoorRepository.save(door);
            }
        });
    }

    public void publishTrailerEvent(String eventType, TrailerEntity trailer) {
        TrailerEvent event = TrailerEvent.of(
                eventType,
                trailer.getId(),
                trailer.getTrailerCode(),
                trailer.getCarrier(),
                trailer.getDirection().name(),
                trailer.getStatus().name(),
                trailer.getDockDoor(),
                trailer.getDestinationHub(),
                trailer.getParcelCount(),
                trailer.getMaxParcelCapacity(),
                trailer.getCurrentWeightKg(),
                trailer.getMaxWeightKg()
        );

        yardWebSocketHandler.broadcast(event);
        for (Consumer<TrailerEvent> listener : telemetryListeners) {
            try {
                listener.accept(event);
            } catch (Exception ex) {
                log.debug("Telemetry listener failed: {}", ex.getMessage());
            }
        }

        if (kafkaEnabled) {
            kafkaTemplate.send(TrailerEvent.TOPIC, trailer.getId(), event)
                    .whenComplete((res, err) -> {
                        if (err != null) {
                            log.warn("Kafka publish failed for trailer {}: {}", trailer.getTrailerCode(), err.getMessage());
                        }
                    });
        }
    }
}
