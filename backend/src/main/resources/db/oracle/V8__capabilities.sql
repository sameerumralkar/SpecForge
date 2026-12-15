-- Functional capabilities: a tree of up to eight levels (L1 to L8), and the APIs (endpoints) each one is realised by.
-- Version 8 because SpecForge Agents uses version 7 for its agent runs.
-- LEVEL is reserved in Oracle, so the column is cap_level here (the Oracle naming strategy maps it).
create table capability (
    id          raw(16) primary key,
    project_id  raw(16)             not null references project (id) on delete cascade,
    parent_id   raw(16)             references capability (id) on delete cascade,
    cap_level   number(10)          not null,
    position    number(10)          not null,
    name        varchar2(200 char)  not null,
    code        varchar2(40 char),
    description varchar2(4000 char)
);
create index ix_capability_project on capability (project_id);
create index ix_capability_parent on capability (parent_id);

create table capability_endpoint (
    capability_id raw(16) not null references capability (id) on delete cascade,
    endpoint_id   raw(16) not null references endpoint (id) on delete cascade,
    primary key (capability_id, endpoint_id)
);
create index ix_capability_endpoint_endpoint on capability_endpoint (endpoint_id);

-- The names of the eight levels, per project (empty: the defaults).
alter table project add (capability_levels varchar2(2000 char));
