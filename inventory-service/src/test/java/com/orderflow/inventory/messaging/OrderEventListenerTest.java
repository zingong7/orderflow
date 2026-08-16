package com.orderflow.inventory.messaging;

import com.orderflow.common.event.OrderCreatedEvent;
import com.orderflow.common.event.OrderLine;
import com.orderflow.common.json.EventJson;
import com.orderflow.inventory.service.ReservationService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class OrderEventListenerTest {

    @Mock
    private ReservationService reservationService;

    @InjectMocks
    private OrderEventListener listener;

    @Test
    void parsesTheOrderAndHandsItToTheSaga() {
        UUID orderId = UUID.randomUUID();
        UUID productId = UUID.randomUUID();
        String payload = EventJson.write(new OrderCreatedEvent(
                UUID.randomUUID(),
                orderId,
                "cust-1",
                List.of(new OrderLine(productId, 2, new BigDecimal("10.00"))),
                new BigDecimal("20.00"),
                Instant.now()));

        listener.onOrderCreated(payload);

        ArgumentCaptor<OrderCreatedEvent> captor = ArgumentCaptor.forClass(OrderCreatedEvent.class);
        verify(reservationService).handleOrderCreated(captor.capture());

        OrderCreatedEvent received = captor.getValue();
        assertThat(received.orderId()).isEqualTo(orderId);
        assertThat(received.lines()).singleElement().satisfies(line -> {
            assertThat(line.productId()).isEqualTo(productId);
            assertThat(line.unitPrice()).isEqualByComparingTo("10.00");
        });
    }

    @Test
    void malformedPayloadFailsRatherThanBeingSilentlyAcked() {
        assertThatThrownBy(() -> listener.onOrderCreated("{ not json"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
