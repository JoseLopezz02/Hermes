package com.gateway.payment.adapter.web.response;

import com.gateway.payment.domain.PaymentOrderModel;
import com.gateway.payment.domain.PaymentOrderStatus;

import java.util.UUID;

public record CaptureResponse(UUID id, PaymentOrderStatus status) {

    public static CaptureResponse from(PaymentOrderModel payment) {
        return new CaptureResponse(payment.id(), payment.status());
    }
}
