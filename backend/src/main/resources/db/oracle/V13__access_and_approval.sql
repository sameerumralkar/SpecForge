-- Sign-in, role-based access, four-eyes approval and the audit log.

-- People who can sign in: built-in accounts (with a password hash), or Bitbucket users made on first sign-in.
create table app_user (
    id                   raw(16) primary key,
    username             varchar2(100 char)  not null,
    username_key         varchar2(100 char)  not null,
    display_name         varchar2(200 char),
    email                varchar2(200 char),
    source               varchar2(20 char)   not null,
    password_hash        varchar2(200 char),
    active               number(1) default 1 not null check (active in (0, 1)),
    must_change_password number(1) default 0 not null check (must_change_password in (0, 1)),
    failed_attempts      number(10) default 0 not null,
    locked_until         timestamp(6) with time zone,
    created_at           timestamp(6) with time zone not null,
    last_login_at        timestamp(6) with time zone,
    constraint uq_app_user_key unique (username_key)
);

-- Roles, and the features each one may use.
create table app_role (
    id           raw(16) primary key,
    name         varchar2(60 char)   not null,
    description  varchar2(500 char),
    system_role  number(1) default 0 not null check (system_role in (0, 1)),
    position     number(10)          not null,
    constraint uq_app_role_name unique (name)
);
create table role_feature (
    role_id raw(16)           not null references app_role (id) on delete cascade,
    feature varchar2(60 char) not null,
    primary key (role_id, feature)
);
create table user_role (
    user_id raw(16) not null references app_user (id) on delete cascade,
    role_id raw(16) not null references app_role (id) on delete cascade,
    primary key (user_id, role_id)
);
create index ix_user_role_role on user_role (role_id);

-- Who did what, when.
create table audit_event (
    id        raw(16) primary key,
    at        timestamp(6) with time zone not null,
    username  varchar2(100 char),
    action    varchar2(60 char)   not null,
    target    varchar2(300 char),
    details   varchar2(4000 char)
);
create index ix_audit_event_at on audit_event (at);

-- Four-eyes approval: a maker changes a working copy (a draft project); a checker approves or rejects it.
alter table project add (
    is_draft number(1) default 0 not null check (is_draft in (0, 1)),
    draft_of raw(16)
);
-- A working copy keeps its project's name, so names are unique among live projects only (checked by SpecForge, ignoring case).
alter table project drop constraint uk_project_name;

create table change_request (
    id               raw(16) primary key,
    kind             varchar2(10 char)   not null,
    project_id       raw(16),
    draft_id         raw(16),
    project_name     varchar2(100 char)  not null,
    library          number(1) default 0 not null check (library in (0, 1)),
    title            varchar2(200 char),
    description      varchar2(4000 char),
    status           varchar2(12 char)   not null,
    maker            varchar2(100 char)  not null,
    created_at       timestamp(6) with time zone not null,
    submitted_at     timestamp(6) with time zone,
    checker          varchar2(100 char),
    decided_at       timestamp(6) with time zone,
    decision_comment varchar2(4000 char),
    base_hash        varchar2(64 char),
    diff_json        clob
);
create index ix_change_request_status on change_request (status);
