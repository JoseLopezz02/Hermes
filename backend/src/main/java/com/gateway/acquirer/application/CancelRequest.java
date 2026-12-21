package com.gateway.acquirer.application;

import java.util.UUID;

/**
 * Asks the bank to release the amount that an authorization held. The bank finds the authorization by
 * {@code acquirerReference}; the amount and currency are the saved ones, never the shop's.
 */
public record CancelRequest(UUID paymentId, String acquirerReference, long amount, String currency) {}
