-- The id is the "jti" claim of the token. The token itself is never stored, so a database leak exposes no session.
create table refresh_tokens (
    id         uuid                     not null,
    user_id    uuid                     not null,
    -- All tokens that descend from one login share a family, so that the whole session can be revoked at once.
    family_id  uuid                     not null,
    created_at timestamp with time zone not null,
    expires_at timestamp with time zone not null,
    revoked_at timestamp with time zone,
    constraint pk_refresh_tokens primary key (id),
    constraint fk_refresh_tokens_user foreign key (user_id) references users (id)
);

create index ix_refresh_tokens_family on refresh_tokens (family_id);
create index ix_refresh_tokens_user on refresh_tokens (user_id);
create index ix_refresh_tokens_expires_at on refresh_tokens (expires_at);
