package com.haulbox.parcel.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "parcels")
public class ParcelEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "tracking_number", nullable = false, unique = true, length = 48)
    private String trackingNumber;

    @Column(name = "customer_name", nullable = false, length = 128)
    private String customerName;

    @Column(name = "origin_hub", nullable = false, length = 64)
    private String originHub;

    @Column(name = "destination_hub", nullable = false, length = 64)
    private String destinationHub;

    @Column(name = "destination_city", length = 64)
    private String destinationCity;

    @Column(name = "weight_kg", nullable = false)
    private double weightKg;

    @Column(nullable = false, length = 32)
    private String priority = "STANDARD";

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private ParcelStatus status;

    @Column(name = "inbound_dock_door", length = 32)
    private String inboundDockDoor;

    @Column(name = "outbound_dock_door", length = 32)
    private String outboundDockDoor;

    @Column(name = "outbound_trailer_id", length = 64)
    private String outboundTrailerId;

    @Column(name = "outbound_trailer_code", length = 32)
    private String outboundTrailerCode;

    @Column(name = "workflow_id", length = 128)
    private String workflowId;

    @Column(name = "estimated_departure")
    private Instant estimatedDeparture;

    @Column(name = "delivered_at")
    private Instant deliveredAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = "pcl-" + UUID.randomUUID().toString().substring(0, 8);
        }
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        this.updatedAt = Instant.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getTrackingNumber() { return trackingNumber; }
    public void setTrackingNumber(String trackingNumber) { this.trackingNumber = trackingNumber; }
    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }
    public String getOriginHub() { return originHub; }
    public void setOriginHub(String originHub) { this.originHub = originHub; }
    public String getDestinationHub() { return destinationHub; }
    public void setDestinationHub(String destinationHub) { this.destinationHub = destinationHub; }
    public String getDestinationCity() { return destinationCity; }
    public void setDestinationCity(String destinationCity) { this.destinationCity = destinationCity; }
    public double getWeightKg() { return weightKg; }
    public void setWeightKg(double weightKg) { this.weightKg = weightKg; }
    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }
    public ParcelStatus getStatus() { return status; }
    public void setStatus(ParcelStatus status) { this.status = status; }
    public String getInboundDockDoor() { return inboundDockDoor; }
    public void setInboundDockDoor(String inboundDockDoor) { this.inboundDockDoor = inboundDockDoor; }
    public String getOutboundDockDoor() { return outboundDockDoor; }
    public void setOutboundDockDoor(String outboundDockDoor) { this.outboundDockDoor = outboundDockDoor; }
    public String getOutboundTrailerId() { return outboundTrailerId; }
    public void setOutboundTrailerId(String outboundTrailerId) { this.outboundTrailerId = outboundTrailerId; }
    public String getOutboundTrailerCode() { return outboundTrailerCode; }
    public void setOutboundTrailerCode(String outboundTrailerCode) { this.outboundTrailerCode = outboundTrailerCode; }
    public String getWorkflowId() { return workflowId; }
    public void setWorkflowId(String workflowId) { this.workflowId = workflowId; }
    public Instant getEstimatedDeparture() { return estimatedDeparture; }
    public void setEstimatedDeparture(Instant estimatedDeparture) { this.estimatedDeparture = estimatedDeparture; }
    public Instant getDeliveredAt() { return deliveredAt; }
    public void setDeliveredAt(Instant deliveredAt) { this.deliveredAt = deliveredAt; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
