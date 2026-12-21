package com.gateway.acquirer.adapter.redsys;

/**
 * What we ask Redsys to do: its DS_MERCHANT_TRANSACTIONTYPE. Each one has its own code for yes, so an
 * answer can only be read together with the operation that asked for it.
 */
public enum RedsysOperation {

    /** Holds the amount on the card without taking it: our authorize. */
    PREAUTHORIZATION("1"),

    /** Takes the amount that a preauthorization held: our capture. */
    CONFIRMATION("2"),

    /** Returns money to the card after a payment was taken: our refund. */
    REFUND("3"),

    /** Releases the amount that a preauthorization held: our void. */
    CANCELLATION("9");


    public final String transactionType;

    RedsysOperation(String transactionType) {
        this.transactionType = transactionType;
    }

    /**
     * 0000 to 0099 approves a preauthorization, 0900 a confirmation and 0400 a cancellation.
     */
    boolean isYes(int response) {
        return switch (this) {
            case PREAUTHORIZATION -> response <= 99;
            case CONFIRMATION, REFUND -> response == 900;
            case CANCELLATION -> response == 400;
        };
    }
}
