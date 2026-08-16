package com.orderflow.inventory.service;

import com.orderflow.inventory.api.dto.ProductView;
import com.orderflow.inventory.domain.Product;
import com.orderflow.inventory.repository.ProductRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ProductServiceTest {

    @Mock
    private ProductRepository products;
    @Mock
    private ProductCache productCache;

    @InjectMocks
    private ProductService productService;

    private static Product widget(int available) {
        return new Product("SKU-1", "Widget", new BigDecimal("10.00"), available);
    }

    @Test
    void returnsAProductView() {
        Product product = widget(5);
        when(products.findById(product.getId())).thenReturn(Optional.of(product));

        ProductView view = productService.getProduct(product.getId());

        assertThat(view.id()).isEqualTo(product.getId());
        assertThat(view.sku()).isEqualTo("SKU-1");
        assertThat(view.availableQuantity()).isEqualTo(5);
    }

    @Test
    void missingProductThrows() {
        UUID id = UUID.randomUUID();
        when(products.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.getProduct(id))
                .isInstanceOf(ProductNotFoundException.class)
                .hasMessageContaining(id.toString());
    }

    @Test
    void listsTheCatalogue() {
        when(products.findAll()).thenReturn(List.of(widget(1), widget(2)));

        assertThat(productService.listProducts()).hasSize(2);
    }

    @Test
    void createsAProduct() {
        when(products.existsBySku("SKU-1")).thenReturn(false);
        when(products.save(any(Product.class))).thenAnswer(i -> i.getArgument(0));

        ProductView view = productService.createProduct("SKU-1", "Widget", new BigDecimal("10.00"), 7);

        assertThat(view.sku()).isEqualTo("SKU-1");
        assertThat(view.availableQuantity()).isEqualTo(7);
        assertThat(view.reservedQuantity()).isZero();
    }

    @Test
    void refusesADuplicateSku() {
        when(products.existsBySku("SKU-1")).thenReturn(true);

        assertThatThrownBy(() -> productService.createProduct("SKU-1", "Widget", BigDecimal.ONE, 1))
                .isInstanceOf(DuplicateSkuException.class);

        verify(products, never()).save(any());
    }

    @Test
    void restockRaisesStockAndDropsTheCachedCopy() {
        Product product = widget(2);
        when(products.findById(product.getId())).thenReturn(Optional.of(product));

        ProductView view = productService.restock(product.getId(), 8);

        assertThat(view.availableQuantity()).isEqualTo(10);
        verify(productCache).evictAfterCommit(List.of(product.getId()));
    }

    @Test
    void restockOfAMissingProductThrows() {
        UUID id = UUID.randomUUID();
        when(products.findById(id)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> productService.restock(id, 5))
                .isInstanceOf(ProductNotFoundException.class);

        verify(productCache, never()).evictAfterCommit(any());
    }
}
