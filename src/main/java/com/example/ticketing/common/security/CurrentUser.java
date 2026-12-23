package com.example.ticketing.common.security;

import com.example.ticketing.user.Role;
import java.util.Set;
import java.util.UUID;

/** The authenticated caller. Controllers receive it as a method parameter. */
public record CurrentUser(UUID id, Set<Role> roles) {

    public CurrentUser {
        roles = Set.copyOf(roles);
    }

    public boolean isAdmin() {
        return roles.contains(Role.ADMIN);
    }

    /** Admins manage everything, everybody else only what belongs to them. */
    public boolean canManageResourceOf(UUID ownerId) {
        return isAdmin() || id.equals(ownerId);
    }
}
