package com.gateway.acquirer.application;


public interface Acquirer {

    /**
     * Asks the bank to hold the amount on the card. It can take seconds, so never call it inside a
     * database transaction. A timeout is not an exception: it is {@link AcquirerAnswer.NoAnswer}.
     */
    AcquirerAnswer authorize(AuthorizationRequest request);

    /**
     * The authorization after the shopper passed (or failed) a 3D Secure challenge that {@link #authorize}
     * asked for. It holds the money like {@link #authorize}, with the same rules: never inside a database
     * transaction, and a timeout is {@link AcquirerAnswer.NoAnswer}.
     */
    AcquirerAnswer authorizeAfterChallenge(ChallengeCompletion request);

    /**
     * Asks the bank to take the amount that {@link #authorize} held. The same rules: never inside a
     * database transaction, and a timeout is {@link AcquirerAnswer.NoAnswer}, because the money may have
     * been taken. {@link AcquirerAnswer.Approved} means it was taken.
     */
    AcquirerAnswer capture(CaptureRequest request);

    /**
     * Asks the bank to release what {@link #authorize} held, before any capture: our void. The same
     * rules: never inside a database transaction, and a timeout is {@link AcquirerAnswer.NoAnswer}, because
     * the hold may already be gone. {@link AcquirerAnswer.Approved} means it was released.
     */
    AcquirerAnswer cancel(CancelRequest request);

    /**
     * Asks the bank to return certain amount the client did requested on a payment order.
     */
    AcquirerAnswer refund(RefundRequest refundRequest);
}
