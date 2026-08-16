package com.orderflow.order.messaging;

import com.orderflow.common.event.StockRejectedEvent;
import com.orderflow.common.event.StockReservedEvent;
import com.orderflow.common.json.EventJson;
import com.orderflow.order.service.OrderService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class InventoryReplyListenerTest {

    @Mock
    private OrderService orderService;

    @InjectMocks
    private InventoryReplyListener listener;

    @Test
    void parsesReservedPayloadAndDelegates() {
        UUID orderId = UUID.randomUUID();
        String payload = EventJson.write(
                new StockReservedEvent(UUID.randomUUID(), orderId, UUID.randomUUID(), Instant.now()));

        listener.onStockReserved(payload);

        ArgumentCaptor<StockReservedEvent> captor = ArgumentCaptor.forClass(StockReservedEvent.class);
        verify(orderService).applyStockReserved(captor.capture());
        assertThat(captor.getValue().orderId()).isEqualTo(orderId);
    }

    @Test
    void parsesRejectedPayloadAndDelegates() {
        UUID orderId = UUID.randomUUID();
        String payload = EventJson.write(new StockRejectedEvent(
                UUID.randomUUID(), orderId, "insufficient stock", List.of(UUID.randomUUID()), Instant.now()));

        listener.onStockRejected(payload);

        ArgumentCaptor<StockRejectedEvent> captor = ArgumentCaptor.forClass(StockRejectedEvent.class);
        verify(orderService).applyStockRejected(captor.capture());
        assertThat(captor.getValue().reason()).isEqualTo("insufficient stock");
    }

    @Test
    void malformedPayloadFailsLoudlyRatherThanSilently() {
        assertThatThrownBy(() -> listener.onStockReserved("not json"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
