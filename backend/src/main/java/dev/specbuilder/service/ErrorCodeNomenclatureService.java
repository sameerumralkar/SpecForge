package dev.specbuilder.service;

import dev.specbuilder.api.dto.ErrorCodeRequest;
import dev.specbuilder.api.dto.ErrorCodeView;
import dev.specbuilder.api.dto.FieldDto;
import dev.specbuilder.domain.ErrorCategory;
import dev.specbuilder.domain.ErrorCode;
import dev.specbuilder.domain.FieldConstraint;
import dev.specbuilder.domain.PayloadField;
import dev.specbuilder.domain.ReferenceKind;
import dev.specbuilder.generator.ErrorCodeMapping;
import dev.specbuilder.generator.ProjectSnapshot;
import dev.specbuilder.generator.SnapshotService;
import dev.specbuilder.repository.ErrorCodeRepository;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Error code nomenclature: Application code + Repository + Error code. Proposes a field's basic validation codes, and
 * lists the error code mapping: each API with the codes it answers with (as full codes), and where each comes from.
 */
@Service
@Transactional
public class ErrorCodeNomenclatureService {

    /** A code made of letters and a number: SGQR-1001, E1001, PAY_0042. */
    private static final Pattern NUMBERED = Pattern.compile("([A-Z][A-Z0-9]*?[-_.]?)(\\d{2,})");

    /** What was proposed: a code per rule of the field (existing ones kept), and which of them are new. */
    public record Proposal(Map<FieldConstraint, ErrorCodeView> codes, List<String> created, List<String> reused) {
    }

    /** One line of the mapping table. */
    public record MappingRow(UUID endpointId, String endpoint, String method, String path, String application, String repository,
                             String fullCode, UUID codeId, String code, String message, int status, String category, String source,
                             String object, String field, FieldConstraint constraint, String rule, Integer check, String detail) {
    }

    /** The table, and the APIs whose codes have no (or only part of a) prefix, with why. */
    public record Mapping(List<MappingRow> rows, List<String> problems) {
    }

    private final ErrorCodeService errorCodes;
    private final ErrorCodeRepository codes;
    private final SnapshotService snapshots;

    public ErrorCodeNomenclatureService(ErrorCodeService errorCodes, ErrorCodeRepository codes, SnapshotService snapshots) {
        this.errorCodes = errorCodes;
        this.codes = codes;
        this.snapshots = snapshots;
    }

    /**
     * A code for each basic rule the field has that has none yet ({@code field.constraintErrorCodeIds}): a code the
     * project already has with the same message is reused; otherwise a new one is made, numbered after the project's
     * validation codes (SGQR-1007 after SGQR-1006; E1001 in a project with none). Nothing is linked here: the codes
     * are put on the field when it is saved.
     */
    public Proposal propose(UUID projectId, FieldDto field) {
        if (field == null || field.name() == null || field.name().isBlank()) throw ValidationErrors.single("name", "is required");
        ValidationErrors errors = new ValidationErrors();
        PayloadField f = PayloadService.field(field, "", Map.of(), errors);
        errors.throwIfAny();
        Map<FieldConstraint, UUID> existing = field.constraintErrorCodeIds() == null ? Map.of() : field.constraintErrorCodeIds();
        List<ErrorCode> all = new ArrayList<>(codes.findByProjectId(projectId));
        Map<UUID, ErrorCode> byId = new HashMap<>();
        all.forEach(c -> byId.put(c.getId(), c));
        Map<FieldConstraint, ErrorCodeView> out = new EnumMap<>(FieldConstraint.class);
        List<String> created = new ArrayList<>(), reused = new ArrayList<>();
        for (FieldConstraint c : FieldConstraint.of(f)) {
            ErrorCode have = existing.get(c) == null ? null : byId.get(existing.get(c));
            if (have != null) {
                out.put(c, errorCodes.get(projectId, have.getId()));
                continue;
            }
            String message = c.message(f);
            Optional<ErrorCode> same = all.stream().filter(x -> x.getMessage().equalsIgnoreCase(message)).findFirst();
            if (same.isPresent()) {
                out.put(c, errorCodes.get(projectId, same.get().getId()));
                reused.add(same.get().getCode());
                continue;
            }
            String next = next(all);
            ErrorCodeView v = errorCodes.create(projectId, new ErrorCodeRequest(next, message, null, ErrorCategory.VALIDATION,
                    "Basic validation of " + f.getName() + ": " + c.name().toLowerCase(Locale.ROOT).replace('_', ' ')), true);
            all.add(codes.findById(v.id()).orElseThrow());
            out.put(c, v);
            created.add(next);
        }
        return new Proposal(out, created, reused);
    }

    /** The next code after the project's numbered validation codes (or all its numbered codes), else E1001. */
    static String next(List<ErrorCode> all) {
        Map<String, Integer> highest = new HashMap<>();
        Map<String, Integer> widths = new HashMap<>();
        Map<String, Integer> uses = new HashMap<>();
        for (boolean validationOnly : new boolean[]{true, false}) {
            for (ErrorCode c : all) {
                if (validationOnly && c.getCategory() != ErrorCategory.VALIDATION) continue;
                Matcher m = NUMBERED.matcher(c.getCode());
                if (!m.matches()) continue;
                highest.merge(m.group(1), Integer.parseInt(m.group(2)), Math::max);
                widths.merge(m.group(1), m.group(2).length(), Math::max);
                uses.merge(m.group(1), 1, Integer::sum);
            }
            if (!uses.isEmpty()) break;
        }
        Set<String> taken = new HashSet<>();
        all.forEach(c -> taken.add(c.getCode()));
        String prefix = uses.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("E");
        int n = highest.getOrDefault(prefix, 1000) + 1;
        int width = widths.getOrDefault(prefix, 4);
        String code;
        do {
            code = prefix + String.format("%0" + width + "d", n++);
        } while (taken.contains(code));
        return code;
    }

    /** The error code mapping of a project: every API with each code it answers with, from what is stored. */
    @Transactional(readOnly = true)
    public Mapping mapping(UUID projectId) {
        ProjectSnapshot project = snapshots.load(projectId);
        Map<String, String> apps = snapshots.prefixes(ReferenceKind.APPLICATION);
        Map<String, String> repos = snapshots.prefixes(ReferenceKind.REPOSITORY);
        List<MappingRow> rows = new ArrayList<>();
        Set<String> problems = new LinkedHashSet<>();
        for (ProjectSnapshot.EndpointSnapshot e : project.endpoints()) {
            List<ErrorCodeMapping.Row> found = ErrorCodeMapping.rows(e, project);
            for (ErrorCodeMapping.Row r : found) {
                rows.add(new MappingRow(e.id(), e.name(), e.isRest() ? String.valueOf(e.httpMethod()) : String.valueOf(e.operation()),
                        e.isRest() ? e.path() : e.channel(), e.application(), e.repository(), r.fullCode(), r.code().id(), r.code().code(),
                        r.code().message(), r.code().status(), r.code().category().name(), r.source().name(), r.object(), r.field(),
                        r.constraint(), r.rule(), r.check(), r.detail()));
            }
            if (found.isEmpty()) continue;
            if (e.application() == null) problems.add(e.name() + " has no application: its codes have no application code in front");
            else if (apps.get(e.application()) == null) problems.add("The application " + e.application() + " has no error code prefix "
                    + "(Administration → Applications and repositories): " + e.name() + "'s codes have none in front");
            if (e.repository() == null) problems.add(e.name() + " has no repository: its codes have no repository code in front");
            else if (repos.get(e.repository()) == null) problems.add("The repository " + e.repository() + " has no error code prefix "
                    + "(Administration → Applications and repositories): " + e.name() + "'s codes have none in front");
        }
        return new Mapping(rows, List.copyOf(problems));
    }
}
