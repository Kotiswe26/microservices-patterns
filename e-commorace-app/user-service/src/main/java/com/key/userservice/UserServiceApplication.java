package com.key.userservice;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.kafka.annotation.EnableKafka;

/**
 * Main application class for User Service.
 * Manages user-related operations including registration, authentication, and profile management.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@EnableKafka
@EnableCaching
@EnableFeignClients
@SpringBootApplication
public class UserServiceApplication {

    /**
     * Main method to start the User Service application.
     * 
     * @param args command line arguments
     */
    public static void main(String[] args) {
        SpringApplication.run(UserServiceApplication.class, args);
    }
}
