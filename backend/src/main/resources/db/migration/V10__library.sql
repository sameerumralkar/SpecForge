-- The central library: one hidden project (is_library) holding the field inventory, object inventory and error
-- codes shared by every project. Project items copied from the library, or added to it, remember their library
-- item in library_id.
ALTER TABLE project ADD COLUMN is_library BOOLEAN DEFAULT FALSE NOT NULL;
ALTER TABLE payload ADD COLUMN library_id UUID;
ALTER TABLE field_definition ADD COLUMN library_id UUID;
ALTER TABLE error_code ADD COLUMN library_id UUID;
CREATE INDEX idx_payload_library ON payload (library_id);
CREATE INDEX idx_field_definition_library ON field_definition (library_id);
CREATE INDEX idx_error_code_library ON error_code (library_id);
