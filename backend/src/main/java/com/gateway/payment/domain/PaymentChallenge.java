package com.gateway.payment.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A 3D Secure challenge and the payment it belongs to, as the shopper's browser endpoints need them.
 */
public record PaymentChallenge(UUID paymentId,
                               UUID merchantId,
                               long amount,
                               String currency,
                               PaymentOrderStatus status,
                               UUID cardToken,
                               String acsUrl,
                               String creq,
                               String messageVersion,
                               String returnUrl,
                               Instant expiresAt) {
}
