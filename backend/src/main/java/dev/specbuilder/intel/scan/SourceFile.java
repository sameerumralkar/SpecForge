package dev.specbuilder.intel.scan;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

/**
 * One file of a repository, as read for scanning: its path relative to the repository root (with /), its content
 * (text only; binary files are never given to scanners) and the technologies detected for it.
 */
public record SourceFile(String path, String content, java.util.Set<Technology> technologies) {

    public String fileName() {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }

    public String extension() {
        String name = fileName();
        int dot = name.lastIndexOf('.');
        return dot < 0 ? "" : name.substring(dot + 1).toLowerCase(java.util.Locale.ROOT);
    }

    public byte[] bytes() {
        return content.getBytes(StandardCharsets.UTF_8);
    }

    /** 1-based line of the first occurrence of {@code text}, or null. */
    public Integer lineOf(String text) {
        int i = content.indexOf(text);
        if (i < 0) return null;
        int line = 1;
        for (int k = 0; k < i; k++) if (content.charAt(k) == '\n') line++;
        return line;
    }

    public static String relative(Path root, Path file) {
        return root.relativize(file).toString().replace('\\', '/');
    }
}
