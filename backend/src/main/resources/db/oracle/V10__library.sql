-- The central library: one hidden project (is_library) holding the field inventory, object inventory and error codes
-- shared by every project. Project items copied from the library, or added to it, remember their library item in library_id.
alter table project add (is_library number(1) default 0 not null check (is_library in (0, 1)));
alter table payload add (library_id raw(16));
alter table field_definition add (library_id raw(16));
alter table error_code add (library_id raw(16));
create index idx_payload_library on payload (library_id);
create index idx_field_definition_library on field_definition (library_id);
create index idx_error_code_library on error_code (library_id);
