package dev.specbuilder.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/** Who is making the current request, and what they may do. */
@Component
public class Access {

    private final AuthProperties properties;

    public Access(AuthProperties properties) {
        this.properties = properties;
    }

    /** The signed-in user; the local user when sign-in is off; null when nobody is signed in. */
    public SignedInUser current() {
        if (!properties.isEnabled()) return SignedInUser.LOCAL;
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        return a != null && a.getPrincipal() instanceof SignedInUser u ? u : null;
    }

    public String username() {
        SignedInUser u = current();
        return u == null ? null : u.username();
    }

    public boolean can(Feature feature) {
        SignedInUser u = current();
        return u != null && u.can(feature);
    }

    public void require(Feature feature) {
        if (!can(feature)) throw new AccessDeniedException("You don't have permission to: " + feature.label().toLowerCase());
    }

    /** Whether the current user's changes to live projects go through approval. */
    public boolean needsApproval() {
        return properties.approvalOn() && !can(Feature.DIRECT_EDIT);
    }

    public AuthProperties properties() {
        return properties;
    }
}
