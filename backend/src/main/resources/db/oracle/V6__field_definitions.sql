-- The field inventory: reusable field definitions (plain fields, not objects) that are copied into payloads.
create table field_definition (
    id             raw(16) primary key,
    project_id     raw(16)             not null references project (id) on delete cascade,
    name           varchar2(100 char)  not null,
    type           varchar2(20 char)   not null,
    item_type      varchar2(20 char),
    ref_payload_id raw(16) references payload (id) on delete set null,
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
    error_codes    varchar2(2000 char),
    constraint uk_field_definition unique (project_id, name)
);
create index ix_field_definition_ref on field_definition (ref_payload_id);
