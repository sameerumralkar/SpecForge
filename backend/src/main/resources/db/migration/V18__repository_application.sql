-- A repository belongs to (at most) one application: reference_value rows of kind REPOSITORY name their application's code.
alter table reference_value add column parent_code varchar(100);
