package com.gateway.payment.application;

import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.net.URI;

@Service
public class ChallengeService {

    /** 303: the browser follows it with a GET, whatever the method of the request that got it. */
    public static ResponseEntity<String> seeOther(URI location) {
        return ResponseEntity.status(HttpStatus.SEE_OTHER)
                .header(HttpHeaders.LOCATION, location.toString())
                .cacheControl(CacheControl.noStore())
                .build();
    }

    /** Both values come from the bank's signed answer; they are escaped anyway, as anything put into HTML. */
    public static String issuerForm(String acsUrl, String creq) {
        return """
                <!DOCTYPE html>
                <html lang="en">
                <head><meta charset="utf-8"><title>3D Secure</title></head>
                <body onload="document.forms[0].submit()">
                <form method="post" action="%s">
                <input type="hidden" name="creq" value="%s">
                <noscript><button type="submit">Continue to your bank</button></noscript>
                </form>
                </body>
                </html>
                """.formatted(HtmlUtils.htmlEscape(acsUrl), HtmlUtils.htmlEscape(creq));
    }
}
