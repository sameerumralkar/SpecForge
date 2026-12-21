-- A project's field inventory entry can be a copy of an approved canonical field version, as a project object can be
-- a copy of a canonical object version (spec_object_references). The link records which field and version it was
-- copied from, and the hash of what was copied, so a change made in the project since still shows.

alter table field_definition add column canonical_field_id uuid references canonical_fields (id);
alter table field_definition add column canonical_version integer;
alter table field_definition add column canonical_hash varchar(64);
create index ix_field_definition_canonical on field_definition (canonical_field_id);
