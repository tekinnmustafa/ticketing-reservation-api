package com.example.ticketing.user;

import java.util.List;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("app.seed")
public record SeedProperties(@DefaultValue("false") boolean enabled, @DefaultValue List<SeedUser> users) {

    public SeedProperties {
        users = List.copyOf(users);
    }

    public record SeedUser(String email, String password, Set<Role> roles) {

        public SeedUser {
            roles = Set.copyOf(roles);
        }
    }
}
