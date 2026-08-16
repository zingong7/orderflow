package com.orderflow.inventory.api;

import com.orderflow.inventory.api.dto.CreateProductRequest;
import com.orderflow.inventory.api.dto.ProductView;
import com.orderflow.inventory.api.dto.RestockRequest;
import com.orderflow.inventory.service.ProductService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/products")
@RequiredArgsConstructor
public class ProductController {

    private final ProductService productService;

    @GetMapping
    public List<ProductView> list() {
        return productService.listProducts();
    }

    @GetMapping("/{id}")
    public ProductView get(@PathVariable UUID id) {
        return productService.getProduct(id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public ProductView create(@Valid @RequestBody CreateProductRequest request) {
        return productService.createProduct(
                request.sku(), request.name(), request.price(), request.availableQuantity());
    }

    @PostMapping("/{id}/restock")
    public ProductView restock(@PathVariable UUID id, @Valid @RequestBody RestockRequest request) {
        return productService.restock(id, request.quantity());
    }
}
