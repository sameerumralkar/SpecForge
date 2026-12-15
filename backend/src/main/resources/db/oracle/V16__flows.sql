-- Flows: an ordered journey across a project's APIs (e.g. issue a QR code, pay it, settle it), each step an endpoint and
-- who calls it; drawn as one sequence diagram that links them all.
create table flow (
    id          raw(16) primary key,
    project_id  raw(16)             not null references project (id) on delete cascade,
    name        varchar2(100 char)  not null,
    description varchar2(2000 char),
    position    number(10)          not null,
    -- FULL: every step of each API; CALLS: only the calls and messages between parties.
    detail      varchar2(10 char) default 'FULL' not null,
    constraint uq_flow_name unique (project_id, name)
);
create table flow_step (
    flow_id     raw(16)             not null references flow (id) on delete cascade,
    position    number(10)          not null,
    endpoint_id raw(16)             not null references endpoint (id) on delete cascade,
    actor       varchar2(100 char),
    note        varchar2(500 char),
    primary key (flow_id, position)
);
create index ix_flow_step_endpoint on flow_step (endpoint_id);
