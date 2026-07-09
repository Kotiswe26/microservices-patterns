package com.key.inventoryservice.mapper;

import com.key.inventoryservice.dto.CreateProductDto;
import com.key.inventoryservice.dto.ProductDto;
import com.key.inventoryservice.entity.Product;
import org.springframework.stereotype.Component;

/**
 * Mapper class for converting between Product entity and DTOs.
 * Provides methods to transform data between different layers.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Component
public class ProductMapper {

    /**
     * Converts Product entity to ProductDto.
     * 
     * @param product the product entity
     * @return ProductDto containing product data
     */
    public ProductDto toDto(Product product) {
        if (product == null) {
            return null;
        }
        
        return ProductDto.builder()
            .id(product.getId())
            .sku(product.getSku())
            .name(product.getName())
            .description(product.getDescription())
            .category(product.getCategory())
            .price(product.getPrice())
            .availableQuantity(product.getAvailableQuantity())
            .reservedQuantity(product.getReservedQuantity())
            .totalQuantity(product.getTotalQuantity())
            .reorderThreshold(product.getReorderThreshold())
            .status(product.getStatus())
            .build();
    }

    /**
     * Converts CreateProductDto to Product entity.
     * 
     * @param createProductDto the create product DTO
     * @return Product entity
     */
    public Product toEntity(CreateProductDto createProductDto) {
        if (createProductDto == null) {
            return null;
        }
        
        int quantity = createProductDto.getQuantity();
        int reorderThreshold = createProductDto.getReorderThreshold() != null ? createProductDto.getReorderThreshold() : 10;
        
        return Product.builder()
            .sku(createProductDto.getSku())
            .name(createProductDto.getName())
            .description(createProductDto.getDescription())
            .category(createProductDto.getCategory())
            .price(createProductDto.getPrice())
            .availableQuantity(quantity)
            .reservedQuantity(0)
            .totalQuantity(quantity)
            .reorderThreshold(reorderThreshold)
            .status(com.key.inventoryservice.entity.ProductStatus.ACTIVE)
            .build();
    }
}
