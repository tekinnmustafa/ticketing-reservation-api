package com.example.ticketing.common.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.example.ticketing.user.Role;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CurrentUserTest {

    private static final UUID OWNER = UUID.randomUUID();

    @Test
    void ownersAndAdminsCanManageAResource() {
        assertThat(new CurrentUser(OWNER, Set.of(Role.CUSTOMER)).canManageResourceOf(OWNER)).isTrue();
        assertThat(new CurrentUser(UUID.randomUUID(), Set.of(Role.ADMIN)).canManageResourceOf(OWNER)).isTrue();
    }

    @Test
    void othersCannotManageAResource() {
        assertThat(new CurrentUser(UUID.randomUUID(), Set.of(Role.ORGANIZER, Role.CUSTOMER)).canManageResourceOf(OWNER))
                .isFalse();
    }
}
