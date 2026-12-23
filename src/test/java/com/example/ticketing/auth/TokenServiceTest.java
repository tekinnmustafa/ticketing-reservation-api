package com.example.ticketing.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.example.ticketing.common.error.UnauthorizedException;
import com.example.ticketing.common.security.JwtConfig;
import com.example.ticketing.common.security.JwtProperties;
import com.example.ticketing.common.security.TokenClaims;
import com.example.ticketing.user.Role;
import com.example.ticketing.user.User;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.test.util.ReflectionTestUtils;

class TokenServiceTest {

    private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
    private static final Duration ACCESS_TTL = Duration.ofMinutes(15);
    private static final Duration REFRESH_TTL = Duration.ofDays(7);

    private final JwtProperties properties = propertiesWithSecret("a".repeat(32));
    private final User user = userWithId(UUID.randomUUID());
    private final RefreshToken refreshToken = refreshTokenWithId(UUID.randomUUID());

    @Test
    void accessTokenIdentifiesTheUserAndTheirRoles() {
        Jwt jwt = decodeAccessToken(tokenServiceAt(NOW).createAccessToken(user, NOW), NOW);

        assertThat(jwt.getSubject()).isEqualTo(user.getId().toString());
        assertThat(jwt.getClaimAsStringList(TokenClaims.ROLES)).containsExactly("CUSTOMER", "ORGANIZER");
        assertThat(jwt.getExpiresAt()).isEqualTo(NOW.plus(ACCESS_TTL));
        assertThat(jwt.getClaims()).doesNotContainKeys("email", "password");
    }

    @Test
    void accessTokenExpires() {
        String token = tokenServiceAt(NOW).createAccessToken(user, NOW);
        Instant expiry = NOW.plus(ACCESS_TTL);
        Instant tooLate = expiry.plusSeconds(1);

        assertThat(decodeAccessToken(token, expiry.minusSeconds(1))).isNotNull();
        assertThatExceptionOfType(JwtException.class).isThrownBy(() -> decodeAccessToken(token, tooLate));
    }

    @Test
    void refreshTokenIsNotAcceptedAsAccessToken() {
        String token = tokenServiceAt(NOW).createRefreshToken(refreshToken);

        assertThatExceptionOfType(JwtException.class).isThrownBy(() -> decodeAccessToken(token, NOW));
    }

    @Test
    void accessTokenIsNotAcceptedAsRefreshToken() {
        TokenService tokenService = tokenServiceAt(NOW);
        String token = tokenService.createAccessToken(user, NOW);

        assertThatExceptionOfType(UnauthorizedException.class)
                .isThrownBy(() -> tokenService.readRefreshTokenId(token));
    }

    @Test
    void readsTheIdOfARefreshToken() {
        TokenService tokenService = tokenServiceAt(NOW);

        assertThat(tokenService.readRefreshTokenId(tokenService.createRefreshToken(refreshToken)))
                .isEqualTo(refreshToken.getId());
    }

    @Test
    void refreshTokenExpires() {
        String token = tokenServiceAt(NOW).createRefreshToken(refreshToken);
        TokenService later = tokenServiceAt(NOW.plus(REFRESH_TTL).plusSeconds(1));

        assertThatExceptionOfType(UnauthorizedException.class).isThrownBy(() -> later.readRefreshTokenId(token));
    }

    @Test
    void rejectsTokensSignedWithAnotherKey() {
        JwtProperties attacker = propertiesWithSecret("b".repeat(32));
        String forged = tokenService(attacker, NOW).createRefreshToken(refreshToken);
        TokenService tokenService = tokenServiceAt(NOW);

        assertThatExceptionOfType(UnauthorizedException.class)
                .isThrownBy(() -> tokenService.readRefreshTokenId(forged));
    }

    @Test
    void rejectsTextThatIsNotAToken() {
        TokenService tokenService = tokenServiceAt(NOW);

        assertThatExceptionOfType(UnauthorizedException.class)
                .isThrownBy(() -> tokenService.readRefreshTokenId("not-a-token"));
    }

    private TokenService tokenServiceAt(Instant now) {
        return tokenService(properties, now);
    }

    private static TokenService tokenService(JwtProperties properties, Instant now) {
        JwtConfig config = new JwtConfig();
        return new TokenService(
                config.jwtEncoder(properties), config.refreshTokenDecoder(properties, clockAt(now)), properties);
    }

    private Jwt decodeAccessToken(String token, Instant now) {
        return new JwtConfig().accessTokenDecoder(properties, clockAt(now)).decode(token);
    }

    private static Clock clockAt(Instant now) {
        return Clock.fixed(now, ZoneOffset.UTC);
    }

    private static JwtProperties propertiesWithSecret(String secret) {
        return new JwtProperties("ticketing-reservation-api", secret, ACCESS_TTL, REFRESH_TTL);
    }

    private static User userWithId(UUID id) {
        User user = new User("ada@example.com", "hash", Set.of(Role.ORGANIZER, Role.CUSTOMER), NOW);
        ReflectionTestUtils.setField(user, "id", id);
        return user;
    }

    private static RefreshToken refreshTokenWithId(UUID id) {
        RefreshToken token = new RefreshToken(UUID.randomUUID(), UUID.randomUUID(), NOW, NOW.plus(REFRESH_TTL));
        ReflectionTestUtils.setField(token, "id", id);
        return token;
    }
}
