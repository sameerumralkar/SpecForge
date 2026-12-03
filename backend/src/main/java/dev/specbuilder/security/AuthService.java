package dev.specbuilder.security;

import dev.specbuilder.validation.ValidationErrors;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * Signing in: checks the password the chosen way (a built-in account, LDAP or Bitbucket), makes LDAP and Bitbucket
 * users on their first sign-in (with the default role), locks built-in accounts after repeated failures, and
 * records every attempt in the audit log. A failure always says the same thing, so it gives nothing away.
 */
@Service
public class AuthService {

    public static final String WRONG = "Wrong username or password.";

    /** Thrown for a failed sign-in, with what to tell the person. */
    public static class SignInFailed extends RuntimeException {
        public SignInFailed(String message) {
            super(message);
        }
    }

    private final AppUserRepository users;
    private final AppRoleRepository roles;
    private final PasswordEncoder encoder;
    private final ExternalAuthenticators external;
    private final AuthProperties properties;
    private final AuditService audit;

    public AuthService(AppUserRepository users, AppRoleRepository roles, PasswordEncoder encoder, ExternalAuthenticators external,
                       AuthProperties properties, AuditService audit) {
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.external = external;
        this.properties = properties;
        this.audit = audit;
    }

    @Transactional(noRollbackFor = SignInFailed.class)
    public SignedInUser signIn(String username, String password, AppUser.Source source) {
        String name = username == null ? "" : username.trim();
        if (name.isEmpty() || password == null || password.isEmpty()) throw new SignInFailed(WRONG);
        AppUser.Source how = source == null ? AppUser.Source.BUILTIN : source;
        AppUser user = switch (how) {
            case BUILTIN -> builtin(name, password);
            case LDAP, BITBUCKET -> external(name, password, how);
        };
        if (!user.isActive()) {
            audit.recordAs(user.getUsername(), "SIGN_IN_REFUSED", how.name(), "the account is deactivated");
            throw new SignInFailed("This account is deactivated. Ask an admin.");
        }
        user.setLastLoginAt(Instant.now());
        audit.recordAs(user.getUsername(), "SIGN_IN", how.name(), null);
        return toSignedIn(user);
    }

    private AppUser builtin(String name, String password) {
        AppUser user = users.findByUsernameKey(AppUser.key(name)).filter(u -> u.getSource() == AppUser.Source.BUILTIN).orElse(null);
        if (user == null) {
            encoder.matches(password, "$2a$10$7EqJtq98hPqEX7fNZaFWoOhi5BW8NjEZ1n4D9Y6JG7xUxw0RYyb8a"); // same time as a real check
            audit.recordAs(name, "SIGN_IN_FAILED", "BUILTIN", "no such account");
            throw new SignInFailed(WRONG);
        }
        if (user.getLockedUntil() != null && user.getLockedUntil().isAfter(Instant.now())) {
            audit.recordAs(user.getUsername(), "SIGN_IN_REFUSED", "BUILTIN", "locked until " + user.getLockedUntil());
            throw new SignInFailed("Too many failed sign-ins: this account is locked for a while. Try again later, or ask an admin.");
        }
        if (user.getPasswordHash() == null || !encoder.matches(password, user.getPasswordHash())) {
            user.setFailedAttempts(user.getFailedAttempts() + 1);
            String details = "wrong password (" + user.getFailedAttempts() + " in a row)";
            if (user.getFailedAttempts() >= properties.getMaxFailedAttempts()) {
                user.setLockedUntil(Instant.now().plus(Duration.ofMinutes(properties.getLockMinutes())));
                user.setFailedAttempts(0);
                details += "; locked for " + properties.getLockMinutes() + " minutes";
            }
            audit.recordAs(user.getUsername(), "SIGN_IN_FAILED", "BUILTIN", details);
            throw new SignInFailed(WRONG);
        }
        user.setFailedAttempts(0);
        user.setLockedUntil(null);
        return user;
    }

    private AppUser external(String name, String password, AppUser.Source source) {
        ExternalAuthenticators.Identity who;
        try {
            who = source == AppUser.Source.LDAP ? external.ldap(name, password) : external.bitbucket(name, password);
        } catch (ExternalAuthenticators.BitbucketUnavailable e) {
            audit.recordAs(name, "SIGN_IN_FAILED", source.name(), e.getMessage());
            throw new SignInFailed("Bitbucket can't be reached just now. Try again, or sign in another way.");
        } catch (AuthenticationException | IllegalArgumentException e) {
            audit.recordAs(name, "SIGN_IN_FAILED", source.name(), e.getMessage());
            throw new SignInFailed(WRONG);
        } catch (RuntimeException e) {
            audit.recordAs(name, "SIGN_IN_FAILED", source.name(), e.getClass().getSimpleName() + ": " + e.getMessage());
            throw new SignInFailed((source == AppUser.Source.LDAP ? "The directory" : "Bitbucket") + " can't be reached just now. Try again later.");
        }
        AppUser user = users.findByUsernameKey(AppUser.key(who.username())).orElse(null);
        if (user != null && user.getSource() != source) {
            audit.recordAs(name, "SIGN_IN_REFUSED", source.name(), "the username belongs to a " + user.getSource() + " account");
            throw new SignInFailed("This username belongs to a " + label(user.getSource()) + " account: sign in that way.");
        }
        if (user == null) {
            AppUser created = new AppUser();
            created.setUsername(who.username());
            created.setSource(source);
            roles.findByNameIgnoreCase(properties.getDefaultRole()).ifPresent(r -> created.getRoles().add(r));
            user = users.save(created);
            audit.recordAs(who.username(), "USER_CREATED", source.name(), "first sign-in; role " + properties.getDefaultRole());
        }
        if (who.displayName() != null) user.setDisplayName(who.displayName());
        if (who.email() != null) user.setEmail(who.email());
        return user;
    }

    /** The signed-in user as of now: roles and features fresh from the database. */
    @Transactional(readOnly = true)
    public SignedInUser refresh(java.util.UUID id) {
        return users.findById(id).filter(AppUser::isActive).map(AuthService::toSignedIn).orElse(null);
    }

    static SignedInUser toSignedIn(AppUser user) {
        Set<Feature> features = EnumSet.noneOf(Feature.class);
        user.getRoles().forEach(r -> features.addAll(r.getFeatures()));
        List<String> roleNames = user.getRoles().stream().map(AppRole::getName).sorted().toList();
        return new SignedInUser(user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(), user.getSource(),
                roleNames, features, user.isMustChangePassword());
    }

    /** Changes the signed-in person's own password (built-in accounts only). */
    @Transactional
    public void changeOwnPassword(java.util.UUID id, String current, String next) {
        AppUser user = users.findById(id).orElseThrow(() -> new BadCredentialsException("no such user"));
        if (user.getSource() != AppUser.Source.BUILTIN) {
            throw ValidationErrors.single("password", "this account signs in with " + label(user.getSource()) + ": change the password there");
        }
        if (current == null || !encoder.matches(current, user.getPasswordHash())) {
            throw ValidationErrors.single("currentPassword", "is not your current password");
        }
        String problem = passwordProblem(next, user.getUsername());
        if (problem != null) throw ValidationErrors.single("newPassword", problem);
        if (encoder.matches(next, user.getPasswordHash())) throw ValidationErrors.single("newPassword", "must differ from the current one");
        user.setPasswordHash(encoder.encode(next));
        user.setMustChangePassword(false);
        audit.record("PASSWORD_CHANGED", user.getUsername(), null);
    }

    /** At least 10 characters, with a letter and a digit, and not the username. Null when fine. */
    public static String passwordProblem(String password, String username) {
        if (password == null || password.length() < 10) return "use at least 10 characters";
        if (password.length() > 200) return "use at most 200 characters";
        if (!password.chars().anyMatch(Character::isLetter) || !password.chars().anyMatch(Character::isDigit)) {
            return "use letters and digits";
        }
        if (username != null && password.toLowerCase().contains(username.toLowerCase())) return "must not contain the username";
        return null;
    }

    public static String label(AppUser.Source source) {
        return switch (source) {
            case BUILTIN -> "SpecForge";
            case LDAP -> "company directory (LDAP)";
            case BITBUCKET -> "Bitbucket";
        };
    }
}
