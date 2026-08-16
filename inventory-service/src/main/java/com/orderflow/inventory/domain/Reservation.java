package com.orderflow.inventory.domain;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.Table;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "reservation")
@Getter
@Setter
@NoArgsConstructor
public class Reservation {

    @Id
    private UUID id;

    /** Unique — the database is the last line of defence against a double reservation. */
    @Column(name = "order_id", nullable = false, unique = true)
    private UUID orderId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReservationStatus status;

    @OneToMany(mappedBy = "reservation", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ReservationItem> items = new ArrayList<>();

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    public Reservation(UUID orderId) {
        this.id = UUID.randomUUID();
        this.orderId = orderId;
        this.status = ReservationStatus.HELD;
        this.createdAt = Instant.now();
    }

    public void addItem(UUID productId, int quantity) {
        ReservationItem item = new ReservationItem(productId, quantity);
        item.setReservation(this);
        items.add(item);
    }

    public void release() {
        this.status = ReservationStatus.RELEASED;
    }
}
