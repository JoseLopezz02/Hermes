package com.github.joselopezz02.gateway.merchant;

import java.time.Instant;
import java.util.UUID;

public record MerchantModel(UUID id, String name, String status,
                            String apiKeyHash, Instant createdAt) {}
