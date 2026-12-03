-- Flows: an ordered journey across a project's APIs (e.g. issue a QR code, pay it, settle it), each step an endpoint
-- and who calls it; drawn as one sequence diagram that links them all.
create table flow (
    id          uuid primary key,
    project_id  uuid           not null references project (id) on delete cascade,
    name        varchar(100)   not null,
    description varchar(2000),
    position    integer        not null,
    -- FULL: every step of each API; CALLS: only the calls and messages between parties.
    detail      varchar(10)    default 'FULL' not null,
    constraint uq_flow_name unique (project_id, name)
);
create table flow_step (
    flow_id     uuid           not null references flow (id) on delete cascade,
    position    integer        not null,
    endpoint_id uuid           not null references endpoint (id) on delete cascade,
    actor       varchar(100),
    note        varchar(500),
    primary key (flow_id, position)
);
