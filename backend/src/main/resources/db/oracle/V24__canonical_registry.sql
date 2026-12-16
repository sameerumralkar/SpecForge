-- The canonical registry (Oracle version): business domains, canonical fields and objects, and their versions. A field or object row is
-- its identity; what it says lives in its versions. Approved versions never change: a change is a new version, which
-- needs approval again. Which fields an object holds (membership) and which objects it relates to are rows of their
-- own, per object version, referring to the fields' and objects' own definitions with the version they were approved
-- with. Mappings tie discovered fields and objects to canonical ones; discovered definitions are never changed.
-- Spec object references record which projects use which canonical object version.

create table canonical_domains (
    id          raw(16) primary key,
    name        varchar2(100 char)  not null,
    name_key    varchar2(100 char)  not null,
    description varchar2(2000 char),
    owner       varchar2(200 char),
    created_by  varchar2(100 char),
    created_at  timestamp(6) with time zone not null,
    updated_by  varchar2(100 char),
    updated_at  timestamp(6) with time zone not null,
    constraint uq_canonical_domains_name unique (name_key)
);

create table canonical_fields (
    id              raw(16) primary key,
    domain_id       raw(16)          references canonical_domains (id),
    name            varchar2(200 char)  not null,
    scope_key       varchar2(300 char)  not null,
    status          varchar2(20 char)   not null,
    current_version number(10),
    open_version    number(10),
    created_by      varchar2(100 char),
    created_at      timestamp(6) with time zone not null,
    updated_by      varchar2(100 char),
    updated_at      timestamp(6) with time zone not null,
    constraint uq_canonical_fields_scope unique (scope_key)
);
create index ix_canonical_fields_domain on canonical_fields (domain_id);

create table canonical_objects (
    id              raw(16) primary key,
    domain_id       raw(16)          references canonical_domains (id),
    name            varchar2(200 char)  not null,
    scope_key       varchar2(300 char)  not null,
    status          varchar2(20 char)   not null,
    current_version number(10),
    open_version    number(10),
    created_by      varchar2(100 char),
    created_at      timestamp(6) with time zone not null,
    updated_by      varchar2(100 char),
    updated_at      timestamp(6) with time zone not null,
    constraint uq_canonical_objects_scope unique (scope_key)
);
create index ix_canonical_objects_domain on canonical_objects (domain_id);

create table canonical_versions (
    id                  raw(16) primary key,
    subject_type        varchar2(10 char)   not null,
    canonical_field_id  raw(16)          references canonical_fields (id) on delete cascade,
    canonical_object_id raw(16)          references canonical_objects (id) on delete cascade,
    subject_id          raw(16)          not null,
    version             number(10)       not null,
    status              varchar2(20 char)   not null,
    name                varchar2(200 char)  not null,
    definition          clob not null,
    content_hash        varchar2(64 char)   not null,
    change_note         varchar2(2000 char),
    created_by          varchar2(100 char),
    created_at          timestamp(6) with time zone not null,
    updated_at          timestamp(6) with time zone not null,
    submitted_by        varchar2(100 char),
    submitted_at        timestamp(6) with time zone,
    decided_by          varchar2(100 char),
    decided_at          timestamp(6) with time zone,
    decision_comment    varchar2(2000 char),
    constraint uq_canonical_versions_subject unique (subject_id, version),
    constraint ck_canonical_versions_subject check (
        (subject_type = 'FIELD' and canonical_field_id is not null and canonical_object_id is null)
        or (subject_type = 'OBJECT' and canonical_object_id is not null and canonical_field_id is null))
);
create index ix_canonical_versions_status on canonical_versions (status, submitted_at);
create index ix_canonical_versions_field on canonical_versions (canonical_field_id);
create index ix_canonical_versions_object on canonical_versions (canonical_object_id);

create table canonical_object_fields (
    id                 raw(16) primary key,
    object_version_id  raw(16)          not null references canonical_versions (id) on delete cascade,
    canonical_field_id raw(16)          not null references canonical_fields (id),
    field_version      number(10),
    property_name      varchar2(200 char)  not null,
    required           number(1)       default 0 not null check (required in (0, 1)),
    position           number(10)       not null,
    description        varchar2(2000 char),
    constraint uq_canonical_object_fields_name unique (object_version_id, property_name)
);
create index ix_canonical_object_fields_field on canonical_object_fields (canonical_field_id);

create table canonical_object_relationships (
    id                raw(16) primary key,
    object_version_id raw(16)          not null references canonical_versions (id) on delete cascade,
    target_object_id  raw(16)          not null references canonical_objects (id),
    target_version    number(10),
    relationship_type varchar2(20 char)   not null,
    property_name     varchar2(200 char),
    cardinality       varchar2(10 char)   not null,
    required          number(1)       default 0 not null check (required in (0, 1)),
    position          number(10)       not null,
    description       varchar2(2000 char)
);
create index ix_canonical_object_rels_version on canonical_object_relationships (object_version_id);
create index ix_canonical_object_rels_target on canonical_object_relationships (target_object_id);

create table field_mappings (
    id                 raw(16) primary key,
    discovered_field_id raw(16)         not null references discovered_fields (id) on delete cascade,
    canonical_field_id raw(16)          not null references canonical_fields (id) on delete cascade,
    mapping_type       varchar2(20 char)   not null,
    transformation     varchar2(2000 char),
    status             varchar2(20 char)   not null,
    candidate_id       raw(16),
    created_by         varchar2(100 char),
    created_at         timestamp(6) with time zone not null,
    decided_by         varchar2(100 char),
    decided_at         timestamp(6) with time zone,
    decision_comment   varchar2(2000 char),
    constraint uq_field_mappings unique (discovered_field_id, canonical_field_id)
);
create index ix_field_mappings_canonical on field_mappings (canonical_field_id);
create index ix_field_mappings_status on field_mappings (status);

create table object_mappings (
    id                   raw(16) primary key,
    discovered_object_id raw(16)        not null references discovered_objects (id) on delete cascade,
    canonical_object_id  raw(16)        not null references canonical_objects (id) on delete cascade,
    mapping_type         varchar2(20 char) not null,
    transformation       varchar2(2000 char),
    status               varchar2(20 char) not null,
    candidate_id         raw(16),
    created_by           varchar2(100 char),
    created_at           timestamp(6) with time zone not null,
    decided_by           varchar2(100 char),
    decided_at           timestamp(6) with time zone,
    decision_comment     varchar2(2000 char),
    constraint uq_object_mappings unique (discovered_object_id, canonical_object_id)
);
create index ix_object_mappings_canonical on object_mappings (canonical_object_id);
create index ix_object_mappings_status on object_mappings (status);

create table spec_object_references (
    id                  raw(16) primary key,
    project_id          raw(16)         not null references project (id) on delete cascade,
    payload_id          raw(16)         not null references payload (id) on delete cascade,
    canonical_object_id raw(16)         not null references canonical_objects (id),
    canonical_version   number(10)      not null,
    content_hash        varchar2(64 char)  not null,
    created_by          varchar2(100 char),
    created_at          timestamp(6) with time zone not null,
    updated_at          timestamp(6) with time zone not null,
    constraint uq_spec_object_references_payload unique (payload_id)
);
create index ix_spec_object_refs_project on spec_object_references (project_id);
create index ix_spec_object_refs_canonical on spec_object_references (canonical_object_id);

insert into role_feature (role_id, feature) select id, 'CANONICAL_EDIT' from app_role where name in ('Admin', 'SA Maker');
insert into role_feature (role_id, feature) select id, 'CANONICAL_APPROVE' from app_role where name in ('Admin', 'SA Checker');
