package com.gateway.payment.adapter.web.request;


public record CreatePaymentRequest(long amount, String currency) {
}
