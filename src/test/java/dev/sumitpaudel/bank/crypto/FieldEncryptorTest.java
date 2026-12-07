package dev.sumitpaudel.bank.crypto;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Base64;

import org.junit.jupiter.api.Test;

import dev.sumitpaudel.bank.config.BankProperties;

class FieldEncryptorTest {

    private static final String KEY_A = Base64.getEncoder().encodeToString(new byte[32]);
    private static final String KEY_B = Base64.getEncoder().encodeToString("b".repeat(32).getBytes());

    private final FieldEncryptor encryptor = new FieldEncryptor(propertiesWith(KEY_A));

    @Test
    void roundTripsPlaintext() {
        assertThat(encryptor.decrypt(encryptor.encrypt("123456789"))).isEqualTo("123456789");
    }

    @Test
    void neverStoresPlaintextAndUsesAFreshIvEachTime() {
        String first = encryptor.encrypt("123456789");
        String second = encryptor.encrypt("123456789");

        assertThat(first).startsWith("v1:").doesNotContain("123456789");
        assertThat(first).isNotEqualTo(second);
    }

    @Test
    void detectsTamperedCiphertext() {
        String stored = encryptor.encrypt("123456789");
        byte[] raw = Base64.getDecoder().decode(stored.substring(3));
        raw[raw.length - 1] ^= 0x01;
        String tampered = "v1:" + Base64.getEncoder().encodeToString(raw);

        assertThatThrownBy(() -> encryptor.decrypt(tampered))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("tampered");
    }

    @Test
    void cannotDecryptWithADifferentKey() {
        String stored = encryptor.encrypt("123456789");
        FieldEncryptor otherKey = new FieldEncryptor(propertiesWith(KEY_B));

        assertThatThrownBy(() -> otherKey.decrypt(stored)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void failsFastWhenKeyIsMissingOrTooShort() {
        assertThatThrownBy(() -> new FieldEncryptor(propertiesWith("")))
                .hasMessageContaining("bank.security.encryption-key is not set");
        String shortKey = Base64.getEncoder().encodeToString(new byte[16]);
        assertThatThrownBy(() -> new FieldEncryptor(propertiesWith(shortKey)))
                .hasMessageContaining("at least 32 bytes");
    }

    @Test
    void blindIndexIsDeterministicAndKeyed() {
        BlindIndex indexA = new BlindIndex(propertiesWith(KEY_A));
        BlindIndex indexB = new BlindIndex(propertiesWith(KEY_B));

        assertThat(indexA.of("000011112222")).isEqualTo(indexA.of("000011112222")).hasSize(64);
        assertThat(indexA.of("000011112222")).isNotEqualTo(indexB.of("000011112222"));
    }

    private static BankProperties propertiesWith(String key) {
        return new BankProperties(new BankProperties.Security(null, key, key, null), null, null);
    }
}
