package com.key.inventoryservice.config;

import com.key.inventoryservice.entity.Product;
import com.key.inventoryservice.entity.ProductStatus;
import com.key.inventoryservice.repository.ProductRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class DemoProductInitializer implements ApplicationRunner {

    private final ProductRepository productRepository;

    @Override
    public void run(ApplicationArguments args) {
        if (productRepository.count() > 0) {
            return;
        }

        seed("SKU-001", "Wireless Headphones", "Premium noise-cancelling headphones", "Electronics", 149.99, 50);
        seed("SKU-002", "Smart Watch", "Fitness tracking with heart-rate monitor", "Electronics", 199.99, 30);
        seed("SKU-003", "Running Shoes", "Lightweight shoes for daily training", "Sports", 89.99, 100);
        seed("SKU-004", "Coffee Maker", "Programmable brew with thermal carafe", "Home", 79.99, 40);
        seed("SKU-005", "Backpack", "Water-resistant laptop backpack", "Accessories", 59.99, 75);
        seed("SKU-006", "Desk Lamp", "LED lamp with adjustable brightness", "Home", 39.99, 60);

        log.info("Seeded demo products in inventory-service");
    }

    private void seed(String sku, String name, String description, String category,
                      double price, int quantity) {
        productRepository.save(Product.builder()
                .sku(sku)
                .name(name)
                .description(description)
                .category(category)
                .price(price)
                .totalQuantity(quantity)
                .availableQuantity(quantity)
                .reservedQuantity(0)
                .reorderThreshold(5)
                .status(ProductStatus.ACTIVE)
                .build());
    }
}
