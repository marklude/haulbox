package com.haulbox.fleet.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Version;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "trailers")
public class TrailerEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "trailer_code", nullable = false, unique = true, length = 32)
    private String trailerCode;

    @Column(nullable = false, length = 128)
    private String carrier;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 16)
    private TrailerDirection direction;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private TrailerStatus status;

    @Column(name = "dock_door", length = 32)
    private String dockDoor;

    @Column(name = "warehouse_id", length = 64)
    private String warehouseId;

    @Column(name = "origin_hub", nullable = false, length = 64)
    private String originHub;

    @Column(name = "destination_hub", nullable = false, length = 64)
    private String destinationHub;

    @Column(name = "parcel_count", nullable = false)
    private int parcelCount;

    @Column(name = "max_parcel_capacity", nullable = false)
    private int maxParcelCapacity = 500;

    @Column(name = "current_weight_kg", nullable = false)
    private double currentWeightKg;

    @Column(name = "max_weight_kg", nullable = false)
    private double maxWeightKg = 18000.0;

    @Column(name = "scheduled_arrival")
    private Instant scheduledArrival;

    @Column(name = "estimated_departure")
    private Instant estimatedDeparture;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = "trl-" + UUID.randomUUID().toString().substring(0, 8);
        }
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public boolean canAcceptParcel(double weightKg) {
        return this.direction == TrailerDirection.OUTBOUND
                && (this.status == TrailerStatus.DOCKED
                    || this.status == TrailerStatus.LOADING
                    || this.status == TrailerStatus.EMPTY)
                && (this.parcelCount + 1 <= this.maxParcelCapacity)
                && (this.currentWeightKg + weightKg <= this.maxWeightKg);
    }

    public void reserveParcel(double weightKg) {
        this.parcelCount += 1;
        this.currentWeightKg += weightKg;
        if (this.status == TrailerStatus.DOCKED || this.status == TrailerStatus.EMPTY) {
            this.status = TrailerStatus.LOADING;
        }
    }

    public void releaseParcel(double weightKg) {
        this.parcelCount = Math.max(0, this.parcelCount - 1);
        this.currentWeightKg = Math.max(0.0, this.currentWeightKg - weightKg);
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getTrailerCode() { return trailerCode; }
    public void setTrailerCode(String trailerCode) { this.trailerCode = trailerCode; }
    public String getCarrier() { return carrier; }
    public void setCarrier(String carrier) { this.carrier = carrier; }
    public TrailerDirection getDirection() { return direction; }
    public void setDirection(TrailerDirection direction) { this.direction = direction; }
    public TrailerStatus getStatus() { return status; }
    public void setStatus(TrailerStatus status) { this.status = status; }
    public String getDockDoor() { return dockDoor; }
    public void setDockDoor(String dockDoor) { this.dockDoor = dockDoor; }
    public String getWarehouseId() { return warehouseId; }
    public void setWarehouseId(String warehouseId) { this.warehouseId = warehouseId; }
    public String getOriginHub() { return originHub; }
    public void setOriginHub(String originHub) { this.originHub = originHub; }
    public String getDestinationHub() { return destinationHub; }
    public void setDestinationHub(String destinationHub) { this.destinationHub = destinationHub; }
    public int getParcelCount() { return parcelCount; }
    public void setParcelCount(int parcelCount) { this.parcelCount = parcelCount; }
    public int getMaxParcelCapacity() { return maxParcelCapacity; }
    public void setMaxParcelCapacity(int maxParcelCapacity) { this.maxParcelCapacity = maxParcelCapacity; }
    public double getCurrentWeightKg() { return currentWeightKg; }
    public void setCurrentWeightKg(double currentWeightKg) { this.currentWeightKg = currentWeightKg; }
    public double getMaxWeightKg() { return maxWeightKg; }
    public void setMaxWeightKg(double maxWeightKg) { this.maxWeightKg = maxWeightKg; }
    public Instant getScheduledArrival() { return scheduledArrival; }
    public void setScheduledArrival(Instant scheduledArrival) { this.scheduledArrival = scheduledArrival; }
    public Instant getEstimatedDeparture() { return estimatedDeparture; }
    public void setEstimatedDeparture(Instant estimatedDeparture) { this.estimatedDeparture = estimatedDeparture; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
