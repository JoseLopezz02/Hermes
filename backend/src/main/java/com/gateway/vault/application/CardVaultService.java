package com.gateway.vault.application;

import com.gateway.vault.adapter.db.CardVaultRepository;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.security.GeneralSecurityException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;


@Service
public class CardVaultService {

    private static final String SEPARATOR = "|";

    private final CipherService cipherService;
    private final CardVaultRepository cardVaultRepository;
    private final Clock clock;
    private final Duration ttl;

    public CardVaultService(CipherService cipherService,
                            CardVaultRepository cardVaultRepository,
                            Clock clock,
                            @Value("${app.card-vault.ttl}") Duration ttl) {
        this.cipherService = cipherService;
        this.cardVaultRepository = cardVaultRepository;
        this.clock = clock;
        this.ttl = ttl;
    }

    /**
     * Saves the card encrypted, readable until now + ttl, and returns its token.
     * */
    public UUID save(CardData cardData) {
        UUID token = UUID.randomUUID(); // before encrypting: the token is the AAD

        Sealed sealed;
        try {
            sealed = cipherService.seal(token, encode(cardData));
        } catch (GeneralSecurityException e) {
            // A missing AES-GCM or a broken key: a fault of the setup, never of the card
            throw new IllegalStateException("The vault could not encrypt a card", e);
        }

        Instant now = clock.instant();
        cardVaultRepository.save(new CardVaultModel(
                token,
                sealed.ciphertext(),
                sealed.iv(),
                now,
                now.plus(ttl),
                sealed.version()
        ));

        return token;
    }


    public Optional<CardData> open(UUID token) {
        return cardVaultRepository.findUnexpired(token, clock.instant())
                .map(row -> {

                    try {
                        return decode(cipherService.open(token, new Sealed(row.iv(), row.ciphertext(), row.keyVersion())));
                    } catch (GeneralSecurityException e) {
                        // A changed row, a lost key, or a row moved to another token. Never the card itself
                        throw new IllegalStateException("The vault could not decrypt the card of token " + token, e);
                    }

                });
    }

    public void delete(UUID token) {
        cardVaultRepository.delete(token);
    }

    private static String encode(CardData cardData) {
        if (cardData.number().contains(SEPARATOR) || cardData.cvc().contains(SEPARATOR)) {
            throw new IllegalArgumentException("A card field contains the vault's separator"); // never the value itself
        }

        return String.join(SEPARATOR,
                cardData.number(),
                String.valueOf(cardData.expiryMonth()),
                String.valueOf(cardData.expiryYear()),
                cardData.cvc());
    }

    private static CardData decode(String plaintext) {
        String[] fields = plaintext.split(Pattern.quote(SEPARATOR), -1);

        if (fields.length != 4) {
            throw new IllegalStateException("A vault row doesn't hold the 4 card fields"); // never the value itself
        }

        return new CardData(fields[0], Integer.parseInt(fields[1]), Integer.parseInt(fields[2]), fields[3]);
    }
}
