package dev.specbuilder.security;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** The audit log: sign-ins, approvals and administration. Written in its own transaction, so a failed action is still logged. */
@Service
public class AuditService {

    public record AuditView(UUID id, Instant at, String username, String action, String target, String details) {
    }

    private final AuditEventRepository events;
    private final Access access;

    public AuditService(AuditEventRepository events, Access access) {
        this.events = events;
        this.access = access;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String action, String target, String details) {
        events.save(new AuditEvent(access.username(), action, target, details));
    }

    /** For actions before anyone is signed in (a sign-in attempt). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordAs(String username, String action, String target, String details) {
        events.save(new AuditEvent(username, action, target, details));
    }

    @Transactional(readOnly = true)
    public List<AuditView> latest(int limit) {
        return events.findAllByOrderByAtDesc(PageRequest.of(0, Math.max(1, Math.min(limit, 2000)))).stream()
                .map(e -> new AuditView(e.getId(), e.getAt(), e.getUsername(), e.getAction(), e.getTarget(), e.getDetails()))
                .toList();
    }
}
