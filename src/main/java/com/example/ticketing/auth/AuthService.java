package com.example.ticketing.auth;

import com.example.ticketing.audit.AuditAction;
import com.example.ticketing.audit.AuditResourceType;
import com.example.ticketing.audit.AuditService;
import com.example.ticketing.common.error.ConflictException;
import com.example.ticketing.common.error.DatabaseErrors;
import com.example.ticketing.common.error.ErrorCode;
import com.example.ticketing.common.error.UnauthorizedException;
import com.example.ticketing.common.security.JwtProperties;
import com.example.ticketing.user.User;
import com.example.ticketing.user.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AuthService {

    private static final String BEARER = "Bearer";

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final TokenService tokenService;
    private final PasswordEncoder passwordEncoder;
    private final AuditService audit;
    private final JwtProperties jwtProperties;
    private final TransactionTemplate transaction;
    private final Clock clock;
    private final String hashForUnknownUsers;

    public AuthService(
            UserRepository users,
            RefreshTokenRepository refreshTokens,
            TokenService tokenService,
            PasswordEncoder passwordEncoder,
            AuditService audit,
            JwtProperties jwtProperties,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.tokenService = tokenService;
        this.passwordEncoder = passwordEncoder;
        this.audit = audit;
        this.jwtProperties = jwtProperties;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
        this.hashForUnknownUsers = passwordEncoder.encode(UUID.randomUUID().toString());
    }

    /** The transaction only starts when the password has been hashed, for the same reason as in {@link #login}. */
    public UserResponse register(RegisterRequest request) {
        if (users.existsByEmail(request.email())) {
            throw emailAlreadyRegistered();
        }
        User user = new User(
                request.email(),
                passwordEncoder.encode(request.password()),
                Set.of(request.role().toRole()),
                clock.instant());
        return transaction.execute(status -> save(user));
    }

    private UserResponse save(User user) {
        try {
            users.saveAndFlush(user);
        } catch (DataIntegrityViolationException exception) {
            // A concurrent request registered the email after the check above; the unique constraint caught it.
            throw DatabaseErrors.isDuplicate(exception) ? emailAlreadyRegistered() : exception;
        }
        recordAction(user.getId(), AuditAction.USER_REGISTERED);
        return UserResponse.from(user);
    }

    /**
     * Not transactional as a whole, because BCrypt is slow on purpose. A transaction would hold its database connection
     * meanwhile, and many logins at once would leave none for anybody else.
     */
    public TokenResponse login(LoginRequest request) {
        Optional<User> candidate = users.findByEmail(User.normalizeEmail(request.email()));
        // Unknown emails also cost one BCrypt check. Otherwise the response time would reveal who is registered.
        boolean passwordMatches = passwordEncoder.matches(
                request.password(), candidate.map(User::getPasswordHash).orElse(hashForUnknownUsers));

        if (candidate.isEmpty() || !passwordMatches) {
            UUID attemptedUserId = candidate.map(User::getId).orElse(null);
            // Committed before the exception is thrown, because failed attempts must stay in the audit log
            transaction.executeWithoutResult(status ->
                    audit.log(null, AuditAction.LOGIN_FAILED, AuditResourceType.USER, attemptedUserId));
            throw invalidCredentials();
        }
        UUID userId = candidate.get().getId();
        return transaction.execute(status -> startSession(userId));
    }

    private TokenResponse startSession(UUID userId) {
        User user = users.findById(userId).orElseThrow(AuthService::invalidCredentials);
        Instant now = clock.instant();
        user.recordLogin(now);
        recordAction(userId, AuditAction.LOGIN_SUCCEEDED);
        return issueTokens(user, UUID.randomUUID(), now, now.plus(jwtProperties.refreshTokenTtl()));
    }

    /**
     * Exchanges a refresh token for a new token pair. Every refresh token works once. One that is presented again may
     * have been stolen, so the whole session is revoked. That revocation has to survive the exception, hence
     * {@code noRollbackFor}.
     *
     * <p>The new token expires when the old one would have, so a session ends a fixed time after the login.
     */
    @Transactional(noRollbackFor = UnauthorizedException.class)
    public TokenResponse refresh(RefreshRequest request) {
        RefreshToken token = findRefreshToken(request.refreshToken());
        UUID userId = token.getUserId();
        Instant now = clock.instant();

        if (token.isExpired(now)) {
            throw TokenService.invalidRefreshToken(); // It expired after its signature and dates were checked
        }
        if (refreshTokens.revokeIfActive(token.getId(), now) == 0) {
            endSession(token.getFamilyId(), now);
            recordAction(userId, AuditAction.REFRESH_TOKEN_REUSED);
            throw TokenService.invalidRefreshToken();
        }

        User user = users.findById(userId).orElseThrow(TokenService::invalidRefreshToken);
        recordAction(userId, AuditAction.TOKEN_REFRESHED);
        return issueTokens(user, token.getFamilyId(), now, token.getExpiresAt());
    }

    /**
     * Ends the session that the refresh token belongs to, even if the token was already exchanged for a new one. An
     * invalid token is an error: a client that sends its access token by mistake must not believe it is logged out.
     */
    @Transactional
    public void logout(LogoutRequest request) {
        RefreshToken token = findRefreshToken(request.refreshToken());
        if (endSession(token.getFamilyId(), clock.instant())) {
            recordAction(token.getUserId(), AuditAction.LOGGED_OUT);
        }
    }

    private RefreshToken findRefreshToken(String rawToken) {
        UUID tokenId = tokenService.readRefreshTokenId(rawToken);
        return refreshTokens.findById(tokenId).orElseThrow(TokenService::invalidRefreshToken);
    }

    /**
     * Revokes twice on purpose. If the session is being refreshed right now, the first statement waits for that, but
     * does not see the token it creates. Only a statement that starts afterwards does.
     *
     * @return whether the session was still active
     */
    private boolean endSession(UUID familyId, Instant now) {
        int revoked = refreshTokens.revokeFamily(familyId, now);
        revoked += refreshTokens.revokeFamily(familyId, now);
        return revoked > 0;
    }

    private TokenResponse issueTokens(User user, UUID familyId, Instant now, Instant sessionEnd) {
        RefreshToken refreshToken =
                refreshTokens.save(new RefreshToken(user.getId(), familyId, now, sessionEnd));
        return new TokenResponse(
                tokenService.createAccessToken(user, now),
                tokenService.createRefreshToken(refreshToken),
                BEARER,
                jwtProperties.accessTokenTtl().toSeconds());
    }

    /** For everything that known users do with their own account. */
    private void recordAction(UUID userId, AuditAction action) {
        audit.log(userId, action, AuditResourceType.USER, userId);
    }

    private static UnauthorizedException invalidCredentials() {
        return new UnauthorizedException(ErrorCode.INVALID_CREDENTIALS, "Email or password is incorrect");
    }

    private static ConflictException emailAlreadyRegistered() {
        return new ConflictException(ErrorCode.EMAIL_ALREADY_REGISTERED, "This email is already registered");
    }
}
