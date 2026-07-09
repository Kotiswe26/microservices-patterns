package com.key.inventoryservice.controller;

import com.key.inventoryservice.dto.CreateProductDto;
import com.key.inventoryservice.dto.ProductDto;
import com.key.inventoryservice.dto.StockUpdateDto;
import com.key.inventoryservice.service.InventoryService;
import io.github.resilience4j.ratelimiter.annotation.RateLimiter;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.concurrent.CompletableFuture;

/**
 * REST controller for inventory operations.
 * Provides endpoints for inventory management with rate limiting.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@RestController
@RequestMapping("/api/inventory")
@RequiredArgsConstructor
public class InventoryController {

    private final InventoryService inventoryService;

    /**
     * Handles {@code POST /api/inventory/products} to create a new product. Requires ADMIN
     * role, validates the request body, delegates to {@link InventoryService#createProduct},
     * and wraps the resulting DTO in an HTTP 201 Created response when the async operation
     * completes.
     *
     * <pre>
     * HTTP POST /api/inventory/products (ADMIN, rate-limited)
     *     |
     *     v
     * @Valid CreateProductDto
     *     |
     *     v
     * inventoryService.createProduct(dto)
     *     |
     *     v
     * thenApply(product -> ResponseEntity.status(CREATED).body(product))
     *     |
     *     v
     * CompletableFuture&lt;ResponseEntity&lt;ProductDto&gt;&gt;
     * </pre>
     *
     * @param createProductDto the product creation data
     * @return ResponseEntity with created product
     */
    @PostMapping("/products")
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimiter(name = "inventory-service")
    public CompletableFuture<ResponseEntity<ProductDto>> createProduct(@Valid @RequestBody CreateProductDto createProductDto) {
        log.info("REST request to create product with SKU: {}", createProductDto.getSku());
        return inventoryService.createProduct(createProductDto)
            .thenApply(product -> ResponseEntity.status(HttpStatus.CREATED).body(product));
    }

    /**
     * Handles {@code GET /api/inventory/products/{id}} to fetch a single product by primary
     * key. Delegates to {@link InventoryService#getProductById(Long)} and maps the DTO to
     * an HTTP 200 OK response when the future completes.
     *
     * <pre>
     * HTTP GET /api/inventory/products/{id} (rate-limited)
     *     |
     *     v
     * @PathVariable id
     *     |
     *     v
     * inventoryService.getProductById(id)
     *     |
     *     v
     * thenApply(product -> ResponseEntity.ok(product))
     *     |
     *     v
     * CompletableFuture&lt;ResponseEntity&lt;ProductDto&gt;&gt;
     * </pre>
     *
     * @param id the product ID
     * @return ResponseEntity with product data
     */
    @GetMapping("/products/{id}")
    @RateLimiter(name = "inventory-service")
    public CompletableFuture<ResponseEntity<ProductDto>> getProductById(@PathVariable Long id) {
        log.info("REST request to get product by ID: {}", id);
        return inventoryService.getProductById(id)
            .thenApply(product -> ResponseEntity.ok(product));
    }

    /**
     * Handles {@code GET /api/inventory/products/sku/{sku}} to fetch a single product by its
     * SKU. Delegates to {@link InventoryService#getProductBySku(String)} and returns HTTP 200
     * OK with the product DTO when the async lookup completes.
     *
     * <pre>
     * HTTP GET /api/inventory/products/sku/{sku} (rate-limited)
     *     |
     *     v
     * @PathVariable sku
     *     |
     *     v
     * inventoryService.getProductBySku(sku)
     *     |
     *     v
     * thenApply(product -> ResponseEntity.ok(product))
     *     |
     *     v
     * CompletableFuture&lt;ResponseEntity&lt;ProductDto&gt;&gt;
     * </pre>
     *
     * @param sku the product SKU
     * @return ResponseEntity with product data
     */
    @GetMapping("/products/sku/{sku}")
    @RateLimiter(name = "inventory-service")
    public CompletableFuture<ResponseEntity<ProductDto>> getProductBySku(@PathVariable String sku) {
        log.info("REST request to get product by SKU: {}", sku);
        return inventoryService.getProductBySku(sku)
            .thenApply(product -> ResponseEntity.ok(product));
    }

    /**
     * Handles {@code GET /api/inventory/products} to list all products in inventory.
     * Delegates to {@link InventoryService#getAllProducts()} and wraps the resulting list in
     * an HTTP 200 OK response.
     *
     * <pre>
     * HTTP GET /api/inventory/products (rate-limited)
     *     |
     *     v
     * inventoryService.getAllProducts()
     *     |
     *     v
     * thenApply(products -> ResponseEntity.ok(products))
     *     |
     *     v
     * CompletableFuture&lt;ResponseEntity&lt;List&lt;ProductDto&gt;&gt;&gt;
     * </pre>
     *
     * @return ResponseEntity with list of products
     */
    @GetMapping("/products")
    @RateLimiter(name = "inventory-service")
    public CompletableFuture<ResponseEntity<List<ProductDto>>> getAllProducts() {
        log.info("REST request to get all products");
        return inventoryService.getAllProducts()
            .thenApply(products -> ResponseEntity.ok(products));
    }

    /**
     * Handles {@code POST /api/inventory/stock} to apply a signed stock adjustment. Requires
     * ADMIN role, validates the request body, delegates to
     * {@link InventoryService#updateStock(StockUpdateDto)}, and returns HTTP 200 OK with the
     * updated product DTO.
     *
     * <pre>
     * HTTP POST /api/inventory/stock (ADMIN, rate-limited)
     *     |
     *     v
     * @Valid StockUpdateDto
     *     |
     *     v
     * inventoryService.updateStock(dto)
     *     |
     *     v
     * thenApply(product -> ResponseEntity.ok(product))
     *     |
     *     v
     * CompletableFuture&lt;ResponseEntity&lt;ProductDto&gt;&gt;
     * </pre>
     *
     * @param stockUpdateDto the stock update data
     * @return ResponseEntity with updated product
     */
    @PostMapping("/stock")
    @PreAuthorize("hasRole('ADMIN')")
    @RateLimiter(name = "inventory-service")
    public CompletableFuture<ResponseEntity<ProductDto>> updateStock(@Valid @RequestBody StockUpdateDto stockUpdateDto) {
        log.info("REST request to update stock for product ID: {}", stockUpdateDto.getProductId());
        return inventoryService.updateStock(stockUpdateDto)
            .thenApply(product -> ResponseEntity.ok(product));
    }

    /**
     * Handles {@code POST /api/inventory/stock/{productId}/reserve} to reserve stock for an
     * order. Requires ADMIN or CUSTOMER role, reads the quantity from a query parameter,
     * delegates to {@link InventoryService#reserveStock(Long, Integer)}, and returns HTTP 200
     * OK with the updated product DTO.
     *
     * <pre>
     * HTTP POST /api/inventory/stock/{productId}/reserve?quantity=N
     *     |
     *     v
     * @PathVariable productId....@RequestParam quantity (ADMIN|CUSTOMER)
     *     |
     *     v
     * inventoryService.reserveStock(productId, quantity)
     *     |
     *     v
     * thenApply(product -> ResponseEntity.ok(product))
     *     |
     *     v
     * CompletableFuture&lt;ResponseEntity&lt;ProductDto&gt;&gt;
     * </pre>
     *
     * @param productId the product ID
     * @param quantity the quantity to reserve
     * @return ResponseEntity with updated product
     */
    @PostMapping("/stock/{productId}/reserve")
    @PreAuthorize("hasAnyRole('ADMIN', 'CUSTOMER')")
    @RateLimiter(name = "inventory-service")
    public CompletableFuture<ResponseEntity<ProductDto>> reserveStock(
            @PathVariable Long productId,
            @RequestParam Integer quantity) {
        log.info("REST request to reserve stock for product ID: {}, quantity: {}", productId, quantity);
        return inventoryService.reserveStock(productId, quantity)
            .thenApply(product -> ResponseEntity.ok(product));
    }

}
