-- Viewing the server logs (Administration -> Logs). The Admin role, if made already, may; new installations get it with the roles.
insert into role_feature (role_id, feature) select id, 'LOG_VIEW' from app_role where name = 'Admin';
