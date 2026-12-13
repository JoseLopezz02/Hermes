package com.github.joselopezz02.gateway.acquirer.application;

/**
 * Everything that can come back from a bank. It is sealed, so a {@code switch} that forgets one of the
 * cases doesn't compile.
 */
public sealed interface AcquirerAnswer {

    /** @param acquirerReference the bank's own id for this payment; capture, void and refund need it */
    record Approved(String acquirerReference) implements AcquirerAnswer {
    }

    record Declined(String reason) implements AcquirerAnswer {
    }

    /** The request was sent and nothing came back. The bank may have approved it: this is not a decline. */
    record NoAnswer() implements AcquirerAnswer {
    }
}
