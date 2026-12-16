package dev.specbuilder.intel.analysis;

import dev.specbuilder.intel.analysis.Profiles.FieldProfile;

import java.util.Optional;

/**
 * An optional, pluggable second opinion on whether two fields mean the same (for example an AI model). SpecForge works
 * fully without one: none is built in. When one is added, it is consulted only with specforge.intel.ai.enabled=true;
 * one that sends anything outside the server ({@link #external()}) additionally needs specforge.intel.ai.allow-external=true,
 * an explicit decision to let repository definitions leave it. Its opinion is one more piece of evidence, marked as
 * inferred, never a decision.
 */
public interface SemanticAdvisor {

    String name();

    /** Whether it sends data outside this server. */
    boolean external();

    /** Its opinion, 0..1, with a reason; empty when it has none. */
    Optional<Advice> advise(FieldProfile a, FieldProfile b);

    record Advice(double score, String reason) {
    }
}
