package com.gateway.payment.adapter.web.request;


import java.math.BigDecimal;

public record CreatePaymentRequest(BigDecimal amount, String currency) {
}
