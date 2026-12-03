-- Every capability, endpoint, object (payload), field-inventory entry and error code has a version: 1 when it first
-- goes live, one more each time it changes (an approved change, or a direct edit). Each version keeps the item's
-- content (as in the project export), who changed it, when, and the change it came from. Items are known by their
-- name (capabilities by their path from L1, error codes by code), so a rename starts a new history.
create table item_version (
    id           uuid primary key,
    project_id   uuid           not null references project (id) on delete cascade,
    kind         varchar(20)    not null,
    item_key     varchar(2000)  not null,
    version      integer        not null,
    removed      boolean        default false not null,
    content      varchar(1000000),
    content_hash varchar(64)    not null,
    changed_at   timestamp      not null,
    changed_by   varchar(100),
    change_id    uuid,
    note         varchar(500)
);
create index ix_item_version_project on item_version (project_id, kind);
