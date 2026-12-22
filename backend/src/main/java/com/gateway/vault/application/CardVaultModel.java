package com.gateway.vault.application;

import org.jspecify.annotations.NonNull;
import java.time.Instant;
import java.util.UUID;

public record CardVaultModel(UUID token,
                             byte[] ciphertext,
                             byte[] iv,
                             Instant created_at,
                             Instant expires_at,
                             short keyVersion) {

    @Override
    public @NonNull String toString() {
        return "CardDataModel[card=****]";
    }
}
