package com.github.joselopezz02.gateway.payment.domain;

import java.time.Instant;
import java.util.UUID;

public record PaymentOrderModel(UUID id, UUID merchantId, long amount, String currency,
                                PaymentOrderStatus status, Instant createdAt) {
}
