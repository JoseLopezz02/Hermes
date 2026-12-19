package com.gateway.acquirer.application;

import java.util.UUID;


public record CaptureRequest(UUID paymentId, String acquirerReference, long amount, String currency) {}
