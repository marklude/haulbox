package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.DockDoorEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface DockDoorRepository extends JpaRepository<DockDoorEntity, String> {

    Optional<DockDoorEntity> findByDoorCode(String doorCode);

    Optional<DockDoorEntity> findFirstByDoorTypeAndOccupiedFalseOrderByDoorCodeAsc(String doorType);

    Optional<DockDoorEntity> findFirstByWarehouseIdAndDoorTypeAndOccupiedFalseOrderByDoorCodeAsc(
            String warehouseId,
            String doorType
    );

    List<DockDoorEntity> findAllByOrderByDoorCodeAsc();

    List<DockDoorEntity> findByWarehouseIdOrderByDoorCodeAsc(String warehouseId);
}
