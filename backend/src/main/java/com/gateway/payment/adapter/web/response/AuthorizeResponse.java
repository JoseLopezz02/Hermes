package com.gateway.payment.adapter.web.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.gateway.payment.domain.PaymentOrderModel;
import com.gateway.payment.domain.PaymentOrderStatus;

import java.util.UUID;


public record AuthorizeResponse(UUID id,
                                PaymentOrderStatus status,
                                @JsonInclude(JsonInclude.Include.NON_NULL) String redirectUrl) {

    public static AuthorizeResponse from(PaymentOrderModel payment) {
        return new AuthorizeResponse(payment.id(), payment.status(), null);
    }

    public static AuthorizeResponse withRedirect(PaymentOrderModel payment, String redirectUrl) {
        return new AuthorizeResponse(payment.id(), payment.status(), redirectUrl);
    }
}
