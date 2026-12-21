package com.gateway.payment.adapter.web.response;

import com.gateway.payment.domain.PaymentOrderModel;
import com.gateway.payment.domain.PaymentOrderStatus;

import java.util.UUID;

public record RefundResponse(UUID paymentId, PaymentOrderStatus status) {


    public static RefundResponse from(PaymentOrderModel currentPayment) {
        return new RefundResponse(currentPayment.id(), currentPayment.status());
    }
}
