-- The application an endpoint belongs to, and the repository its code lives in: codes from lists admins maintain
-- (reference_value kinds APPLICATION and REPOSITORY). Repository names can be long, e.g. "payments/card-api".
alter table reference_value alter column code set data type varchar(100);
alter table endpoint add column application varchar(100);
alter table endpoint add column repository varchar(100);

-- The Admin role (if made already) may manage them; a new installation gets it with the roles.
insert into role_feature (role_id, feature) select id, 'APPLICATION_ADMIN' from app_role where name = 'Admin';
