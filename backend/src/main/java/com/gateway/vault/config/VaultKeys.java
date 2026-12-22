package com.gateway.vault.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;

@ConfigurationProperties(prefix = "app.card-vault")
public final class VaultKeys {

    private final short activeKeyVersion;
    private final Map<Short, SecretKey> keysByVersion;

    public VaultKeys(Short activeKeyVersion, Map<Short, String> keys) {
        if (activeKeyVersion == null || activeKeyVersion <= 0) {
            throw new IllegalArgumentException("app.card-vault.active-key-version must be a positive version");
        }
        if (keys == null || !keys.containsKey(activeKeyVersion)) {
            throw new IllegalArgumentException("No vault key configured for version " + activeKeyVersion);
        }

        Map<Short, SecretKey> decoded = new HashMap<>();
        keys.forEach((version, encoded) -> {
            if (version <= 0) {
                throw new IllegalArgumentException("Vault key versions must be positive");
            }

            decoded.put(version, decodeKey(version, encoded));
        });

        this.activeKeyVersion = activeKeyVersion;
        this.keysByVersion = Map.copyOf(decoded);
    }

    public short activeKeyVersion() {
        return activeKeyVersion;
    }

    public SecretKey keyFor(short version) {
        SecretKey key = keysByVersion.get(version);
        if (key == null) {
            throw new IllegalArgumentException("No vault key configured for version " + version);
        }
        return key;
    }

    private static SecretKey decodeKey(short version, String encoded) {
        String error = "Vault key for version " + version + " must be 32 bytes encoded in Base64";
        byte[] bytes;

        try {
            bytes = Base64.getDecoder().decode(encoded);
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException(error);
        }

        try {
            if (bytes.length != 32) {
                throw new IllegalArgumentException(error);
            }
            return new SecretKeySpec(bytes, "AES");
        } finally {
            Arrays.fill(bytes, (byte) 0); // erase the secret store from bytes, overengineering ?????
        }
    }
}