package com.gateway.payment.adapter.web.response;

import com.gateway.payment.domain.PaymentOrderModel;
import com.gateway.payment.domain.PaymentOrderStatus;

import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(UUID id, PaymentOrderStatus status, long amount, String currency, Instant createdAt) {

    public static PaymentResponse from(PaymentOrderModel payment) {
        return new PaymentResponse(payment.id(), payment.status(), payment.amount(),
                payment.currency(), payment.createdAt());
    }
}
