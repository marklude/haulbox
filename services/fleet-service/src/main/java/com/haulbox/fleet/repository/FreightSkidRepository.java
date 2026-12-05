package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.FreightSkidEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface FreightSkidRepository extends JpaRepository<FreightSkidEntity, String> {

    List<FreightSkidEntity> findByFreightIdOrderBySkidNumberAsc(String freightId);

    List<FreightSkidEntity> findByFreightIdInOrderBySkidNumberAsc(Collection<String> freightIds);
}
