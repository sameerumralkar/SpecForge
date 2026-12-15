-- What was generated at a point in time (a download, or a snapshot taken on purpose), so later output can be compared
-- with it. Files are stored as base64 of gzipped JSON {path: content}.
create table generation_snapshot (
    id           raw(16) primary key,
    project_id   raw(16)            not null references project (id) on delete cascade,
    kind         varchar2(10 char)  not null,
    reason       varchar2(10 char)  not null,
    created_at   timestamp(6) with time zone not null,
    file_count   number(10)         not null,
    content_hash varchar2(64 char)  not null,
    content      clob               not null
);
create index ix_generation_snapshot_project on generation_snapshot (project_id, kind, created_at);
