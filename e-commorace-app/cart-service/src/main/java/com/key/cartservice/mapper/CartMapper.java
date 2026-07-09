package com.key.cartservice.mapper;

import com.key.cartservice.dto.CartDto;
import com.key.cartservice.dto.CartItemDto;
import com.key.cartservice.entity.Cart;
import com.key.cartservice.entity.CartItem;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.stream.Collectors;

/**
 * Mapper class for converting between Cart/CartItem entities and DTOs.
 * Provides methods to transform data between different layers.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Component
public class CartMapper {

    /**
     * Converts Cart entity to CartDto.
     * 
     * @param cart the cart entity
     * @return CartDto containing cart data
     */
    public CartDto toDto(Cart cart) {
        if (cart == null) {
            return null;
        }
        
        List<CartItemDto> itemDtos = cart.getItems().stream()
            .map(this::toDto)
            .collect(Collectors.toList());
        
        return CartDto.builder()
            .id(cart.getId())
            .userId(cart.getUserId())
            .totalPrice(cart.getTotalPrice())
            .totalItems(cart.getTotalItems())
            .items(itemDtos)
            .build();
    }

    /**
     * Converts CartItem entity to CartItemDto.
     * 
     * @param item the cart item entity
     * @return CartItemDto containing cart item data
     */
    public CartItemDto toDto(CartItem item) {
        if (item == null) {
            return null;
        }
        
        return CartItemDto.builder()
            .id(item.getId())
            .cartId(item.getCart() != null ? item.getCart().getId() : null)
            .productId(item.getProductId())
            .productName(item.getProductName())
            .price(item.getPrice())
            .quantity(item.getQuantity())
            .totalPrice(item.getTotalPrice())
            .build();
    }

    /**
     * Converts CartItemDto to CartItem entity.
     * 
     * @param itemDto the cart item DTO
     * @param cart the cart entity
     * @return CartItem entity
     */
    public CartItem toEntity(CartItemDto itemDto, Cart cart) {
        if (itemDto == null) {
            return null;
        }
        
        return CartItem.builder()
            .cart(cart)
            .productId(itemDto.getProductId())
            .productName(itemDto.getProductName())
            .price(itemDto.getPrice())
            .quantity(itemDto.getQuantity())
            .build();
    }
}
