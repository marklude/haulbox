package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.WarehouseEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface WarehouseRepository extends JpaRepository<WarehouseEntity, String> {
    List<WarehouseEntity> findAllByOrderByWarehouseCodeAsc();
    List<WarehouseEntity> findByCenterIdOrderByWarehouseCodeAsc(String centerId);
}
