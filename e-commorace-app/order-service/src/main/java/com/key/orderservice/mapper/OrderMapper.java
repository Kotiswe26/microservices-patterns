package com.key.orderservice.mapper;

import com.key.orderservice.dto.CreateOrderDto;
import com.key.orderservice.dto.OrderDto;
import com.key.orderservice.dto.OrderItemDto;
import com.key.orderservice.entity.Order;
import com.key.orderservice.entity.OrderItem;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * Mapper class for converting between Order/OrderItem entities and DTOs.
 * Provides methods to transform data between different layers.
 * 
 * @author E-Commerce Platform
 * @version 1.0.0
 */
@Component
public class OrderMapper {

    /**
     * Converts Order entity to OrderDto.
     * 
     * @param order the order entity
     * @return OrderDto containing order data
     */
    public OrderDto toDto(Order order) {
        if (order == null) {
            return null;
        }
        
        List<OrderItemDto> itemDtos = order.getItems().stream()
            .map(this::toDto)
            .collect(Collectors.toList());
        
        return OrderDto.builder()
            .id(order.getId())
            .orderNumber(order.getOrderNumber())
            .userId(order.getUserId())
            .totalAmount(order.getTotalAmount())
            .status(order.getStatus())
            .shippingAddress(order.getShippingAddress())
            .shippingCity(order.getShippingCity())
            .shippingState(order.getShippingState())
            .shippingPostalCode(order.getShippingPostalCode())
            .shippingCountry(order.getShippingCountry())
            .paymentId(order.getPaymentId())
            .invoiceId(order.getInvoiceId())
            .items(itemDtos)
            .build();
    }

    /**
     * Converts OrderItem entity to OrderItemDto.
     * 
     * @param item the order item entity
     * @return OrderItemDto containing order item data
     */
    public OrderItemDto toDto(OrderItem item) {
        if (item == null) {
            return null;
        }
        
        return OrderItemDto.builder()
            .id(item.getId())
            .orderId(item.getOrder() != null ? item.getOrder().getId() : null)
            .productId(item.getProductId())
            .productName(item.getProductName())
            .price(item.getPrice())
            .quantity(item.getQuantity())
            .totalPrice(item.getTotalPrice())
            .build();
    }

    /**
     * Converts CreateOrderDto to Order entity.
     * 
     * @param createOrderDto the create order DTO
     * @return Order entity
     */
    public Order toEntity(CreateOrderDto createOrderDto) {
        if (createOrderDto == null) {
            return null;
        }
        
        return Order.builder()
            .orderNumber(generateOrderNumber())
            .userId(createOrderDto.getUserId())
            .totalAmount(0.0)
            .status(com.key.orderservice.entity.OrderStatus.PENDING)
            .shippingAddress(createOrderDto.getShippingAddress())
            .shippingCity(createOrderDto.getShippingCity())
            .shippingState(createOrderDto.getShippingState())
            .shippingPostalCode(createOrderDto.getShippingPostalCode())
            .shippingCountry(createOrderDto.getShippingCountry())
            .build();
    }

    /**
     * Converts OrderItemDto to OrderItem entity.
     * 
     * @param itemDto the order item DTO
     * @param order the order entity
     * @return OrderItem entity
     */
    public OrderItem toEntity(OrderItemDto itemDto, Order order) {
        if (itemDto == null) {
            return null;
        }
        
        return OrderItem.builder()
            .order(order)
            .productId(itemDto.getProductId())
            .productName(itemDto.getProductName())
            .price(itemDto.getPrice())
            .quantity(itemDto.getQuantity())
            .build();
    }

    /**
     * Generates a unique order number.
     * 
     * @return unique order number
     */
    private String generateOrderNumber() {
        return "ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
    }
}
