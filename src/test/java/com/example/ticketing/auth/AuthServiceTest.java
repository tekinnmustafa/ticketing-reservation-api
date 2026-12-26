package com.example.ticketing.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.example.ticketing.audit.AuditAction;
import com.example.ticketing.audit.AuditResourceType;
import com.example.ticketing.audit.AuditService;
import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.ErrorCode;
import com.example.ticketing.common.error.UnauthorizedException;
import com.example.ticketing.common.security.JwtProperties;
import com.example.ticketing.user.Role;
import com.example.ticketing.user.User;
import com.example.ticketing.user.UserRepository;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.hibernate.exception.ConstraintViolationException;
import org.hibernate.exception.ConstraintViolationException.ConstraintKind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
    private static final String DUMMY_HASH = "dummy-hash";
    private static final JwtProperties PROPERTIES =
            new JwtProperties("issuer", "random", Duration.ofMinutes(15), Duration.ofDays(7));

    @Mock
    private UserRepository users;

    @Mock
    private RefreshTokenRepository refreshTokens;

    @Mock
    private TokenService tokenService;

    @Mock
    private PasswordEncoder passwordEncoder;

    @Mock
    private AuditService audit;

    @Mock
    private PlatformTransactionManager transactionManager;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        when(passwordEncoder.encode(anyString())).thenReturn(DUMMY_HASH);
        authService = new AuthService(
                users,
                refreshTokens,
                tokenService,
                passwordEncoder,
                audit,
                PROPERTIES,
                transactionManager,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void checksAPasswordEvenIfTheEmailIsUnknown() {
        when(users.findByEmail("nobody@example.com")).thenReturn(Optional.empty());
        LoginRequest request = new LoginRequest("nobody@example.com", "secret");

        assertThatExceptionOfType(UnauthorizedException.class)
                .isThrownBy(() -> authService.login(request))
                .returns(ErrorCode.INVALID_CREDENTIALS, UnauthorizedException::getCode);

        verify(passwordEncoder).matches("secret", DUMMY_HASH);
        verify(audit).log(null, AuditAction.LOGIN_FAILED, AuditResourceType.USER, null);
    }

    @Test
    void issuesNoTokensForAWrongPassword() {
        User user = new User("ada@example.com", "real-hash", Set.of(Role.CUSTOMER), NOW);
        when(users.findByEmail("ada@example.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("wrong", "real-hash")).thenReturn(false);
        LoginRequest request = new LoginRequest("ada@example.com", "wrong");

        assertThatExceptionOfType(UnauthorizedException.class).isThrownBy(() -> authService.login(request));

        verify(refreshTokens, never()).save(any());
        assertThat(user.getLastLoginAt()).isNull();
    }

    @Test
    void recordsTheLoginTime() {
        User user = new User("ada@example.com", "real-hash", Set.of(Role.CUSTOMER), NOW.minusSeconds(60));
        when(users.findByEmail("ada@example.com")).thenReturn(Optional.of(user));
        when(users.findById(any())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("right", "real-hash")).thenReturn(true);
        when(tokenService.createAccessToken(user, NOW)).thenReturn("access");

        TokenResponse response = authService.login(new LoginRequest(" ADA@example.com ", "right"));

        assertThat(response.accessToken()).isEqualTo("access");
        assertThat(response.expiresIn()).isEqualTo(900);
        assertThat(user.getLastLoginAt()).isEqualTo(NOW);
    }

    @Test
    void aSessionStartsWithTheLogin() {
        User user = new User("ada@example.com", "real-hash", Set.of(Role.CUSTOMER), NOW);
        when(users.findByEmail("ada@example.com")).thenReturn(Optional.of(user));
        when(users.findById(any())).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("right", "real-hash")).thenReturn(true);

        authService.login(new LoginRequest("ada@example.com", "right"));

        assertThat(savedRefreshToken().getExpiresAt()).isEqualTo(NOW.plus(Duration.ofDays(7)));
    }

    @Test
    void refreshingDoesNotExtendTheSession() {
        Instant endOfSession = NOW.plus(Duration.ofDays(3));
        RefreshToken current = presentRefreshToken(endOfSession);
        User user = new User("ada@example.com", "hash", Set.of(Role.CUSTOMER), NOW);
        when(refreshTokens.revokeIfActive(any(), eq(NOW))).thenReturn(1);
        when(users.findById(current.getUserId())).thenReturn(Optional.of(user));

        authService.refresh(new RefreshRequest("raw"));

        assertThat(savedRefreshToken())
                .returns(current.getFamilyId(), RefreshToken::getFamilyId)
                .returns(endOfSession, RefreshToken::getExpiresAt);
    }

    /** The token was still valid when it was decoded, but the session has ended a moment later. */
    @Test
    void nothingIsIssuedOnceTheSessionIsOver() {
        presentRefreshToken(NOW);
        RefreshRequest request = new RefreshRequest("raw");

        assertThatExceptionOfType(UnauthorizedException.class)
                .isThrownBy(() -> authService.refresh(request))
                .returns(ErrorCode.INVALID_REFRESH_TOKEN, UnauthorizedException::getCode);

        verify(refreshTokens, never()).save(any());
        verify(audit, never()).log(any(), eq(AuditAction.REFRESH_TOKEN_REUSED), any(), any());
    }

    @Test
    void reportsAConflictIfAnotherRequestRegistersTheEmailFirst() {
        when(users.saveAndFlush(any())).thenThrow(violationOf(ConstraintKind.UNIQUE));
        RegisterRequest request = new RegisterRequest("ada@example.com", "password", null);

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> authService.register(request))
                .returns(ErrorCode.EMAIL_ALREADY_REGISTERED, ConflictException::getCode);

        verify(audit, never()).log(any(), eq(AuditAction.USER_REGISTERED), any(), any());
    }

    /** Otherwise the client would be told something wrong, and the real cause would not be logged. */
    @ParameterizedTest
    @EnumSource(value = ConstraintKind.class, mode = EnumSource.Mode.EXCLUDE, names = "UNIQUE")
    void otherDatabaseErrorsAreNotMistakenForARegisteredEmail(ConstraintKind kind) {
        DataIntegrityViolationException violation = violationOf(kind);
        when(users.saveAndFlush(any())).thenThrow(violation);
        RegisterRequest request = new RegisterRequest("ada@example.com", "password", null);

        assertThatExceptionOfType(DataIntegrityViolationException.class)
                .isThrownBy(() -> authService.register(request))
                .isSameAs(violation);
    }

    private static DataIntegrityViolationException violationOf(ConstraintKind kind) {
        SQLException reason = new SQLException("rejected by the database");
        return new DataIntegrityViolationException(
                "could not execute statement", new ConstraintViolationException("insert", reason, kind, null));
    }

    private RefreshToken presentRefreshToken(Instant endOfSession) {
        UUID id = UUID.randomUUID();
        RefreshToken token =
                new RefreshToken(UUID.randomUUID(), UUID.randomUUID(), NOW.minusSeconds(60), endOfSession);
        when(tokenService.readRefreshTokenId("raw")).thenReturn(id);
        when(refreshTokens.findById(id)).thenReturn(Optional.of(token));
        return token;
    }

    private RefreshToken savedRefreshToken() {
        ArgumentCaptor<RefreshToken> saved = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokens).save(saved.capture());
        return saved.getValue();
    }
}
