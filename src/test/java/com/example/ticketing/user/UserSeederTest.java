package com.example.ticketing.user;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ticketing.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.test.context.TestPropertySource;

/** Uses the demo users of application.yml. */
@IntegrationTest
@TestPropertySource(properties = "app.seed.enabled=true")
class UserSeederTest {

    @Autowired
    private UserSeeder seeder;

    @Autowired
    private UserRepository users;

    @Test
    void createsOneUserPerRoleExactlyOnce() {
        seeder.run(new DefaultApplicationArguments());

        assertThat(users.findAll())
                .flatExtracting(User::getRoles)
                .containsExactlyInAnyOrder(Role.ADMIN, Role.ORGANIZER, Role.CUSTOMER);
    }
}
