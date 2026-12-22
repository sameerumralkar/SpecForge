package dev.specbuilder.reference;

import dev.specbuilder.domain.ReferenceKind;
import dev.specbuilder.domain.ReferenceValue;
import dev.specbuilder.repository.ReferenceValueRepository;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * The reference data admins maintain for classifying capabilities: channels, segments and entities. Codes are
 * what capabilities store; labels are for people. Renaming a code renames it on every capability; a value in use
 * can't be deleted, only retired (inactive), which keeps it where it is but stops it being picked.
 */
@Service
@Transactional
public class ReferenceDataService {

    private static final Pattern CODE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_.-]{0,39}");
    /** Applications and repositories: longer, and a repository may be "project/repo". */
    /** An error code prefix: PAY, SGQR, CRM2. */
    private static final Pattern PREFIX = Pattern.compile("[A-Z][A-Z0-9]{1,9}");
    private static final Pattern LONG_CODE = Pattern.compile("[A-Za-z0-9][A-Za-z0-9_./ -]{0,99}");

    /** One value, with how many capabilities (in every project) hold it. */
    /** {@code application}: a repository's application (its code), if it belongs to one. */
    /** {@code errorPrefix}: an application's or repository's short code in front of its APIs' error codes (PAY, SGQR). */
    public record ValueView(UUID id, ReferenceKind kind, String code, String label, int position, boolean active, long usedBy,
                            String application, String errorPrefix) {
        public ValueView(UUID id, ReferenceKind kind, String code, String label, int position, boolean active, long usedBy, String application) {
            this(id, kind, code, label, position, active, usedBy, application, null);
        }
    }

    public record ReferenceData(List<ValueView> channels, List<ValueView> segments, List<ValueView> entities,
                                List<ValueView> applications, List<ValueView> repositories) {
    }

    /** {@code active} and {@code position} may be left out: a new value is active and goes last; a changed one keeps them. */
    /** {@code application}: for a repository, the application it belongs to (left out: kept; empty: none). */
    /** {@code errorPrefix}: for an application or repository (left out: kept; empty: none). */
    public record ValueRequest(String code, String label, Boolean active, Integer position, String application, String errorPrefix) {
        public ValueRequest(String code, String label, Boolean active, Integer position) {
            this(code, label, active, position, null, null);
        }

        public ValueRequest(String code, String label, Boolean active, Integer position, String application) {
            this(code, label, active, position, application, null);
        }

    }

    private final ReferenceValueRepository values;
    /** Admins' changes to the lists go into the audit log (and so the application log). */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private dev.specbuilder.security.AuditService audit;

    public ReferenceDataService(ReferenceValueRepository values) {
        this.values = values;
    }

    private void audit(String action, ReferenceKind kind, String code, String details) {
        if (audit != null) audit.record(action, kind.name().toLowerCase(java.util.Locale.ROOT) + " " + code, details);
    }

    @Transactional(readOnly = true)
    public ReferenceData all() {
        return new ReferenceData(list(ReferenceKind.CHANNEL), list(ReferenceKind.SEGMENT), list(ReferenceKind.ENTITY),
                list(ReferenceKind.APPLICATION), list(ReferenceKind.REPOSITORY));
    }

    @Transactional(readOnly = true)
    public List<ValueView> list(ReferenceKind kind) {
        Map<String, Long> use = use(kind);
        return values.findByKindOrderByPositionAscCodeAsc(kind).stream()
                .map(v -> new ValueView(v.getId(), v.getKind(), v.getCode(), v.getLabel(), v.getPosition(), v.isActive(),
                        use.getOrDefault(v.getCode(), 0L), v.getParentCode(), v.getErrorPrefix()))
                .toList();
    }

    public ValueView create(ReferenceKind kind, ValueRequest request) {
        ReferenceValue v = new ReferenceValue();
        v.setKind(kind);
        List<ReferenceValue> all = values.findByKindOrderByPositionAscCodeAsc(kind);
        apply(v, request, all);
        if (request.position() == null) v.setPosition(all.size());
        values.save(v);
        renumber(kind, v);
        audit("REFERENCE_VALUE_ADDED", kind, v.getCode(), v.getLabel());
        return view(v);
    }

    public ValueView update(ReferenceKind kind, UUID id, ValueRequest request) {
        ReferenceValue v = require(kind, id);
        String before = v.getCode();
        apply(v, request, values.findByKindOrderByPositionAscCodeAsc(kind));
        if (!before.equals(v.getCode())) {
            switch (kind) {
                case CHANNEL -> values.renameChannel(before, v.getCode());
                case SEGMENT -> values.renameSegment(before, v.getCode());
                case ENTITY -> values.renameEntity(before, v.getCode());
                case APPLICATION -> {
                    values.renameApplication(before, v.getCode());
                    values.renameRepositoriesApplication(before, v.getCode());
                }
                case REPOSITORY -> values.renameRepository(before, v.getCode());
            }
        }
        renumber(kind, v);
        audit("REFERENCE_VALUE_CHANGED", kind, v.getCode(), (before.equals(v.getCode()) ? "" : "renamed from " + before + "; ")
                + (v.isActive() ? "active" : "retired") + (v.getParentCode() == null ? "" : "; application " + v.getParentCode())
                + (v.getErrorPrefix() == null ? "" : "; error code prefix " + v.getErrorPrefix()));
        return view(v);
    }

    public void delete(ReferenceKind kind, UUID id) {
        ReferenceValue v = require(kind, id);
        if (kind == ReferenceKind.APPLICATION) {
            List<String> repos = values.findByKindOrderByPositionAscCodeAsc(ReferenceKind.REPOSITORY).stream()
                    .filter(r -> v.getCode().equals(r.getParentCode())).map(ReferenceValue::getCode).toList();
            if (!repos.isEmpty()) {
                throw ValidationErrors.single("code", v.getCode() + " has the repositor" + (repos.size() == 1 ? "y " : "ies ")
                        + String.join(", ", repos) + ": move them to another application (or none) first");
            }
        }
        long used = use(kind).getOrDefault(v.getCode(), 0L);
        if (used > 0) {
            String what = kind.forEndpoints() ? " endpoint" + (used == 1 ? "" : "s") : " capabilit" + (used == 1 ? "y" : "ies");
            throw ValidationErrors.single("code", v.getCode() + " is used by " + used + what
                    + ": retire it (make it inactive) instead, or remove it from them first");
        }
        values.delete(v);
        audit("REFERENCE_VALUE_DELETED", kind, v.getCode(), null);
    }

    /**
     * Checks codes a capability is given: each must be a value of this kind, and active unless the capability had it
     * already (a retired value stays where it is). Returns the codes as stored (the value's own spelling).
     */
    /**
     * Checks the one code an endpoint is given (application or repository): null or blank is none; otherwise it must be
     * a value of this kind, active unless the endpoint had it already. Returns the code as stored.
     */
    @Transactional(readOnly = true)
    public String checkOne(ReferenceKind kind, String code, String had, String field, ValidationErrors errors) {
        String c = ValidationErrors.trimToNull(code);
        if (c == null) return null;
        List<String> out = check(kind, List.of(c), had == null ? Set.of() : Set.of(had), field, errors);
        return out.isEmpty() ? null : out.get(0);
    }

    @Transactional(readOnly = true)
    public List<String> check(ReferenceKind kind, Collection<String> codes, Set<String> had, String field, ValidationErrors errors) {
        if (codes == null) return List.of();
        Map<String, ReferenceValue> byCode = new HashMap<>();
        values.findByKindOrderByPositionAscCodeAsc(kind).forEach(v -> byCode.put(v.getCode().toUpperCase(Locale.ROOT), v));
        java.util.LinkedHashSet<String> out = new java.util.LinkedHashSet<>();
        for (String raw : codes) {
            String code = raw == null ? "" : raw.trim();
            ReferenceValue v = byCode.get(code.toUpperCase(Locale.ROOT));
            if (v == null) {
                errors.add(field, "'" + code + "' is not a " + kind.label().toLowerCase(Locale.ROOT) + " (ask an admin to add it)");
            } else if (!v.isActive() && !had.contains(v.getCode())) {
                errors.add(field, v.getCode() + " is retired and can't be picked any more");
            } else {
                out.add(v.getCode());
            }
        }
        return List.copyOf(out);
    }

    private void apply(ReferenceValue v, ValueRequest request, List<ReferenceValue> all) {
        ValidationErrors errors = new ValidationErrors();
        String code = request == null ? null : ValidationErrors.trimToNull(request.code());
        if (code == null) {
            errors.add("code", "is required");
        } else if (v.getKind().forEndpoints() ? !LONG_CODE.matcher(code).matches() : !CODE.matcher(code).matches()) {
            errors.add("code", v.getKind().forEndpoints()
                    ? "use letters, digits, spaces, '-', '_', '.' or '/', at most 100, e.g. payments/card-api"
                    : "use letters, digits, '-', '_' or '.', at most 40, e.g. PIB or SG");
        } else {
            all.stream().filter(o -> !o.getId().equals(v.getId()) && o.getCode().equalsIgnoreCase(code)).findFirst()
                    .ifPresent(o -> errors.add("code", "there is already a " + v.getKind().label().toLowerCase(Locale.ROOT) + " " + o.getCode()));
        }
        String label = request == null ? null : ValidationErrors.trimToNull(request.label());
        errors.maxLength("label", label, 200);
        // A repository's application: an application's code (or none). Left out on a change, it stays.
        String parent = v.getParentCode();
        if (v.getKind() == ReferenceKind.REPOSITORY && request != null && request.application() != null) {
            String wanted = ValidationErrors.trimToNull(request.application());
            if (wanted == null) parent = null;
            else {
                ReferenceValue app = values.findByKindOrderByPositionAscCodeAsc(ReferenceKind.APPLICATION).stream()
                        .filter(a -> a.getCode().equalsIgnoreCase(wanted)).findFirst().orElse(null);
                if (app == null) errors.add("application", "there is no application " + wanted);
                else if (!app.isActive() && !app.getCode().equals(v.getParentCode())) errors.add("application", app.getCode() + " is retired");
                else parent = app.getCode();
            }
        } else if (v.getKind() != ReferenceKind.REPOSITORY && request != null && request.application() != null
                && !request.application().isBlank()) {
            errors.add("application", "only a repository belongs to an application");
        }
        // The error code prefix: short upper-case letters and digits, unique among applications (or repositories).
        String prefix = v.getErrorPrefix();
        if (request != null && request.errorPrefix() != null) {
            String wanted = ValidationErrors.trimToNull(request.errorPrefix());
            if (wanted != null && !v.getKind().forEndpoints()) errors.add("errorPrefix", "only applications and repositories have an error code prefix");
            else if (wanted != null && !PREFIX.matcher(wanted.toUpperCase(Locale.ROOT)).matches()) {
                errors.add("errorPrefix", "use 2 to 10 letters or digits, starting with a letter, e.g. PAY or SGQR");
            } else if (wanted != null) {
                String up = wanted.toUpperCase(Locale.ROOT);
                all.stream().filter(o -> !o.getId().equals(v.getId()) && up.equals(o.getErrorPrefix())).findFirst()
                        .ifPresent(o -> errors.add("errorPrefix", o.getCode() + " already uses " + up));
                prefix = up;
            } else {
                prefix = null;
            }
        }
        errors.throwIfAny();
        v.setErrorPrefix(prefix);
        v.setParentCode(parent);
        v.setCode(code);
        v.setLabel(label);
        if (request.active() != null) v.setActive(request.active());
        if (request.position() != null) v.setPosition(Math.max(0, request.position()));
    }

    /** Gap-free positions 0..n-1, keeping {@code moved} at the position it asked for. */
    private void renumber(ReferenceKind kind, ReferenceValue moved) {
        List<ReferenceValue> others = new java.util.ArrayList<>(values.findByKindOrderByPositionAscCodeAsc(kind).stream()
                .filter(v -> !v.getId().equals(moved.getId())).toList());
        others.add(Math.min(moved.getPosition(), others.size()), moved);
        for (int i = 0; i < others.size(); i++) others.get(i).setPosition(i);
    }

    private ReferenceValue require(ReferenceKind kind, UUID id) {
        return values.findById(id).filter(v -> v.getKind() == kind).orElseThrow(() -> new NotFoundException(kind.label(), id));
    }

    private ValueView view(ReferenceValue v) {
        return new ValueView(v.getId(), v.getKind(), v.getCode(), v.getLabel(), v.getPosition(), v.isActive(),
                use(v.getKind()).getOrDefault(v.getCode(), 0L), v.getParentCode(), v.getErrorPrefix());
    }

    /** The application a repository belongs to (by the repository's code), or null. */
    @Transactional(readOnly = true)
    public String applicationOf(String repositoryCode) {
        if (repositoryCode == null) return null;
        return values.findByKindOrderByPositionAscCodeAsc(ReferenceKind.REPOSITORY).stream()
                .filter(r -> r.getCode().equalsIgnoreCase(repositoryCode)).findFirst().map(ReferenceValue::getParentCode).orElse(null);
    }

    private Map<String, Long> use(ReferenceKind kind) {
        List<Object[]> rows = switch (kind) {
            case CHANNEL -> values.channelUse();
            case SEGMENT -> values.segmentUse();
            case ENTITY -> values.entityUse();
            case APPLICATION -> values.applicationUse();
            case REPOSITORY -> values.repositoryUse();
        };
        Map<String, Long> out = new HashMap<>();
        rows.forEach(r -> out.put((String) r[0], ((Number) r[1]).longValue()));
        return out;
    }
}
