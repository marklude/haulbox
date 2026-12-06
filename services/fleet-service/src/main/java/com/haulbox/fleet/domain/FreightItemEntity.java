package com.haulbox.fleet.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "freight_items")
public class FreightItemEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "manifest_id", nullable = false, length = 64)
    private String manifestId;

    @Column(name = "trailer_id", nullable = false, length = 64)
    private String trailerId;

    @Column(name = "freight_code", nullable = false, length = 48)
    private String freightCode;

    @Column(nullable = false, length = 48)
    private String sku;

    @Column(nullable = false, length = 255)
    private String description;

    @Column(name = "freight_type", nullable = false, length = 32)
    private String freightType = "PALLET";

    @Column(nullable = false)
    private int quantity = 1;

    @Column(name = "weight_kg", nullable = false)
    private double weightKg;

    @Column(name = "destination_hub", nullable = false, length = 64)
    private String destinationHub;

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

    @Column(name = "expected_skid_count", nullable = false)
    private int expectedSkidCount = 1;

    @Column(name = "actual_skid_count", nullable = false)
    private int actualSkidCount = 1;

    @Column(name = "osd_status", nullable = false, length = 24)
    private String osdStatus = "MATCHED";

    @Column(name = "osd_notes", columnDefinition = "TEXT")
    private String osdNotes;

    @Column(name = "damaged_at")
    private Instant damagedAt;

    @Column(name = "remediated_at")
    private Instant remediatedAt;

    @Column(name = "returned_at")
    private Instant returnedAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = "frt-" + UUID.randomUUID().toString().substring(0, 8);
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getManifestId() { return manifestId; }
    public void setManifestId(String manifestId) { this.manifestId = manifestId; }
    public String getTrailerId() { return trailerId; }
    public void setTrailerId(String trailerId) { this.trailerId = trailerId; }
    public String getFreightCode() { return freightCode; }
    public void setFreightCode(String freightCode) { this.freightCode = freightCode; }
    public String getSku() { return sku; }
    public void setSku(String sku) { this.sku = sku; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getFreightType() { return freightType; }
    public void setFreightType(String freightType) { this.freightType = freightType; }
    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }
    public double getWeightKg() { return weightKg; }
    public void setWeightKg(double weightKg) { this.weightKg = weightKg; }
    public String getDestinationHub() { return destinationHub; }
    public void setDestinationHub(String destinationHub) { this.destinationHub = destinationHub; }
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
    public int getExpectedSkidCount() { return expectedSkidCount; }
    public void setExpectedSkidCount(int expectedSkidCount) { this.expectedSkidCount = expectedSkidCount; }
    public int getActualSkidCount() { return actualSkidCount; }
    public void setActualSkidCount(int actualSkidCount) { this.actualSkidCount = actualSkidCount; }
    public String getOsdStatus() { return osdStatus; }
    public void setOsdStatus(String osdStatus) { this.osdStatus = osdStatus; }
    public String getOsdNotes() { return osdNotes; }
    public void setOsdNotes(String osdNotes) { this.osdNotes = osdNotes; }
    public Instant getDamagedAt() { return damagedAt; }
    public void setDamagedAt(Instant damagedAt) { this.damagedAt = damagedAt; }
    public Instant getRemediatedAt() { return remediatedAt; }
    public void setRemediatedAt(Instant remediatedAt) { this.remediatedAt = remediatedAt; }
    public Instant getReturnedAt() { return returnedAt; }
    public void setReturnedAt(Instant returnedAt) { this.returnedAt = returnedAt; }
    public Instant getCreatedAt() { return createdAt; }
}
