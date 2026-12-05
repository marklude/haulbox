package com.haulbox.parcel.repository;

import com.haulbox.parcel.domain.ShipmentTimelineEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface ShipmentTimelineRepository extends JpaRepository<ShipmentTimelineEntity, String> {

    List<ShipmentTimelineEntity> findByTrackingNumberOrderByOccurredAtDesc(String trackingNumber);
}
