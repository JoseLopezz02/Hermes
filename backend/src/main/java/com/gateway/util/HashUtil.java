package com.gateway.util;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.stream.Collectors;

public class HashUtil {

    /**
     * The hash saved with an idempotency key, to tell a retry from a key reused for something else.
     * Pass only what identifies the operation, always in the same order: {@code "authorize", paymentId}.
     * Never pass card data (see {@link #sha256}).
     */
    public static String requestHash(Object... parts) {
        return sha256(Arrays.stream(parts)
                .map(part -> Objects.requireNonNull(part, "a part of the request hash is null").toString())
                .collect(Collectors.joining("|")));
    }

    /**
     * SHA-256 as 64 lowercase hex characters. Never use it for a card number: there are so few
     * possible numbers that the original is found by trying them.
     */
    public static String sha256(String text) {
        try {

            byte[] digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);

        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing from this JVM", e);
        }
    }
}
