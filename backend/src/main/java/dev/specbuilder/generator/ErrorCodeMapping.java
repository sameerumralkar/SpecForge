package dev.specbuilder.generator;

import dev.specbuilder.domain.FieldConstraint;
import dev.specbuilder.domain.rule.ValidateConfig;
import dev.specbuilder.generator.ProjectSnapshot.EndpointSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.ErrorCodeSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.FieldSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.PayloadSnapshot;
import dev.specbuilder.generator.ProjectSnapshot.RuleSnapshot;

import java.util.*;

/**
 * Which error codes each API can answer with, and why: the error code mapping. An API answers with the codes of its
 * processing rules and their Validate checks, then those of the fields of its request (or message) and the objects
 * inside it: each field's basic validation rules (required, lengths, pattern…) and the codes linked to the field.
 * <p>
 * Codes are named Application code + Repository + Error code: the full code ({@code PAY-SGQR-E1001}) is the base code
 * with the API's application and repository error code prefixes in front ({@link EndpointSnapshot#fullCode}). A field's
 * code is set once on the field and applies wherever the field is used, so the same base code has a full code per API.
 * Everything here comes from what is stored: nothing is guessed from names.
 */
public final class ErrorCodeMapping {

    private ErrorCodeMapping() {
    }

    /** Why an API can answer with a code. */
    public enum Source { RULE, CHECK, FIELD_CONSTRAINT, FIELD }

    /**
     * One mapping: an API, a code, and where the code comes from. {@code object} and {@code field} for field codes;
     * {@code constraint} for a field's basic rule; {@code rule} (and {@code check}, its number) for processing rules.
     */
    public record Row(UUID endpointId, String endpoint, String application, String repository, String fullCode, ErrorCodeSnapshot code,
                      Source source, String object, String field, FieldConstraint constraint, String rule, Integer check, String detail) {
    }

    /** Every mapping of the project, API by API in the order the API answers with them. */
    public static List<Row> rows(ProjectSnapshot project) {
        List<Row> out = new ArrayList<>();
        for (EndpointSnapshot e : project.endpoints()) out.addAll(rows(e, project));
        return out;
    }

    public static List<Row> rows(EndpointSnapshot e, ProjectSnapshot project) {
        List<Row> out = new ArrayList<>();
        for (RuleSnapshot r : e.rules()) {
            if (r.errorCodes() != null) {
                for (String c : r.errorCodes()) project.errorCode(c).ifPresent(code -> out.add(row(e, code, Source.RULE, null, null, null, r.name(), null,
                        r.name())));
            }
            if (r.config() instanceof ValidateConfig v) {
                for (int i = 0; i < v.checks().size(); i++) {
                    ValidateConfig.Check c = v.checks().get(i);
                    int n = i + 1;
                    project.errorCode(c.errorCodeId()).ifPresent(code -> out.add(row(e, code, Source.CHECK, null, c.field(), null, r.name(), n,
                            r.name() + " › check " + n + ": " + c.field() + " " + c.kind().name().toLowerCase(Locale.ROOT).replace('_', ' '))));
                }
            }
        }
        String body = e.isRest() ? e.requestPayload() : e.messagePayload();
        if (body != null) {
            Map<String, PayloadSnapshot> byName = project.payloadsByName();
            for (String name : project.reachableFrom(List.of(body))) {
                PayloadSnapshot p = byName.get(name);
                if (p == null) continue;
                for (FieldSnapshot f : p.fields()) {
                    if (f.constraintErrorCodes() != null) {
                        new TreeMap<>(f.constraintErrorCodes()).forEach((c, codeName) -> project.errorCode(codeName).ifPresent(code ->
                                out.add(row(e, code, Source.FIELD_CONSTRAINT, p.name(), f.name(), c, null, null,
                                        p.name() + "." + f.name() + ": " + c.name().toLowerCase(Locale.ROOT).replace('_', ' ')))));
                    }
                    if (f.errorCodes() != null) {
                        for (String c : f.errorCodes()) project.errorCode(c).ifPresent(code -> out.add(row(e, code, Source.FIELD, p.name(), f.name(),
                                null, null, null, p.name() + "." + f.name())));
                    }
                }
            }
        }
        return out;
    }

    /** The codes an API answers with, each once, in the order above. */
    public static List<ErrorCodeSnapshot> codes(EndpointSnapshot e, ProjectSnapshot project) {
        Map<String, ErrorCodeSnapshot> out = new LinkedHashMap<>();
        for (Row r : rows(e, project)) out.putIfAbsent(r.code().code(), r.code());
        return List.copyOf(out.values());
    }

    private static Row row(EndpointSnapshot e, ErrorCodeSnapshot code, Source source, String object, String field, FieldConstraint constraint,
                           String rule, Integer check, String detail) {
        return new Row(e.id(), e.name(), e.application(), e.repository(), e.fullCode(code.code()), code, source, object, field, constraint, rule,
                check, detail);
    }
}
