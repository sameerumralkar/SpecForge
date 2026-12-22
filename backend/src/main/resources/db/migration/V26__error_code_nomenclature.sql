-- Error code nomenclature: Application code + Repository + Error code.
-- An application's and a repository's short code, used in front of the error codes of the APIs that belong to them.
alter table reference_value add column error_prefix varchar(10);

-- A field's basic validation (required, lengths, pattern, range, allowed values, format): one error code per constraint,
-- as JSON {"REQUIRED": "<error code id>", ...}. On fields in objects and in the field inventory.
alter table payload_field add column constraint_error_codes varchar(2000);
alter table field_definition add column constraint_error_codes varchar(2000);
