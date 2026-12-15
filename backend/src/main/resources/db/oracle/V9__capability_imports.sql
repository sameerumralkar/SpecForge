-- Capability imports: a file (Excel, CSV, JSON) read into a draft tree that is reviewed, edited and compared with the
-- existing capabilities before it is applied.
create table capability_import (
    id                raw(16) primary key,
    project_id        raw(16)             not null references project (id) on delete cascade,
    file_name         varchar2(300 char)  not null,
    format            varchar2(20 char)   not null,
    sheet             varchar2(200 char),
    status            varchar2(20 char)   not null,
    target_parent_id  raw(16),
    nodes             clob                not null,
    warnings          clob,
    result            varchar2(4000 char),
    created_at        timestamp(6) with time zone not null,
    updated_at        timestamp(6) with time zone not null
);
create index ix_capability_import_project on capability_import (project_id, created_at);
