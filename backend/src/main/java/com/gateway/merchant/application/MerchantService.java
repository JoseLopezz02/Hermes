package com.gateway.merchant.application;

import com.gateway.config.i18n.MessageResolver;
import com.gateway.merchant.adapter.db.MerchantRepository;
import org.springframework.stereotype.Service;

@Service
public class MerchantService {

    private final MessageResolver messageResolver;
    private final MerchantRepository merchantRepository;

    public MerchantService(MessageResolver messageResolver, MerchantRepository merchantRepository) {
        this.messageResolver = messageResolver;
        this.merchantRepository = merchantRepository;
    }




}
