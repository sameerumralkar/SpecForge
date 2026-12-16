-- Repository intelligence: registered repositories, their scans, the files read (source artifacts), and the objects,
-- fields and relationships discovered in them. Discovered rows are what the repositories actually define: one row per
-- object (repository + file + qualified name) and per field, with its current definition; every change a scan finds is
-- kept in discovered_changes (before and after), so history and impact can be traced to a scan and a commit.

create table repositories (
    id                    uuid primary key,
    name                  varchar(200)   not null,
    location              varchar(1000)  not null,
    repository_type       varchar(10)    not null,
    branch                varchar(200),
    credential_ref        varchar(100),
    business_domain       varchar(100),
    description           varchar(2000),
    include_paths         varchar(2000),
    exclude_paths         varchar(2000),
    detected_technologies varchar(4000),
    last_commit_id        varchar(64),
    last_scan_id          uuid,
    last_scan_date        timestamp(6) with time zone,
    scan_status           varchar(20)    default 'NEVER' not null,
    created_by            varchar(100),
    created_at            timestamp(6) with time zone not null,
    updated_at            timestamp(6) with time zone not null,
    constraint uq_repositories_name unique (name)
);

create table repository_scans (
    id                 uuid primary key,
    repository_id      uuid           not null references repositories (id) on delete cascade,
    scan_type          varchar(12)    not null,
    status             varchar(20)    not null,
    branch             varchar(200),
    commit_id          varchar(64),
    previous_commit_id varchar(64),
    requested_by       varchar(100),
    requested_at       timestamp(6) with time zone not null,
    started_at         timestamp(6) with time zone,
    finished_at        timestamp(6) with time zone,
    files_total        integer        default 0 not null,
    files_scanned      integer        default 0 not null,
    files_unchanged    integer        default 0 not null,
    files_unsupported  integer        default 0 not null,
    files_failed       integer        default 0 not null,
    objects_found      integer        default 0 not null,
    fields_found       integer        default 0 not null,
    objects_added      integer        default 0 not null,
    objects_changed    integer        default 0 not null,
    objects_removed    integer        default 0 not null,
    fields_added       integer        default 0 not null,
    fields_changed     integer        default 0 not null,
    fields_removed     integer        default 0 not null,
    technologies       varchar(4000),
    unsupported        varchar(20000),
    errors             varchar(1000000),
    progress_message   varchar(500),
    cancel_requested   boolean        default false not null
);
create index ix_repository_scans_repo on repository_scans (repository_id, requested_at);
create index ix_repository_scans_status on repository_scans (status);

create table source_artifacts (
    id                 uuid primary key,
    repository_id      uuid           not null references repositories (id) on delete cascade,
    path               varchar(1000)  not null,
    technologies       varchar(500),
    extractor          varchar(40),
    status             varchar(20)    not null,
    message            varchar(4000),
    content_hash       varchar(64),
    size_bytes         bigint,
    commit_id          varchar(64),
    first_scan_id      uuid           not null,
    last_scan_id       uuid           not null,
    removed_in_scan_id uuid,
    constraint uq_source_artifacts_path unique (repository_id, path)
);

create table discovered_objects (
    id                 uuid primary key,
    repository_id      uuid           not null references repositories (id) on delete cascade,
    artifact_id        uuid           not null references source_artifacts (id) on delete cascade,
    object_key         varchar(1000)  not null,
    name               varchar(300)   not null,
    qualified_name     varchar(1000)  not null,
    object_type        varchar(30)    not null,
    technology         varchar(30)    not null,
    namespace          varchar(500),
    business_domain    varchar(100),
    domain_source      varchar(20),
    description        varchar(4000),
    parent_name        varchar(500),
    enclosing_name     varchar(500),
    line_start         integer,
    line_end           integer,
    source_commit      varchar(64),
    annotations        varchar(4000),
    metadata           varchar(100000),
    definition         varchar(1000000),
    content_hash       varchar(64)    not null,
    first_scan_id      uuid           not null,
    changed_scan_id    uuid           not null,
    removed_in_scan_id uuid,
    constraint uq_discovered_objects_key unique (repository_id, object_key)
);
create index ix_discovered_objects_name on discovered_objects (name);
create index ix_discovered_objects_artifact on discovered_objects (artifact_id);
create index ix_discovered_objects_repo on discovered_objects (repository_id, removed_in_scan_id);

create table discovered_fields (
    id                 uuid primary key,
    object_id          uuid           not null references discovered_objects (id) on delete cascade,
    repository_id      uuid           not null references repositories (id) on delete cascade,
    name               varchar(300)   not null,
    serialized_name    varchar(300),
    position           integer        not null,
    data_type          varchar(500)   not null,
    normalized_type    varchar(20)    not null,
    item_type          varchar(20),
    ref_type_name      varchar(500),
    length_max         integer,
    length_min         integer,
    numeric_precision  integer,
    numeric_scale      integer,
    required           boolean        default false not null,
    nullable           varchar(5),
    default_value      varchar(1000),
    constraints        varchar(4000),
    enum_values        varchar(20000),
    description        varchar(4000),
    annotations        varchar(4000),
    line_number        integer,
    content_hash       varchar(64)    not null,
    first_scan_id      uuid           not null,
    changed_scan_id    uuid           not null,
    removed_in_scan_id uuid,
    constraint uq_discovered_fields_name unique (object_id, name)
);
create index ix_discovered_fields_name on discovered_fields (name);
create index ix_discovered_fields_repo on discovered_fields (repository_id, removed_in_scan_id);

create table discovered_relationships (
    id                 uuid primary key,
    repository_id      uuid           not null references repositories (id) on delete cascade,
    from_object_id     uuid           not null references discovered_objects (id) on delete cascade,
    to_object_id       uuid           references discovered_objects (id) on delete set null,
    to_name            varchar(500)   not null,
    via_field_name     varchar(300),
    relationship_type  varchar(20)    not null,
    cardinality        varchar(10),
    relationship_key   varchar(1000)  not null,
    first_scan_id      uuid           not null,
    removed_in_scan_id uuid,
    constraint uq_discovered_relationships_key unique (repository_id, relationship_key)
);
create index ix_discovered_relationships_from on discovered_relationships (from_object_id);
create index ix_discovered_relationships_to on discovered_relationships (to_object_id);

-- What each scan found new, changed or removed, with the definition before and after (JSON).
create table discovered_changes (
    id            uuid primary key,
    repository_id uuid           not null references repositories (id) on delete cascade,
    scan_id       uuid           not null references repository_scans (id) on delete cascade,
    subject_type  varchar(12)    not null,
    subject_id    uuid           not null,
    object_id     uuid,
    change_type   varchar(10)    not null,
    summary       varchar(2000),
    before_state  varchar(100000),
    after_state   varchar(100000),
    commit_id     varchar(64),
    created_at    timestamp(6) with time zone not null
);
create index ix_discovered_changes_scan on discovered_changes (scan_id);
create index ix_discovered_changes_subject on discovered_changes (subject_id);

-- Who may see and manage them: Admin gets all three; SA Maker and SA Checker may view.
insert into role_feature (role_id, feature) select id, 'INTEL_VIEW' from app_role where name in ('Admin', 'SA Maker', 'SA Checker');
insert into role_feature (role_id, feature) select id, 'REPOSITORY_MANAGE' from app_role where name = 'Admin';
