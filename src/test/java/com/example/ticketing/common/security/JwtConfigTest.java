package com.example.ticketing.common.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;

import java.time.Duration;
import java.util.Base64;
import javax.crypto.SecretKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class JwtConfigTest {

    @Test
    void createsAnotherRandomKeyOf64BytesEveryTime() {
        SecretKey key = signingKey("random");

        assertThat(key.getEncoded()).hasSize(64).isNotEqualTo(signingKey("random").getEncoded());
    }

    @ParameterizedTest
    @ValueSource(ints = {64, 100})
    void usesTheGivenKey(int length) {
        byte[] key = key(length);

        assertThat(signingKey(Base64.getEncoder().encodeToString(key)).getEncoded())
                .isEqualTo(key);
    }

    @Test
    void refusesAShortKeyWithoutRevealingIt() {
        String secret = Base64.getEncoder().encodeToString(key(63));

        assertThatIllegalStateException()
                .isThrownBy(() -> signingKey(secret))
                .withMessageContaining("at least 64 random bytes")
                .withMessageNotContaining(secret);
    }

    /** 64 characters are not 64 bytes: in Base64 they only contain 48. */
    @ParameterizedTest
    @ValueSource(
            strings = {
                "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
                "a-password-that-is-long-enough-but-is-neither-random-nor-in-base64-format",
            })
    void refusesTextThatIsLongEnoughButNoKey(String secret) {
        assertThatIllegalStateException().isThrownBy(() -> signingKey(secret));
    }

    private static SecretKey signingKey(String secret) {
        return new JwtConfig()
                .jwtSigningKey(new JwtProperties("issuer", secret, Duration.ofMinutes(15), Duration.ofDays(7)));
    }

    private static byte[] key(int length) {
        byte[] key = new byte[length];
        for (int i = 0; i < length; i++) {
            key[i] = (byte) i;
        }
        return key;
    }
}
