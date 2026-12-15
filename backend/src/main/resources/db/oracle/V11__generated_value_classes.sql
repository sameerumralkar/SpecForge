-- How a project's generated value classes look: a class-name suffix (OrderVO), their package (vo), and whether they are
-- classes with getters and setters or Java records.
alter table project add (
    dto_suffix  varchar2(30 char),
    dto_package varchar2(60 char),
    dto_style   varchar2(10 char) default 'CLASS' not null
);
