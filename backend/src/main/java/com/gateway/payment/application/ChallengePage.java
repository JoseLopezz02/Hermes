package com.gateway.payment.application;

import java.net.URI;

public sealed interface ChallengePage {

    /** The challenge still waits for the shopper: post the CReq to the issuer's page. */
    record IssuerPage(String acsUrl, String creq) implements ChallengePage {
    }

    /** The challenge has ended or expired: send the browser back to the shop. */
    record BackToShop(URI returnUrl) implements ChallengePage {
    }
}
