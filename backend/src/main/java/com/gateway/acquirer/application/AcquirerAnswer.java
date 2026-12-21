package com.gateway.acquirer.application;

/**
 * Everything that can come back from a bank. It is sealed, so a {@code switch} that forgets one of the
 * cases doesn't compile.
 */
public sealed interface AcquirerAnswer {

    /**
     * The bank did what we asked: it held the money (authorize) or took it (capture).
     *
     * @param acquirerReference the bank's own id for this payment; capture, void and refund need it
     */
    record Approved(String acquirerReference) implements AcquirerAnswer {
    }

    /** The issuer or the bank said no: no money was held (authorize) or taken (capture). */
    record Declined(String reason) implements AcquirerAnswer {
    }

    /**
     * The bank refused the request itself and never asked the issuer, so no money is held. Usually the
     * gateway has to fix something, not the shopper.
     */
    record Rejected(String code) implements AcquirerAnswer {
    }

    /**
     * The issuer wants the shopper to confirm the payment on its own page (a 3D Secure challenge).
     * The names are EMVCo's, not one bank's.
     *
     * @param acsUrl the issuer's page (its ACS), where the shopper's browser posts the {@code creq}
     * @param creq   the challenge request for that page, as the bank gave it
     */
    record ChallengeRequired(String acsUrl, String creq) implements AcquirerAnswer {
    }

    /**
     * We don't know what happened: no answer came back, or one that can't be trusted. The bank may have
     * approved it: this is not a decline.
     */
    record NoAnswer() implements AcquirerAnswer {
    }
}
