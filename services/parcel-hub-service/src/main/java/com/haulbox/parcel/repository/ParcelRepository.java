package com.haulbox.parcel.repository;

import com.haulbox.parcel.domain.ParcelEntity;
import com.haulbox.parcel.domain.ParcelStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface ParcelRepository extends JpaRepository<ParcelEntity, String> {

    Optional<ParcelEntity> findByTrackingNumber(String trackingNumber);

    List<ParcelEntity> findAllByOrderByUpdatedAtDesc();

    List<ParcelEntity> findByOutboundTrailerIdAndStatus(String outboundTrailerId, ParcelStatus status);
}
