package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.FreightItemEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FreightItemRepository extends JpaRepository<FreightItemEntity, String> {
    List<FreightItemEntity> findByManifestIdOrderByCreatedAtAsc(String manifestId);
}
