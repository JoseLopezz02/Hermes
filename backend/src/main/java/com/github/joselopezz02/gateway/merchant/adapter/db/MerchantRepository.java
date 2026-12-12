package com.github.joselopezz02.gateway.merchant.adapter.db;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public class MerchantRepository {

    private final JdbcClient jdbcClient;

    public MerchantRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }


    public Optional<UUID> findActiveIdByApiKeyHash(String apiKeyHash){
        return jdbcClient.sql("""
                    SELECT id
                        FROM merchant
                    WHERE api_key_hash = :apiKeyHash
                      AND status = 'ACTIVE'
                """)
                .param("apiKeyHash", apiKeyHash)
                .query(UUID.class)
                .optional();
    }
}
