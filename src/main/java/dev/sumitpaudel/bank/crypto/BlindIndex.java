package dev.sumitpaudel.bank.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.HexFormat;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import org.springframework.stereotype.Component;

import dev.sumitpaudel.bank.config.BankProperties;

/**
 * Keyed HMAC-SHA256 of an encrypted value. It lets the database find a row by account
 * number with an indexed equality lookup, without being able to reverse the number.
 * A separate key from the encryption key limits the blast radius if one leaks.
 */
@Component
public class BlindIndex {

    private final SecretKeySpec key;

    public BlindIndex(BankProperties properties) {
        this.key = new SecretKeySpec(
                KeyMaterial.decode(properties.security().blindIndexKey(), "bank.security.blind-index-key", 32),
                "HmacSHA256");
    }

    public String of(String value) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(key);
            return HexFormat.of().formatHex(mac.doFinal(value.getBytes(StandardCharsets.UTF_8)));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("HMAC computation failed", e);
        }
    }
}
