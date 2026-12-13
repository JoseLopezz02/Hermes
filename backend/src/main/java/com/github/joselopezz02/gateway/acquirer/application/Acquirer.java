package com.github.joselopezz02.gateway.acquirer.application;

/**
 * The bank that processes our card payments. The payment code knows only this interface: which bank
 * runs is configuration ({@code app.acquirer.provider}), so a provider's test environment can replace
 * the simulated bank without touching a payment.
 */
public interface Acquirer {

    /**
     * Asks the bank to hold the amount on the card. It can take seconds, so never call it inside a
     * database transaction. A timeout is not an exception: it is {@link AcquirerAnswer.NoAnswer}.
     */
    AcquirerAnswer authorize(AuthorizationRequest request);
}
