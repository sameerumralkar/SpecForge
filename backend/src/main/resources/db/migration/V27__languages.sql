-- Text in more languages: English (the main text) plus Thai (th), Bahasa Indonesia (id), Malay (ms),
-- Chinese, Simplified (zh-CN) and Vietnamese (vi). Each owner keeps its translations as JSON, by language:
-- {"th": {"message": "...", "description": "..."}}.
alter table error_code add column translations varchar(8000);

-- A field's display name (English), beside its technical name, and its label and description in the other languages.
alter table payload_field add column label varchar(200);
alter table payload_field add column translations varchar(8000);
alter table field_definition add column label varchar(200);
alter table field_definition add column translations varchar(8000);
