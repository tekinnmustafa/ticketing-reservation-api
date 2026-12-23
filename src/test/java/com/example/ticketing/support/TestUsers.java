package com.example.ticketing.support;

import com.example.ticketing.auth.TokenService;
import com.example.ticketing.common.security.CurrentUser;
import com.example.ticketing.user.Role;
import com.example.ticketing.user.User;
import com.example.ticketing.user.UserRepository;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.test.context.TestComponent;

/** Creates users directly in the database, together with a real access token. */
@TestComponent
public class TestUsers {

    private final UserRepository users;
    private final TokenService tokenService;

    TestUsers(UserRepository users, TokenService tokenService) {
        this.users = users;
        this.tokenService = tokenService;
    }

    public record TestUser(UUID id, Role role, String bearerToken) {

        public CurrentUser asCurrentUser() {
            return new CurrentUser(id, Set.of(role));
        }
    }

    public TestUser create(Role role) {
        Instant now = Instant.now();
        User user = users.save(new User(UUID.randomUUID() + "@example.com", "unused", Set.of(role), now));
        return new TestUser(user.getId(), role, "Bearer " + tokenService.createAccessToken(user, now));
    }
}
