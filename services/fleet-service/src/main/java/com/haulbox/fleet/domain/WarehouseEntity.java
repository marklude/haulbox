package com.haulbox.fleet.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "warehouses")
public class WarehouseEntity {

    @Id
    @Column(length = 64)
    private String id;

    @Column(name = "warehouse_code", nullable = false, unique = true, length = 32)
    private String warehouseCode;

    @Column(nullable = false, length = 128)
    private String name;

    @Column(name = "center_id", nullable = false, length = 64)
    private String centerId;

    @Column(nullable = false, length = 64)
    private String city;

    @Column(name = "max_dock_doors", nullable = false)
    private int maxDockDoors = 12;

    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (this.id == null) {
            this.id = "wh-" + UUID.randomUUID().toString().substring(0, 8);
        }
        if (this.createdAt == null) {
            this.createdAt = Instant.now();
        }
    }

    public String getId() { return id; }
    public void setId(String id) { this.id = id; }
    public String getWarehouseCode() { return warehouseCode; }
    public void setWarehouseCode(String warehouseCode) { this.warehouseCode = warehouseCode; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getCenterId() { return centerId; }
    public void setCenterId(String centerId) { this.centerId = centerId; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public int getMaxDockDoors() { return maxDockDoors; }
    public void setMaxDockDoors(int maxDockDoors) { this.maxDockDoors = maxDockDoors; }
    public Instant getCreatedAt() { return createdAt; }
}
