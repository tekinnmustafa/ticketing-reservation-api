package com.example.ticketing.auth;

import com.example.ticketing.user.Role;
import com.example.ticketing.user.User;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;

public record UserResponse(UUID id, String email, Set<Role> roles, Instant createdAt) {

    public UserResponse {
        roles = Set.copyOf(roles);
    }

    static UserResponse from(User user) {
        return new UserResponse(user.getId(), user.getEmail(), user.getRoles(), user.getCreatedAt());
    }
}
