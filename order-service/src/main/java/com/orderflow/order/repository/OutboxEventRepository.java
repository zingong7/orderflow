package com.orderflow.order.repository;

import com.orderflow.order.domain.OutboxEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    /**
     * SKIP LOCKED lets several service replicas drain the outbox concurrently
     * without handing the same row to two publishers.
     */
    @Query(value = """
            select * from outbox_event
            where published_at is null
            order by created_at
            limit :batchSize
            for update skip locked
            """, nativeQuery = true)
    List<OutboxEvent> lockUnpublishedBatch(@Param("batchSize") int batchSize);

    long countByPublishedAtIsNull();
}
