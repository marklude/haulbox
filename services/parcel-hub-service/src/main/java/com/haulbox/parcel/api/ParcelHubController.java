package com.haulbox.parcel.api;

import com.haulbox.parcel.domain.ParcelEntity;
import com.haulbox.parcel.domain.ParcelStatus;
import com.haulbox.parcel.domain.ShipmentTimelineEntity;
import com.haulbox.parcel.service.DeliveryAnalyticsService;
import com.haulbox.parcel.service.ParcelHubService;
import com.haulbox.parcel.service.ParcelSearchService;
import com.haulbox.parcel.service.ParcelStateService;
import com.haulbox.parcel.sse.ShipmentSseBroadcaster;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Positive;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1")
@CrossOrigin(originPatterns = "*")
public class ParcelHubController {

    private final ParcelHubService parcelHubService;
    private final ParcelStateService parcelStateService;
    private final DeliveryAnalyticsService deliveryAnalyticsService;
    private final ParcelSearchService parcelSearchService;
    private final ShipmentSseBroadcaster sseBroadcaster;

    public ParcelHubController(
            ParcelHubService parcelHubService,
            ParcelStateService parcelStateService,
            DeliveryAnalyticsService deliveryAnalyticsService,
            ParcelSearchService parcelSearchService,
            ShipmentSseBroadcaster sseBroadcaster
    ) {
        this.parcelHubService = parcelHubService;
        this.parcelStateService = parcelStateService;
        this.deliveryAnalyticsService = deliveryAnalyticsService;
        this.parcelSearchService = parcelSearchService;
        this.sseBroadcaster = sseBroadcaster;
    }

    @GetMapping("/parcels")
    public List<ParcelEntity> listParcels() {
        return parcelHubService.listParcels();
    }

    @PostMapping("/parcels/intake")
    public ResponseEntity<ParcelEntity> intakeParcel(@Valid @RequestBody IntakeParcelRequest request) {
        ParcelEntity created = parcelHubService.intakeParcel(
                request.trackingNumber(),
                request.customerName(),
                request.originHub(),
                request.destinationHub(),
                request.weightKg(),
                request.priority(),
                request.inboundDockDoor()
        );
        return ResponseEntity.status(HttpStatus.CREATED).body(created);
    }

    @PostMapping("/parcels/{id}/confirm-load")
    public ParcelEntity confirmLoad(
            @PathVariable String id,
            @RequestBody(required = false) OperatorActionRequest request
    ) {
        String operatorId = request != null ? request.operatorId() : "DOCK-OP-01";
        return parcelHubService.confirmLoad(id, operatorId);
    }

    @PostMapping("/parcels/{id}/cancel")
    public ParcelEntity cancelCrossDock(
            @PathVariable String id,
            @RequestBody(required = false) CancelActionRequest request
    ) {
        String reason = request != null ? request.reason() : "Cancelled from hub console";
        return parcelHubService.cancelCrossDock(id, reason);
    }

    @PostMapping("/parcels/{id}/deliver")
    public ParcelEntity markDelivered(@PathVariable String id) {
        ParcelEntity updated = parcelStateService.transitionParcel(
                id,
                ParcelStatus.DELIVERED,
                null,
                null,
                null,
                null,
                "Delivered to customer"
        );
        deliveryAnalyticsService.refreshMetrics();
        return updated;
    }

    @GetMapping("/search")
    public ParcelSearchService.ParcelSearchResult search(
            @RequestParam(name = "q", required = false, defaultValue = "") String q,
            @RequestParam(name = "status", required = false) String status
    ) {
        return parcelSearchService.search(q, status);
    }

    @GetMapping("/analytics/delivery")
    public DeliveryAnalyticsService.DeliveryAnalyticsSummary deliveryAnalytics() {
        return deliveryAnalyticsService.getDeliveryAnalytics();
    }

    @GetMapping("/shipments/{trackingNumber}")
    public ResponseEntity<ShipmentVisibilityResponse> getShipment(@PathVariable String trackingNumber) {
        return parcelHubService.findByTrackingNumber(trackingNumber.trim().toUpperCase())
                .map(parcel -> {
                    List<ShipmentTimelineEntity> timeline = parcelHubService.getTimeline(parcel.getTrackingNumber());
                    return ResponseEntity.ok(new ShipmentVisibilityResponse(parcel, timeline));
                })
                .orElse(ResponseEntity.notFound().build());
    }

    @GetMapping(value = "/shipments/{trackingNumber}/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamShipment(@PathVariable String trackingNumber) {
        return sseBroadcaster.subscribeTracking(trackingNumber.trim().toUpperCase());
    }

    @GetMapping(value = "/hub/events/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamHubEvents() {
        return sseBroadcaster.subscribeHubFeed();
    }

    @GetMapping("/hub/summary")
    public Map<String, Object> hubSummary() {
        List<ParcelEntity> parcels = parcelHubService.listParcels();
        long inCrossDock = parcels.stream()
                .filter(p -> p.getStatus() == ParcelStatus.RECEIVED
                        || p.getStatus() == ParcelStatus.SORTING
                        || p.getStatus() == ParcelStatus.CROSS_DOCK_ASSIGNED)
                .count();
        long loaded = parcels.stream().filter(p -> p.getStatus() == ParcelStatus.LOADED_ON_TRAILER).count();
        long dispatched = parcels.stream().filter(p -> p.getStatus() == ParcelStatus.DISPATCHED).count();

        return Map.of(
                "totalParcels", parcels.size(),
                "inCrossDock", inCrossDock,
                "loadedOnTrailer", loaded,
                "dispatched", dispatched,
                "activeSseSubscribers", sseBroadcaster.activeSubscribers()
        );
    }

    public record IntakeParcelRequest(
            String trackingNumber,
            @NotBlank String customerName,
            @NotBlank String originHub,
            @NotBlank String destinationHub,
            @Positive double weightKg,
            String priority,
            String inboundDockDoor
    ) {}

    public record OperatorActionRequest(String operatorId) {}

    public record CancelActionRequest(String reason) {}

    public record ShipmentVisibilityResponse(
            ParcelEntity parcel,
            List<ShipmentTimelineEntity> timeline
    ) {}
}
