package com.gateway.payment.domain;

import java.util.UUID;

public record StartedRefund(PaymentOrderModel payment, UUID refundId) {
}
