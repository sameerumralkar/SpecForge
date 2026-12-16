-- Semantic analysis: candidate mappings between discovered fields and between discovered objects, with their evidence,
-- and the review decisions people take on them. A candidate keeps the hash of the evidence it was decided on, so a
-- rejected mapping only comes back when the source evidence changes.

create table analysis_runs (
    id                uuid primary key,
    status            varchar(20)    not null,
    requested_by      varchar(100),
    requested_at      timestamp(6) with time zone not null,
    started_at        timestamp(6) with time zone,
    finished_at       timestamp(6) with time zone,
    fields_compared   integer        default 0 not null,
    pairs_evaluated   integer        default 0 not null,
    field_candidates  integer        default 0 not null,
    object_candidates integer        default 0 not null,
    resurfaced        integer        default 0 not null,
    message           varchar(2000)
);
create index ix_analysis_runs_requested on analysis_runs (requested_at);

create table field_mapping_candidates (
    id                      uuid primary key,
    pair_key                varchar(100)   not null,
    source_field_id         uuid           not null references discovered_fields (id) on delete cascade,
    target_field_id         uuid           references discovered_fields (id) on delete cascade,
    canonical_field_id      uuid,
    proposed_canonical_name varchar(300),
    score                   double precision not null,
    confidence              varchar(10)    not null,
    evidence                varchar(20000) not null,
    conflicts               varchar(4000),
    evidence_hash           varchar(64)    not null,
    status                  varchar(20)    not null,
    status_note             varchar(500),
    analysis_run_id         uuid,
    decided_by              varchar(100),
    decided_at              timestamp(6) with time zone,
    created_at              timestamp(6) with time zone not null,
    updated_at              timestamp(6) with time zone not null,
    constraint uq_field_mapping_candidates_pair unique (pair_key)
);
create index ix_field_candidates_source on field_mapping_candidates (source_field_id);
create index ix_field_candidates_target on field_mapping_candidates (target_field_id);
create index ix_field_candidates_status on field_mapping_candidates (status, confidence);

create table object_mapping_candidates (
    id                  uuid primary key,
    pair_key            varchar(100)   not null,
    source_object_id    uuid           not null references discovered_objects (id) on delete cascade,
    target_object_id    uuid           references discovered_objects (id) on delete cascade,
    canonical_object_id uuid,
    classification      varchar(30)    not null,
    score               double precision not null,
    field_matches       varchar(100000) not null,
    conflicts           varchar(20000),
    evidence            varchar(20000) not null,
    recommendation      varchar(2000),
    consolidate         boolean        default false not null,
    evidence_hash       varchar(64)    not null,
    status              varchar(20)    not null,
    status_note         varchar(500),
    analysis_run_id     uuid,
    decided_by          varchar(100),
    decided_at          timestamp(6) with time zone,
    created_at          timestamp(6) with time zone not null,
    updated_at          timestamp(6) with time zone not null,
    constraint uq_object_mapping_candidates_pair unique (pair_key)
);
create index ix_object_candidates_source on object_mapping_candidates (source_object_id);
create index ix_object_candidates_target on object_mapping_candidates (target_object_id);
create index ix_object_candidates_status on object_mapping_candidates (status, classification);

-- Every decision a person takes during standardization, with the evidence it was taken on.
create table review_decisions (
    id            uuid primary key,
    subject_type  varchar(30)    not null,
    subject_id    uuid           not null,
    decision      varchar(20)    not null,
    evidence_hash varchar(64),
    comment_text  varchar(4000),
    details       varchar(20000),
    decided_by    varchar(100),
    decided_at    timestamp(6) with time zone not null
);
create index ix_review_decisions_subject on review_decisions (subject_type, subject_id);
create index ix_review_decisions_at on review_decisions (decided_at);

insert into role_feature (role_id, feature) select id, 'STANDARDS_REVIEW' from app_role where name in ('Admin', 'SA Maker');
