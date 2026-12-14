package com.gateway.payment.adapter.web.response;


public record AuthorizeResponse() {

    public static AuthorizeResponse from(AuthorizeResponse authorize) {
      return new AuthorizeResponse();
    }
}
