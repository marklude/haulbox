package com.haulbox.fleet.repository;

import com.haulbox.fleet.domain.OutboxEventEntity;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface OutboxEventRepository extends JpaRepository<OutboxEventEntity, String> {

    List<OutboxEventEntity> findTop200ByStatusOrderByCreatedAtAsc(String status);

    List<OutboxEventEntity> findTop50ByOrderByCreatedAtDesc();

    long countByStatus(String status);
}
