package com.gateway.acquirer.application;


public interface Acquirer {

    /**
     * Asks the bank to hold the amount on the card. It can take seconds, so never call it inside a
     * database transaction. A timeout is not an exception: it is {@link AcquirerAnswer.NoAnswer}.
     */
    AcquirerAnswer authorize(AuthorizationRequest request);

    /**
     * Asks the bank to take the amount that {@link #authorize} held. The same rules: never inside a
     * database transaction, and a timeout is {@link AcquirerAnswer.NoAnswer}, because the money may have
     * been taken. {@link AcquirerAnswer.Approved} means it was taken.
     */
    AcquirerAnswer capture(CaptureRequest request);
}
