package com.example.ticketing.common.security;

/** Names and values of the application-specific JWT claims. */
public final class TokenClaims {

    public static final String ROLES = "roles";
    public static final String TOKEN_TYPE = "token_type";
    public static final String ACCESS = "access";
    public static final String REFRESH = "refresh";

    private TokenClaims() {}
}
