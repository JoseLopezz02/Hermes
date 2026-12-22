package com.gateway.payment.domain;

public enum PaymentOrderStatus {
    CREATED,
    CAPTURED,
    CAPTURING,
    AUTHORIZED,
    AUTHORIZING,
    CANCELLED,
    REFUNDED,
    REFUNDING,
    FAILED,
    VOIDING,
    VOIDED,
    REQUIRED_ACTION
}
