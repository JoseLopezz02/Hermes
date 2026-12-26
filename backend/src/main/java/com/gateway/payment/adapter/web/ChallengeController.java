package com.gateway.payment.adapter.web;

import com.gateway.payment.application.ChallengePage;
import com.gateway.payment.application.ChallengeService;
import com.gateway.payment.application.PaymentService;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.nio.charset.StandardCharsets;


@RestController
@RequestMapping("/api/3ds")
public class ChallengeController {

    private final PaymentService paymentService;

    public ChallengeController(PaymentService paymentService) {
        this.paymentService = paymentService;

    }


    @GetMapping("/challenge/{token}")
    public ResponseEntity<String> challenge(@PathVariable String token) {
        return switch (paymentService.challengePage(token)) {

            case ChallengePage.IssuerPage(String acsUrl, String creq) -> ResponseEntity.ok()
                    .contentType(new MediaType(MediaType.TEXT_HTML, StandardCharsets.UTF_8))
                    .cacheControl(CacheControl.noStore())
                    // The URL holds the token: the issuer's page must not get it as the Referer
                    .header("Referrer-Policy", "no-referrer")
                    .body(ChallengeService.issuerForm(acsUrl, creq));

            case ChallengePage.BackToShop(URI returnUrl) -> ChallengeService.seeOther(returnUrl);
        };
    }


    @PostMapping(path = "/notification/{token}", consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<String> notification(@PathVariable String token,
                                               @RequestParam(name = "cres", required = false) String cres,
                                               @RequestParam(name = "CRES", required = false) String cresUpperCase) {

        return ChallengeService.seeOther(paymentService.completeChallenge(token, cres != null ? cres : cresUpperCase));
    }


}
