package com.key.cartservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.kafka.annotation.EnableKafka;

/**
 * Main application class for Cart Service.
 * Manages shopping cart operations including adding, updating, and removing items.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@SpringBootApplication
@EnableFeignClients
@EnableKafka
@EnableCaching
public class CartServiceApplication {

    /**
     * Main method to start the Cart Service application.
     * 
     * @param args command line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(CartServiceApplication.class, args);
    }
}
