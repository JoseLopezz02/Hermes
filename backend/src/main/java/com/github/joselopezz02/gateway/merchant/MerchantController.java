package com.github.joselopezz02.gateway.merchant;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
public class MerchantController {



    @PostMapping("/merchant/new")
    public ResponseEntity<?> addMerchant(){
        //decide how this merchant will be added, if by DB or by a merchant tool that allow adding them
        return ResponseEntity.ok("hi");
    }
}
