package com.gateway.acquirer.adapter.redsys;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import org.jspecify.annotations.NonNull;
import org.jspecify.annotations.Nullable;

/**
 * The envelope of every REST message, in both directions. When Redsys refuses a request, its answer has
 * only the error code: no parameters and no signature.
 *
 * @param merchantParameters the payment, as JSON in Base64URL. That is not encryption: anyone can read it
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
record RedsysMessage(@JsonProperty("Ds_SignatureVersion") @Nullable String signatureVersion,
                     @JsonProperty("Ds_MerchantParameters") @Nullable String merchantParameters,
                     @JsonProperty("Ds_Signature") @Nullable String signature,
                     @JsonProperty("errorCode") @Nullable String errorCode) {

    /** At DEBUG, Spring logs the body it sends, and the parameters hold the full card number and the CVV. */
    @Override
    public @NonNull String toString() {
        return "RedsysMessage[errorCode=%s]".formatted(errorCode);
    }
}
