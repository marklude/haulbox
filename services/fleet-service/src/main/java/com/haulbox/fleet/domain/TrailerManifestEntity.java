package com.haulbox.fleet.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "trailer_manifests")
public class TrailerManifestEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "manifest_number", nullable = false, unique = true, length = 48)
    private String manifestNumber;

    @Column(name = "trailer_id", nullable = false, unique = true, length = 64)
    private String trailerId;

    @Column(name = "warehouse_id", nullable = false, length = 64)
    private String warehouseId;

    @Column(name = "operation_type", nullable = false, length = 16)
    private String operationType; // UNLOADING or LOADING

    @Column(nullable = false, length = 24)
    private String status; // OPEN, IN_PROGRESS, COMPLETED

    @Column(name = "bill_of_lading", nullable = false, length = 64)
    private String billOfLading;

    @Column(name = "seal_number", length = 48)
    private String sealNumber;

    @Column(name = "total_pieces", nullable = false)
    private int totalPieces;

    @Column(name = "processed_pieces", nullable = false)
    private int processedPieces;

    @Column(name = "total_weight_kg", nullable = false)
    private double totalWeightKg;

    @Column(name = "processed_weight_kg", nullable = false)
    private double processedWeightKg;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = "mnf-" + UUID.randomUUID().toString().substring(0, 8);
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
    public String getManifestNumber() { return manifestNumber; }
    public void setManifestNumber(String manifestNumber) { this.manifestNumber = manifestNumber; }
    public String getTrailerId() { return trailerId; }
    public void setTrailerId(String trailerId) { this.trailerId = trailerId; }
    public String getWarehouseId() { return warehouseId; }
    public void setWarehouseId(String warehouseId) { this.warehouseId = warehouseId; }
    public String getOperationType() { return operationType; }
    public void setOperationType(String operationType) { this.operationType = operationType; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getBillOfLading() { return billOfLading; }
    public void setBillOfLading(String billOfLading) { this.billOfLading = billOfLading; }
    public String getSealNumber() { return sealNumber; }
    public void setSealNumber(String sealNumber) { this.sealNumber = sealNumber; }
    public int getTotalPieces() { return totalPieces; }
    public void setTotalPieces(int totalPieces) { this.totalPieces = totalPieces; }
    public int getProcessedPieces() { return processedPieces; }
    public void setProcessedPieces(int processedPieces) { this.processedPieces = processedPieces; }
    public double getTotalWeightKg() { return totalWeightKg; }
    public void setTotalWeightKg(double totalWeightKg) { this.totalWeightKg = totalWeightKg; }
    public double getProcessedWeightKg() { return processedWeightKg; }
    public void setProcessedWeightKg(double processedWeightKg) { this.processedWeightKg = processedWeightKg; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
