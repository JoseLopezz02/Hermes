package com.gateway.vault.config;

import com.gateway.vault.application.CipherService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class VaultKeysTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(CipherService.class);

    @Test
    void selectsTheActiveVersionAndKeepsThePreviousKeyAvailable() {
        byte[] first = new byte[32];
        byte[] second = new byte[32];
        second[0] = 2;

        runner.withPropertyValues("app.card-vault.active-key-version=2",
                "app.card-vault.keys.1=" + Base64.getEncoder().encodeToString(first),
                "app.card-vault.keys.2=" + Base64.getEncoder().encodeToString(second)).run(context -> {
            assertThat(context).hasSingleBean(CipherService.class);
            VaultKeys keys = context.getBean(VaultKeys.class);
            assertThat(keys.activeKeyVersion()).isEqualTo((short) 2);
            assertThat(keys.keyFor(keys.activeKeyVersion()).getAlgorithm()).isEqualTo("AES");
            assertThat(keys.keyFor(keys.activeKeyVersion()).getEncoded()).isEqualTo(second);
            assertThat(keys.keyFor((short) 1).getEncoded()).isEqualTo(first);
            assertThatThrownBy(() -> keys.keyFor((short) 3))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("version 3");
        });
    }

    @Test
    void failsStartupWhenTheActiveVersionHasNoKey() {
        runner.withPropertyValues("app.card-vault.active-key-version=2",
                "app.card-vault.keys.1=" + Base64.getEncoder().encodeToString(new byte[32])).run(context ->
                assertThat(context.getStartupFailure()).hasRootCauseMessage("No vault key configured for version 2"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"not-base64!", "", "YQ=="})
    void failsStartupForAnInvalidKeyEvenIfItIsNotActive(String invalidKey) {
        runner.withPropertyValues("app.card-vault.active-key-version=1",
                "app.card-vault.keys.1=" + Base64.getEncoder().encodeToString(new byte[32]),
                "app.card-vault.keys.2=" + invalidKey).run(context ->
                assertThat(context.getStartupFailure()).hasRootCauseMessage(
                        "Vault key for version 2 must be 32 bytes encoded in Base64"));
    }
}