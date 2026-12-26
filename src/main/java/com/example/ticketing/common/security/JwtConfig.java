package com.example.ticketing.common.security;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.util.Base64;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * Both token types are signed with the same key, so a valid signature alone does not tell them apart. Each decoder
 * therefore also requires its own {@code token_type}: a refresh token is useless as a bearer token, and vice versa.
 */
@Configuration(proxyBeanMethods = false)
public class JwtConfig {

    public static final String ACCESS_TOKEN_DECODER = "accessTokenDecoder";
    public static final String REFRESH_TOKEN_DECODER = "refreshTokenDecoder";

    /** Used instead of a key, it lets the application create a new one at every start. */
    static final String RANDOM_SECRET = "random";

    /** HS512 needs a key that is at least as long as its hash. */
    private static final int KEY_BYTES = 64;

    /** Does not repeat the rejected secret, because the message ends up in the logs. */
    private static final String INVALID_SECRET =
            "JWT_SECRET must be a key of at least " + KEY_BYTES + " random bytes in Base64";

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    /** A bean, because the encoder and the decoders have to share one key, also if it is random. */
    @Bean
    public SecretKey jwtSigningKey(JwtProperties properties) {
        byte[] key = RANDOM_SECRET.equals(properties.secret()) ? randomKey() : decodeKey(properties.secret());
        return new SecretKeySpec(key, "HmacSHA512");
    }

    @Bean
    public JwtEncoder jwtEncoder(SecretKey jwtSigningKey) {
        return NimbusJwtEncoder.withSecretKey(jwtSigningKey)
                .algorithm(MacAlgorithm.HS512)
                .build();
    }

    @Bean(ACCESS_TOKEN_DECODER)
    public JwtDecoder accessTokenDecoder(JwtProperties properties, SecretKey jwtSigningKey, Clock clock) {
        return decoder(properties, jwtSigningKey, clock, TokenClaims.ACCESS);
    }

    @Bean(REFRESH_TOKEN_DECODER)
    public JwtDecoder refreshTokenDecoder(JwtProperties properties, SecretKey jwtSigningKey, Clock clock) {
        return decoder(properties, jwtSigningKey, clock, TokenClaims.REFRESH);
    }

    private static JwtDecoder decoder(JwtProperties properties, SecretKey key, Clock clock, String tokenType) {
        // The same application issues and verifies the tokens, so no clock skew has to be tolerated.
        JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ZERO);
        timestamps.setClock(clock);
        timestamps.setAllowEmptyExpiryClaim(false);

        // Pinning the algorithm also rejects unsigned tokens ("alg": "none").
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key)
                .macAlgorithm(MacAlgorithm.HS512)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                timestamps,
                new JwtIssuerValidator(properties.issuer()),
                new JwtClaimValidator<>(TokenClaims.TOKEN_TYPE, tokenType::equals)));
        return decoder;
    }

    private static byte[] randomKey() {
        byte[] key = new byte[KEY_BYTES];
        SECURE_RANDOM.nextBytes(key);
        return key;
    }

    /** Only the length can be checked. Whether the key is really random is up to whoever created it. */
    private static byte[] decodeKey(String secret) {
        byte[] key;
        try {
            key = Base64.getDecoder().decode(secret);
        } catch (IllegalArgumentException exception) {
            throw new IllegalStateException(INVALID_SECRET, exception);
        }
        if (key.length < KEY_BYTES) {
            throw new IllegalStateException(INVALID_SECRET);
        }
        return key;
    }
}
