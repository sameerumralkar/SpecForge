package dev.specbuilder.flows;

import dev.specbuilder.api.dto.CapabilityView;
import dev.specbuilder.domain.*;
import dev.specbuilder.domain.rule.PublishEventConfig;
import dev.specbuilder.generator.ProjectSnapshot.EndpointSnapshot;
import dev.specbuilder.generator.SnapshotService;
import dev.specbuilder.repository.EndpointRepository;
import dev.specbuilder.repository.FlowRepository;
import dev.specbuilder.service.CapabilityService;
import dev.specbuilder.service.ProjectService;
import dev.specbuilder.validation.NotFoundException;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.*;

/**
 * Flows: journeys across a project's APIs. Each is drawn as one sequence diagram (with the other diagrams) that links
 * the APIs: what one publishes, the broker delivers to the next. A flow can be started from a capability, with every
 * API linked at or below it.
 */
@Service
@Transactional
public class FlowService {

    public record StepView(UUID endpointId, String endpointName, EndpointKind kind, String route, String actor, String note) {
    }

    public record FlowView(UUID id, UUID projectId, String name, String description, int position, Flow.Detail detail, List<StepView> steps,
                           String diagramId) {
    }

    public record StepRequest(UUID endpointId, String actor, String note) {
    }

    /** {@code detail} left out: FULL for a new flow, kept on a change. */
    public record FlowRequest(String name, String description, Integer position, List<StepRequest> steps, Flow.Detail detail) {
        public FlowRequest(String name, String description, Integer position, List<StepRequest> steps) {
            this(name, description, position, steps, null);
        }
    }

    public record FromCapability(UUID capabilityId, String name) {
    }

    private final FlowRepository flows;
    private final EndpointRepository endpoints;
    private final ProjectService projects;
    private final CapabilityService capabilities;
    private final SnapshotService snapshots;

    public FlowService(FlowRepository flows, EndpointRepository endpoints, ProjectService projects, CapabilityService capabilities,
                       SnapshotService snapshots) {
        this.flows = flows;
        this.endpoints = endpoints;
        this.projects = projects;
        this.capabilities = capabilities;
        this.snapshots = snapshots;
    }

    @Transactional(readOnly = true)
    public List<FlowView> list(UUID projectId) {
        projects.require(projectId);
        Map<UUID, Endpoint> byId = endpointsOf(projectId);
        return flows.findByProjectIdOrderByPositionAscNameAsc(projectId).stream().map(f -> view(f, byId)).toList();
    }

    @Transactional(readOnly = true)
    public FlowView get(UUID projectId, UUID id) {
        return view(require(projectId, id), endpointsOf(projectId));
    }

    public FlowView create(UUID projectId, FlowRequest request) {
        Project project = projects.require(projectId);
        Flow flow = new Flow(project);
        flow.setPosition(flows.findByProjectIdOrderByPositionAscNameAsc(projectId).size());
        apply(flow, request);
        flows.save(flow);
        project.touch();
        return view(flow, endpointsOf(projectId));
    }

    public FlowView update(UUID projectId, UUID id, FlowRequest request) {
        Flow flow = require(projectId, id);
        apply(flow, request);
        flow.getProject().touch();
        return view(flow, endpointsOf(projectId));
    }

    public void delete(UUID projectId, UUID id) {
        Flow flow = require(projectId, id);
        flow.getProject().touch();
        flows.delete(flow);
    }

    /**
     * A flow with every API linked to a capability or below it, in the order of the capability map. A message an API
     * sends comes right after the API that publishes it. REST calls are made by "Client", messages received come
     * from "Publisher", messages sent go to "Subscribers": rename them to the real parties.
     */
    public FlowView fromCapability(UUID projectId, FromCapability request) {
        if (request == null || request.capabilityId() == null) throw ValidationErrors.single("capabilityId", "choose a capability");
        List<CapabilityView> all = capabilities.list(projectId);
        int start = -1;
        for (int i = 0; i < all.size(); i++) if (all.get(i).id().equals(request.capabilityId())) start = i;
        if (start < 0) throw new NotFoundException("Capability", request.capabilityId());
        CapabilityView root = all.get(start);
        Map<UUID, Endpoint> byId = endpointsOf(projectId);
        // Capability by capability, in map order; within one: changes, then messages received and sent, then reads.
        LinkedHashSet<UUID> ids = new LinkedHashSet<>();
        for (int i = start; i < all.size() && (i == start || all.get(i).level() > root.level()); i++) {
            all.get(i).endpointIds().stream().map(byId::get).filter(Objects::nonNull)
                    .sorted(Comparator.comparingInt(FlowService::stage)).forEach(e -> ids.add(e.getId()));
        }
        if (ids.isEmpty()) throw ValidationErrors.single("capabilityId", root.name() + " has no APIs linked at or below it");

        Map<String, EndpointSnapshot> snap = new HashMap<>();
        snapshots.load(projectId).endpoints().forEach(e -> snap.put(e.name(), e));
        List<Endpoint> ordered = new ArrayList<>(ids.stream().map(byId::get).toList());
        // Messages sent go right after the API that publishes them.
        List<Endpoint> sends = ordered.stream().filter(e -> e.getKind() == EndpointKind.ASYNC && e.getAsyncOperation() == AsyncOperation.SEND).toList();
        for (Endpoint send : sends) {
            for (Endpoint e : List.copyOf(ordered)) {
                EndpointSnapshot s = snap.get(e.getName());
                if (e == send || s == null) continue;
                boolean publishes = s.rules().stream().anyMatch(r -> r.config() instanceof PublishEventConfig p && send.getChannel().equals(p.destination()));
                if (publishes) {
                    ordered.remove(send);
                    ordered.add(ordered.indexOf(e) + 1, send);
                    break;
                }
            }
        }
        List<StepRequest> steps = ordered.stream().map(e -> new StepRequest(e.getId(), defaultActor(e), null)).toList();
        String wanted = request.name() == null || request.name().isBlank() ? root.name() : request.name().strip();
        String name = wanted;
        Set<String> taken = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        flows.findByProjectIdOrderByPositionAscNameAsc(projectId).forEach(f -> taken.add(f.getName()));
        for (int n = 2; taken.contains(name); n++) name = wanted + " " + n;
        return create(projectId, new FlowRequest(name, "Every API of " + String.join(" › ", root.path()) + ".", null, steps));
    }

    private static int stage(Endpoint e) {
        if (e.getKind() == EndpointKind.ASYNC) return e.getAsyncOperation() == AsyncOperation.RECEIVE ? 1 : 2;
        return e.getHttpMethod() == HttpMethod.GET || e.getHttpMethod() == HttpMethod.HEAD ? 3 : 0;
    }

    static String defaultActor(Endpoint e) {
        if (e.getKind() == EndpointKind.REST) return "Client";
        return e.getAsyncOperation() == AsyncOperation.RECEIVE ? "Publisher" : "Subscribers";
    }

    private void apply(Flow flow, FlowRequest request) {
        ValidationErrors errors = new ValidationErrors();
        String name = request == null ? null : ValidationErrors.trimToNull(request.name());
        if (name == null) errors.add("name", "is required");
        else {
            errors.maxLength("name", name, 100);
            flows.findByProjectIdOrderByPositionAscNameAsc(flow.getProject().getId()).stream()
                    .filter(o -> !o.getId().equals(flow.getId()) && o.getName().equalsIgnoreCase(name)).findFirst()
                    .ifPresent(o -> errors.add("name", "another flow is already called '" + o.getName() + "'"));
        }
        String description = request == null ? null : ValidationErrors.trimToNull(request.description());
        errors.maxLength("description", description, 2000);
        List<StepRequest> steps = request == null || request.steps() == null ? List.of() : request.steps();
        if (steps.isEmpty()) errors.add("steps", "add at least one API");
        Map<UUID, Endpoint> byId = endpointsOf(flow.getProject().getId());
        List<Flow.Step> out = new ArrayList<>();
        for (int i = 0; i < steps.size(); i++) {
            StepRequest s = steps.get(i);
            String at = "steps[" + i + "]";
            if (s == null || s.endpointId() == null || !byId.containsKey(s.endpointId())) {
                errors.add(at + ".endpointId", "choose an API of this project");
                continue;
            }
            String actor = ValidationErrors.trimToNull(s.actor());
            String note = ValidationErrors.trimToNull(s.note());
            errors.maxLength(at + ".actor", actor, 100);
            errors.maxLength(at + ".note", note, 500);
            out.add(new Flow.Step(s.endpointId(), actor, note));
        }
        errors.throwIfAny();
        flow.setName(name);
        flow.setDescription(description);
        if (request.position() != null) flow.setPosition(Math.max(0, request.position()));
        if (request.detail() != null) flow.setDetail(request.detail());
        flow.setSteps(out);
    }

    private Flow require(UUID projectId, UUID id) {
        return flows.findById(id).filter(f -> f.getProject().getId().equals(projectId)).orElseThrow(() -> new NotFoundException("Flow", id));
    }

    private Map<UUID, Endpoint> endpointsOf(UUID projectId) {
        Map<UUID, Endpoint> out = new HashMap<>();
        endpoints.findByProjectId(projectId).forEach(e -> out.put(e.getId(), e));
        return out;
    }

    private static FlowView view(Flow f, Map<UUID, Endpoint> byId) {
        List<StepView> steps = f.getSteps().stream().map(s -> {
            Endpoint e = byId.get(s.getEndpointId());
            String route = e == null ? null : e.getKind() == EndpointKind.REST ? e.getHttpMethod() + " " + e.getPath()
                    : e.getAsyncOperation() + " " + e.getChannel();
            return new StepView(s.getEndpointId(), e == null ? null : e.getName(), e == null ? null : e.getKind(), route, s.getActor(), s.getNote());
        }).toList();
        return new FlowView(f.getId(), f.getProject().getId(), f.getName(), f.getDescription(), f.getPosition(), f.getDetail(), steps,
                diagramId(f.getName()));
    }

    /** The id of the flow's diagram among the project's diagrams. */
    public static String diagramId(String flowName) {
        return "flow-" + flowName.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "-").replaceAll("^-|-$", "");
    }
}
