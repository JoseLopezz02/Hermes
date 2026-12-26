package com.gateway.payment.adapter.web.request;


import org.jspecify.annotations.NonNull;


public record AuthorizeRequest(String cardNumber,
                               int expiryMonth,
                               int expiryYear,
                               String cvc,
                               Browser browser,
                               String returnUrl) {

    /**
     * The shopper's browser, as the shop's checkout page reads it. 3D Secure sends it to the issuer, which
     * uses it to decide whether the shopper must confirm the payment. Only the shop's page can read most of
     * it, so the shop's server passes it on.
     *
     * <p>The numbers and booleans are primitives, so a body that leaves one out gets a 400 before anything is
     * saved, as with {@code expiryMonth}. A missing text arrives as {@code null}.
     *
     * @param acceptHeader      the browser's {@code Accept} header
     * @param userAgent         the browser's {@code User-Agent} header
     * @param language          {@code navigator.language}, for example {@code es-ES}
     * @param javaEnabled       {@code navigator.javaEnabled()}
     * @param javascriptEnabled whether JavaScript runs on the shop's page
     * @param colorDepth        {@code screen.colorDepth}, in bits
     * @param screenHeight      {@code screen.height}, in pixels
     * @param screenWidth       {@code screen.width}, in pixels
     * @param timeZoneOffset    {@code new Date().getTimezoneOffset()}: minutes from local time to UTC
     */
    public record Browser(String acceptHeader,
                          String userAgent,
                          String language,
                          boolean javaEnabled,
                          boolean javascriptEnabled,
                          int colorDepth,
                          int screenHeight,
                          int screenWidth,
                          int timeZoneOffset) {
    }

    @Override
    public @NonNull String toString() {
        return "AuthorizeRequest[card=****]";
    }
}
