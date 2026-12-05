package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.DistributionCenterEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface DistributionCenterRepository extends JpaRepository<DistributionCenterEntity, String> {
    List<DistributionCenterEntity> findAllByOrderByCenterCodeAsc();
}
