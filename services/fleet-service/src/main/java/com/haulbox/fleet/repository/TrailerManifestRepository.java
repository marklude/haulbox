package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.TrailerManifestEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface TrailerManifestRepository extends JpaRepository<TrailerManifestEntity, String> {
    Optional<TrailerManifestEntity> findByTrailerId(String trailerId);
}
