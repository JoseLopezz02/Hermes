package com.gateway.vault.application;

import com.gateway.vault.config.VaultKeys;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.stereotype.Service;

import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidAlgorithmParameterException;
import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.UUID;

@Service
@EnableConfigurationProperties(VaultKeys.class)
public class CipherService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();
    private final VaultKeys vaultKeys;

    private static final String CRYPTOGRAPHIC_CIPHER_TYPE = "AES/GCM/NoPadding";

    public CipherService(VaultKeys vaultKeys) {
        this.vaultKeys = vaultKeys;
    }

    public Sealed seal(UUID token, String card) throws NoSuchPaddingException, NoSuchAlgorithmException,
                                                        InvalidAlgorithmParameterException, InvalidKeyException,
                                                        IllegalBlockSizeException, BadPaddingException {

        short version = vaultKeys.activeKeyVersion();

        byte[] iv = new byte[12];
        SECURE_RANDOM.nextBytes(iv);
        Cipher ciphertext = Cipher.getInstance(CRYPTOGRAPHIC_CIPHER_TYPE);

        ciphertext.init(
                Cipher.ENCRYPT_MODE,
                vaultKeys.keyFor(version),
                new GCMParameterSpec(128, iv)
        );
        ciphertext.updateAAD(token.toString().getBytes(StandardCharsets.UTF_8));

        byte[] plainText = card.getBytes(StandardCharsets.UTF_8);
        byte[] cipherToArr = ciphertext.doFinal(plainText);

        return new Sealed(iv, cipherToArr, version);
    }

    /**
     * The opposite of {@link #seal}, with the key of the version the row was sealed with, not today's active
     * one. Throws {@link AEADBadTagException} when the tag doesn't match: a changed byte, another key, or
     * another token as AAD. Never return anything then.
     */
    public String open(UUID token, Sealed sealed) throws NoSuchPaddingException, NoSuchAlgorithmException,
                                                         InvalidAlgorithmParameterException, InvalidKeyException,
                                                         IllegalBlockSizeException, BadPaddingException {

        Cipher cipher = Cipher.getInstance(CRYPTOGRAPHIC_CIPHER_TYPE);

        cipher.init(
                Cipher.DECRYPT_MODE,
                vaultKeys.keyFor(sealed.version()),
                new GCMParameterSpec(128, sealed.iv())
        );
        cipher.updateAAD(token.toString().getBytes(StandardCharsets.UTF_8));

        return new String(cipher.doFinal(sealed.ciphertext()), StandardCharsets.UTF_8);
    }

    /*


seal(token, card):
    version = vaultKeys.activeKeyVersion()
    iv = 12 fresh bytes from random
    cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(ENCRYPT_MODE, vaultKeys.keyFor(version), GCMParameterSpec(128, iv))
    cipher.updateAAD(UTF8(token.toString()))

    plaintext = encodeCardFields(card)       // reversible encoding, not toString()
    ciphertext = cipher.doFinal(plaintext)   // includes the authentication tag
    return Sealed(iv, ciphertext, version)



open(token, sealed):
    key = vaultKeys.keyFor(sealed.version)   // stored version, not today's active one
    cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(DECRYPT_MODE, key, GCMParameterSpec(128, sealed.iv))
    cipher.updateAAD(UTF8(token.toString()))

    plaintext = cipher.doFinal(sealed.ciphertext)
    // If authentication fails, stop here. Do not return a card.
    return decodeCardFields(plaintext)
     */
}
