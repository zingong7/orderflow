package com.orderflow.inventory.domain;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReservationTest {

    @Test
    void newReservationIsHeldAgainstItsOrder() {
        UUID orderId = UUID.randomUUID();

        Reservation reservation = new Reservation(orderId);

        assertThat(reservation.getId()).isNotNull();
        assertThat(reservation.getOrderId()).isEqualTo(orderId);
        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.HELD);
        assertThat(reservation.getItems()).isEmpty();
    }

    @Test
    void itemsAreLinkedBackToTheReservation() {
        Reservation reservation = new Reservation(UUID.randomUUID());
        UUID productId = UUID.randomUUID();

        reservation.addItem(productId, 3);

        assertThat(reservation.getItems()).singleElement().satisfies(item -> {
            assertThat(item.getProductId()).isEqualTo(productId);
            assertThat(item.getQuantity()).isEqualTo(3);
            assertThat(item.getReservation()).isSameAs(reservation);
        });
    }

    @Test
    void releaseFlipsTheStatus() {
        Reservation reservation = new Reservation(UUID.randomUUID());

        reservation.release();

        assertThat(reservation.getStatus()).isEqualTo(ReservationStatus.RELEASED);
    }
}
