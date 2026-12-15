-- Every capability, endpoint, object (payload), field-inventory entry and error code has a version: 1 when it first goes
-- live, one more each time it changes (an approved change, or a direct edit). Each version keeps the item's content (as in
-- the project export), who changed it, when, and the change it came from. Items are known by their name (capabilities by
-- their path from L1, error codes by code), so a rename starts a new history.
create table item_version (
    id           raw(16) primary key,
    project_id   raw(16)             not null references project (id) on delete cascade,
    kind         varchar2(20 char)   not null,
    item_key     varchar2(2000 char) not null,
    version      number(10)          not null,
    removed      number(1) default 0 not null check (removed in (0, 1)),
    content      clob,
    content_hash varchar2(64 char)   not null,
    changed_at   timestamp(6) with time zone not null,
    changed_by   varchar2(100 char),
    change_id    raw(16),
    note         varchar2(500 char)
);
create index ix_item_version_project on item_version (project_id, kind);
