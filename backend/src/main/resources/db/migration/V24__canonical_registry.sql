-- The canonical registry: business domains, canonical fields and objects, and their versions. A field or object row is
-- its identity; what it says lives in its versions. Approved versions never change: a change is a new version, which
-- needs approval again. Which fields an object holds (membership) and which objects it relates to are rows of their
-- own, per object version, referring to the fields' and objects' own definitions with the version they were approved
-- with. Mappings tie discovered fields and objects to canonical ones; discovered definitions are never changed.
-- Spec object references record which projects use which canonical object version.

create table canonical_domains (
    id          uuid primary key,
    name        varchar(100)  not null,
    name_key    varchar(100)  not null,
    description varchar(2000),
    owner       varchar(200),
    created_by  varchar(100),
    created_at  timestamp(6) with time zone not null,
    updated_by  varchar(100),
    updated_at  timestamp(6) with time zone not null,
    constraint uq_canonical_domains_name unique (name_key)
);

create table canonical_fields (
    id              uuid primary key,
    domain_id       uuid          references canonical_domains (id),
    name            varchar(200)  not null,
    scope_key       varchar(300)  not null,
    status          varchar(20)   not null,
    current_version integer,
    open_version    integer,
    created_by      varchar(100),
    created_at      timestamp(6) with time zone not null,
    updated_by      varchar(100),
    updated_at      timestamp(6) with time zone not null,
    constraint uq_canonical_fields_scope unique (scope_key)
);
create index ix_canonical_fields_domain on canonical_fields (domain_id);

create table canonical_objects (
    id              uuid primary key,
    domain_id       uuid          references canonical_domains (id),
    name            varchar(200)  not null,
    scope_key       varchar(300)  not null,
    status          varchar(20)   not null,
    current_version integer,
    open_version    integer,
    created_by      varchar(100),
    created_at      timestamp(6) with time zone not null,
    updated_by      varchar(100),
    updated_at      timestamp(6) with time zone not null,
    constraint uq_canonical_objects_scope unique (scope_key)
);
create index ix_canonical_objects_domain on canonical_objects (domain_id);

create table canonical_versions (
    id                  uuid primary key,
    subject_type        varchar(10)   not null,
    canonical_field_id  uuid          references canonical_fields (id) on delete cascade,
    canonical_object_id uuid          references canonical_objects (id) on delete cascade,
    subject_id          uuid          not null,
    version             integer       not null,
    status              varchar(20)   not null,
    name                varchar(200)  not null,
    definition          varchar(100000) not null,
    content_hash        varchar(64)   not null,
    change_note         varchar(2000),
    created_by          varchar(100),
    created_at          timestamp(6) with time zone not null,
    updated_at          timestamp(6) with time zone not null,
    submitted_by        varchar(100),
    submitted_at        timestamp(6) with time zone,
    decided_by          varchar(100),
    decided_at          timestamp(6) with time zone,
    decision_comment    varchar(2000),
    constraint uq_canonical_versions_subject unique (subject_id, version),
    constraint ck_canonical_versions_subject check (
        (subject_type = 'FIELD' and canonical_field_id is not null and canonical_object_id is null)
        or (subject_type = 'OBJECT' and canonical_object_id is not null and canonical_field_id is null))
);
create index ix_canonical_versions_status on canonical_versions (status, submitted_at);
create index ix_canonical_versions_field on canonical_versions (canonical_field_id);
create index ix_canonical_versions_object on canonical_versions (canonical_object_id);

create table canonical_object_fields (
    id                 uuid primary key,
    object_version_id  uuid          not null references canonical_versions (id) on delete cascade,
    canonical_field_id uuid          not null references canonical_fields (id),
    field_version      integer,
    property_name      varchar(200)  not null,
    required           boolean       default false not null,
    position           integer       not null,
    description        varchar(2000),
    constraint uq_canonical_object_fields_name unique (object_version_id, property_name)
);
create index ix_canonical_object_fields_field on canonical_object_fields (canonical_field_id);

create table canonical_object_relationships (
    id                uuid primary key,
    object_version_id uuid          not null references canonical_versions (id) on delete cascade,
    target_object_id  uuid          not null references canonical_objects (id),
    target_version    integer,
    relationship_type varchar(20)   not null,
    property_name     varchar(200),
    cardinality       varchar(10)   not null,
    required          boolean       default false not null,
    position          integer       not null,
    description       varchar(2000)
);
create index ix_canonical_object_rels_version on canonical_object_relationships (object_version_id);
create index ix_canonical_object_rels_target on canonical_object_relationships (target_object_id);

create table field_mappings (
    id                 uuid primary key,
    discovered_field_id uuid         not null references discovered_fields (id) on delete cascade,
    canonical_field_id uuid          not null references canonical_fields (id) on delete cascade,
    mapping_type       varchar(20)   not null,
    transformation     varchar(2000),
    status             varchar(20)   not null,
    candidate_id       uuid,
    created_by         varchar(100),
    created_at         timestamp(6) with time zone not null,
    decided_by         varchar(100),
    decided_at         timestamp(6) with time zone,
    decision_comment   varchar(2000),
    constraint uq_field_mappings unique (discovered_field_id, canonical_field_id)
);
create index ix_field_mappings_canonical on field_mappings (canonical_field_id);
create index ix_field_mappings_status on field_mappings (status);

create table object_mappings (
    id                   uuid primary key,
    discovered_object_id uuid        not null references discovered_objects (id) on delete cascade,
    canonical_object_id  uuid        not null references canonical_objects (id) on delete cascade,
    mapping_type         varchar(20) not null,
    transformation       varchar(2000),
    status               varchar(20) not null,
    candidate_id         uuid,
    created_by           varchar(100),
    created_at           timestamp(6) with time zone not null,
    decided_by           varchar(100),
    decided_at           timestamp(6) with time zone,
    decision_comment     varchar(2000),
    constraint uq_object_mappings unique (discovered_object_id, canonical_object_id)
);
create index ix_object_mappings_canonical on object_mappings (canonical_object_id);
create index ix_object_mappings_status on object_mappings (status);

create table spec_object_references (
    id                  uuid primary key,
    project_id          uuid         not null references project (id) on delete cascade,
    payload_id          uuid         not null references payload (id) on delete cascade,
    canonical_object_id uuid         not null references canonical_objects (id),
    canonical_version   integer      not null,
    content_hash        varchar(64)  not null,
    created_by          varchar(100),
    created_at          timestamp(6) with time zone not null,
    updated_at          timestamp(6) with time zone not null,
    constraint uq_spec_object_references_payload unique (payload_id)
);
create index ix_spec_object_refs_project on spec_object_references (project_id);
create index ix_spec_object_refs_canonical on spec_object_references (canonical_object_id);

insert into role_feature (role_id, feature) select id, 'CANONICAL_EDIT' from app_role where name in ('Admin', 'SA Maker');
insert into role_feature (role_id, feature) select id, 'CANONICAL_APPROVE' from app_role where name in ('Admin', 'SA Checker');
