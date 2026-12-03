package dev.specbuilder.security;

import jakarta.persistence.*;

import java.time.Instant;
import java.util.UUID;

/** One line of the audit log: who did what, to what, when. */
@Entity
@Table(name = "audit_event")
public class AuditEvent {

    @Id
    private UUID id = UUID.randomUUID();

    @Column(nullable = false)
    private Instant at = Instant.now();

    @Column(length = 100)
    private String username;

    @Column(nullable = false, length = 60)
    private String action;

    @Column(length = 300)
    private String target;

    @Column(length = 4000)
    private String details;

    protected AuditEvent() {
    }

    public AuditEvent(String username, String action, String target, String details) {
        this.username = username;
        this.action = action;
        this.target = target == null || target.length() <= 300 ? target : target.substring(0, 300);
        this.details = details == null || details.length() <= 4000 ? details : details.substring(0, 4000);
    }

    public UUID getId() { return id; }
    public Instant getAt() { return at; }
    public String getUsername() { return username; }
    public String getAction() { return action; }
    public String getTarget() { return target; }
    public String getDetails() { return details; }
}
