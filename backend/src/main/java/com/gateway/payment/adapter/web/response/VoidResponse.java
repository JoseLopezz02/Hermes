package com.gateway.payment.adapter.web.response;

import com.gateway.payment.domain.PaymentOrderModel;
import com.gateway.payment.domain.PaymentOrderStatus;

import java.util.UUID;

public record VoidResponse(UUID id, PaymentOrderStatus status) {

    public static VoidResponse from(PaymentOrderModel payment) {
        return new VoidResponse(payment.id(), payment.status());
    }
}
