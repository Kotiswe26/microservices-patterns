package com.key.userservice.mapper;

import com.key.userservice.dto.UserDto;
import com.key.userservice.dto.UserRegistrationDto;
import com.key.userservice.entity.User;
import org.springframework.stereotype.Component;

/**
 * Mapper class for converting between User entity and DTOs.
 * Provides methods to transform data between different layers.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Component
public class UserMapper {

    /**
     * Converts User entity to UserDto.
     * 
     * @param user the user entity
     * @return UserDto containing user data
     */
    public UserDto toDto(User user) {
        if (user == null) {
            return null;
        }
        
        return UserDto.builder()
            .id(user.getId())
            .username(user.getUsername())
            .email(user.getEmail())
            .firstName(user.getFirstName())
            .lastName(user.getLastName())
            .phoneNumber(user.getPhoneNumber())
            .address(user.getAddress())
            .city(user.getCity())
            .state(user.getState())
            .postalCode(user.getPostalCode())
            .country(user.getCountry())
            .active(user.getActive())
            .roles(user.getRoles())
            .build();
    }

    /**
     * Converts UserDto to User entity.
     * 
     * @param userDto the user DTO
     * @return User entity
     */
    public User toEntity(UserDto userDto) {
        if (userDto == null) {
            return null;
        }
        
        return User.builder()
            .id(userDto.getId())
            .username(userDto.getUsername())
            .email(userDto.getEmail())
            .firstName(userDto.getFirstName())
            .lastName(userDto.getLastName())
            .phoneNumber(userDto.getPhoneNumber())
            .address(userDto.getAddress())
            .city(userDto.getCity())
            .state(userDto.getState())
            .postalCode(userDto.getPostalCode())
            .country(userDto.getCountry())
            .active(userDto.getActive())
            .roles(userDto.getRoles())
            .build();
    }

    /**
     * Converts UserRegistrationDto to User entity.
     * 
     * @param registrationDto the user registration DTO
     * @return User entity
     */
    public User toEntity(UserRegistrationDto registrationDto) {
        if (registrationDto == null) {
            return null;
        }
        
        return User.builder()
            .username(registrationDto.getUsername())
            .email(registrationDto.getEmail())
            .password(registrationDto.getPassword())
            .firstName(registrationDto.getFirstName())
            .lastName(registrationDto.getLastName())
            .phoneNumber(registrationDto.getPhoneNumber())
            .address(registrationDto.getAddress())
            .city(registrationDto.getCity())
            .state(registrationDto.getState())
            .postalCode(registrationDto.getPostalCode())
            .country(registrationDto.getCountry())
            .active(true)
            .roles(registrationDto.getRoles() != null ? registrationDto.getRoles() : "ROLE_CUSTOMER")
            .build();
    }
}
