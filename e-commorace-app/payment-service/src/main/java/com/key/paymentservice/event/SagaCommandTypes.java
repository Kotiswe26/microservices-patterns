package com.key.paymentservice.event;

public final class SagaCommandTypes {

    public static final String PROCESS_PAYMENT = "PROCESS_PAYMENT";
    public static final String CREATE_INVOICE = "CREATE_INVOICE";
    public static final String CREATE_DELIVERY = "CREATE_DELIVERY";

    private SagaCommandTypes() {
    }
}
