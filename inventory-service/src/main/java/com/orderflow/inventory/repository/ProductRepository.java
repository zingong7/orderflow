package com.orderflow.inventory.repository;

import com.orderflow.inventory.domain.Product;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ProductRepository extends JpaRepository<Product, UUID> {

    Optional<Product> findBySku(String sku);

    boolean existsBySku(String sku);

    /**
     * Row locks taken in a deterministic order (by id) so two orders touching the
     * same pair of products can't deadlock each other.
     */
    @Query(value = """
            select * from product
            where id in (:ids)
            order by id
            for update
            """, nativeQuery = true)
    List<Product> lockAllById(@Param("ids") Collection<UUID> ids);
}
