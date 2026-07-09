package com.key.inventoryservice.service;

import com.key.inventoryservice.dto.CreateProductDto;
import com.key.inventoryservice.dto.ProductDto;
import com.key.inventoryservice.dto.StockUpdateDto;
import com.key.inventoryservice.entity.Product;
import com.key.inventoryservice.entity.ProductStatus;
import com.key.inventoryservice.event.InventoryEvent;
import com.key.inventoryservice.exception.ResourceNotFoundException;
import com.key.inventoryservice.mapper.ProductMapper;
import com.key.inventoryservice.producer.InventoryEventProducer;
import com.key.inventoryservice.repository.ProductRepository;
import io.github.resilience4j.circuitbreaker.annotation.CircuitBreaker;
import io.github.resilience4j.retry.annotation.Retry;
import io.github.resilience4j.bulkhead.annotation.Bulkhead;
import io.github.resilience4j.timelimiter.annotation.TimeLimiter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Collectors;

/**
 * Service class for inventory operations.
 * Implements business logic for inventory management with resilience patterns.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class InventoryService {

    private final ProductRepository productRepository;
    private final ProductMapper productMapper;
    private final InventoryEventProducer inventoryEventProducer;
    private final StockLockService stockLockService;

    /**
     * Creates a new product in the inventory database after validating that the SKU is unique.
     * Maps the incoming DTO to a {@link Product} entity, persists it, publishes a
     * {@code STOCK_UPDATED} inventory event to Kafka, evicts the inventory cache, and returns
     * the created product as a DTO wrapped in a completed {@link CompletableFuture}.
     *
     * <pre>
     * createProductDto
     *     |
     *     v
     * findBySku(sku)....exists?....throw IllegalArgumentException
     *     |
     *     v
     * productMapper.toEntity(dto)
     *     |
     *     v
     * productRepository.save(product)
     *     |
     *     v
     * build STOCK_UPDATED event....publishInventoryEvent(event)
     *     |
     *     v
     * CompletableFuture.completedFuture(productMapper.toDto(saved))
     * </pre>
     *
     * @param createProductDto the product creation data
     * @return ProductDto of the created product
     */
    @Transactional
    @CacheEvict(value = "inventory-cache", allEntries = true)
    public CompletableFuture<ProductDto> createProduct(CreateProductDto createProductDto) {
        log.info("Creating new product with SKU: {}", createProductDto.getSku());
        
        if (productRepository.findBySku(createProductDto.getSku()).isPresent()) {
            throw new IllegalArgumentException("Product with SKU already exists");
        }
        
        Product product = productMapper.toEntity(createProductDto);
        Product savedProduct = productRepository.save(product);
        
        // Publish inventory event
        InventoryEvent event = InventoryEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("STOCK_UPDATED")
            .productId(savedProduct.getId())
            .sku(savedProduct.getSku())
            .quantity(savedProduct.getTotalQuantity())
            .availableQuantity(savedProduct.getAvailableQuantity())
            .timestamp(LocalDateTime.now())
            .build();
        inventoryEventProducer.publishInventoryEvent(event);
        
        log.info("Product created successfully with ID: {}", savedProduct.getId());
        return CompletableFuture.completedFuture(productMapper.toDto(savedProduct));
    }

    /**
     * Resilience4j fallback invoked when {@link #createProduct(CreateProductDto)} fails
     * after retries or circuit-breaker thresholds are exceeded. Logs the failure reason
     * and returns a completed future containing {@code null} instead of propagating the
     * exception to the caller.
     *
     * <pre>
     * createProduct failure (exception)
     *     |
     *     v
     * log.error("Fallback triggered for create product")
     *     |
     *     v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param createProductDto the product creation data
     * @param exception the exception that caused the failure
     * @return null
     */
    public CompletableFuture<ProductDto> createProductFallback(CreateProductDto createProductDto, Exception exception) {
        log.error("Fallback triggered for create product: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves a single product by its primary key from the database, maps it to a
     * {@link ProductDto}, and returns the result in a completed {@link CompletableFuture}.
     * Throws {@link ResourceNotFoundException} when no product exists for the given ID.
     *
     * <pre>
     * productId (id)
     *     |
     *     v
     * productRepository.findById(id)
     *     |
     *     v
     * empty?....throw ResourceNotFoundException
     *     |
     *     v
     * productMapper.toDto(product)
     *     |
     *     v
     * CompletableFuture.completedFuture(dto)
     * </pre>
     *
     * @param id the product ID
     * @return ProductDto of the product
     */
    public CompletableFuture<ProductDto> getProductById(Long id) {
        log.info("Fetching product by ID: {}", id);
        Product product = productRepository.findById(id)
            .orElseThrow(() -> new ResourceNotFoundException("Product not found with ID: " + id));
        return CompletableFuture.completedFuture(productMapper.toDto(product));
    }

    /**
     * Resilience4j fallback invoked when {@link #getProductById(Long)} fails. Logs the
     * underlying exception and returns a completed future containing {@code null} so the
     * caller can degrade gracefully instead of receiving an error.
     *
     * <pre>
     * getProductById failure (exception)
     *     |
     *     v
     * log.error("Fallback triggered for get product")
     *     |
     *     v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param id the product ID
     * @param exception the exception that caused the failure
     * @return null
     */
    public CompletableFuture<ProductDto> getProductFallback(Long id, Exception exception) {
        log.error("Fallback triggered for get product: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Retrieves a single product by its stock-keeping unit (SKU) from the database,
     * maps it to a {@link ProductDto}, and returns the result in a completed
     * {@link CompletableFuture}. Throws {@link ResourceNotFoundException} when the SKU
     * is not found.
     *
     * <pre>
     * sku
     *     |
     *     v
     * productRepository.findBySku(sku)
     *     |
     *     v
     * empty?....throw ResourceNotFoundException
     *     |
     *     v
     * productMapper.toDto(product)
     *     |
     *     v
     * CompletableFuture.completedFuture(dto)
     * </pre>
     *
     * @param sku the product SKU
     * @return ProductDto of the product
     */
    public CompletableFuture<ProductDto> getProductBySku(String sku) {
        log.info("Fetching product by SKU: {}", sku);
        Product product = productRepository.findBySku(sku)
            .orElseThrow(() -> new ResourceNotFoundException("Product not found with SKU: " + sku));
        return CompletableFuture.completedFuture(productMapper.toDto(product));
    }

    /**
     * Resilience4j fallback invoked when {@link #getProductBySku(String)} fails. Logs the
     * failure and returns a completed future containing {@code null}.
     *
     * <pre>
     * getProductBySku failure (exception)
     *     |
     *     v
     * log.error("Fallback triggered for get product by SKU")
     *     |
     *     v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param sku the product SKU
     * @param exception the exception that caused the failure
     * @return null
     */
    public CompletableFuture<ProductDto> getProductBySkuFallback(String sku, Exception exception) {
        log.error("Fallback triggered for get product by SKU: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Loads every product from the repository, maps each entity to a {@link ProductDto},
     * collects them into a list, and returns the list inside a completed
     * {@link CompletableFuture}.
     *
     * <pre>
     * (no input)
     *     |
     *     v
     * productRepository.findAll()
     *     |
     *     v
     * stream....map(productMapper::toDto)....collect(toList)
     *     |
     *     v
     * CompletableFuture.completedFuture(productDtos)
     * </pre>
     *
     * @return List of ProductDto
     */
    public CompletableFuture<List<ProductDto>> getAllProducts() {
        log.info("Fetching all products");
        List<Product> products = productRepository.findAll();
        List<ProductDto> productDtos = products.stream()
            .map(productMapper::toDto)
            .collect(Collectors.toList());
        return CompletableFuture.completedFuture(productDtos);
    }

    /**
     * Resilience4j fallback invoked when {@link #getAllProducts()} fails. Logs the error
     * and returns a completed future containing an empty immutable list instead of
     * propagating the exception.
     *
     * <pre>
     * getAllProducts failure (exception)
     *     |
     *     v
     * log.error("Fallback triggered for get all products")
     *     |
     *     v
     * CompletableFuture.completedFuture(List.of())
     * </pre>
     *
     * @param exception the exception that caused the failure
     * @return empty list
     */
    public CompletableFuture<List<ProductDto>> getAllProductsFallback(Exception exception) {
        log.error("Fallback triggered for get all products: {}", exception.getMessage());
        return CompletableFuture.completedFuture(List.of());
    }

    /**
     * Applies a signed quantity delta to a product's available stock, recalculates total
     * quantity, updates product status (OUT_OF_STOCK, ACTIVE, or low-stock alert), persists
     * the entity, publishes inventory events, evicts cache, and returns the updated DTO.
     * Throws when the product is missing or the delta would make available stock negative.
     *
     * <pre>
     * stockUpdateDto (productId, quantity delta)
     *     |
     *     v
     * findById(productId)....missing?....throw ResourceNotFoundException
     *     |
     *     v
     * newAvailable = available + delta....negative?....throw IllegalArgumentException
     *     |
     *     v
     * setAvailableQuantity....setTotalQuantity(available + reserved)
     *     |
     *     v
     * available == 0?....set OUT_OF_STOCK
     *     |
     *     v
     * available &lt; reorderThreshold?....publish LOW_STOCK_ALERT
     *     |
     *     v
     * else....set ACTIVE
     *     |
     *     v
     * save(product)....publish STOCK_UPDATED....return dto
     * </pre>
     *
     * @param stockUpdateDto the stock update data
     * @return ProductDto of the updated product
     */
    @Transactional
    @CacheEvict(value = "inventory-cache", allEntries = true)
    public CompletableFuture<ProductDto> updateStock(StockUpdateDto stockUpdateDto) {
        log.info("Updating stock for product ID: {}, quantity: {}", stockUpdateDto.getProductId(), stockUpdateDto.getQuantity());
        Product product = productRepository.findById(stockUpdateDto.getProductId())
            .orElseThrow(() -> new ResourceNotFoundException("Product not found with ID: " + stockUpdateDto.getProductId()));
        
        int newAvailableQuantity = product.getAvailableQuantity() + stockUpdateDto.getQuantity();
        if (newAvailableQuantity < 0) {
            throw new IllegalArgumentException("Insufficient stock available");
        }
        
        product.setAvailableQuantity(newAvailableQuantity);
        product.setTotalQuantity(newAvailableQuantity + product.getReservedQuantity());
        
        // Update product status based on stock
        if (newAvailableQuantity == 0) {
            product.setStatus(ProductStatus.OUT_OF_STOCK);
        } else if (newAvailableQuantity < product.getReorderThreshold()) {
            // Publish low stock alert
            InventoryEvent alertEvent = InventoryEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType("LOW_STOCK_ALERT")
                .productId(product.getId())
                .sku(product.getSku())
                .quantity(newAvailableQuantity)
                .availableQuantity(newAvailableQuantity)
                .timestamp(LocalDateTime.now())
                .build();
            inventoryEventProducer.publishInventoryEvent(alertEvent);
        } else {
            product.setStatus(ProductStatus.ACTIVE);
        }
        
        Product updatedProduct = productRepository.save(product);
        
        // Publish stock update event
        InventoryEvent event = InventoryEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("STOCK_UPDATED")
            .productId(updatedProduct.getId())
            .sku(updatedProduct.getSku())
            .quantity(stockUpdateDto.getQuantity())
            .availableQuantity(updatedProduct.getAvailableQuantity())
            .timestamp(LocalDateTime.now())
            .build();
        inventoryEventProducer.publishInventoryEvent(event);
        
        log.info("Stock updated successfully");
        return CompletableFuture.completedFuture(productMapper.toDto(updatedProduct));
    }

    /**
     * Resilience4j fallback invoked when {@link #updateStock(StockUpdateDto)} fails. Logs
     * the error and returns a completed future containing {@code null}.
     *
     * <pre>
     * updateStock failure (exception)
     *     |
     *     v
     * log.error("Fallback triggered for update stock")
     *     |
     *     v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param stockUpdateDto the stock update data
     * @param exception the exception that caused the failure
     * @return null
     */
    public CompletableFuture<ProductDto> updateStockFallback(StockUpdateDto stockUpdateDto, Exception exception) {
        log.error("Fallback triggered for update stock: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Atomically reserves stock for an order by acquiring a Redis distributed lock, reducing
     * available quantity, increasing reserved quantity, saving the product, publishing a
     * {@code STOCK_RESERVED} event, and releasing the lock in a {@code finally} block.
     * Throws when the lock cannot be acquired, the product is missing, or stock is insufficient.
     *
     * <pre>
     * productId, quantity
     *     |
     *     v
     * stockLockService.tryLock(productId, 10s)
     *     |
     *     v
     * lock failed?....throw IllegalStateException
     *     |
     *     v
     * try {
     *     findById....missing?....throw ResourceNotFoundException
     *         |
     *         v
     *     available &lt; quantity?....throw IllegalArgumentException
     *         |
     *         v
     *     decrement available....increment reserved....save
     *         |
     *         v
     *     publish STOCK_RESERVED....return dto
     * } finally {
     *     stockLockService.unlock(productId)
     * }
     * </pre>
     *
     * @param productId the product ID
     * @param quantity the quantity to reserve
     * @return ProductDto of the updated product
     */
    @Transactional
    @CacheEvict(value = "inventory-cache", allEntries = true)
    public CompletableFuture<ProductDto> reserveStock(Long productId, Integer quantity) {
        log.info("Reserving stock for product ID: {}, quantity: {}", productId, quantity);

        if (!stockLockService.tryLock(productId, Duration.ofSeconds(10))) {
            throw new IllegalStateException("Could not acquire stock lock for product " + productId);
        }

        try {
            Product product = productRepository.findById(productId)
                .orElseThrow(() -> new ResourceNotFoundException("Product not found with ID: " + productId));

            if (product.getAvailableQuantity() < quantity) {
                throw new IllegalArgumentException("Insufficient stock available for reservation");
            }

            product.setAvailableQuantity(product.getAvailableQuantity() - quantity);
            product.setReservedQuantity(product.getReservedQuantity() + quantity);
            Product updatedProduct = productRepository.save(product);

            InventoryEvent event = InventoryEvent.builder()
                .eventId(UUID.randomUUID().toString())
                .eventType("STOCK_RESERVED")
                .productId(updatedProduct.getId())
                .sku(updatedProduct.getSku())
                .quantity(quantity)
                .availableQuantity(updatedProduct.getAvailableQuantity())
                .timestamp(LocalDateTime.now())
                .build();
            inventoryEventProducer.publishInventoryEvent(event);

            log.info("Stock reserved successfully");
            return CompletableFuture.completedFuture(productMapper.toDto(updatedProduct));
        } finally {
            stockLockService.unlock(productId);
        }
    }

    /**
     * Resilience4j fallback invoked when {@link #reserveStock(Long, Integer)} fails. Logs
     * the error and returns a completed future containing {@code null}.
     *
     * <pre>
     * reserveStock failure (exception)
     *     |
     *     v
     * log.error("Fallback triggered for reserve stock")
     *     |
     *     v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param productId the product ID
     * @param quantity the quantity
     * @param exception the exception that caused the failure
     * @return null
     */
    public CompletableFuture<ProductDto> reserveStockFallback(Long productId, Integer quantity, Exception exception) {
        log.error("Fallback triggered for reserve stock: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }

    /**
     * Releases previously reserved stock back to available inventory (e.g. when payment
     * fails or an order is cancelled). Caps the release at the current reserved quantity,
     * skips persistence when nothing is reserved, publishes a {@code STOCK_RELEASED} event,
     * and returns the updated product DTO.
     *
     * <pre>
     * productId, quantity
     *     |
     *     v
     * findById(productId)....missing?....throw ResourceNotFoundException
     *     |
     *     v
     * releaseQty = min(quantity, reservedQuantity)
     *     |
     *     v
     * releaseQty &lt;= 0?....log warn....return current dto (no save)
     *     |
     *     v
     * increment available....decrement reserved....save
     *     |
     *     v
     * publish STOCK_RELEASED....return dto
     * </pre>
     *
     * @param productId the product ID
     * @param quantity the quantity to release
     * @return ProductDto of the updated product
     */
    @Transactional
    @CacheEvict(value = "inventory-cache", allEntries = true)
    public CompletableFuture<ProductDto> releaseStock(Long productId, Integer quantity) {
        log.info("Releasing stock for product ID: {}, quantity: {}", productId, quantity);
        Product product = productRepository.findById(productId)
            .orElseThrow(() -> new ResourceNotFoundException("Product not found with ID: " + productId));

        int releaseQty = Math.min(quantity, product.getReservedQuantity());
        if (releaseQty <= 0) {
            log.warn("No reserved stock to release for product ID: {}", productId);
            return CompletableFuture.completedFuture(productMapper.toDto(product));
        }

        product.setAvailableQuantity(product.getAvailableQuantity() + releaseQty);
        product.setReservedQuantity(product.getReservedQuantity() - releaseQty);
        Product updatedProduct = productRepository.save(product);

        InventoryEvent event = InventoryEvent.builder()
            .eventId(UUID.randomUUID().toString())
            .eventType("STOCK_RELEASED")
            .productId(updatedProduct.getId())
            .sku(updatedProduct.getSku())
            .quantity(releaseQty)
            .availableQuantity(updatedProduct.getAvailableQuantity())
            .timestamp(LocalDateTime.now())
            .build();
        inventoryEventProducer.publishInventoryEvent(event);

        log.info("Stock released successfully");
        return CompletableFuture.completedFuture(productMapper.toDto(updatedProduct));
    }

    /**
     * Resilience4j fallback invoked when {@link #releaseStock(Long, Integer)} fails. Logs
     * the error and returns a completed future containing {@code null}.
     *
     * <pre>
     * releaseStock failure (exception)
     *     |
     *     v
     * log.error("Fallback triggered for release stock")
     *     |
     *     v
     * CompletableFuture.completedFuture(null)
     * </pre>
     *
     * @param productId the product ID
     * @param quantity the quantity
     * @param exception the exception that caused the failure
     * @return null
     */
    public CompletableFuture<ProductDto> releaseStockFallback(Long productId, Integer quantity, Exception exception) {
        log.error("Fallback triggered for release stock: {}", exception.getMessage());
        return CompletableFuture.completedFuture(null);
    }
}
