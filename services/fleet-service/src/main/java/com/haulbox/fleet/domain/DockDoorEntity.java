package com.haulbox.fleet.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;

import java.time.Instant;

@Entity
@Table(name = "dock_doors")
public class DockDoorEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "door_code", nullable = false, unique = true, length = 32)
    private String doorCode;

    @Column(name = "door_type", nullable = false, length = 32)
    private String doorType;

    @Column(nullable = false)
    private boolean occupied;

    @Column(name = "current_trailer_id", length = 64)
    private String currentTrailerId;

    @Column(name = "warehouse_id", length = 64)
    private String warehouseId;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @PrePersist
    @PreUpdate
    void touch() {
        this.updatedAt = Instant.now();
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getDoorCode() { return doorCode; }
    public void setDoorCode(String doorCode) { this.doorCode = doorCode; }
    public String getDoorType() { return doorType; }
    public void setDoorType(String doorType) { this.doorType = doorType; }
    public boolean isOccupied() { return occupied; }
    public void setOccupied(boolean occupied) { this.occupied = occupied; }
    public String getCurrentTrailerId() { return currentTrailerId; }
    public void setCurrentTrailerId(String currentTrailerId) { this.currentTrailerId = currentTrailerId; }
    public String getWarehouseId() { return warehouseId; }
    public void setWarehouseId(String warehouseId) { this.warehouseId = warehouseId; }
    public Instant getUpdatedAt() { return updatedAt; }
}
