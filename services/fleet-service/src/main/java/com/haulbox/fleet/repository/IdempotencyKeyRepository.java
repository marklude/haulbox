package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.IdempotencyKeyEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface IdempotencyKeyRepository extends JpaRepository<IdempotencyKeyEntity, String> {

    List<IdempotencyKeyEntity> findTop50ByOrderByCreatedAtDesc();

    long countByFreightId(String freightId);
}
