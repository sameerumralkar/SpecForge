-- SpecForge on Oracle (19c and later). The same schema as db/migration (H2 and PostgreSQL), written for Oracle:
-- uuid -> RAW(16), boolean -> NUMBER(1) (0 or 1), text over 4000 characters -> CLOB, every instant -> TIMESTAMP WITH TIME ZONE.
-- Versions match db/migration one for one, so both sets move forward together.

create table project (
    id                           raw(16) primary key,
    name                         varchar2(100 char)  not null,
    base_package                 varchar2(255 char)  not null,
    version                      varchar2(50 char)   not null,
    description                  varchar2(4000 char),
    default_implementation_style varchar2(30 char)   not null,
    allow_circular_references    number(1) default 0 not null check (allow_circular_references in (0, 1)),
    created_at                   timestamp(6) with time zone not null,
    updated_at                   timestamp(6) with time zone not null,
    constraint uk_project_name unique (name)
);

create table payload (
    id          raw(16) primary key,
    project_id  raw(16)             not null references project (id) on delete cascade,
    name        varchar2(100 char)  not null,
    description varchar2(4000 char),
    example     clob,
    constraint uk_payload_name unique (project_id, name)
);
create index ix_payload_project on payload (project_id);

create table payload_field (
    payload_id     raw(16)             not null references payload (id) on delete cascade,
    ordinal        number(10)          not null,
    name           varchar2(100 char)  not null,
    type           varchar2(20 char)   not null,
    item_type      varchar2(20 char),
    ref_payload_id raw(16) references payload (id),
    required       number(1)           not null check (required in (0, 1)),
    format         varchar2(50 char),
    description    varchar2(2000 char),
    example        varchar2(1000 char),
    min_length     number(10),
    max_length     number(10),
    minimum        binary_double,
    maximum        binary_double,
    pattern        varchar2(500 char),
    enum_values    varchar2(4000 char),
    primary key (payload_id, ordinal)
);
create index ix_payload_field_ref on payload_field (ref_payload_id);

create table endpoint (
    id                   raw(16) primary key,
    project_id           raw(16)             not null references project (id) on delete cascade,
    kind                 varchar2(10 char)   not null,
    name                 varchar2(100 char)  not null,
    summary              varchar2(500 char),
    description          varchar2(4000 char),
    implementation_style varchar2(30 char),
    http_method          varchar2(10 char),
    path                 varchar2(500 char),
    path_key             varchar2(500 char),
    request_payload_id   raw(16) references payload (id),
    channel              varchar2(255 char),
    async_operation      varchar2(10 char),
    protocol             varchar2(10 char),
    message_payload_id   raw(16) references payload (id),
    constraint uk_endpoint_name unique (project_id, name)
);
-- One endpoint per method and path in a project. Oracle treats a key as a duplicate when some of its columns are null
-- and the rest are equal, so async endpoints (no method, no path) are left out of the index rather than colliding.
create unique index uk_endpoint_route on endpoint (
    case when path_key is not null then project_id end,
    case when path_key is not null then http_method end,
    path_key);
create index ix_endpoint_project on endpoint (project_id);
create index ix_endpoint_request_payload on endpoint (request_payload_id);
create index ix_endpoint_message_payload on endpoint (message_payload_id);

create table endpoint_tag (
    endpoint_id raw(16)            not null references endpoint (id) on delete cascade,
    ordinal     number(10)         not null,
    tag         varchar2(100 char) not null,
    primary key (endpoint_id, ordinal)
);

create table endpoint_security (
    endpoint_id raw(16)           not null references endpoint (id) on delete cascade,
    ordinal     number(10)        not null,
    scheme      varchar2(20 char) not null,
    primary key (endpoint_id, ordinal)
);

create table endpoint_parameter (
    endpoint_id raw(16)             not null references endpoint (id) on delete cascade,
    ordinal     number(10)          not null,
    name        varchar2(100 char)  not null,
    location    varchar2(10 char)   not null,
    type        varchar2(20 char)   not null,
    required    number(1)           not null check (required in (0, 1)),
    description varchar2(2000 char),
    primary key (endpoint_id, ordinal)
);

create table endpoint_response (
    endpoint_id raw(16)             not null references endpoint (id) on delete cascade,
    ordinal     number(10)          not null,
    status_code varchar2(7 char)    not null,
    description varchar2(2000 char),
    payload_id  raw(16) references payload (id),
    primary key (endpoint_id, ordinal)
);
create index ix_endpoint_response_payload on endpoint_response (payload_id);

create table processing_rule (
    id                   raw(16) primary key,
    endpoint_id          raw(16)             not null references endpoint (id) on delete cascade,
    ordinal              number(10)          not null,
    type                 varchar2(30 char)   not null,
    name                 varchar2(100 char)  not null,
    condition_expression varchar2(500 char),
    config               clob                not null
);
create index ix_processing_rule_endpoint on processing_rule (endpoint_id);
