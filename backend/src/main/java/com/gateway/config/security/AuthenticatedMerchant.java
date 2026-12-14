package com.gateway.config.security;

import java.util.Objects;
import java.util.UUID;


public record AuthenticatedMerchant(UUID id) {

    public AuthenticatedMerchant {
        Objects.requireNonNull(id, "id");
    }
}
