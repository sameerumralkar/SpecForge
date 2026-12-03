package dev.specbuilder.security;

import java.io.Serializable;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * The person behind a request, with the features of their roles. Refreshed from the database on every request, so
 * a change to someone's roles (or deactivating them) takes effect at once.
 */
public record SignedInUser(UUID id, String username, String displayName, String email, AppUser.Source source,
                           List<String> roles, Set<Feature> features, boolean mustChangePassword) implements Serializable {

    /** Sign-in turned off: one local person who may do everything. */
    public static final SignedInUser LOCAL = new SignedInUser(new UUID(0, 0), "local", "Local user", null, AppUser.Source.BUILTIN,
            List.of("Admin"), EnumSet.allOf(Feature.class), false);

    public boolean can(Feature feature) {
        return features.contains(feature);
    }
}
