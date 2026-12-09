-- LDAP sign-in is gone. People who signed in with LDAP become SpecForge accounts, keeping their roles and history.
-- They have no password yet: an admin sets one (Administration -> Users), and they choose their own at first sign-in.
update app_user set source = 'BUILTIN', password_hash = null, must_change_password = true, failed_attempts = 0, locked_until = null
 where source = 'LDAP';
