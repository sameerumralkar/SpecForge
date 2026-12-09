package dev.specbuilder.security;

import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Administration of users and roles: users (create built-in accounts, reset passwords, activate or deactivate, assign
 * roles), roles and the features each allows (the role matrix). It never lets the last person who can manage users and
 * roles lose that, so SpecForge can't be locked out of its own administration.
 */
@Service
@Transactional
public class AccessAdminService {

    public record FeatureView(Feature feature, String group, String label, String description) {
    }

    public record RoleView(UUID id, String name, String description, boolean systemRole, Set<Feature> features, long users) {
    }

    public record RoleRequest(String name, String description, Set<Feature> features) {
    }

    /** {@code hasPassword}: a SpecForge account with a password set (false, e.g., for former LDAP users until an admin sets one). */
    public record UserView(UUID id, String username, String displayName, String email, AppUser.Source source, boolean active,
                           boolean locked, boolean mustChangePassword, Instant createdAt, Instant lastLoginAt, List<UUID> roleIds,
                           List<String> roles, boolean hasPassword) {
    }

    /** {@code password} only for built-in accounts (new ones, or a reset); {@code roleIds} null keeps the roles. */
    public record UserRequest(String username, String displayName, String email, AppUser.Source source, Boolean active,
                              String password, List<UUID> roleIds) {
    }

    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9][A-Za-z0-9._@-]{0,99}");

    private final AppUserRepository users;
    private final AppRoleRepository roles;
    private final PasswordEncoder encoder;
    private final AuditService audit;

    public AccessAdminService(AppUserRepository users, AppRoleRepository roles, PasswordEncoder encoder, AuditService audit) {
        this.users = users;
        this.roles = roles;
        this.encoder = encoder;
        this.audit = audit;
    }

    // ---- features and roles ----

    @Transactional(readOnly = true)
    public List<FeatureView> features() {
        return Arrays.stream(Feature.values()).filter(Feature::offered).map(f -> new FeatureView(f, f.group(), f.label(), f.description())).toList();
    }

    @Transactional(readOnly = true)
    public List<RoleView> roles() {
        Map<UUID, Long> counts = new HashMap<>();
        users.findAll().forEach(u -> u.getRoles().forEach(r -> counts.merge(r.getId(), 1L, Long::sum)));
        return roles.findAllByOrderByPositionAscNameAsc().stream()
                .map(r -> new RoleView(r.getId(), r.getName(), r.getDescription(), r.isSystemRole(), offered(r.getFeatures()),
                        counts.getOrDefault(r.getId(), 0L)))
                .toList();
    }

    public RoleView createRole(RoleRequest request) {
        AppRole role = new AppRole();
        applyRole(role, request);
        role.setPosition(roles.findAll().size());
        roles.save(role);
        audit.record("ROLE_CREATED", role.getName(), "features: " + role.getFeatures());
        return role(role);
    }

    public RoleView updateRole(UUID id, RoleRequest request) {
        AppRole role = requireRole(id);
        Set<Feature> before = EnumSet.copyOf(withNone(role.getFeatures()));
        applyRole(role, request);
        checkAdministrable();
        Set<Feature> added = EnumSet.copyOf(withNone(role.getFeatures()));
        added.removeAll(before);
        Set<Feature> removed = EnumSet.copyOf(before);
        removed.removeAll(role.getFeatures());
        audit.record("ROLE_CHANGED", role.getName(), "added " + added + ", removed " + removed);
        return role(role);
    }

    public void deleteRole(UUID id) {
        AppRole role = requireRole(id);
        if (role.isSystemRole()) throw ValidationErrors.single("id", role.getName() + " is one of SpecForge's own roles and can't be deleted");
        users.findAll().forEach(u -> u.getRoles().remove(role));
        checkAdministrable();
        roles.delete(role);
        audit.record("ROLE_DELETED", role.getName(), null);
    }

    private void applyRole(AppRole role, RoleRequest request) {
        ValidationErrors errors = new ValidationErrors();
        String name = request == null ? null : ValidationErrors.trimToNull(request.name());
        if (name == null) errors.add("name", "is required");
        else {
            errors.maxLength("name", name, 60);
            roles.findByNameIgnoreCase(name).filter(o -> !o.getId().equals(role.getId()))
                    .ifPresent(o -> errors.add("name", "there is already a role called " + o.getName()));
            if (role.isSystemRole() && !name.equals(role.getName())) errors.add("name", "SpecForge's own roles can't be renamed");
        }
        String description = request == null ? null : ValidationErrors.trimToNull(request.description());
        errors.maxLength("description", description, 500);
        errors.throwIfAny();
        role.setName(name);
        role.setDescription(description);
        if (request.features() != null) role.setFeatures(request.features());
    }

    // ---- users ----

    @Transactional(readOnly = true)
    public List<UserView> users() {
        return users.findAllByOrderByUsernameKeyAsc().stream().map(AccessAdminService::user).toList();
    }

    public UserView createUser(UserRequest request) {
        ValidationErrors errors = new ValidationErrors();
        String username = request == null ? null : ValidationErrors.trimToNull(request.username());
        AppUser.Source source = request == null || request.source() == null ? AppUser.Source.BUILTIN : request.source();
        if (username == null) errors.add("username", "is required");
        else if (!USERNAME.matcher(username).matches()) errors.add("username", "use letters, digits, '.', '_', '-' or '@', at most 100");
        else if (users.findByUsernameKey(AppUser.key(username)).isPresent()) errors.add("username", "there is already a user called " + username);
        if (source == AppUser.Source.BUILTIN) {
            String problem = AuthService.passwordProblem(request == null ? null : request.password(), username);
            if (problem != null) errors.add("password", problem);
        } else if (request != null && request.password() != null && !request.password().isEmpty()) {
            errors.add("password", AuthService.label(source) + " users sign in with their " + AuthService.label(source) + " password: leave it empty");
        }
        errors.throwIfAny();
        AppUser user = new AppUser();
        user.setUsername(username);
        user.setSource(source);
        if (source == AppUser.Source.BUILTIN) {
            user.setPasswordHash(encoder.encode(request.password()));
            user.setMustChangePassword(true);
        }
        applyUser(user, request);
        users.save(user);
        audit.record("USER_CREATED", username, "source " + source + ", roles " + roleNames(user));
        return user(user);
    }

    public UserView updateUser(UUID id, UserRequest request) {
        AppUser user = requireUser(id);
        String rolesBefore = roleNames(user);
        boolean activeBefore = user.isActive();
        if (request != null && request.password() != null && !request.password().isEmpty()) {
            if (user.getSource() != AppUser.Source.BUILTIN) {
                throw ValidationErrors.single("password", "only SpecForge accounts have a password here");
            }
            String problem = AuthService.passwordProblem(request.password(), user.getUsername());
            if (problem != null) throw ValidationErrors.single("password", problem);
            user.setPasswordHash(encoder.encode(request.password()));
            user.setMustChangePassword(true);
            user.setFailedAttempts(0);
            user.setLockedUntil(null);
            audit.record("PASSWORD_RESET", user.getUsername(), null);
        }
        applyUser(user, request);
        checkAdministrable();
        if (!rolesBefore.equals(roleNames(user))) audit.record("USER_ROLES_CHANGED", user.getUsername(), rolesBefore + " -> " + roleNames(user));
        if (activeBefore != user.isActive()) audit.record(user.isActive() ? "USER_ACTIVATED" : "USER_DEACTIVATED", user.getUsername(), null);
        return user(user);
    }

    public UserView unlock(UUID id) {
        AppUser user = requireUser(id);
        user.setLockedUntil(null);
        user.setFailedAttempts(0);
        audit.record("USER_UNLOCKED", user.getUsername(), null);
        return user(user);
    }

    public void deleteUser(UUID id) {
        AppUser user = requireUser(id);
        users.delete(user);
        users.flush();
        checkAdministrable();
        audit.record("USER_DELETED", user.getUsername(), null);
    }

    private void applyUser(AppUser user, UserRequest request) {
        if (request == null) return;
        ValidationErrors errors = new ValidationErrors();
        errors.maxLength("displayName", request.displayName(), 200);
        errors.maxLength("email", request.email(), 200);
        List<AppRole> chosen = new ArrayList<>();
        if (request.roleIds() != null) {
            for (UUID r : request.roleIds()) {
                roles.findById(r).ifPresentOrElse(chosen::add, () -> errors.add("roleIds", "no role " + r));
            }
        }
        errors.throwIfAny();
        if (request.displayName() != null) user.setDisplayName(ValidationErrors.trimToNull(request.displayName()));
        if (request.email() != null) user.setEmail(ValidationErrors.trimToNull(request.email()));
        if (request.active() != null) user.setActive(request.active());
        if (request.roleIds() != null) {
            user.getRoles().clear();
            user.getRoles().addAll(chosen);
        }
    }

    /** Someone active must still be able to manage both users and roles. */
    private void checkAdministrable() {
        users.flush();
        boolean ok = users.findAll().stream().filter(AppUser::isActive).anyMatch(u -> {
            Set<Feature> f = EnumSet.noneOf(Feature.class);
            u.getRoles().forEach(r -> f.addAll(r.getFeatures()));
            return f.contains(Feature.USER_ADMIN) && f.contains(Feature.ROLE_ADMIN);
        });
        if (!ok) {
            throw ValidationErrors.single("roles", "this would leave nobody who can manage users and roles: keep at least one active user with both");
        }
    }

    private AppUser requireUser(UUID id) {
        return users.findById(id).orElseThrow(() -> new NotFoundException("User", id));
    }

    private AppRole requireRole(UUID id) {
        return roles.findById(id).orElseThrow(() -> new NotFoundException("Role", id));
    }

    private RoleView role(AppRole r) {
        long count = users.findAll().stream().filter(u -> u.getRoles().contains(r)).count();
        return new RoleView(r.getId(), r.getName(), r.getDescription(), r.isSystemRole(), offered(r.getFeatures()), count);
    }

    private static UserView user(AppUser u) {
        List<AppRole> rs = u.getRoles().stream().sorted(Comparator.comparing(AppRole::getPosition)).toList();
        return new UserView(u.getId(), u.getUsername(), u.getDisplayName(), u.getEmail(), u.getSource(), u.isActive(),
                u.getLockedUntil() != null && u.getLockedUntil().isAfter(Instant.now()), u.isMustChangePassword(), u.getCreatedAt(),
                u.getLastLoginAt(), rs.stream().map(AppRole::getId).toList(), rs.stream().map(AppRole::getName).toList(),
                u.getSource() == AppUser.Source.BUILTIN && u.getPasswordHash() != null);
    }

    private static String roleNames(AppUser u) {
        return u.getRoles().stream().map(AppRole::getName).sorted().toList().toString();
    }

    /** The role's features this build offers (an edition's, only where the edition is). */
    private static Set<Feature> offered(Set<Feature> f) {
        Set<Feature> out = EnumSet.noneOf(Feature.class);
        f.stream().filter(Feature::offered).forEach(out::add);
        return out;
    }

    private static Set<Feature> withNone(Set<Feature> f) {
        return f.isEmpty() ? EnumSet.noneOf(Feature.class) : f;
    }
}
