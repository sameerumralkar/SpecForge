-- Semantic analysis (Oracle version): candidate mappings between discovered fields and between discovered objects, with their evidence,
-- and the review decisions people take on them. A candidate keeps the hash of the evidence it was decided on, so a
-- rejected mapping only comes back when the source evidence changes.

create table analysis_runs (
    id                raw(16) primary key,
    status            varchar2(20 char)    not null,
    requested_by      varchar2(100 char),
    requested_at      timestamp(6) with time zone not null,
    started_at        timestamp(6) with time zone,
    finished_at       timestamp(6) with time zone,
    fields_compared   number(10)        default 0 not null,
    pairs_evaluated   number(10)        default 0 not null,
    field_candidates  number(10)        default 0 not null,
    object_candidates number(10)        default 0 not null,
    resurfaced        number(10)        default 0 not null,
    message           varchar2(2000 char)
);
create index ix_analysis_runs_requested on analysis_runs (requested_at);

create table field_mapping_candidates (
    id                      raw(16) primary key,
    pair_key                varchar2(100 char)   not null,
    source_field_id         raw(16)           not null references discovered_fields (id) on delete cascade,
    target_field_id         raw(16)           references discovered_fields (id) on delete cascade,
    canonical_field_id      raw(16),
    proposed_canonical_name varchar2(300 char),
    score                   binary_double not null,
    confidence              varchar2(10 char)    not null,
    evidence                clob not null,
    conflicts               varchar2(4000 char),
    evidence_hash           varchar2(64 char)    not null,
    status                  varchar2(20 char)    not null,
    status_note             varchar2(500 char),
    analysis_run_id         raw(16),
    decided_by              varchar2(100 char),
    decided_at              timestamp(6) with time zone,
    created_at              timestamp(6) with time zone not null,
    updated_at              timestamp(6) with time zone not null,
    constraint uq_field_mapping_candidates_pair unique (pair_key)
);
create index ix_field_candidates_source on field_mapping_candidates (source_field_id);
create index ix_field_candidates_target on field_mapping_candidates (target_field_id);
create index ix_field_candidates_status on field_mapping_candidates (status, confidence);

create table object_mapping_candidates (
    id                  raw(16) primary key,
    pair_key            varchar2(100 char)   not null,
    source_object_id    raw(16)           not null references discovered_objects (id) on delete cascade,
    target_object_id    raw(16)           references discovered_objects (id) on delete cascade,
    canonical_object_id raw(16),
    classification      varchar2(30 char)    not null,
    score               binary_double not null,
    field_matches       clob not null,
    conflicts           clob,
    evidence            clob not null,
    recommendation      varchar2(2000 char),
    consolidate         number(1) default 0 not null check (consolidate in (0, 1)),
    evidence_hash       varchar2(64 char)    not null,
    status              varchar2(20 char)    not null,
    status_note         varchar2(500 char),
    analysis_run_id     raw(16),
    decided_by          varchar2(100 char),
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
    id            raw(16) primary key,
    subject_type  varchar2(30 char)    not null,
    subject_id    raw(16)           not null,
    decision      varchar2(20 char)    not null,
    evidence_hash varchar2(64 char),
    comment_text  varchar2(4000 char),
    details       clob,
    decided_by    varchar2(100 char),
    decided_at    timestamp(6) with time zone not null
);
create index ix_review_decisions_subject on review_decisions (subject_type, subject_id);
create index ix_review_decisions_at on review_decisions (decided_at);

insert into role_feature (role_id, feature) select id, 'STANDARDS_REVIEW' from app_role where name in ('Admin', 'SA Maker');
