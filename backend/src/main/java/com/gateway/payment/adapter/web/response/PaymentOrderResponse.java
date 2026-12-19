package com.gateway.payment.adapter.web.response;

import com.gateway.payment.domain.PaymentOrderModel;
import com.gateway.payment.domain.PaymentOrderStatus;

import java.time.Instant;
import java.util.UUID;

public record PaymentOrderResponse(UUID id,
                                   PaymentOrderStatus status,
                                   long amount,
                                   String currency,
                                   Instant createdAt) {

    public static PaymentOrderResponse from(PaymentOrderModel payment) {
        return new PaymentOrderResponse(payment.id(), payment.status(), payment.amount(),
                payment.currency(), payment.createdAt());
    }
}
