package com.orderflow.order.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.order.api.dto.CreateOrderLineRequest;
import com.orderflow.order.api.dto.CreateOrderRequest;
import com.orderflow.order.domain.Order;
import com.orderflow.order.domain.OrderItem;
import com.orderflow.order.service.OrderNotFoundException;
import com.orderflow.order.service.OrderService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(OrderController.class)
class OrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private OrderService orderService;

    private static Order sampleOrder() {
        return Order.create("cust-1", List.of(
                new OrderItem(UUID.randomUUID(), 2, new BigDecimal("10.00"))));
    }

    @Test
    void createsAnOrder() throws Exception {
        Order order = sampleOrder();
        when(orderService.placeOrder(anyString(), any())).thenReturn(order);

        CreateOrderRequest request = new CreateOrderRequest("cust-1",
                List.of(new CreateOrderLineRequest(UUID.randomUUID(), 2, new BigDecimal("10.00"))));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.id").value(order.getId().toString()))
                .andExpect(jsonPath("$.status").value("PENDING"))
                .andExpect(jsonPath("$.totalAmount").value(20.00))
                .andExpect(jsonPath("$.items", org.hamcrest.Matchers.hasSize(1)));
    }

    @Test
    void rejectsAnOrderWithNoLines() throws Exception {
        CreateOrderRequest request = new CreateOrderRequest("cust-1", List.of());

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsAnOrderWithNoCustomer() throws Exception {
        CreateOrderRequest request = new CreateOrderRequest("  ",
                List.of(new CreateOrderLineRequest(UUID.randomUUID(), 1, new BigDecimal("1.00"))));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsANonPositiveQuantity() throws Exception {
        CreateOrderRequest request = new CreateOrderRequest("cust-1",
                List.of(new CreateOrderLineRequest(UUID.randomUUID(), 0, new BigDecimal("1.00"))));

        mockMvc.perform(post("/api/orders")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void fetchesAnOrder() throws Exception {
        Order order = sampleOrder();
        when(orderService.getOrder(order.getId())).thenReturn(order);

        mockMvc.perform(get("/api/orders/{id}", order.getId()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customerId").value("cust-1"));
    }

    @Test
    void missingOrderIsA404() throws Exception {
        UUID id = UUID.randomUUID();
        when(orderService.getOrder(id)).thenThrow(new OrderNotFoundException(id));

        mockMvc.perform(get("/api/orders/{id}", id))
                .andExpect(status().isNotFound());
    }

    @Test
    void listsOrdersForACustomer() throws Exception {
        when(orderService.getOrdersForCustomer("cust-1")).thenReturn(List.of(sampleOrder()));

        mockMvc.perform(get("/api/orders").param("customerId", "cust-1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(1)));
    }
}
