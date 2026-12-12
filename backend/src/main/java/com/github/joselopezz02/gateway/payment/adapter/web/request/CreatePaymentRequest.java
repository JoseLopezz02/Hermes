package com.github.joselopezz02.gateway.payment.adapter.web.request;


public record CreatePaymentRequest(long amount, String currency) {
}
