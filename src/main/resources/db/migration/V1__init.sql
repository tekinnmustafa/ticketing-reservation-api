-- Runs unchanged on both H2 (PostgreSQL mode) and PostgreSQL.

create table users (
    id            uuid                     not null,
    email         varchar(254)             not null,
    password_hash varchar(100)             not null,
    created_at    timestamp with time zone not null,
    last_login_at timestamp with time zone,
    constraint pk_users primary key (id),
    constraint uk_users_email unique (email)
);

create table user_roles (
    user_id uuid        not null,
    role    varchar(20) not null,
    constraint pk_user_roles primary key (user_id, role),
    constraint fk_user_roles_user foreign key (user_id) references users (id),
    constraint ck_user_roles_role check (role in ('ADMIN', 'ORGANIZER', 'CUSTOMER'))
);

create table events (
    id        uuid                     not null,
    owner_id  uuid                     not null,
    title     varchar(200)             not null,
    venue     varchar(200)             not null,
    starts_at timestamp with time zone not null,
    ends_at   timestamp with time zone not null,
    capacity  integer                  not null,
    published boolean                  not null,
    version   bigint                   not null,
    constraint pk_events primary key (id),
    constraint fk_events_owner foreign key (owner_id) references users (id),
    constraint ck_events_capacity check (capacity > 0),
    constraint ck_events_period check (ends_at > starts_at)
);

create index ix_events_owner on events (owner_id);
create index ix_events_published_starts_at on events (published, starts_at);

create table reservations (
    id         uuid                     not null,
    event_id   uuid                     not null,
    user_id    uuid                     not null,
    status     varchar(20)              not null,
    seats      integer                  not null,
    created_at timestamp with time zone not null,
    constraint pk_reservations primary key (id),
    constraint fk_reservations_event foreign key (event_id) references events (id),
    constraint fk_reservations_user foreign key (user_id) references users (id),
    constraint ck_reservations_seats check (seats > 0),
    constraint ck_reservations_status check (status in ('PENDING', 'CONFIRMED', 'CANCELLED'))
);

-- Serves the "occupied seats of an event" sum.
create index ix_reservations_event_status on reservations (event_id, status);
-- Serves the job that expires old PENDING reservations.
create index ix_reservations_status_created_at on reservations (status, created_at);
create index ix_reservations_user on reservations (user_id);

create table idempotency_keys (
    id              uuid                     not null,
    user_id         uuid                     not null,
    idem_key        varchar(255)             not null,
    endpoint        varchar(200)             not null,
    request_hash    varchar(64)              not null,
    response_hash   varchar(64),
    response_status integer,
    response_body   varchar(4000),
    status          varchar(20)              not null,
    created_at      timestamp with time zone not null,
    expires_at      timestamp with time zone not null,
    constraint pk_idempotency_keys primary key (id),
    constraint fk_idempotency_keys_user foreign key (user_id) references users (id),
    -- The database, not application code, decides which of two concurrent duplicates wins.
    constraint uk_idempotency_keys_scope unique (user_id, endpoint, idem_key),
    constraint ck_idempotency_keys_status check (status in ('IN_PROGRESS', 'COMPLETED'))
);

create index ix_idempotency_keys_expires_at on idempotency_keys (expires_at);

-- No foreign key on actor_id: audit rows must outlive the data they describe.
create table audit_logs (
    id            uuid                     not null,
    actor_id      uuid,
    action        varchar(50)              not null,
    resource_type varchar(50)              not null,
    resource_id   uuid,
    ip            varchar(45),
    user_agent    varchar(255),
    created_at    timestamp with time zone not null,
    constraint pk_audit_logs primary key (id)
);

create index ix_audit_logs_resource on audit_logs (resource_type, resource_id);
create index ix_audit_logs_actor_created_at on audit_logs (actor_id, created_at);
