package com.orderflow.order.repository;

import com.orderflow.order.domain.Order;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface OrderRepository extends JpaRepository<Order, UUID> {

    @Query("select distinct o from Order o left join fetch o.items where o.id = :id")
    Optional<Order> findByIdWithItems(UUID id);

    @Query("select distinct o from Order o left join fetch o.items where o.customerId = :customerId order by o.createdAt desc")
    List<Order> findByCustomerId(String customerId);
}
