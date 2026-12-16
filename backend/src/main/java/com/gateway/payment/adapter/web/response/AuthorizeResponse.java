package com.gateway.payment.adapter.web.response;

import com.gateway.payment.domain.PaymentOrderModel;
import com.gateway.payment.domain.PaymentOrderStatus;

import java.util.UUID;

public record AuthorizeResponse(UUID id, PaymentOrderStatus status) {

    public static AuthorizeResponse from(PaymentOrderModel payment) {
        return new AuthorizeResponse(payment.id(), payment.status());
    }
}
