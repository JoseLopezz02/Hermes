package com.github.joselopezz02.gateway.payment.adapter.web.response;

import com.github.joselopezz02.gateway.payment.domain.PaymentOrderModel;
import com.github.joselopezz02.gateway.payment.domain.PaymentOrderStatus;

import java.time.Instant;
import java.util.UUID;

public record PaymentResponse(UUID id, PaymentOrderStatus status, long amount, String currency, Instant createdAt) {

    public static PaymentResponse from(PaymentOrderModel payment) {
        return new PaymentResponse(payment.id(), payment.status(), payment.amount(),
                payment.currency(), payment.createdAt());
    }
}
