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
@Table(name = "osd_claims")
public class OsdClaimEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "freight_id", nullable = false, unique = true, length = 64)
    private String freightId;

    @Column(name = "trailer_id", length = 64)
    private String trailerId;

    @Column(name = "claim_type", nullable = false, length = 24)
    private String claimType;

    @Enumerated(EnumType.STRING)
    @Column(name = "saga_stage", nullable = false, length = 32)
    private OsdClaimStage sagaStage = OsdClaimStage.INTAKE;

    @Column(name = "stage_rank", nullable = false)
    private int stageRank = 1;

    @Column(name = "attributed_hub", length = 64)
    private String attributedHub;

    @Column(name = "attributed_trailer_code", length = 32)
    private String attributedTrailerCode;

    @Column(name = "liable_party", length = 64)
    private String liableParty;

    @Column(name = "scan_count", nullable = false)
    private int scanCount;

    @Column(name = "refund_amount_usd", nullable = false)
    private double refundAmountUsd;

    @Column(name = "refund_issued", nullable = false)
    private boolean refundIssued;

    @Column(columnDefinition = "TEXT")
    private String notes;

    @Version
    private long version;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = "clm-" + UUID.randomUUID().toString().substring(0, 8);
        }
        if (this.sagaStage != null) {
            this.stageRank = this.sagaStage.rank();
        }
        Instant now = Instant.now();
        this.createdAt = now;
        this.updatedAt = now;
    }

    @PreUpdate
    void onUpdate() {
        if (this.sagaStage != null) {
            this.stageRank = this.sagaStage.rank();
        }
        this.updatedAt = Instant.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getFreightId() { return freightId; }
    public void setFreightId(String freightId) { this.freightId = freightId; }
    public String getTrailerId() { return trailerId; }
    public void setTrailerId(String trailerId) { this.trailerId = trailerId; }
    public String getClaimType() { return claimType; }
    public void setClaimType(String claimType) { this.claimType = claimType; }
    public OsdClaimStage getSagaStage() { return sagaStage; }
    public void setSagaStage(OsdClaimStage sagaStage) {
        this.sagaStage = sagaStage;
        this.stageRank = sagaStage.rank();
    }
    public int getStageRank() { return stageRank; }
    public String getAttributedHub() { return attributedHub; }
    public void setAttributedHub(String attributedHub) { this.attributedHub = attributedHub; }
    public String getAttributedTrailerCode() { return attributedTrailerCode; }
    public void setAttributedTrailerCode(String attributedTrailerCode) { this.attributedTrailerCode = attributedTrailerCode; }
    public String getLiableParty() { return liableParty; }
    public void setLiableParty(String liableParty) { this.liableParty = liableParty; }
    public int getScanCount() { return scanCount; }
    public void setScanCount(int scanCount) { this.scanCount = scanCount; }
    public double getRefundAmountUsd() { return refundAmountUsd; }
    public void setRefundAmountUsd(double refundAmountUsd) { this.refundAmountUsd = refundAmountUsd; }
    public boolean isRefundIssued() { return refundIssued; }
    public void setRefundIssued(boolean refundIssued) { this.refundIssued = refundIssued; }
    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }
    public long getVersion() { return version; }
    public Instant getCreatedAt() { return createdAt; }
    public Instant getUpdatedAt() { return updatedAt; }
}
