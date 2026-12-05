package com.haulbox.parcel.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "shipment_timeline")
public class ShipmentTimelineEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "tracking_number", nullable = false, length = 48)
    private String trackingNumber;

    @Column(nullable = false, length = 32)
    private String status;

    @Column(nullable = false, length = 64)
    private String facility;

    @Column(name = "dock_door", length = 32)
    private String dockDoor;

    @Column(name = "trailer_code", length = 32)
    private String trailerCode;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String message;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = "evt-" + UUID.randomUUID().toString().substring(0, 8);
        }
        if (this.occurredAt == null) {
            this.occurredAt = Instant.now();
        }
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getTrackingNumber() { return trackingNumber; }
    public void setTrackingNumber(String trackingNumber) { this.trackingNumber = trackingNumber; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getFacility() { return facility; }
    public void setFacility(String facility) { this.facility = facility; }
    public String getDockDoor() { return dockDoor; }
    public void setDockDoor(String dockDoor) { this.dockDoor = dockDoor; }
    public String getTrailerCode() { return trailerCode; }
    public void setTrailerCode(String trailerCode) { this.trailerCode = trailerCode; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public Instant getOccurredAt() { return occurredAt; }
    public void setOccurredAt(Instant occurredAt) { this.occurredAt = occurredAt; }
}
