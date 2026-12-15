-- The error-code inventory. Fields and rules list the codes they can fail with, by id, as a JSON array.
create table error_code (
    id          raw(16) primary key,
    project_id  raw(16)             not null references project (id) on delete cascade,
    code        varchar2(40 char)   not null,
    message     varchar2(500 char)  not null,
    http_status number(10),
    category    varchar2(20 char)   not null,
    description varchar2(2000 char),
    constraint uk_error_code unique (project_id, code)
);
create index ix_error_code_project on error_code (project_id);

alter table payload_field add (error_codes varchar2(2000 char));
alter table processing_rule add (error_codes varchar2(2000 char));
