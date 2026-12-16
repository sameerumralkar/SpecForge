package dev.specbuilder.intel.lineage;

import dev.specbuilder.domain.AsyncOperation;
import dev.specbuilder.domain.Endpoint;
import dev.specbuilder.domain.EndpointKind;
import dev.specbuilder.intel.lineage.Contract.Direction;
import dev.specbuilder.repository.EndpointRepository;
import dev.specbuilder.repository.PayloadRepository;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Which endpoints use a project object (payload), from what the projects store: an endpoint's request body, responses
 * and message, and the objects that hold it as a field (followed outwards, so an Address inside a Customer is used
 * wherever Customer is). Each use says its direction: a request body or a received message is data clients send; a
 * response or a sent message is data clients read.
 */
@Component
@Transactional(readOnly = true)
public class ApiUsage {

    /** {@code via}: the chain of objects and fields that leads from the endpoint's own object to this one (empty if direct). */
    public record Use(UUID endpointId, String endpointName, String route, UUID projectId, String projectName, boolean workingCopy,
                      Direction direction, String place, String via) {
    }

    private static final int MAX_DEPTH = 12;

    private final EndpointRepository endpoints;
    private final PayloadRepository payloads;

    public ApiUsage(EndpointRepository endpoints, PayloadRepository payloads) {
        this.endpoints = endpoints;
        this.payloads = payloads;
    }

    public List<Use> of(UUID payloadId) {
        List<Use> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // Breadth first: the object itself, then the objects that hold it, then theirs.
        Deque<Object[]> queue = new ArrayDeque<>();
        queue.add(new Object[]{payloadId, "", 0});
        Set<UUID> visited = new HashSet<>();
        while (!queue.isEmpty()) {
            Object[] q = queue.poll();
            UUID id = (UUID) q[0];
            String via = (String) q[1];
            int depth = (int) q[2];
            if (!visited.add(id)) continue;
            for (Endpoint e : endpoints.findUsingAsBodyOrMessage(id)) {
                boolean body = e.getRequestPayload() != null && id.equals(e.getRequestPayload().getId());
                if (body) add(out, seen, e, Direction.REQUEST, "request body", via);
                boolean message = e.getMessagePayload() != null && id.equals(e.getMessagePayload().getId());
                if (message) {
                    boolean received = e.getAsyncOperation() == AsyncOperation.RECEIVE;
                    add(out, seen, e, received ? Direction.REQUEST : Direction.RESPONSE, received ? "message received" : "message sent", via);
                }
            }
            for (Object[] r : endpoints.findResponseReferences(id)) {
                endpoints.findById((UUID) r[0]).ifPresent(e -> add(out, seen, e, Direction.RESPONSE, "response " + r[2], via));
            }
            if (depth >= MAX_DEPTH) continue;
            for (Object[] r : payloads.findFieldReferences(id)) {
                String step = r[1] + "." + r[2];
                queue.add(new Object[]{r[0], via.isEmpty() ? step : step + " → " + via, depth + 1});
            }
        }
        out.sort(Comparator.comparing(Use::projectName, String.CASE_INSENSITIVE_ORDER).thenComparing(Use::endpointName, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(u -> u.direction().name()));
        return out;
    }

    private static void add(List<Use> out, Set<String> seen, Endpoint e, Direction d, String place, String via) {
        if (!seen.add(e.getId() + "|" + d + "|" + place + "|" + via)) return;
        out.add(new Use(e.getId(), e.getName(), route(e), e.getProject().getId(), e.getProject().getName(), e.getProject().isDraft(), d, place,
                via.isEmpty() ? null : via));
    }

    static String route(Endpoint e) {
        if (e.getKind() == EndpointKind.ASYNC) {
            return (e.getAsyncOperation() == null ? "" : e.getAsyncOperation().name().toLowerCase(Locale.ROOT) + " ") + Objects.toString(e.getChannel(), "");
        }
        return (e.getHttpMethod() == null ? "" : e.getHttpMethod().name() + " ") + Objects.toString(e.getPath(), "");
    }
}
