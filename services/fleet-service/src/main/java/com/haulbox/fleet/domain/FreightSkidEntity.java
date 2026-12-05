package com.haulbox.fleet.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "freight_skids")
public class FreightSkidEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "freight_id", nullable = false, length = 64)
    private String freightId;

    @Column(name = "skid_number", nullable = false, length = 48)
    private String skidNumber;

    @Column(nullable = false, length = 64)
    private String barcode;

    @Column(name = "weight_kg", nullable = false)
    private double weightKg;

    @Column(name = "dimensions_cm", nullable = false, length = 48)
    private String dimensionsCm = "120x100x140";

    @Column(nullable = false)
    private boolean stackable = true;

    @Column(name = "handling_status", nullable = false, length = 24)
    private String handlingStatus; // ON_TRAILER, UNLOADED, STAGED, LOADED

    @Column(name = "scanned_by", length = 64)
    private String scannedBy;

    @Column(name = "scanned_at")
    private Instant scannedAt;

    @Column(name = "damage_notes", columnDefinition = "TEXT")
    private String damageNotes;

    @Column(name = "bay_location", length = 48)
    private String bayLocation;

    @Column(name = "remediation_action", length = 32)
    private String remediationAction;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = "skd-" + UUID.randomUUID().toString().substring(0, 8);
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getFreightId() { return freightId; }
    public void setFreightId(String freightId) { this.freightId = freightId; }
    public String getSkidNumber() { return skidNumber; }
    public void setSkidNumber(String skidNumber) { this.skidNumber = skidNumber; }
    public String getBarcode() { return barcode; }
    public void setBarcode(String barcode) { this.barcode = barcode; }
    public double getWeightKg() { return weightKg; }
    public void setWeightKg(double weightKg) { this.weightKg = weightKg; }
    public String getDimensionsCm() { return dimensionsCm; }
    public void setDimensionsCm(String dimensionsCm) { this.dimensionsCm = dimensionsCm; }
    public boolean isStackable() { return stackable; }
    public void setStackable(boolean stackable) { this.stackable = stackable; }
    public String getHandlingStatus() { return handlingStatus; }
    public void setHandlingStatus(String handlingStatus) { this.handlingStatus = handlingStatus; }
    public String getScannedBy() { return scannedBy; }
    public void setScannedBy(String scannedBy) { this.scannedBy = scannedBy; }
    public Instant getScannedAt() { return scannedAt; }
    public void setScannedAt(Instant scannedAt) { this.scannedAt = scannedAt; }
    public String getDamageNotes() { return damageNotes; }
    public void setDamageNotes(String damageNotes) { this.damageNotes = damageNotes; }
    public String getBayLocation() { return bayLocation; }
    public void setBayLocation(String bayLocation) { this.bayLocation = bayLocation; }
    public String getRemediationAction() { return remediationAction; }
    public void setRemediationAction(String remediationAction) { this.remediationAction = remediationAction; }
    public Instant getCreatedAt() { return createdAt; }
}
