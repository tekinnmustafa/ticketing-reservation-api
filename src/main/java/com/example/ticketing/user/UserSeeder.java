package com.example.ticketing.user;

import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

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

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        for (SeedProperties.SeedUser seed : properties.users()) {
            if (!users.existsByEmail(User.normalizeEmail(seed.email()))) {
                users.save(new User(
                        seed.email(), passwordEncoder.encode(seed.password()), seed.roles(), clock.instant()));
                LOG.info("Created demo user {} with roles {}", seed.email(), seed.roles());
            }
        }
    }
}
