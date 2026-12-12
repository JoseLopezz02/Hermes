package com.github.joselopezz02.gateway.merchant;

import com.github.joselopezz02.gateway.config.i18n.MessageResolver;
import com.github.joselopezz02.gateway.exception.NotFoundException;
import com.github.joselopezz02.gateway.merchant.adapter.db.MerchantRepository;
import org.springframework.stereotype.Service;

import java.util.UUID;

@Service
public class MerchantService {

    private final MessageResolver messageResolver;
    private final MerchantRepository merchantRepository;

    public MerchantService(MessageResolver messageResolver, MerchantRepository merchantRepository) {
        this.messageResolver = messageResolver;
        this.merchantRepository = merchantRepository;
    }




}
