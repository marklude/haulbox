package com.haulbox.fleet.api;

import com.haulbox.fleet.domain.DistributionCenterEntity;
import com.haulbox.fleet.domain.DockDoorEntity;
import com.haulbox.fleet.domain.TrailerDirection;
import com.haulbox.fleet.domain.TrailerEntity;
import com.haulbox.fleet.domain.TrailerStatus;
import com.haulbox.fleet.domain.WarehouseEntity;
import com.haulbox.fleet.service.FleetDomainService;
import com.haulbox.fleet.service.FleetSearchService;
import com.haulbox.fleet.service.HandlerAnalyticsService;
import com.haulbox.fleet.service.ManifestService;
import com.haulbox.fleet.websocket.YardWebSocketHandler;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@CrossOrigin(originPatterns = "*")
public class FleetController {

    private final FleetDomainService fleetDomainService;
    private final ManifestService manifestService;
    private final HandlerAnalyticsService handlerAnalyticsService;
    private final FleetSearchService fleetSearchService;
    private final YardWebSocketHandler yardWebSocketHandler;

    public FleetController(
            FleetDomainService fleetDomainService,
            ManifestService manifestService,
            HandlerAnalyticsService handlerAnalyticsService,
            FleetSearchService fleetSearchService,
            YardWebSocketHandler yardWebSocketHandler
    ) {
        this.fleetDomainService = fleetDomainService;
        this.manifestService = manifestService;
        this.handlerAnalyticsService = handlerAnalyticsService;
        this.fleetSearchService = fleetSearchService;
        this.yardWebSocketHandler = yardWebSocketHandler;
    }

    // --- Distribution Centers & Warehouses ---

    @GetMapping("/centers")
    public List<DistributionCenterEntity> listCenters() {
        return manifestService.listCenters();
    }

    @GetMapping("/warehouses")
    public List<ManifestService.WarehouseView> listWarehouses(@RequestParam(required = false) String centerId) {
        return manifestService.listWarehouses(centerId);
    }

    @PostMapping("/warehouses")
    public ResponseEntity<WarehouseEntity> createWarehouse(@Valid @RequestBody CreateWarehouseRequest request) {
        WarehouseEntity created = manifestService.createWarehouse(
                request.warehouseCode(),
                request.name(),
                request.centerId(),
                request.city(),
                request.maxDockDoors() != null ? request.maxDockDoors() : 10
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    // --- Trailers & Dock Doors ---

    @GetMapping("/trailers")
    public List<TrailerEntity> listTrailers(
            @RequestParam(required = false) TrailerDirection direction,
            @RequestParam(required = false) String warehouseId
    ) {
        return fleetDomainService.listTrailers(direction, warehouseId);
    }

    @GetMapping("/trailers/{id}")
    public ResponseEntity<TrailerEntity> getTrailer(@PathVariable String id) {
        return fleetDomainService.findTrailer(id)
                .map(ResponseEntity::ok)
                .orElse(ResponseEntity.notFound().build());
    }

    @PostMapping("/trailers")
    public ResponseEntity<TrailerEntity> checkInTrailer(@Valid @RequestBody CheckInTrailerRequest request) {
        TrailerEntity created = fleetDomainService.checkInTrailer(
                request.trailerCode(),
                request.carrier(),
                request.direction(),
                request.originHub(),
                request.destinationHub(),
                request.dockDoor(),
                request.warehouseId(),
                request.maxParcelCapacity() != null ? request.maxParcelCapacity() : 500,
                request.maxWeightKg() != null ? request.maxWeightKg() : 18000.0
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PatchMapping("/trailers/{id}/status")
    public TrailerEntity updateStatus(
            @PathVariable String id,
            @Valid @RequestBody UpdateTrailerStatusRequest request
    ) {
        return fleetDomainService.updateTrailerStatus(id, request.status(), request.dockDoor());
    }

    @GetMapping("/docks")
    public List<DockDoorEntity> listDocks(@RequestParam(required = false) String warehouseId) {
        return fleetDomainService.listDockDoors(warehouseId);
    }

    // --- Trailer Manifest & Freight Loading / Unloading ---

    @GetMapping("/trailers/{id}/manifest")
    public ManifestService.ManifestDetails getTrailerManifest(@PathVariable String id) {
        return manifestService.getOrCreateManifest(id);
    }

    @PostMapping("/trailers/{id}/manifest/freights")
    public ResponseEntity<ManifestService.ManifestDetails> addFreight(
            @PathVariable String id,
            @Valid @RequestBody AddFreightRequest request
    ) {
        ManifestService.ManifestDetails updated = manifestService.addFreightItem(
                id,
                request.freightCode(),
                request.sku(),
                request.description(),
                request.freightType(),
                request.quantity() != null ? request.quantity() : 1,
                request.weightKg(),
                request.destinationHub(),
                request.skidCount() != null ? request.skidCount() : 1
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(updated);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/skids")
    public ResponseEntity<ManifestService.ManifestDetails> addSkid(
            @PathVariable String id,
            @PathVariable String freightId,
            @Valid @RequestBody AddSkidRequest request
    ) {
        ManifestService.ManifestDetails updated = manifestService.addSkidToFreight(
                id,
                freightId,
                request.weightKg(),
                request.dimensionsCm(),
                request.stackable() == null || request.stackable()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(updated);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/skids/{skidId}/unload")
    public ManifestService.ManifestDetails unloadSkid(
            @PathVariable String id,
            @PathVariable String freightId,
            @PathVariable String skidId,
            @RequestBody(required = false) OperatorRequest request
    ) {
        String operatorId = request != null ? request.operatorId() : "DOCK-OP-01";
        return manifestService.unloadSkid(id, freightId, skidId, operatorId);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/skids/{skidId}/load")
    public ManifestService.ManifestDetails loadSkid(
            @PathVariable String id,
            @PathVariable String freightId,
            @PathVariable String skidId,
            @RequestBody(required = false) OperatorRequest request
    ) {
        String operatorId = request != null ? request.operatorId() : "DOCK-OP-01";
        return manifestService.loadSkid(id, freightId, skidId, operatorId);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/unload")
    public ManifestService.ManifestDetails unloadFreight(
            @PathVariable String id,
            @PathVariable String freightId,
            @RequestBody(required = false) OperatorRequest request
    ) {
        String operatorId = request != null ? request.operatorId() : "DOCK-OP-01";
        return manifestService.unloadFreight(id, freightId, operatorId);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/load")
    public ManifestService.ManifestDetails loadFreight(
            @PathVariable String id,
            @PathVariable String freightId,
            @RequestBody(required = false) OperatorRequest request
    ) {
        String operatorId = request != null ? request.operatorId() : "DOCK-OP-01";
        return manifestService.loadFreight(id, freightId, operatorId);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/damage")
    public ManifestService.ManifestDetails reportFreightDamaged(
            @PathVariable String id,
            @PathVariable String freightId,
            @RequestBody(required = false) DamageReportRequest request
    ) {
        String reason = request != null ? request.reason() : "Damaged during transit/handling";
        String operatorId = request != null ? request.operatorId() : "DOCK-OP-01";
        return manifestService.reportFreightDamaged(id, freightId, reason, operatorId);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/skids/{skidId}/damage")
    public ManifestService.ManifestDetails reportSkidDamaged(
            @PathVariable String id,
            @PathVariable String freightId,
            @PathVariable String skidId,
            @RequestBody(required = false) DamageReportRequest request
    ) {
        String reason = request != null ? request.reason() : "Skid damaged during transit/handling";
        String operatorId = request != null ? request.operatorId() : "DOCK-OP-01";
        return manifestService.reportSkidDamaged(id, freightId, skidId, reason, operatorId);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/remediate")
    public ManifestService.ManifestDetails remediateFreight(
            @PathVariable String id,
            @PathVariable String freightId,
            @RequestBody(required = false) RemediateRequest request
    ) {
        String action = request != null ? request.action() : "REWRAPPED";
        String bayLocation = request != null ? request.bayLocation() : null;
        String handlerId = request != null ? request.handlerId() : "PKG-HANDLER-01";
        return manifestService.remediateFreight(id, freightId, action, bayLocation, handlerId);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/skids/{skidId}/remediate")
    public ManifestService.ManifestDetails remediateSkid(
            @PathVariable String id,
            @PathVariable String freightId,
            @PathVariable String skidId,
            @RequestBody(required = false) RemediateRequest request
    ) {
        String action = request != null ? request.action() : "REWRAPPED";
        String bayLocation = request != null ? request.bayLocation() : null;
        String handlerId = request != null ? request.handlerId() : "PKG-HANDLER-01";
        return manifestService.remediateSkid(id, freightId, skidId, action, bayLocation, handlerId);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/bay")
    public ManifestService.ManifestDetails bayFreight(
            @PathVariable String id,
            @PathVariable String freightId,
            @RequestBody(required = false) BayRequest request
    ) {
        String bayLocation = request != null ? request.bayLocation() : "BAY-A1";
        String handlerId = request != null ? request.handlerId() : "PKG-HANDLER-01";
        return manifestService.bayFreight(id, freightId, bayLocation, handlerId);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/skids/{skidId}/bay")
    public ManifestService.ManifestDetails baySkid(
            @PathVariable String id,
            @PathVariable String freightId,
            @PathVariable String skidId,
            @RequestBody(required = false) BayRequest request
    ) {
        String bayLocation = request != null ? request.bayLocation() : "BAY-A1";
        String handlerId = request != null ? request.handlerId() : "PKG-HANDLER-01";
        return manifestService.baySkid(id, freightId, skidId, bayLocation, handlerId);
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/osd")
    public ManifestService.ManifestDetails recordSkidVariance(
            @PathVariable String id,
            @PathVariable String freightId,
            @Valid @RequestBody OsdCountRequest request
    ) {
        String handlerId = request.handlerId() != null ? request.handlerId() : "PKG-HANDLER-01";
        return manifestService.recordSkidVariance(
                id,
                freightId,
                request.actualSkidCount(),
                request.notes(),
                handlerId
        );
    }

    @PostMapping("/trailers/{id}/manifest/freights/{freightId}/return")
    public ManifestService.ManifestDetails returnFreight(
            @PathVariable String id,
            @PathVariable String freightId,
            @RequestBody(required = false) DamageReportRequest request
    ) {
        String reason = request != null ? request.reason() : "Returned to shipper";
        String handlerId = request != null ? request.operatorId() : "PKG-HANDLER-01";
        return manifestService.markFreightReturned(id, freightId, reason, handlerId);
    }

    @GetMapping("/search")
    public FleetSearchService.FleetSearchResult search(
            @RequestParam(name = "q", required = false, defaultValue = "") String q,
            @RequestParam(name = "status", required = false) String status
    ) {
        return fleetSearchService.search(q, status);
    }

    @GetMapping("/analytics/handler-productivity")
    public List<HandlerAnalyticsService.HandlerProductivity> handlerProductivity() {
        return handlerAnalyticsService.getHandlerProductivity();
    }

    @GetMapping("/analytics/damages-returns")
    public HandlerAnalyticsService.DamageReturnAnalytics damageReturnAnalytics() {
        return handlerAnalyticsService.getDamageReturnAnalytics();
    }

    @GetMapping("/fleet/summary")
    public Map<String, Object> summary() {
        List<TrailerEntity> trailers = fleetDomainService.listTrailers(null);
        List<DockDoorEntity> docks = fleetDomainService.listDockDoors();
        long activeInbound = trailers.stream()
                .filter(t -> t.getDirection() == TrailerDirection.INBOUND && t.getStatus() != TrailerStatus.DEPARTED)
                .count();
        long activeOutbound = trailers.stream()
                .filter(t -> t.getDirection() == TrailerDirection.OUTBOUND && t.getStatus() != TrailerStatus.DEPARTED)
                .count();
        long occupiedDocks = docks.stream().filter(DockDoorEntity::isOccupied).count();

        return Map.of(
                "activeInboundTrailers", activeInbound,
                "activeOutboundTrailers", activeOutbound,
                "occupiedDocks", occupiedDocks,
                "totalDocks", docks.size(),
                "liveWebSocketClients", yardWebSocketHandler.activeConnectionCount()
        );
    }

    @ExceptionHandler(ObjectOptimisticLockingFailureException.class)
    public ResponseEntity<Map<String, String>> handleOptimisticLock(ObjectOptimisticLockingFailureException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(Map.of("error", "Trailer was updated concurrently. Please retry."));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<Map<String, String>> handleConflict(IllegalStateException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT).body(Map.of("error", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, String>> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(Map.of("error", ex.getMessage()));
    }

    public record CreateWarehouseRequest(
            @NotBlank String warehouseCode,
            @NotBlank String name,
            @NotBlank String centerId,
            @NotBlank String city,
            Integer maxDockDoors
    ) {}

    public record CheckInTrailerRequest(
            @NotBlank String trailerCode,
            @NotBlank String carrier,
            @NotNull TrailerDirection direction,
            @NotBlank String originHub,
            @NotBlank String destinationHub,
            String dockDoor,
            String warehouseId,
            Integer maxParcelCapacity,
            Double maxWeightKg
    ) {}

    public record UpdateTrailerStatusRequest(
            @NotNull TrailerStatus status,
            String dockDoor
    ) {}

    public record AddFreightRequest(
            String freightCode,
            @NotBlank String sku,
            @NotBlank String description,
            String freightType,
            Integer quantity,
            @Positive double weightKg,
            String destinationHub,
            Integer skidCount
    ) {}

    public record AddSkidRequest(
            @Positive double weightKg,
            String dimensionsCm,
            Boolean stackable
    ) {}

    public record OperatorRequest(String operatorId) {}

    public record DamageReportRequest(String reason, String operatorId) {}

    public record RemediateRequest(String action, String bayLocation, String handlerId) {}

    public record BayRequest(String bayLocation, String handlerId) {}

    public record OsdCountRequest(@NotNull Integer actualSkidCount, String notes, String handlerId) {}
}
