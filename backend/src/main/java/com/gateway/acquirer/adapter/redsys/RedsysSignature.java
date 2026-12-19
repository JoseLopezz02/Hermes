package com.gateway.acquirer.adapter.redsys;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.Base64;

/**
 * Redsys's signature, version HMAC_SHA512_V2. It proves that a message comes from someone who has the
 * shop's key, and that nobody changed it.
 *
 * @see <a href="https://pagosonline.redsys.es/desarrolladores-inicio/documentacion-operativa/firmar-una-operacion/">Firmar una operación</a>
 */
class RedsysSignature {

    static final String VERSION = "HMAC_SHA512_V2";

    private static final int AES_KEY_LENGTH = 16;

    private final byte[] aesKey;

    RedsysSignature(String secretKey) {
        if (secretKey.isBlank()) {
            throw new IllegalArgumentException("The Redsys key is empty: set REDSYS_SECRET_KEY");
        }

        // Redsys uses exactly 16 characters: a longer key is cut, a shorter one is filled with zeros ('0')
        String key = secretKey + "0".repeat(AES_KEY_LENGTH);
        this.aesKey = key.substring(0, AES_KEY_LENGTH).getBytes(StandardCharsets.UTF_8);
    }

    /** @param merchantParameters already in Base64URL, exactly as it travels */
    String sign(String order, String merchantParameters) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(hmac(order, merchantParameters));
    }

    /**
     * Pass the order we sent, not the one in the answer: the key depends on it, so a real answer that
     * belongs to another payment fails too.
     */
    boolean isValid(String order, String merchantParameters, String signature) {
        byte[] expected = sign(order, merchantParameters).getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, signature.getBytes(StandardCharsets.UTF_8));
    }

    private byte[] hmac(String order, String merchantParameters) {
        try {

            Mac mac = Mac.getInstance("HmacSHA512");
            mac.init(new SecretKeySpec(keyForOrder(order), "HmacSHA512"));
            return mac.doFinal(merchantParameters.getBytes(StandardCharsets.UTF_8));

        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Can't sign a Redsys message", e);
        }
    }

    /** Each order has its own key: the order encrypted with the shop's key, as Base64 text. */
    private byte[] keyForOrder(String order) throws GeneralSecurityException {
        Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
        IvParameterSpec zeros = new IvParameterSpec(new byte[cipher.getBlockSize()]); // Redsys asks for an IV of zeros
        cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(aesKey, "AES"), zeros);

        return Base64.getEncoder().encode(cipher.doFinal(order.getBytes(StandardCharsets.UTF_8)));
    }
}
