-- Database design: tables (columns, keys, indexes, links to other tables) and views, per project, and the database
-- the DDL and the generated code's migration are written for. A table and a view each keep their definition as JSON.
alter table project add column db_dialect varchar(20) default 'POSTGRESQL' not null;

create table db_table (
    id          uuid primary key,
    project_id  uuid           not null references project (id) on delete cascade,
    name        varchar(128)   not null,
    position    integer        not null,
    definition  varchar(1000000) not null,
    constraint uq_db_table_name unique (project_id, name)
);
create table db_view (
    id          uuid primary key,
    project_id  uuid           not null references project (id) on delete cascade,
    name        varchar(128)   not null,
    position    integer        not null,
    definition  varchar(1000000) not null,
    constraint uq_db_view_name unique (project_id, name)
);

-- Makers and admins (if the roles exist already) may edit it.
insert into role_feature (role_id, feature) select id, 'DATABASE_EDIT' from app_role where name in ('SA Maker', 'Admin');
