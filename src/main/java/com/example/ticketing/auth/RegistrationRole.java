package com.example.ticketing.auth;

import com.example.ticketing.user.Role;

/**
 * The roles a visitor may choose. ADMIN is missing on purpose: a separate type makes self-registration as an
 * administrator impossible to express, instead of relying on a check that could be forgotten.
 */
public enum RegistrationRole {
    CUSTOMER(Role.CUSTOMER),
    ORGANIZER(Role.ORGANIZER);

    private final Role role;

    RegistrationRole(Role role) {
        this.role = role;
    }

    public Role toRole() {
        return role;
    }
}
