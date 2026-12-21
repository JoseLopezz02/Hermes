package com.gateway.payment.adapter.web.request;


import java.math.BigDecimal;

/** Use BigDecimal to check decimal on amounts send by the client */
public record RefundRequest(BigDecimal amount) {
}
