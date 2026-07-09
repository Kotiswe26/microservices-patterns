package com.key.inventoryservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.kafka.annotation.EnableKafka;

/**
 * Main application class for Inventory Service.
 * Manages product inventory including stock levels, reservations, and restocking.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@SpringBootApplication
@EnableFeignClients
@EnableKafka
@EnableCaching
public class InventoryServiceApplication {

    /**
     * Main method to start the Inventory Service application.
     * 
     * @param args command line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(InventoryServiceApplication.class, args);
    }
}
