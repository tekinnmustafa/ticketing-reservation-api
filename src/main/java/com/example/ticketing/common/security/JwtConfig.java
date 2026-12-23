package com.example.ticketing.common.security;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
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

    @Bean
    public JwtEncoder jwtEncoder(JwtProperties properties) {
        return NimbusJwtEncoder.withSecretKey(signingKey(properties))
                .algorithm(MacAlgorithm.HS256)
                .build();
    }

    @Bean(ACCESS_TOKEN_DECODER)
    public JwtDecoder accessTokenDecoder(JwtProperties properties, Clock clock) {
        return decoder(properties, clock, TokenClaims.ACCESS);
    }

    @Bean(REFRESH_TOKEN_DECODER)
    public JwtDecoder refreshTokenDecoder(JwtProperties properties, Clock clock) {
        return decoder(properties, clock, TokenClaims.REFRESH);
    }

    private static JwtDecoder decoder(JwtProperties properties, Clock clock, String tokenType) {
        // The same application issues and verifies the tokens, so no clock skew has to be tolerated.
        JwtTimestampValidator timestamps = new JwtTimestampValidator(Duration.ZERO);
        timestamps.setClock(clock);
        timestamps.setAllowEmptyExpiryClaim(false);

        // Pinning the algorithm also rejects unsigned tokens ("alg": "none").
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(signingKey(properties))
                .macAlgorithm(MacAlgorithm.HS256)
                .build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                timestamps,
                new JwtIssuerValidator(properties.issuer()),
                new JwtClaimValidator<>(TokenClaims.TOKEN_TYPE, tokenType::equals)));
        return decoder;
    }

    private static SecretKey signingKey(JwtProperties properties) {
        return new SecretKeySpec(properties.secret().getBytes(StandardCharsets.UTF_8), "HmacSHA256");
    }
}
