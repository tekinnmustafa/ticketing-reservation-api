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
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    private static final Instant NOW = Instant.parse("2030-01-01T00:00:00Z");
    private static final String DUMMY_HASH = "dummy-hash";
    private static final JwtProperties PROPERTIES =
            new JwtProperties("issuer", "x".repeat(32), Duration.ofMinutes(15), Duration.ofDays(7));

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
        when(passwordEncoder.matches("right", "real-hash")).thenReturn(true);
        when(tokenService.createAccessToken(user, NOW)).thenReturn("access");

        TokenResponse response = authService.login(new LoginRequest(" ADA@example.com ", "right"));

        assertThat(response.accessToken()).isEqualTo("access");
        assertThat(response.expiresIn()).isEqualTo(900);
        assertThat(user.getLastLoginAt()).isEqualTo(NOW);
    }

    @Test
    void reportsAConflictIfAnotherRequestRegistersTheEmailFirst() {
        when(users.existsByEmail("ada@example.com")).thenReturn(false);
        when(users.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_users_email"));
        RegisterRequest request = new RegisterRequest("ada@example.com", "password", null);

        assertThatExceptionOfType(ConflictException.class)
                .isThrownBy(() -> authService.register(request))
                .returns(ErrorCode.EMAIL_ALREADY_REGISTERED, ConflictException::getCode);

        verify(audit, never()).log(any(), eq(AuditAction.USER_REGISTERED), any(), any());
    }
}
