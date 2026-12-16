package dev.specbuilder.intel.scan;

import org.springframework.stereotype.Component;

import java.util.*;

/**
 * The scanners this SpecForge has, and what it can and cannot extract. A technology is "extracted" only when a scanner
 * for it is implemented (and tested); every other technology is "detected only": its files are counted and reported as
 * unsupported, never passed off as read.
 */
@Component
public class ScannerRegistry {

    /** One technology: whether its definitions are extracted, by which scanner, and what that scanner reads. */
    public record Capability(Technology technology, String label, boolean extracted, String scanner, List<String> extracts) {
    }

    private final List<RepositoryScanner<?>> scanners;

    public ScannerRegistry(List<RepositoryScanner<?>> scanners) {
        this.scanners = List.copyOf(scanners);
    }

    public List<RepositoryScanner<?>> scanners() {
        return scanners;
    }

    /** The scanners that read this file (usually one; none for unsupported technologies). */
    public List<RepositoryScanner<?>> forFile(SourceFile file) {
        return scanners.stream().filter(s -> s.supports(file)).toList();
    }

    public boolean extracted(Technology t) {
        return scanners.stream().anyMatch(s -> s.technologies().contains(t));
    }

    public List<Capability> capabilities() {
        List<Capability> out = new ArrayList<>();
        for (Technology t : Technology.values()) {
            RepositoryScanner<?> s = scanners.stream().filter(x -> x.technologies().contains(t)).findFirst().orElse(null);
            out.add(new Capability(t, t.label(), s != null, s == null ? null : s.id(), s == null ? List.of() : s.extracts()));
        }
        return out;
    }
}
