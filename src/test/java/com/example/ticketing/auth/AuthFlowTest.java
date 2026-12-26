package com.example.ticketing.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ticketing.audit.AuditAction;
import com.example.ticketing.audit.AuditLog;
import com.example.ticketing.audit.AuditLogRepository;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.user.Role;
import com.example.ticketing.user.User;
import com.example.ticketing.user.UserRepository;
import com.jayway.jsonpath.JsonPath;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

@IntegrationTest
class AuthFlowTest {

    private static final String PASSWORD = "correct-password";

    @Autowired
    private MockMvc mvc;

    @Autowired
    private UserRepository users;

    @Autowired
    private AuditLogRepository auditLogs;

    @Autowired
    private RefreshTokenRepository refreshTokens;

    private final String email = "user-" + UUID.randomUUID() + "@example.com";

    @Test
    void registersACustomerByDefault() throws Exception {
        register(email, PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email))
                .andExpect(jsonPath("$.roles[0]").value("CUSTOMER"))
                .andExpect(content().string(not(containsString("assword"))));

        assertThat(storedUser().getPasswordHash()).startsWith("$2").doesNotContain(PASSWORD);
        assertThat(auditActions()).containsExactly(AuditAction.USER_REGISTERED);
    }

    @Test
    void registersAnOrganizerOnRequest() throws Exception {
        send("/register", """
                {"email": "%s", "password": "%s", "role": "ORGANIZER"}""".formatted(email, PASSWORD))
                .andExpect(status().isCreated());

        assertThat(storedUser().getRoles()).containsExactly(Role.ORGANIZER);
    }

    @Test
    void nobodyCanRegisterAsAdmin() throws Exception {
        send("/register", """
                {"email": "%s", "password": "%s", "role": "ADMIN"}""".formatted(email, PASSWORD))
                .andExpect(status().isBadRequest());

        assertThat(users.existsByEmail(email)).isFalse();
    }

    @Test
    void unknownRolesPropertyGrantsNothing() throws Exception {
        send("/register", """
                {"email": "%s", "password": "%s", "roles": ["ADMIN"]}""".formatted(email, PASSWORD))
                .andExpect(status().isCreated());

        assertThat(storedUser().getRoles()).containsExactly(Role.CUSTOMER);
    }

    @Test
    void emailIsUniqueRegardlessOfCase() throws Exception {
        register(email, PASSWORD).andExpect(status().isCreated());

        register(email.toUpperCase(Locale.ROOT), PASSWORD)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("EMAIL_ALREADY_REGISTERED"));
    }

    @Test
    void registersTheEmailWithoutSurroundingSpaces() throws Exception {
        register("  " + email + " ", PASSWORD)
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.email").value(email));
    }

    /** In lower case, "İ" becomes two characters, so this email fits into the column only as it was sent. */
    @Test
    void rejectsAnEmailThatIsTooLongInLowerCase() throws Exception {
        String label = "a".repeat(60) + ".";
        String tooLong = "İ".repeat(30) + "@" + label.repeat(3) + "a".repeat(36) + ".com";
        assertThat(tooLong).hasSize(254);

        register(tooLong, PASSWORD)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors.length()").value(1))
                .andExpect(jsonPath("$.errors[0].field").value("email"))
                .andExpect(jsonPath("$.errors[0].message").value("size must be between 0 and 254"));
    }

    @Test
    void rejectsInvalidRegistrations() throws Exception {
        register("not-an-email", "short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.errors.length()").value(2));
    }

    /** PostgreSQL cannot even search for such a text. */
    @Test
    void rejectsANullCharacterInTheEmailOfALogin() throws Exception {
        send("/login", """
                {"email": "a\\u0000b", "password": "%s"}""".formatted(PASSWORD))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("email"));
    }

    @Test
    void validationMessagesDoNotDependOnTheLanguageOfTheCaller() throws Exception {
        mvc.perform(post("/api/auth/register")
                        .header("Accept-Language", "tr")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"email\": \"%s\", \"password\": \" \"}".formatted(email)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[?(@.message == 'must not be blank')]").exists())
                .andExpect(jsonPath("$.errors[?(@.message =~ /must have at least 8 characters.*/)]")
                        .exists());
    }

    @Test
    void reportsAPasswordOfTheWrongLengthOnce() throws Exception {
        String tooManyBytes = "ş".repeat(40); // 40 characters, but 80 bytes

        for (String password : List.of("a".repeat(7), "a".repeat(73), tooManyBytes)) {
            register(email, password)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors.length()").value(1))
                    .andExpect(jsonPath("$.errors[0].field").value("password"));
        }
    }

    @Test
    void acceptsTheShortestAndTheLongestPassword() throws Exception {
        register("short-" + email, "a".repeat(8)).andExpect(status().isCreated());
        register("long-" + email, "a".repeat(72)).andExpect(status().isCreated());
    }

    @Test
    void failedLoginsLookTheSameAndAreAudited() throws Exception {
        register(email, PASSWORD);

        String wrongPassword = login(email, "wrong-password")
                .andExpect(status().isUnauthorized())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String unknownEmail = login("nobody-" + email, PASSWORD)
                .andExpect(status().isUnauthorized())
                .andReturn()
                .getResponse()
                .getContentAsString();

        assertThat(wrongPassword).isEqualTo(unknownEmail).contains("INVALID_CREDENTIALS");
        assertThat(auditActions()).containsExactly(AuditAction.USER_REGISTERED, AuditAction.LOGIN_FAILED);
    }

    @Test
    void loginUpdatesTheUserAndRecordsTheClient() throws Exception {
        register(email, PASSWORD);

        login(email, PASSWORD)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.tokenType").value("Bearer"))
                .andExpect(jsonPath("$.expiresIn").value(900));

        assertThat(storedUser().getLastLoginAt()).isNotNull();
        assertThat(auditEntries()).last().satisfies(entry -> {
            assertThat(entry.getAction()).isEqualTo(AuditAction.LOGIN_SUCCEEDED);
            assertThat(entry.getIp()).isEqualTo("127.0.0.1");
            assertThat(entry.getUserAgent()).isEqualTo("test-client");
        });
    }

    @Test
    void refreshReplacesTheToken() throws Exception {
        String first = registerAndGetRefreshToken();

        String second = refreshTokenOf(refresh(first).andExpect(status().isOk()));

        assertThat(second).isNotEqualTo(first);
        refresh(second).andExpect(status().isOk());
    }

    /** AuthServiceTest checks the dates; this test checks that the end of the session survives in the database. */
    @Test
    void aSessionKeepsItsEndWhenItIsRefreshed() throws Exception {
        refresh(registerAndGetRefreshToken()).andExpect(status().isOk());

        UUID userId = storedUser().getId();
        List<RefreshToken> tokens = refreshTokens.findAll().stream()
                .filter(token -> userId.equals(token.getUserId()))
                .toList();
        assertThat(tokens).hasSize(2);
        assertThat(tokens.get(1).getExpiresAt()).isEqualTo(tokens.get(0).getExpiresAt());
    }

    @Test
    void reusingARefreshTokenEndsTheWholeSession() throws Exception {
        String stolen = registerAndGetRefreshToken();
        String current = refreshTokenOf(refresh(stolen).andExpect(status().isOk()));

        refresh(stolen)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));

        refresh(current).andExpect(status().isUnauthorized());
        assertThat(auditActions()).contains(AuditAction.REFRESH_TOKEN_REUSED);
    }

    @Test
    void reuseDoesNotEndOtherSessionsOfTheUser() throws Exception {
        String laptop = registerAndGetRefreshToken();
        String phone = refreshTokenOf(login(email, PASSWORD));
        refresh(laptop).andExpect(status().isOk());
        refresh(laptop).andExpect(status().isUnauthorized());

        refresh(phone).andExpect(status().isOk());
    }

    @Test
    void refreshIgnoresAnUnusableAccessTokenInTheHeader() throws Exception {
        String refreshToken = registerAndGetRefreshToken();

        mvc.perform(post("/api/auth/refresh")
                        .header("Authorization", "Bearer expired-or-broken")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"refreshToken\": \"%s\"}".formatted(refreshToken)))
                .andExpect(status().isOk());
    }

    @Test
    void logoutEndsOnlyThisSession() throws Exception {
        String laptop = registerAndGetRefreshToken();
        String phone = refreshTokenOf(login(email, PASSWORD));

        logout(laptop).andExpect(status().isNoContent()).andExpect(content().string(""));

        refresh(laptop).andExpect(status().isUnauthorized());
        refresh(phone).andExpect(status().isOk());
    }

    @Test
    void logoutCanBeRepeatedAndIsAuditedOnce() throws Exception {
        String refreshToken = registerAndGetRefreshToken();

        logout(refreshToken).andExpect(status().isNoContent());
        logout(refreshToken).andExpect(status().isNoContent());

        assertThat(auditActions()).containsOnlyOnce(AuditAction.LOGGED_OUT);
    }

    /** A client may not have received the answer to its last refresh. It must be able to log out nevertheless. */
    @Test
    void logoutAcceptsATokenThatWasAlreadyExchanged() throws Exception {
        String old = registerAndGetRefreshToken();
        String current = refreshTokenOf(refresh(old).andExpect(status().isOk()));

        logout(old).andExpect(status().isNoContent());

        refresh(current).andExpect(status().isUnauthorized());
    }

    @Test
    void logoutRejectsEverythingButARefreshToken() throws Exception {
        String refreshToken = registerAndGetRefreshToken();
        String accessToken = JsonPath.read(
                login(email, PASSWORD).andReturn().getResponse().getContentAsString(), "$.accessToken");

        for (String wrong : List.of(accessToken, "broken")) {
            logout(wrong)
                    .andExpect(status().isUnauthorized())
                    .andExpect(jsonPath("$.code").value("INVALID_REFRESH_TOKEN"));
        }

        refresh(refreshToken).andExpect(status().isOk());
    }

    private String registerAndGetRefreshToken() throws Exception {
        register(email, PASSWORD).andExpect(status().isCreated());
        return refreshTokenOf(login(email, PASSWORD).andExpect(status().isOk()));
    }

    private ResultActions register(String userEmail, String password) throws Exception {
        return send("/register", """
                {"email": "%s", "password": "%s"}""".formatted(userEmail, password));
    }

    private ResultActions login(String userEmail, String password) throws Exception {
        return send("/login", """
                {"email": "%s", "password": "%s"}""".formatted(userEmail, password));
    }

    private ResultActions refresh(String refreshToken) throws Exception {
        return send("/refresh", """
                {"refreshToken": "%s"}""".formatted(refreshToken));
    }

    private ResultActions logout(String refreshToken) throws Exception {
        return send("/logout", """
                {"refreshToken": "%s"}""".formatted(refreshToken));
    }

    private ResultActions send(String path, String json) throws Exception {
        return mvc.perform(post("/api/auth" + path)
                .header("User-Agent", "test-client")
                .contentType(MediaType.APPLICATION_JSON)
                .content(json));
    }

    private static String refreshTokenOf(ResultActions response) throws Exception {
        return JsonPath.read(response.andReturn().getResponse().getContentAsString(), "$.refreshToken");
    }

    private User storedUser() {
        return users.findByEmail(email).orElseThrow();
    }

    private List<AuditLog> auditEntries() {
        UUID userId = storedUser().getId();
        return auditLogs.findAll().stream()
                .filter(entry -> userId.equals(entry.getResourceId()))
                .sorted(Comparator.comparing(AuditLog::getCreatedAt))
                .toList();
    }

    private List<AuditAction> auditActions() {
        return auditEntries().stream().map(AuditLog::getAction).toList();
    }
}
