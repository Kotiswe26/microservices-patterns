package com.key.orderservice.saga;

/**
 * Saga command types published by the orchestrator (order-service) to drive participant services.
 * Not used for choreography side-effects (notifications, etc.).
 */
public final class SagaCommandTypes {

    public static final String PROCESS_PAYMENT = "PROCESS_PAYMENT";
    public static final String CREATE_INVOICE = "CREATE_INVOICE";
    public static final String CREATE_DELIVERY = "CREATE_DELIVERY";

    private SagaCommandTypes() {
    }
}
