-- Database design: tables (columns, keys, indexes, links to other tables) and views, per project, and the database the
-- DDL and the generated code's migration are written for. A table and a view each keep their definition as JSON.
alter table project add (db_dialect varchar2(20 char) default 'POSTGRESQL' not null);

create table db_table (
    id          raw(16) primary key,
    project_id  raw(16)             not null references project (id) on delete cascade,
    name        varchar2(128 char)  not null,
    position    number(10)          not null,
    definition  clob                not null,
    constraint uq_db_table_name unique (project_id, name)
);
create table db_view (
    id          raw(16) primary key,
    project_id  raw(16)             not null references project (id) on delete cascade,
    name        varchar2(128 char)  not null,
    position    number(10)          not null,
    definition  clob                not null,
    constraint uq_db_view_name unique (project_id, name)
);

-- Makers and admins (if the roles exist already) may edit it.
insert into role_feature (role_id, feature) select id, 'DATABASE_EDIT' from app_role where name in ('SA Maker', 'Admin');
