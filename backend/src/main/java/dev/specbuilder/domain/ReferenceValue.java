package dev.specbuilder.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.util.UUID;

/**
 * One value an admin maintains for classifying capabilities: a channel (PIB), a segment (M, "Business Banking Non
 * Bor") or an entity (SG). Capabilities hold values by code. A value in use can be retired (made inactive): it then
 * stays on the capabilities that have it but can't be picked any more.
 */
@Entity
@Table(name = "reference_value")
public class ReferenceValue {

    @Id
    private UUID id = UUID.randomUUID();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private ReferenceKind kind;

    @Column(nullable = false, length = 100)
    private String code;

    /** A repository's application (its code); null for other kinds, and for a repository of no application. */
    @Column(name = "parent_code", length = 100)
    private String parentCode;

    public String getParentCode() { return parentCode; }
    public void setParentCode(String parentCode) { this.parentCode = parentCode; }

    @Column(length = 200)
    private String label;

    /** An application's or repository's short code, put in front of the error codes of its APIs: PAY, SGQR. */
    @Column(name = "error_prefix", length = 10)
    private String errorPrefix;

    public String getErrorPrefix() { return errorPrefix; }
    public void setErrorPrefix(String errorPrefix) { this.errorPrefix = errorPrefix; }

    @Column(nullable = false)
    private int position;

    @Column(nullable = false)
    private boolean active = true;

    public UUID getId() { return id; }
    public ReferenceKind getKind() { return kind; }
    public void setKind(ReferenceKind kind) { this.kind = kind; }
    public String getCode() { return code; }
    public void setCode(String code) { this.code = code; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public int getPosition() { return position; }
    public void setPosition(int position) { this.position = position; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
}
