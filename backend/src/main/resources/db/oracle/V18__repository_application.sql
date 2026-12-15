-- A repository belongs to (at most) one application: reference_value rows of kind REPOSITORY name their application's code.
alter table reference_value add (parent_code varchar2(100 char));
