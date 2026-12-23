package com.example.ticketing.audit;

public enum AuditAction {
    USER_REGISTERED,
    LOGIN_SUCCEEDED,
    LOGIN_FAILED,
    TOKEN_REFRESHED,
    REFRESH_TOKEN_REUSED,
    EVENT_CREATED,
    EVENT_UPDATED,
    EVENT_PUBLISHED,
    EVENT_DELETED
}
