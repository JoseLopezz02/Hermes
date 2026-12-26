package com.gateway.vault.adapter.db;

import com.gateway.vault.application.CardVaultModel;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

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

    public Optional<CardVaultModel> findUnexpired(UUID token, Instant now) {
        return jdbcClient.sql("""
                            SELECT token, ciphertext, iv, created_at, expires_at, key_version
                                FROM card_vault
                            WHERE token = :token
                              AND expires_at > :now
                        """)
                .param("token", token)
                .param("now", now.atOffset(ZoneOffset.UTC))
                .query(CardVaultModel.class)
                .optional();
    }

    public void delete(UUID token) {
        jdbcClient.sql("DELETE FROM card_vault WHERE token = :token")
                .param("token", token)
                .update();
    }
}
