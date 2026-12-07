package dev.sumitpaudel.bank.crypto;

import java.util.Base64;

/** Decodes base64 keys from configuration and fails fast with a clear message when they are unusable. */
public final class KeyMaterial {

    private KeyMaterial() {
    }

    public static byte[] decode(String base64, String propertyName, int minimumBytes) {
        if (base64 == null || base64.isBlank()) {
            throw new IllegalStateException(propertyName + " is not set. Generate one with: openssl rand -base64 32");
        }
        byte[] key;
        try {
            key = Base64.getDecoder().decode(base64.trim());
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException(propertyName + " must be base64-encoded", e);
        }
        if (key.length < minimumBytes) {
            throw new IllegalStateException(
                    propertyName + " must decode to at least " + minimumBytes + " bytes (got " + key.length + ")");
        }
        return key;
    }
}
