package com.example.ticketing.user;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

import com.example.ticketing.support.Concurrently;
import com.example.ticketing.support.Concurrently.Outcome;
import com.example.ticketing.support.IntegrationTest;
import com.example.ticketing.user.SeedProperties.SeedUser;
import java.time.Clock;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.TestPropertySource;

/** Uses the demo users of application.yml. No other class shares this database, so it may be emptied. */
@IntegrationTest
@TestPropertySource(properties = "app.seed.enabled=true")
class UserSeederTest {

    private static final ApplicationArguments NO_ARGUMENTS = new DefaultApplicationArguments();

    @Autowired
    private UserSeeder seeder;

    @Autowired
    private UserRepository users;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Test
    void createsOneUserPerRoleExactlyOnce() {
        seeder.run(NO_ARGUMENTS);

        assertOneUserPerRole();
    }

    /** With a failure here, all instances but one would not start. */
    @Test
    @Tag("concurrency")
    void instancesThatStartTogetherDoNotDisturbEachOther() throws InterruptedException {
        users.deleteAll();

        List<Outcome<Void>> outcomes = Concurrently.run(5, () -> {
            seeder.run(NO_ARGUMENTS);
            return null;
        });

        assertThat(outcomes).extracting(Outcome::failure).containsOnlyNulls();
        assertOneUserPerRole();
    }

    @Test
    void aUserThatCannotBeStoredStopsTheStart() {
        SeedUser tooLong = new SeedUser("a".repeat(250) + "@example.com", "any-password", Set.of(Role.CUSTOMER));
        UserSeeder broken =
                new UserSeeder(new SeedProperties(true, List.of(tooLong)), users, passwordEncoder, Clock.systemUTC());

        assertThatExceptionOfType(DataIntegrityViolationException.class).isThrownBy(() -> broken.run(NO_ARGUMENTS));
    }

    private void assertOneUserPerRole() {
        assertThat(users.findAll())
                .flatExtracting(User::getRoles)
                .containsExactlyInAnyOrder(Role.ADMIN, Role.ORGANIZER, Role.CUSTOMER);
    }
}
