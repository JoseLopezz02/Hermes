package com.gateway.vault.application;

public record Sealed(byte[] iv, byte[] ciphertext, short version) {
}
