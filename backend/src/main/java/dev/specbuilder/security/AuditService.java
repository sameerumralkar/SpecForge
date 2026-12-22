package dev.specbuilder.security;

import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The audit log: sign-ins, approvals and administration. Written in its own transaction, so a failed action is still
 * logged; and to the application log (logger dev.specbuilder.audit), next to the requests it came from.
 */
@Service
public class AuditService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger("dev.specbuilder.audit");

    public record AuditView(UUID id, Instant at, String username, String action, String target, String details) {
    }

    private final AuditEventRepository events;
    private final Access access;

    public AuditService(AuditEventRepository events, Access access) {
        this.events = events;
        this.access = access;
    }

    /** Set on a request that recorded its own audit event, so the generic change record isn't added as well. */
    public static final String RECORDED = "specforge.audit.recorded";

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String action, String target, String details) {
        String who = access.username();
        events.save(new AuditEvent(who, action, target, details));
        write(who, action, target, details);
        markRecorded();
    }

    private static void markRecorded() {
        var attributes = org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attributes != null) attributes.setAttribute(RECORDED, Boolean.TRUE, org.springframework.web.context.request.RequestAttributes.SCOPE_REQUEST);
    }

    /** For actions before anyone is signed in (a sign-in attempt). */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordAs(String username, String action, String target, String details) {
        events.save(new AuditEvent(username, action, target, details));
        write(username, action, target, details);
    }

    /** Failed and refused sign-ins, lockouts and deactivations at WARN; everything else at INFO. */
    private static void write(String who, String action, String target, String details) {
        String line = "Audit {} by {}{}{}";
        Object[] args = {action, who == null ? "(nobody)" : who, target == null ? "" : " on " + target, details == null ? "" : ": " + details};
        if (action.contains("FAILED") || action.contains("REFUSED") || action.contains("LOCKED") || action.equals("USER_DEACTIVATED")) {
            log.warn(line, args);
        } else {
            log.info(line, args);
        }
    }

    @Transactional(readOnly = true)
    public List<AuditView> latest(int limit) {
        return events.findAllByOrderByAtDesc(PageRequest.of(0, Math.max(1, Math.min(limit, 2000)))).stream()
                .map(e -> new AuditView(e.getId(), e.getAt(), e.getUsername(), e.getAction(), e.getTarget(), e.getDetails()))
                .toList();
    }
}
