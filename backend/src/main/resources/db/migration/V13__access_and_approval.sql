-- Sign-in, role-based access, four-eyes approval and the audit log.

-- People who can sign in: built-in accounts (with a password hash), or LDAP/Bitbucket users made on first sign-in.
create table app_user (
    id                   uuid primary key,
    username             varchar(100)  not null,
    username_key         varchar(100)  not null,
    display_name         varchar(200),
    email                varchar(200),
    source               varchar(20)   not null,
    password_hash        varchar(200),
    active               boolean       default true not null,
    must_change_password boolean       default false not null,
    failed_attempts      integer       default 0 not null,
    locked_until         timestamp,
    created_at           timestamp     not null,
    last_login_at        timestamp,
    constraint uq_app_user_key unique (username_key)
);

-- Roles, and the features each one may use.
create table app_role (
    id           uuid primary key,
    name         varchar(60)   not null,
    description  varchar(500),
    system_role  boolean       default false not null,
    position     integer       not null,
    constraint uq_app_role_name unique (name)
);
create table role_feature (
    role_id uuid        not null references app_role (id) on delete cascade,
    feature varchar(60) not null,
    primary key (role_id, feature)
);
create table user_role (
    user_id uuid not null references app_user (id) on delete cascade,
    role_id uuid not null references app_role (id) on delete cascade,
    primary key (user_id, role_id)
);

-- Who did what, when.
create table audit_event (
    id        uuid primary key,
    at        timestamp      not null,
    username  varchar(100),
    action    varchar(60)    not null,
    target    varchar(300),
    details   varchar(4000)
);
create index ix_audit_event_at on audit_event (at);

-- Four-eyes approval: a maker changes a working copy (a draft project); a checker approves or rejects it.
alter table project add column is_draft boolean default false not null;
alter table project add column draft_of uuid;
-- A working copy keeps its project's name, so names are unique among live projects only (checked by SpecForge, ignoring case).
alter table project drop constraint uk_project_name;

create table change_request (
    id               uuid primary key,
    kind             varchar(10)    not null,
    project_id       uuid,
    draft_id         uuid,
    project_name     varchar(100)   not null,
    library          boolean        default false not null,
    title            varchar(200),
    description      varchar(4000),
    status           varchar(12)    not null,
    maker            varchar(100)   not null,
    created_at       timestamp      not null,
    submitted_at     timestamp,
    checker          varchar(100),
    decided_at       timestamp,
    decision_comment varchar(4000),
    base_hash        varchar(64),
    diff_json        varchar(1000000)
);
create index ix_change_request_status on change_request (status);
