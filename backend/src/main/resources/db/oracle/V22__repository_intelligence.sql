-- Repository intelligence (Oracle version): registered repositories, their scans, the files read (source artifacts), and the objects,
-- fields and relationships discovered in them. Discovered rows are what the repositories actually define: one row per
-- object (repository + file + qualified name) and per field, with its current definition; every change a scan finds is
-- kept in discovered_changes (before and after), so history and impact can be traced to a scan and a commit.

create table repositories (
    id                    raw(16) primary key,
    name                  varchar2(200 char)   not null,
    location              varchar2(1000 char)  not null,
    repository_type       varchar2(10 char)    not null,
    branch                varchar2(200 char),
    credential_ref        varchar2(100 char),
    business_domain       varchar2(100 char),
    description           varchar2(2000 char),
    include_paths         varchar2(2000 char),
    exclude_paths         varchar2(2000 char),
    detected_technologies varchar2(4000 char),
    last_commit_id        varchar2(64 char),
    last_scan_id          raw(16),
    last_scan_date        timestamp(6) with time zone,
    scan_status           varchar2(20 char)    default 'NEVER' not null,
    created_by            varchar2(100 char),
    created_at            timestamp(6) with time zone not null,
    updated_at            timestamp(6) with time zone not null,
    constraint uq_repositories_name unique (name)
);

create table repository_scans (
    id                 raw(16) primary key,
    repository_id      raw(16)           not null references repositories (id) on delete cascade,
    scan_type          varchar2(12 char)    not null,
    status             varchar2(20 char)    not null,
    branch             varchar2(200 char),
    commit_id          varchar2(64 char),
    previous_commit_id varchar2(64 char),
    requested_by       varchar2(100 char),
    requested_at       timestamp(6) with time zone not null,
    started_at         timestamp(6) with time zone,
    finished_at        timestamp(6) with time zone,
    files_total        number(10)        default 0 not null,
    files_scanned      number(10)        default 0 not null,
    files_unchanged    number(10)        default 0 not null,
    files_unsupported  number(10)        default 0 not null,
    files_failed       number(10)        default 0 not null,
    objects_found      number(10)        default 0 not null,
    fields_found       number(10)        default 0 not null,
    objects_added      number(10)        default 0 not null,
    objects_changed    number(10)        default 0 not null,
    objects_removed    number(10)        default 0 not null,
    fields_added       number(10)        default 0 not null,
    fields_changed     number(10)        default 0 not null,
    fields_removed     number(10)        default 0 not null,
    technologies       varchar2(4000 char),
    unsupported        clob,
    errors             clob,
    progress_message   varchar2(500 char),
    cancel_requested   number(1) default 0 not null check (cancel_requested in (0, 1))
);
create index ix_repository_scans_repo on repository_scans (repository_id, requested_at);
create index ix_repository_scans_status on repository_scans (status);

create table source_artifacts (
    id                 raw(16) primary key,
    repository_id      raw(16)           not null references repositories (id) on delete cascade,
    path               varchar2(1000 char)  not null,
    technologies       varchar2(500 char),
    extractor          varchar2(40 char),
    status             varchar2(20 char)    not null,
    message            varchar2(4000 char),
    content_hash       varchar2(64 char),
    size_bytes         number(19),
    commit_id          varchar2(64 char),
    first_scan_id      raw(16)           not null,
    last_scan_id       raw(16)           not null,
    removed_in_scan_id raw(16),
    constraint uq_source_artifacts_path unique (repository_id, path)
);

create table discovered_objects (
    id                 raw(16) primary key,
    repository_id      raw(16)           not null references repositories (id) on delete cascade,
    artifact_id        raw(16)           not null references source_artifacts (id) on delete cascade,
    object_key         varchar2(1000 char)  not null,
    name               varchar2(300 char)   not null,
    qualified_name     varchar2(1000 char)  not null,
    object_type        varchar2(30 char)    not null,
    technology         varchar2(30 char)    not null,
    namespace          varchar2(500 char),
    business_domain    varchar2(100 char),
    domain_source      varchar2(20 char),
    description        varchar2(4000 char),
    parent_name        varchar2(500 char),
    enclosing_name     varchar2(500 char),
    line_start         number(10),
    line_end           number(10),
    source_commit      varchar2(64 char),
    annotations        varchar2(4000 char),
    metadata           clob,
    definition         clob,
    content_hash       varchar2(64 char)    not null,
    first_scan_id      raw(16)           not null,
    changed_scan_id    raw(16)           not null,
    removed_in_scan_id raw(16),
    constraint uq_discovered_objects_key unique (repository_id, object_key)
);
create index ix_discovered_objects_name on discovered_objects (name);
create index ix_discovered_objects_artifact on discovered_objects (artifact_id);
create index ix_discovered_objects_repo on discovered_objects (repository_id, removed_in_scan_id);

create table discovered_fields (
    id                 raw(16) primary key,
    object_id          raw(16)           not null references discovered_objects (id) on delete cascade,
    repository_id      raw(16)           not null references repositories (id) on delete cascade,
    name               varchar2(300 char)   not null,
    serialized_name    varchar2(300 char),
    position           number(10)        not null,
    data_type          varchar2(500 char)   not null,
    normalized_type    varchar2(20 char)    not null,
    item_type          varchar2(20 char),
    ref_type_name      varchar2(500 char),
    length_max         number(10),
    length_min         number(10),
    numeric_precision  number(10),
    numeric_scale      number(10),
    required           number(1) default 0 not null check (required in (0, 1)),
    nullable           varchar2(5 char),
    default_value      varchar2(1000 char),
    constraints        varchar2(4000 char),
    enum_values        clob,
    description        varchar2(4000 char),
    annotations        varchar2(4000 char),
    line_number        number(10),
    content_hash       varchar2(64 char)    not null,
    first_scan_id      raw(16)           not null,
    changed_scan_id    raw(16)           not null,
    removed_in_scan_id raw(16),
    constraint uq_discovered_fields_name unique (object_id, name)
);
create index ix_discovered_fields_name on discovered_fields (name);
create index ix_discovered_fields_repo on discovered_fields (repository_id, removed_in_scan_id);

create table discovered_relationships (
    id                 raw(16) primary key,
    repository_id      raw(16)           not null references repositories (id) on delete cascade,
    from_object_id     raw(16)           not null references discovered_objects (id) on delete cascade,
    to_object_id       raw(16)           references discovered_objects (id) on delete set null,
    to_name            varchar2(500 char)   not null,
    via_field_name     varchar2(300 char),
    relationship_type  varchar2(20 char)    not null,
    cardinality        varchar2(10 char),
    relationship_key   varchar2(1000 char)  not null,
    first_scan_id      raw(16)           not null,
    removed_in_scan_id raw(16),
    constraint uq_discovered_relationships_key unique (repository_id, relationship_key)
);
create index ix_discovered_relationships_from on discovered_relationships (from_object_id);
create index ix_discovered_relationships_to on discovered_relationships (to_object_id);

-- What each scan found new, changed or removed, with the definition before and after (JSON).
create table discovered_changes (
    id            raw(16) primary key,
    repository_id raw(16)           not null references repositories (id) on delete cascade,
    scan_id       raw(16)           not null references repository_scans (id) on delete cascade,
    subject_type  varchar2(12 char)    not null,
    subject_id    raw(16)           not null,
    object_id     raw(16),
    change_type   varchar2(10 char)    not null,
    summary       varchar2(2000 char),
    before_state  clob,
    after_state   clob,
    commit_id     varchar2(64 char),
    created_at    timestamp(6) with time zone not null
);
create index ix_discovered_changes_scan on discovered_changes (scan_id);
create index ix_discovered_changes_subject on discovered_changes (subject_id);

-- Who may see and manage them: Admin gets all three; SA Maker and SA Checker may view.
insert into role_feature (role_id, feature) select id, 'INTEL_VIEW' from app_role where name in ('Admin', 'SA Maker', 'SA Checker');
insert into role_feature (role_id, feature) select id, 'REPOSITORY_MANAGE' from app_role where name = 'Admin';
