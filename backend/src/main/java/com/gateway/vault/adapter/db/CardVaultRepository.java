package com.gateway.vault.adapter.db;

import com.gateway.vault.application.CardVaultModel;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.ZoneOffset;

@Repository
public class CardVaultRepository {

    private final JdbcClient jdbcClient;

    public CardVaultRepository(JdbcClient jdbcClient){
        this.jdbcClient = jdbcClient;
    }

    public void save(CardVaultModel cardVaultModel) {
        jdbcClient.sql("""
                            INSERT INTO card_vault (token, ciphertext, iv, created_at, expires_at, key_version)
                                VALUES (:token, :ciphertext, :iv, :created_at, :expires_at, :key_version)
                        
                        """)
                .param("token", cardVaultModel.token())
                .param("ciphertext", cardVaultModel.ciphertext())
                .param("iv", cardVaultModel.iv())
                .param("created_at", cardVaultModel.created_at().atOffset(ZoneOffset.UTC))
                .param("expires_at", cardVaultModel.expires_at().atOffset(ZoneOffset.UTC))
                .param("key_version", cardVaultModel.keyVersion())
                .update();
    }




}
