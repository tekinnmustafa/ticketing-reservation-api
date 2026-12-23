package com.example.ticketing.common.security;

import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.example.ticketing.auth.AuthService;
import com.example.ticketing.auth.LoginRequest;
import com.example.ticketing.auth.RegisterRequest;
import com.example.ticketing.auth.TokenResponse;
import com.example.ticketing.auth.TokenService;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.user.Role;
import com.example.ticketing.user.User;
import com.example.ticketing.user.UserRepository;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Uses real tokens throughout, so the complete filter chain is tested. */
@IntegrationTest
@Import(SecurityRulesTest.ProtectedController.class)
class SecurityRulesTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private AuthService authService;

    @Autowired
    private TokenService tokenService;

    @Autowired
    private UserRepository users;

    @Test
    void rejectsRequestsWithoutAToken() throws Exception {
        mvc.perform(get("/test/any-role"))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("WWW-Authenticate", startsWith("Bearer")))
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void acceptsAnAccessToken() throws Exception {
        getWithToken("/test/any-role", login(createUser(Role.CUSTOMER)).accessToken()).andExpect(status().isOk());
    }

    @Test
    void rejectsARefreshTokenAsBearerToken() throws Exception {
        expectUnauthenticated(login(createUser(Role.CUSTOMER)).refreshToken());
    }

    @Test
    void rejectsAnExpiredToken() throws Exception {
        Instant yesterday = Instant.now().minus(Duration.ofDays(1));

        expectUnauthenticated(tokenService.createAccessToken(createUser(Role.CUSTOMER), yesterday));
    }

    @Test
    void rejectsATokenWithChangedRoles() throws Exception {
        String[] parts = login(createUser(Role.CUSTOMER)).accessToken().split("\\.");
        String claims = new String(Base64.getUrlDecoder().decode(parts[1]), StandardCharsets.UTF_8);
        String promoted = base64(claims.replace("CUSTOMER", "ADMIN"));

        expectUnauthenticated(parts[0] + "." + promoted + "." + parts[2]);
    }

    @Test
    void rejectsAnUnsignedToken() throws Exception {
        String claims = login(createUser(Role.CUSTOMER)).accessToken().split("\\.")[1];

        expectUnauthenticated(base64("{\"alg\":\"none\",\"typ\":\"JWT\"}") + "." + claims + ".");
    }

    @Test
    void answersAMissingRoleWith403() throws Exception {
        getWithToken("/test/admin", login(createUser(Role.CUSTOMER)).accessToken())
                .andExpect(status().isForbidden())
                .andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.code").value("ACCESS_DENIED"));
    }

    @Test
    void acceptsTheRequiredRole() throws Exception {
        User admin = createUser(Role.ADMIN);

        getWithToken("/test/admin", tokenService.createAccessToken(admin, Instant.now()))
                .andExpect(status().isOk());
    }

    private void expectUnauthenticated(String token) throws Exception {
        getWithToken("/test/any-role", token)
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    private ResultActions getWithToken(String path, String token) throws Exception {
        return mvc.perform(get(path).header("Authorization", "Bearer " + token));
    }

    /** Admins cannot register, so they are stored directly. */
    private User createUser(Role role) {
        String email = "user-" + UUID.randomUUID() + "@example.com";
        if (role == Role.ADMIN) {
            return users.save(new User(email, "unused", Set.of(role), Instant.now()));
        }
        authService.register(new RegisterRequest(email, "correct-password", null));
        return users.findByEmail(email).orElseThrow();
    }

    private TokenResponse login(User user) {
        return authService.login(new LoginRequest(user.getEmail(), "correct-password"));
    }

    private static String base64(String text) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(text.getBytes(StandardCharsets.UTF_8));
    }

    @RestController
    static class ProtectedController {

        @GetMapping("/test/any-role")
        String anyRole() {
            return "ok";
        }

        @GetMapping("/test/admin")
        @PreAuthorize("hasRole('ADMIN')")
        String admin() {
            return "ok";
        }
    }
}
