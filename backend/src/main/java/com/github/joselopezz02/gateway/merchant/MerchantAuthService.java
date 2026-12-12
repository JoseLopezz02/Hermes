package com.github.joselopezz02.gateway.merchant;

import com.github.joselopezz02.gateway.merchant.adapter.db.MerchantRepository;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Optional;
import java.util.UUID;

@Service
public class MerchantAuthService {

    private static final String BEARER = "Bearer ";

    private final MerchantRepository merchantRepository;

    public MerchantAuthService(MerchantRepository merchantRepository) {
        this.merchantRepository = merchantRepository;
    }

    /**
     * The key from {@code Authorization: Bearer <key>}, or null when the header is missing, uses
     * another scheme, or has no key. The scheme name ignores case (RFC 9110, section 11.1), and one
     * or more spaces separate it from the key (RFC 6750, section 2.1).
     */
    public @Nullable String getKeyFromHeader(@Nullable String authHeader) {
        if (authHeader == null || !authHeader.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            return null;
        }
        String apiKey = authHeader.substring(BEARER.length()).strip();
        return apiKey.isEmpty() ? null : apiKey;
    }


    public Optional<UUID> findActiveMerchantId(String apiKey) {
        return merchantRepository.findActiveIdByApiKeyHash(hashApiKey(apiKey));
    }


    public static String hashApiKey(String apiKey) {
        try {

            byte[] digest = MessageDigest.getInstance("SHA-256").digest(apiKey.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);

        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is missing from this JVM", e);
        }
    }
}
