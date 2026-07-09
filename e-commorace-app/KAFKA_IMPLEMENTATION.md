# Kafka Implementation in E-Commerce Application

> **Last updated:** June 2026 — synced with codebase. ~~Strikethrough~~ = superseded / historical.  
> **Saga flow detail:** [`docs/saga-flow.md`](docs/saga-flow.md)

## Table of Contents

1. [Overview](#overview)
2. [Kafka Infrastructure](#kafka-infrastructure)
3. [Current Implementation — Producers & Consumers](#current-implementation--producers--consumers)
4. [Transactional Outbox (Saga Services)](#transactional-outbox-saga-services)
5. [Idempotency & Dead Letter Topics](#idempotency--dead-letter-topics)
6. [Full Event-Driven Architecture (Current)](#full-event-driven-architecture-current)
7. [Topic Reference Table](#topic-reference-table)
8. [How to Verify Kafka Is Working](#how-to-verify-kafka-is-working)
9. [Historical: Consumer Implementation Guide](#historical-consumer-implementation-guide)
10. [Common Mistakes](#common-mistakes)

---

## Overview

Kafka is **fully implemented** for the order saga (producers, consumers, outbox, idempotency, DLT, compensation).

| Component | Status |
|-----------|--------|
| Kafka + Zookeeper server (Docker + K8s) | ✅ Running |
| `@EnableKafka` on consumer/producer services | ✅ Done |
| Kafka producer + consumer config | ✅ All saga services |
| Transactional outbox (order, payment, invoice, delivery) | ✅ `outbox_events` + scheduled publisher |
| `@KafkaListener` saga consumers | ✅ See table below |
| Idempotency (`processed_events`) | ✅ payment, invoice, delivery, inventory, order-service |
| Dead letter topics (`<topic>.DLT`) | ✅ `DefaultErrorHandler` + 3 retries |
| notification-service (email log side effects) | ✅ Multiple consumers |
| Checkout orchestration | ✅ UI calls `POST /api/orders` only; Kafka drives payment → invoice + delivery |

**Saga consumer inventory:**

| Service | Class | Topic | Group | Action |
|---------|-------|-------|-------|--------|
| payment-service | `OrderEventConsumer` | `order-events` | `payment-service-group` | Auto payment on `ORDER_CREATED` |
| order-service | `PaymentEventConsumer` | `payment-events` | `order-service-group` | CONFIRMED / compensation |
| order-service | `InvoiceEventConsumer` | `invoice-events` | `order-service-saga-group` | Saga step / compensate |
| order-service | `DeliveryEventConsumer` | `delivery-events` | `order-service-group` | Saga step / ship / deliver |
| order-service | `OrderSagaEventConsumer` | `order-events` | `order-service-saga-order-group` | Mark saga COMPENSATED |
| invoice-service | `PaymentEventConsumer` | `payment-events` | `invoice-service-group` | Create invoice |
| delivery-service | `PaymentEventConsumer` | `payment-events` | `delivery-service-group` | Create delivery |
| inventory-service | `OrderEventConsumer` | `order-events` | `inventory-service-order-group` | Release stock on `ORDER_CANCELLED` |
| notification-service | `*EventConsumer` (×6) | various | various | Log email/SMS notifications |

**Still open:** `events-common` shared module (optional), Avro/schema registry, automated saga E2E tests in CI.

---

## Kafka Infrastructure

### Kubernetes — `k8s/kafka-deployment.yaml`

| Component | Image | Port | Notes |
|-----------|-------|------|-------|
| Zookeeper | `confluentinc/cp-zookeeper:7.5.0` | 2181 | Required by Kafka for cluster coordination |
| Kafka broker | `confluentinc/cp-kafka:7.5.0` | 9092 | Single-node, `KAFKA_AUTO_CREATE_TOPICS_ENABLE: true` |

Resources allocated (Kubernetes):
```
Zookeeper: requests 384Mi/250m CPU — limits 768Mi/500m CPU
Kafka:     requests 768Mi/750m CPU — limits 1.5Gi/1500m CPU
```

Kafka is configured with `KAFKA_AUTO_CREATE_TOPICS_ENABLE: true`, meaning topics are created
automatically the first time a producer sends a message. No manual topic creation is needed.

### Docker Compose — `docker-compose.yml`

```yaml
kafka:
  image: confluentinc/cp-kafka:7.5.0
  ports: "9092:9092"
  KAFKA_ADVERTISED_LISTENERS: PLAINTEXT://kafka:29092,PLAINTEXT_HOST://localhost:9092
```

All 7 service containers set `SPRING_KAFKA_BOOTSTRAP_SERVERS: kafka:9092` via the `environment` block.

---

## Current Implementation — Producers & Consumers

> **Note:** Saga-critical publishers use **transactional outbox** (not direct `KafkaTemplate.send` in the same request). See [Transactional Outbox](#transactional-outbox-saga-services).

### How saga producers work (outbox pattern)

**order-service** — `OutboxService.enqueueOrderEvent()` in same `@Transactional` as order save; `OutboxPublisher` polls every 3s.

**payment / invoice / delivery** — `*EventProducer.publish*Event()` → `OutboxService.enqueue*Event()` → `OutboxPublisher`.

~~Direct `KafkaTemplate.send` in producer (legacy doc below)~~ — replaced by outbox for saga services.

### How Every Producer Works (legacy direct publish — user/cart/inventory still direct)

All 7 producers follow exactly the same pattern. Here is `OrderEventProducer` as the example:

**File:** `order-service/src/main/java/com/key/orderservice/producer/OrderEventProducer.java`

```java
@Slf4j
@Service
@RequiredArgsConstructor
public class OrderEventProducer {

    private final KafkaTemplate<String, OrderEvent> kafkaTemplate;

    @Value("${spring.kafka.topic.order-events:order-events}")
    private String orderEventsTopic;

    public void publishOrderEvent(OrderEvent event) {
        try {
            kafkaTemplate.send(orderEventsTopic, event.getOrderId().toString(), event);
        } catch (Exception e) {
            throw new RuntimeException("Failed to publish order event", e);
        }
    }
}
```

**Key points:**
- Topic name comes from `application.yml` property; falls back to `order-events` if not set.
- The Kafka message **key** is the entity ID (e.g., `orderId.toString()`). This ensures all events for the same order go to the same partition, preserving event ordering per entity.
- Value is serialized as JSON using `JsonSerializer` (configured in `application.yml`).

**Kafka producer config in every service `application.yml`:**
```yaml
spring:
  kafka:
    bootstrap-servers: ${SPRING_KAFKA_BOOTSTRAP_SERVERS:localhost:9092}
    producer:
      key-serializer: org.apache.kafka.common.serialization.StringSerializer
      value-serializer: org.springframework.kafka.support.serializer.JsonSerializer
      properties:
        spring.json.trusted.packages: "*"
    consumer:
      group-id: <service-name>-group
      key-deserializer: org.apache.kafka.common.serialization.StringDeserializer
      value-deserializer: org.springframework.kafka.support.serializer.JsonDeserializer
      properties:
        spring.json.trusted.packages: "*"
        spring.json.type.mapping: "<event-alias>:<full.class.Name>"
```

---

### Service-by-Service: Topics and Event Types Published

#### user-service

**Topic:** `user-events`
**Producer:** `UserEventProducer.java`
**Event class:** `UserEvent.java`

| Triggered by method | Event type published | Fields in event |
|---------------------|---------------------|-----------------|
| `registerUser()` | `CREATED` | eventId, userId, username, email, timestamp |
| `updateUser()` | `UPDATED` | eventId, userId, username, email, timestamp |
| `deleteUser()` | `DELETED` | eventId, userId, username, email, timestamp |

---

#### cart-service

**Topic:** `cart-events`
**Producer:** `CartEventProducer.java`
**Event class:** `CartEvent.java`

| Triggered by method | Event type published | Fields in event |
|---------------------|---------------------|-----------------|
| `addItemToCart()` | `ITEM_ADDED` | eventId, cartId, userId, productId, quantity, timestamp |
| `updateCartItem()` | `ITEM_UPDATED` | eventId, cartId, userId, productId, quantity, timestamp |
| `removeItemFromCart()` | `ITEM_REMOVED` | eventId, cartId, userId, productId, quantity, timestamp |
| `clearCart()` | `CART_CLEARED` | eventId, cartId, userId, timestamp |

---

#### order-service

**Topic:** `order-events`
**Producer:** `OrderEventProducer.java`
**Event class:** `OrderEvent.java`

| Triggered by method | Event type published | Fields in event |
|---------------------|---------------------|-----------------|
| `createOrder()` | `ORDER_CREATED` | eventId, orderId, orderNumber, userId, status, totalAmount, timestamp |
| `updateOrderStatus()` | `ORDER_CONFIRMED` / `ORDER_SHIPPED` / etc. | eventId, orderId, orderNumber, userId, status, totalAmount, timestamp |

---

#### payment-service

**Topic:** `payment-events`
**Producer:** `PaymentEventProducer.java`
**Event class:** `PaymentEvent.java`

| Triggered by method | Event type published | Fields in event |
|---------------------|---------------------|-----------------|
| `createPayment()` | `PAYMENT_COMPLETED` or `PAYMENT_FAILED` | eventId, paymentId, transactionId, orderId, userId, amount, status, timestamp |
| `refundPayment()` | `PAYMENT_REFUNDED` | eventId, paymentId, transactionId, orderId, userId, amount, status, timestamp |

---

#### invoice-service

**Topic:** `invoice-events`
**Producer:** `InvoiceEventProducer.java`
**Event class:** `InvoiceEvent.java`

| Triggered by method | Event type published | Fields in event |
|---------------------|---------------------|-----------------|
| `createInvoice()` | `INVOICE_CREATED` | eventId, invoiceId, invoiceNumber, orderId, userId, amount, status, timestamp |
| `issueInvoice()` | `INVOICE_ISSUED` | eventId, invoiceId, invoiceNumber, orderId, userId, amount, status, timestamp |
| `markAsPaid()` | `INVOICE_PAID` | eventId, invoiceId, invoiceNumber, orderId, userId, amount, status, timestamp |

---

#### inventory-service

**Topic:** `inventory-events`
**Producer:** `InventoryEventProducer.java`
**Event class:** `InventoryEvent.java`

| Triggered by method | Event type published | Fields in event |
|---------------------|---------------------|-----------------|
| `createProduct()` | `STOCK_UPDATED` | eventId, productId, sku, quantity, availableQuantity, timestamp |
| `updateStock()` | `STOCK_UPDATED` or `LOW_STOCK_ALERT` | eventId, productId, sku, quantity, availableQuantity, timestamp |
| `reserveStock()` | `STOCK_RESERVED` | eventId, productId, sku, quantity, availableQuantity, timestamp |

---

#### delivery-service

**Topic:** `delivery-events`
**Producer:** `DeliveryEventProducer.java`
**Event class:** `DeliveryEvent.java`

| Triggered by method | Event type published | Fields in event |
|---------------------|---------------------|-----------------|
| `createDelivery()` | `DELIVERY_CREATED` | eventId, deliveryId, trackingNumber, orderId, userId, status, timestamp |
| `updateDeliveryStatus()` | `DELIVERY_SHIPPED` / `DELIVERY_IN_TRANSIT` / `DELIVERY_DELIVERED` / `DELIVERY_CANCELLED` | eventId, deliveryId, trackingNumber, orderId, userId, status, timestamp |

---

### ~~The Critical Gap — No Consumers Exist Anywhere~~ ✅ Resolved (June 2026)

~~Searching the codebase previously showed zero `@KafkaListener` methods.~~ **19 consumer classes** now exist — see [Overview](#overview) table.

Stock reservation on order create uses **Feign** (sync) before `ORDER_CREATED`; stock **release** on cancel uses **inventory-service** consumer on `ORDER_CANCELLED`.

---

## Transactional Outbox (Saga Services)

| Service | Table | Publisher | Poll interval |
|---------|-------|-----------|---------------|
| order-service | `outbox_events` | `OutboxPublisher` | 3s |
| payment-service | `outbox_events` | `OutboxPublisher` | 3s |
| invoice-service | `outbox_events` | `OutboxPublisher` | 3s |
| delivery-service | `outbox_events` | `OutboxPublisher` | 3s |

---

## Idempotency & Dead Letter Topics

- **Idempotency:** `processed_events` table; consumers skip duplicate `eventId`
- **DLT:** `KafkaConsumerConfig` → `DefaultErrorHandler` + `FixedBackOff(1000L, 3L)` → `<topic>.DLT`

---

## ~~What Kafka Is Doing Right Now (Reality Check)~~ — Updated

Checkout flow is **event-driven**: `POST /api/orders` → outbox `ORDER_CREATED` → payment → `PAYMENT_COMPLETED` → invoice + delivery in parallel → order `CONFIRMED`. Failures trigger compensation (see `docs/saga-flow.md`).

---

## Historical: Consumer Implementation Guide

> **Status:** All consumers below are **implemented**. This section is kept as a reference for how they were designed. See actual files under `*/consumer/` packages.

### ~~Consumer 1 — payment-service listens to order-events~~ ✅ Implemented

#### Why

Today a payment is created manually via `POST /api/payments`. In an event-driven system,
when an order is created (`ORDER_CREATED` event), the payment-service should automatically
initiate a payment — no manual call needed.

#### Flow

```mermaid
sequenceDiagram
    participant Client
    participant OrderSvc["order-service"]
    participant Kafka["Kafka\norder-events"]
    participant PaymentSvc["payment-service"]

    Client->>OrderSvc: POST /api/orders
    OrderSvc->>OrderSvc: save order to MySQL
    OrderSvc->>Kafka: publish ORDER_CREATED event\n{orderId, userId, totalAmount}
    Note over Client,OrderSvc: Client gets 200 OK immediately

    Kafka-->>PaymentSvc: ORDER_CREATED event (async)
    PaymentSvc->>PaymentSvc: createPayment(orderId, userId, amount)
    PaymentSvc->>Kafka: publish PAYMENT_COMPLETED event
```

#### New file to create

```
payment-service/src/main/java/com/key/paymentservice/consumer/OrderEventConsumer.java
```

```java
package com.key.paymentservice.consumer;

import com.key.paymentservice.dto.CreatePaymentDto;
import com.key.paymentservice.event.OrderEvent;
import com.key.paymentservice.service.PaymentService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventConsumer {

    private final PaymentService paymentService;

    @KafkaListener(
        topics = "order-events",
        groupId = "payment-service-group",
        containerFactory = "kafkaListenerContainerFactory"
    )
    public void handleOrderEvent(OrderEvent event) {
        log.info("Received order event: {} for order: {}", event.getEventType(), event.getOrderId());

        if ("ORDER_CREATED".equals(event.getEventType())) {
            log.info("Auto-initiating payment for order: {}", event.getOrderId());
            CreatePaymentDto paymentDto = CreatePaymentDto.builder()
                .orderId(event.getOrderId())
                .userId(event.getUserId())
                .amount(event.getTotalAmount())
                .build();
            paymentService.createPayment(paymentDto);
        }
    }
}
```

#### Changes to `payment-service/src/main/resources/application.yml`

Add the `OrderEvent` type mapping to the existing consumer properties:

```yaml
spring:
  kafka:
    consumer:
      group-id: payment-service-group
      properties:
        spring.json.type.mapping: >
          payment-event:com.key.paymentservice.event.PaymentEvent,
          order-event:com.key.orderservice.event.OrderEvent
```

> **Note:** The `OrderEvent` class must either be copied into `payment-service`'s own package or
> shared via a common library. The cleanest approach is to create a shared `events-common` module.
> See [Shared Events Module](#shared-events-module) at the end.

---

### ~~Consumer 2 — inventory-service listens to order-events~~ ✅ Implemented (partial)

> **Current behavior:** Stock **reservation** on checkout uses **Feign** from `order-service` → `inventory-service` (sync). The Kafka consumer handles **`ORDER_CANCELLED` only** — releases stock via Feign `OrderClient` + idempotency. See `inventory-service/.../consumer/OrderEventConsumer.java`.

#### Flow

```mermaid
sequenceDiagram
    participant Kafka["Kafka\norder-events"]
    participant InvSvc["inventory-service"]
    participant MySQL["inventory MySQL"]

    Kafka-->>InvSvc: ORDER_CREATED\n{orderId, items:[{productId, quantity}]}
    InvSvc->>MySQL: reserve stock for each product
    InvSvc->>Kafka: publish STOCK_RESERVED event

    Note over InvSvc: If stock insufficient:
    InvSvc->>Kafka: publish STOCK_RESERVATION_FAILED event
```

#### New file to create

```
inventory-service/src/main/java/com/key/inventoryservice/consumer/OrderEventConsumer.java
```

```java
package com.key.inventoryservice.consumer;

import com.key.inventoryservice.event.OrderEvent;
import com.key.inventoryservice.service.InventoryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class OrderEventConsumer {

    private final InventoryService inventoryService;

    @KafkaListener(
        topics = "order-events",
        groupId = "inventory-service-group"
    )
    public void handleOrderEvent(OrderEvent event) {
        log.info("Received order event: {} for order: {}", event.getEventType(), event.getOrderId());

        if ("ORDER_CREATED".equals(event.getEventType())) {
            // Reserve stock for each item in the order
            // Note: OrderEvent needs an 'items' list field added for this to work fully
            log.info("Reserving stock for order: {}", event.getOrderId());
            // inventoryService.reserveStockForOrder(event.getOrderId(), event.getItems());
        }

        if ("ORDER_CANCELLED".equals(event.getEventType())) {
            // Release reserved stock
            log.info("Releasing reserved stock for cancelled order: {}", event.getOrderId());
            // inventoryService.releaseReservedStock(event.getOrderId());
        }
    }
}
```

> **Note:** `OrderEvent` currently does not carry the list of items. `OrderEvent.java` in
> `order-service` needs an `items` field added (list of `{productId, quantity}`). This is
> a required change to `OrderEvent` for this consumer to function fully.

---

### ~~Consumer 3 — invoice-service listens to payment-events~~ ✅ Implemented

> **Current behavior:** `PaymentEventConsumer` creates invoice on `PAYMENT_COMPLETED` via outbox-driven events; idempotency + DLT. See `invoice-service/.../consumer/PaymentEventConsumer.java`.

An invoice should be generated automatically when payment is completed. Today `POST /api/invoices`
is called manually after payment. This consumer triggers invoice creation on `PAYMENT_COMPLETED`.

#### Flow

```mermaid
sequenceDiagram
    participant Kafka["Kafka\npayment-events"]
    participant InvSvc["invoice-service"]
    participant MySQL["invoice MySQL"]

    Kafka-->>InvSvc: PAYMENT_COMPLETED\n{paymentId, orderId, userId, amount}
    InvSvc->>MySQL: create invoice record
    InvSvc->>Kafka: publish INVOICE_CREATED event

    Kafka-->>InvSvc: PAYMENT_REFUNDED\n{paymentId, orderId, userId, amount}
    InvSvc->>MySQL: mark invoice as cancelled
    InvSvc->>Kafka: publish INVOICE_CANCELLED event
```

#### New file to create

```
invoice-service/src/main/java/com/key/invoiceservice/consumer/PaymentEventConsumer.java
```

```java
package com.key.invoiceservice.consumer;

import com.key.invoiceservice.dto.CreateInvoiceDto;
import com.key.invoiceservice.event.PaymentEvent;
import com.key.invoiceservice.service.InvoiceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventConsumer {

    private final InvoiceService invoiceService;

    @KafkaListener(
        topics = "payment-events",
        groupId = "invoice-service-group"
    )
    public void handlePaymentEvent(PaymentEvent event) {
        log.info("Received payment event: {} for payment: {}", event.getEventType(), event.getPaymentId());

        if ("PAYMENT_COMPLETED".equals(event.getEventType())) {
            log.info("Auto-creating invoice for order: {}", event.getOrderId());
            CreateInvoiceDto invoiceDto = CreateInvoiceDto.builder()
                .orderId(event.getOrderId())
                .userId(event.getUserId())
                .amount(event.getAmount())
                .build();
            invoiceService.createInvoice(invoiceDto);
        }

        if ("PAYMENT_REFUNDED".equals(event.getEventType())) {
            log.info("Cancelling invoice for refunded order: {}", event.getOrderId());
            // invoiceService.cancelInvoiceByOrderId(event.getOrderId());
        }
    }
}
```

---

### ~~Consumer 4 — delivery-service listens to payment-events~~ ✅ Implemented

> **Current behavior:** `PaymentEventConsumer` creates delivery on `PAYMENT_COMPLETED`; idempotency + DLT. See `delivery-service/.../consumer/PaymentEventConsumer.java`.

A delivery should be created automatically once payment is confirmed. Today `POST /api/delivery`
is called manually. This consumer triggers delivery creation on `PAYMENT_COMPLETED`.

#### Flow

```mermaid
sequenceDiagram
    participant Kafka["Kafka\npayment-events"]
    participant DelSvc["delivery-service"]
    participant MySQL["delivery MySQL"]

    Kafka-->>DelSvc: PAYMENT_COMPLETED\n{orderId, userId}
    DelSvc->>MySQL: create delivery record
    DelSvc->>Kafka: publish DELIVERY_CREATED event
```

#### New file to create

```
delivery-service/src/main/java/com/key/deliveryservice/consumer/PaymentEventConsumer.java
```

```java
package com.key.deliveryservice.consumer;

import com.key.deliveryservice.dto.CreateDeliveryDto;
import com.key.deliveryservice.event.PaymentEvent;
import com.key.deliveryservice.service.DeliveryService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class PaymentEventConsumer {

    private final DeliveryService deliveryService;

    @KafkaListener(
        topics = "payment-events",
        groupId = "delivery-service-group"
    )
    public void handlePaymentEvent(PaymentEvent event) {
        log.info("Received payment event: {} for payment: {}", event.getEventType(), event.getPaymentId());

        if ("PAYMENT_COMPLETED".equals(event.getEventType())) {
            log.info("Auto-creating delivery for order: {}", event.getOrderId());
            CreateDeliveryDto deliveryDto = CreateDeliveryDto.builder()
                .orderId(event.getOrderId())
                .userId(event.getUserId())
                .build();
            deliveryService.createDelivery(deliveryDto);
        }
    }
}
```

---

### ~~Consumer 5 — notification-service listens to all events~~ ✅ Implemented

> **Current behavior:** Six consumers log email/SMS side effects for user, order, payment, invoice, delivery, and inventory events. Service runs in Docker Compose; K8s deploy optional.

A notification service can listen to key business events across all topics and send
emails / SMS / push notifications to users. This is a cross-cutting concern that should
NOT be baked into any single service.

#### Events it should subscribe to

| Topic | Event | Notification action |
|-------|-------|---------------------|
| `order-events` | `ORDER_CREATED` | Email: "Your order #xxx has been placed" |
| `payment-events` | `PAYMENT_COMPLETED` | Email: "Payment confirmed for order #xxx" |
| `payment-events` | `PAYMENT_FAILED` | Email: "Payment failed — please retry" |
| `delivery-events` | `DELIVERY_SHIPPED` | Email + SMS: "Your order has shipped — tracking: xxx" |
| `delivery-events` | `DELIVERY_DELIVERED` | Email: "Your order has been delivered" |
| `invoice-events` | `INVOICE_ISSUED` | Email: "Invoice #xxx is available for download" |
| `inventory-events` | `LOW_STOCK_ALERT` | Internal alert: "Product xxx is low on stock" |

#### New service to create

```
notification-service/   (new Spring Boot module)
  src/main/java/com/key/notificationservice/
    NotificationServiceApplication.java
    consumer/
      OrderEventConsumer.java
      PaymentEventConsumer.java
      DeliveryEventConsumer.java
      InvoiceEventConsumer.java
      InventoryEventConsumer.java
    service/
      EmailNotificationService.java
```

This service only has Kafka consumers — no REST API, no database. It reacts to events and calls
an email/SMS provider (e.g., JavaMailSender, Twilio, Firebase).

---

### ~~Consumer 6 — Dead Letter Queue (error handling)~~ ✅ Implemented

> **Current behavior:** `DefaultErrorHandler` with 3 retries publishes to `<topic>.DLT` on saga services. See each service's `KafkaConsumerConfig`.

When a `@KafkaListener` method throws an exception (e.g., database is down when processing
an order event), Spring Kafka retries the message. After a configurable number of retries,
the message is sent to a **Dead Letter Topic (DLT)** instead of being lost.

Without DLT, failed messages are silently dropped.

#### What to configure (in every consumer service `application.yml`)

```yaml
spring:
  kafka:
    consumer:
      group-id: payment-service-group
      auto-offset-reset: earliest
      enable-auto-commit: false   # manual acknowledgment
    listener:
      ack-mode: MANUAL_IMMEDIATE
```

#### New config class in each consumer service

```
<service>/src/main/java/<package>/config/KafkaConsumerConfig.java
```

```java
@Configuration
public class KafkaConsumerConfig {

    @Bean
    public DefaultErrorHandler errorHandler(KafkaTemplate<String, Object> kafkaTemplate) {
        // Retry 3 times with 1-second backoff, then send to DLT
        DeadLetterPublishingRecoverer recoverer =
            new DeadLetterPublishingRecoverer(kafkaTemplate);

        FixedBackOff backOff = new FixedBackOff(1000L, 3L);  // 1s interval, 3 retries
        return new DefaultErrorHandler(recoverer, backOff);
    }
}
```

Dead letter topic naming convention: `<original-topic>.DLT`
- `order-events.DLT`
- `payment-events.DLT`
- `inventory-events.DLT`

A separate monitoring job or alert can read `.DLT` topics and notify developers of processing failures.

---

## Full Event-Driven Architecture (Current)

```mermaid
flowchart TB
    Client["Postman / Browser"]

    subgraph Step1["Step 1 — User creates order"]
        OS["order-service\nPOST /api/orders"]
    end

    subgraph Step2["Step 2 — Triggered by ORDER_CREATED"]
        PS["payment-service\nOrderEventConsumer\nauto-initiates payment"]
        INV["inventory-service\nOrderEventConsumer\nauto-reserves stock"]
    end

    subgraph Step3["Step 3 — Triggered by PAYMENT_COMPLETED"]
        IS["invoice-service\nPaymentEventConsumer\nauto-creates invoice"]
        DS["delivery-service\nPaymentEventConsumer\nauto-creates delivery"]
        NS1["notification-service\nPaymentEventConsumer\nemail: payment confirmed"]
    end

    subgraph Step4["Step 4 — Triggered by DELIVERY_SHIPPED"]
        NS2["notification-service\nDeliveryEventConsumer\nemail + SMS: order shipped"]
    end

    subgraph Kafka["Kafka Topics"]
        T1["order-events"]
        T2["payment-events"]
        T3["invoice-events"]
        T4["delivery-events"]
        T5["inventory-events"]
    end

    Client -- "POST /api/orders" --> OS
    OS -- "ORDER_CREATED" --> T1
    T1 --> PS
    T1 --> INV
    PS -- "PAYMENT_COMPLETED" --> T2
    T2 --> IS
    T2 --> DS
    T2 --> NS1
    IS -- "INVOICE_CREATED" --> T3
    DS -- "DELIVERY_CREATED" --> T4
    DS -- "DELIVERY_SHIPPED" --> T4
    T4 --> NS2
    INV -- "STOCK_RESERVED" --> T5
```

---

## Topic Reference Table

| Topic name | Producer | Consumers (current) |
|------------|----------|---------------------|
| `user-events` | user-service | notification-service |
| `cart-events` | cart-service | *(none — optional analytics)* |
| `order-events` | order-service (outbox) | payment-service, inventory-service (cancel), order-service (saga), notification-service |
| `payment-events` | payment-service (outbox) | invoice-service, delivery-service, order-service, notification-service |
| `invoice-events` | invoice-service (outbox) | order-service (saga), notification-service |
| `delivery-events` | delivery-service (outbox) | order-service, notification-service |
| `inventory-events` | inventory-service | notification-service (low stock) |
| `invoice-events` | invoice-service (outbox) | order-service (saga), notification-service |
| `inventory-events` | inventory-service | notification-service (low stock) |
| `delivery-events` | delivery-service (outbox) | order-service, notification-service |

---

## Shared Events Module

Each consumer that listens to another service's topic needs the `Event` class (e.g., `OrderEvent`)
to deserialize the JSON message. Currently each event class lives inside its own service package.

There are two ways to solve this:

### Option A — Copy the event class (simple, less code)

Copy `OrderEvent.java` from `order-service` into the target service (e.g., `payment-service`)
under its own package: `com.key.paymentservice.event.OrderEvent`. Adjust package name.

**Pros:** No build dependency changes needed.
**Cons:** If `OrderEvent` fields change, all copies must be updated manually.

### Option B — Create a shared `events-common` module (recommended)

Create a new Gradle subproject `events-common` that contains all event classes.
Every service adds `implementation project(':events-common')` to its `build.gradle`.

**Folder structure:**
```
events-common/
  build.gradle
  src/main/java/com/key/events/
    UserEvent.java
    CartEvent.java
    OrderEvent.java
    PaymentEvent.java
    InvoiceEvent.java
    InventoryEvent.java
    DeliveryEvent.java
```

**Root `settings.gradle` change:**
```groovy
include 'events-common'
include 'user-service'
include 'cart-service'
// ... all other services
```

**Each service `build.gradle` change:**
```groovy
dependencies {
    implementation project(':events-common')   // <-- add this
    // ... existing dependencies
}
```

---

## How to Verify Kafka Is Working

### Check that messages are being published (topics exist and have messages)

```bash
# Get the Kafka pod name
kubectl get pods -n e-commerce | grep kafka

# List all topics
kubectl exec -it <kafka-pod> -n e-commerce -- \
  kafka-topics --bootstrap-server localhost:9092 --list

# Expected output after E2E run:
# cart-events
# delivery-events
# inventory-events
# invoice-events
# order-events
# payment-events
# user-events

# Consume and print all messages from order-events topic
kubectl exec -it <kafka-pod> -n e-commerce -- \
  kafka-console-consumer \
  --bootstrap-server localhost:9092 \
  --topic order-events \
  --from-beginning
```

### Check consumer group lag (are consumers keeping up?)

```bash
kubectl exec -it <kafka-pod> -n e-commerce -- \
  kafka-consumer-groups \
  --bootstrap-server localhost:9092 \
  --describe \
  --group payment-service-group
```

Output columns:
- `CURRENT-OFFSET` — last message the consumer processed
- `LOG-END-OFFSET` — latest message in the topic
- `LAG` — how far behind the consumer is (0 = fully caught up)

### Docker Compose equivalent

```bash
docker exec -it kafka kafka-topics --bootstrap-server localhost:9092 --list
docker exec -it kafka kafka-console-consumer --bootstrap-server localhost:9092 --topic order-events --from-beginning
```

---

## Common Mistakes

| Mistake | Symptom | How to avoid |
|---------|---------|--------------|
| Event class not in trusted packages | `ClassNotFoundException` on deserialization | Set `spring.json.trusted.packages: "*"` in consumer config |
| Wrong type mapping in consumer | `InvalidTypeIdException` | The `spring.json.type.mapping` key in the consumer must match the key the producer used |
| Different package name for same event class | Deserialization fails silently or throws | Use Option B (shared events-common module) |
| Auto-commit enabled with slow consumers | Messages marked consumed before processing completes — data loss on crash | Set `enable-auto-commit: false` and use `ack-mode: MANUAL_IMMEDIATE` |
| No Dead Letter Topic | Failed messages lost silently after retries | Configure `DefaultErrorHandler` with `DeadLetterPublishingRecoverer` |
| Consumer group ID reused across services | Two services compete for the same partition — each gets only half the messages | Every service must use its own unique `group-id` |
| Kafka not ready at service startup | `TimeoutException` connecting to broker | Services must set `spring.kafka.consumer.auto-offset-reset: earliest` and use liveness retries |
| `OrderEvent` missing `items` field | inventory-service consumer cannot reserve per-item stock | Add `List<OrderItemDto> items` to `OrderEvent` class |
