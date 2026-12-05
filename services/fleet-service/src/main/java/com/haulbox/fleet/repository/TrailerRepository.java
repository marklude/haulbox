package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.TrailerDirection;
import com.haulbox.fleet.domain.TrailerEntity;
import com.haulbox.fleet.domain.TrailerStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface TrailerRepository extends JpaRepository<TrailerEntity, String> {

    List<TrailerEntity> findByDirectionAndStatusInAndDestinationHubOrderByEstimatedDepartureAsc(
            TrailerDirection direction,
            Collection<TrailerStatus> statuses,
            String destinationHub
    );

    List<TrailerEntity> findByDirectionOrderByUpdatedAtDesc(TrailerDirection direction);

    List<TrailerEntity> findByWarehouseIdOrderByUpdatedAtDesc(String warehouseId);

    List<TrailerEntity> findAllByOrderByUpdatedAtDesc();
}
