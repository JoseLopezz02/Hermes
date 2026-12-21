package com.gateway.payment.domain;

/**
 * The status of one refund, saved in {@code payment_refund}. It moves in the same transaction as the
 * payment's own status, so the two can't disagree.
 */
public enum RefundStatus {

    /** Saved before the bank is called. It stays here when the bank doesn't answer: the money may be back. */
    REFUNDING,

    /** The bank returned the money. */
    REFUNDED,

    /** The bank refused: no money went back. */
    FAILED
}
