package com.orderflow.inventory.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.orderflow.inventory.api.dto.CreateProductRequest;
import com.orderflow.inventory.api.dto.ProductView;
import com.orderflow.inventory.api.dto.RestockRequest;
import com.orderflow.inventory.service.DuplicateSkuException;
import com.orderflow.inventory.service.ProductNotFoundException;
import com.orderflow.inventory.service.ProductService;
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
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProductController.class)
class ProductControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockBean
    private ProductService productService;

    private static ProductView view() {
        return new ProductView(UUID.randomUUID(), "SKU-1", "Widget", new BigDecimal("10.00"), 5, 0);
    }

    @Test
    void listsProducts() throws Exception {
        when(productService.listProducts()).thenReturn(List.of(view(), view()));

        mockMvc.perform(get("/api/products"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(2)));
    }

    @Test
    void fetchesOneProduct() throws Exception {
        ProductView product = view();
        when(productService.getProduct(product.id())).thenReturn(product);

        mockMvc.perform(get("/api/products/{id}", product.id()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sku").value("SKU-1"))
                .andExpect(jsonPath("$.availableQuantity").value(5));
    }

    @Test
    void missingProductIsA404() throws Exception {
        UUID id = UUID.randomUUID();
        when(productService.getProduct(id)).thenThrow(new ProductNotFoundException(id));

        mockMvc.perform(get("/api/products/{id}", id))
                .andExpect(status().isNotFound());
    }

    @Test
    void createsAProduct() throws Exception {
        when(productService.createProduct(anyString(), anyString(), any(), anyInt())).thenReturn(view());

        CreateProductRequest request =
                new CreateProductRequest("SKU-1", "Widget", new BigDecimal("10.00"), 5);

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.sku").value("SKU-1"));
    }

    @Test
    void duplicateSkuIsA409() throws Exception {
        when(productService.createProduct(anyString(), anyString(), any(), anyInt()))
                .thenThrow(new DuplicateSkuException("SKU-1"));

        CreateProductRequest request =
                new CreateProductRequest("SKU-1", "Widget", new BigDecimal("10.00"), 5);

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isConflict());
    }

    @Test
    void rejectsABlankSku() throws Exception {
        CreateProductRequest request =
                new CreateProductRequest("  ", "Widget", new BigDecimal("10.00"), 5);

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void rejectsNegativeStock() throws Exception {
        CreateProductRequest request =
                new CreateProductRequest("SKU-1", "Widget", new BigDecimal("10.00"), -1);

        mockMvc.perform(post("/api/products")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(request)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void restocksAProduct() throws Exception {
        ProductView product = view();
        when(productService.restock(any(), anyInt())).thenReturn(product);

        mockMvc.perform(post("/api/products/{id}/restock", product.id())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RestockRequest(5))))
                .andExpect(status().isOk());
    }

    @Test
    void rejectsARestockOfZero() throws Exception {
        mockMvc.perform(post("/api/products/{id}/restock", UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new RestockRequest(0))))
                .andExpect(status().isBadRequest());
    }
}
