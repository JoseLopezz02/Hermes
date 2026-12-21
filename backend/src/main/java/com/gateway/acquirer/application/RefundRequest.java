package com.gateway.acquirer.application;

import java.util.UUID;

public record RefundRequest(UUID paymentId, String acquirerReference, long amount, String currency) {
}
