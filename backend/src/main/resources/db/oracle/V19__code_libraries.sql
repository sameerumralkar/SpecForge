-- Libraries added to a project's generated code: catalogue keys (e.g. cache) or Maven coordinates, as a JSON array.
alter table project add (code_libraries varchar2(4000 char));
