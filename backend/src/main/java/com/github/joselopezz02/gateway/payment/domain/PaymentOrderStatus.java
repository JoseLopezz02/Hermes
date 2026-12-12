package com.github.joselopezz02.gateway.payment.domain;

public enum PaymentOrderStatus {
    CREATED,
    CAPTURED,
    CAPTURING,
    AUTHORIZED,
    AUTHORIZING,
    CANCELLED,
    REFUNDED,
    REFUNDING,
    REFUND_FAILED,
    FAILED,
    VOID
}
