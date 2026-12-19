package com.gateway.acquirer.adapter.redsys;

/**
 * What we ask Redsys to do: its DS_MERCHANT_TRANSACTIONTYPE. Each one has its own code for yes, so an
 * answer can only be read together with the operation that asked for it.
 */
public enum RedsysOperation {

    /** Holds the amount on the card without taking it: our authorize. */
    PREAUTHORIZATION("1"),

    /** Takes the amount that a preauthorization held: our capture. */
    CONFIRMATION("2");

    public final String transactionType;

    RedsysOperation(String transactionType) {
        this.transactionType = transactionType;
    }

    /**
     * 0000 to 0099 approves a preauthorization, and 0900 a confirmation. With 0000 to 0099 for every
     * operation, a capture that took the money would be read as declined (0900 checked against the
     * test environment on 2026-12-16, Postman folder 12).
     */
    boolean isYes(int response) {
        return switch (this) {
            case PREAUTHORIZATION -> response <= 99;
            case CONFIRMATION -> response == 900;
        };
    }
}
