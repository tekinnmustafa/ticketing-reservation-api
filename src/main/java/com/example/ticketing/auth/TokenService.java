package com.example.ticketing.auth;

import com.example.ticketing.common.error.ErrorCode;
import com.example.ticketing.common.error.UnauthorizedException;
import com.example.ticketing.common.security.JwtConfig;
import com.example.ticketing.common.security.JwtProperties;
import com.example.ticketing.common.security.TokenClaims;
import com.example.ticketing.user.User;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.stereotype.Service;

/** Creates and reads JWTs. Whether a refresh token is still active is decided by {@link AuthService}. */
@Service
public class TokenService {

    private static final JwsHeader HEADER =
            JwsHeader.with(MacAlgorithm.HS256).type("JWT").build();

    private final JwtEncoder encoder;
    private final JwtDecoder refreshTokenDecoder;
    private final JwtProperties properties;

    public TokenService(
            JwtEncoder encoder,
            @Qualifier(JwtConfig.REFRESH_TOKEN_DECODER) JwtDecoder refreshTokenDecoder,
            JwtProperties properties) {
        this.encoder = encoder;
        this.refreshTokenDecoder = refreshTokenDecoder;
        this.properties = properties;
    }

    /** Carries the roles, so requests are authorized without a database query. */
    public String createAccessToken(User user, Instant now) {
        List<String> roles = user.getRoles().stream().map(Enum::name).sorted().toList();
        return encode(JwtClaimsSet.builder()
                .id(UUID.randomUUID().toString())
                .subject(user.getId().toString())
                .issuedAt(now)
                .expiresAt(now.plus(properties.accessTokenTtl()))
                .claim(TokenClaims.TOKEN_TYPE, TokenClaims.ACCESS)
                .claim(TokenClaims.ROLES, roles));
    }

    /** Carries no roles: they are read from the database again on every refresh. */
    public String createRefreshToken(RefreshToken token) {
        return encode(JwtClaimsSet.builder()
                .id(token.getId().toString())
                .subject(token.getUserId().toString())
                .issuedAt(token.getCreatedAt())
                .expiresAt(token.getExpiresAt())
                .claim(TokenClaims.TOKEN_TYPE, TokenClaims.REFRESH));
    }

    /**
     * Verifies signature, expiry, issuer and type of a refresh token.
     *
     * @return the id under which its state is stored
     */
    public UUID readRefreshTokenId(String rawToken) {
        try {
            // createRefreshToken puts an id into every token
            return UUID.fromString(Objects.requireNonNull(refreshTokenDecoder.decode(rawToken).getId()));
        } catch (JwtException exception) {
            throw invalidRefreshToken();
        }
    }

    /** One message for every cause, so the response does not help an attacker. */
    static UnauthorizedException invalidRefreshToken() {
        return new UnauthorizedException(
                ErrorCode.INVALID_REFRESH_TOKEN, "Refresh token is invalid, expired or already used");
    }

    private String encode(JwtClaimsSet.Builder claims) {
        JwtClaimsSet claimsSet = claims.issuer(properties.issuer()).build();
        return encoder.encode(JwtEncoderParameters.from(HEADER, claimsSet)).getTokenValue();
    }
}
