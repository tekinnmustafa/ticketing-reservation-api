package com.example.ticketing.user;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/** Creates the demo users from the configuration. Must stay disabled wherever real users exist. */
@Component
@ConditionalOnBooleanProperty("app.seed.enabled")
public class UserSeeder implements ApplicationRunner {

    private static final Logger LOG = LoggerFactory.getLogger(UserSeeder.class);

    private final SeedProperties properties;
    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;
    private final Clock clock;

    public UserSeeder(
            SeedProperties properties, UserRepository users, PasswordEncoder passwordEncoder, Clock clock) {
        this.properties = properties;
        this.users = users;
        this.passwordEncoder = passwordEncoder;
        this.clock = clock;
    }

    /** Every user has a transaction of its own, because nothing else can be saved in it after a duplicate email. */
    @Override
    public void run(ApplicationArguments args) {
        properties.users().forEach(this::createIfMissing);
    }

    private void createIfMissing(SeedProperties.SeedUser seed) {
        String email = User.normalizeEmail(seed.email());
        if (users.existsByEmail(email)) {
            return;
        }
        User user = new User(email, passwordEncoder.encode(seed.password()), seed.roles(), clock.instant());
        try {
            users.save(user);
            LOG.info("Created demo user {} with roles {}", email, seed.roles());
        } catch (DataIntegrityViolationException exception) {
            // Another instance that starts at the same moment may have been faster.
            if (!users.existsByEmail(email)) {
                throw exception;
            }
            LOG.info("Demo user {} was just created by another instance", email);
        }
    }
}
