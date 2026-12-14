package com.gateway.merchant.domain;

import java.time.Instant;
import java.util.UUID;

public record MerchantModel(UUID id, String name, String status,
                            String apiKeyHash, Instant createdAt) {}
