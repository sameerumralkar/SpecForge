package dev.specbuilder.generator.code;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes the imports a generated Java file does not use. Templates import everything a file might need; this keeps
 * only what the rendered code refers to, so the generated code has no unused imports.
 * <p>
 * A name counts as used when it appears in the code (outside comments and string literals) or in a Javadoc
 * reference ({@code {@link X}}, {@code @see X}, {@code @throws X}). A wildcard import is kept unless it names a
 * package of the generated code and none of that package's classes is used.
 */
final class JavaImports {

    private static final Pattern IMPORT = Pattern.compile("^import\\s+(static\\s+)?([\\w.$]+?)(\\.\\*)?\\s*;\\s*$");
    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_$][\\w$]*");
    private static final Pattern DOC_REFERENCE = Pattern.compile("(?:\\{@(?:link|linkplain|value)|@see|@throws|@exception)\\s+([A-Za-z_$][\\w$]*)");

    private JavaImports() {
    }

    /**
     * The source without its unused imports.
     *
     * @param generatedPackages for each package of the generated code, the simple names of its classes
     */
    static String prune(String source, Map<String, Set<String>> generatedPackages) {
        List<String> lines = source.lines().toList();
        StringBuilder rest = new StringBuilder();
        for (String line : lines) {
            if (!IMPORT.matcher(line).matches()) rest.append(line).append('\n');
        }
        Set<String> used = usedNames(rest.toString());

        List<String> out = new ArrayList<>(lines.size());
        boolean removed = false;
        for (String line : lines) {
            Matcher m = IMPORT.matcher(line);
            if (m.matches() && !needed(m.group(1) != null, m.group(2), m.group(3) != null, used, generatedPackages)) {
                removed = true;
                continue;
            }
            out.add(line);
        }
        if (!removed) return source;
        return String.join("\n", collapseBlankLines(out)) + (source.endsWith("\n") ? "\n" : "");
    }

    private static boolean needed(boolean isStatic, String name, boolean wildcard, Set<String> used,
                                  Map<String, Set<String>> generatedPackages) {
        if (wildcard) {
            if (isStatic) return true;
            Set<String> classes = generatedPackages.get(name);
            return classes == null || classes.stream().anyMatch(used::contains);
        }
        String simple = name.substring(name.lastIndexOf('.') + 1);
        return used.contains(simple);
    }

    /** Leaves at most one blank line in a row, and none straight after the package line's blank line. */
    private static List<String> collapseBlankLines(List<String> lines) {
        List<String> out = new ArrayList<>(lines.size());
        for (String line : lines) {
            if (line.isBlank() && !out.isEmpty() && out.getLast().isBlank()) continue;
            out.add(line);
        }
        return out;
    }

    /** The identifiers the code uses, and the names Javadoc refers to; comments and literals are skipped. */
    static Set<String> usedNames(String source) {
        StringBuilder code = new StringBuilder(source.length());
        StringBuilder comments = new StringBuilder();
        int n = source.length();
        int i = 0;
        while (i < n) {
            char c = source.charAt(i);
            if (c == '/' && i + 1 < n && source.charAt(i + 1) == '/') {
                int end = source.indexOf('\n', i);
                end = end < 0 ? n : end;
                comments.append(source, i, end).append('\n');
                i = end;
            } else if (c == '/' && i + 1 < n && source.charAt(i + 1) == '*') {
                int end = source.indexOf("*/", i + 2);
                end = end < 0 ? n : end + 2;
                comments.append(source, i, end).append('\n');
                code.append(' ');
                i = end;
            } else if (source.startsWith("\"\"\"", i)) {
                int end = source.indexOf("\"\"\"", i + 3);
                while (end > 0 && source.charAt(end - 1) == '\\') end = source.indexOf("\"\"\"", end + 1);
                i = end < 0 ? n : end + 3;
                code.append("\"\"");
            } else if (c == '"' || c == '\'') {
                int j = i + 1;
                while (j < n && source.charAt(j) != c && source.charAt(j) != '\n') {
                    j += source.charAt(j) == '\\' ? 2 : 1;
                }
                i = Math.min(j + 1, n);
                code.append(c).append(c);
            } else {
                code.append(c);
                i++;
            }
        }
        Set<String> used = new HashSet<>();
        Matcher ids = IDENTIFIER.matcher(code);
        while (ids.find()) used.add(ids.group());
        Matcher refs = DOC_REFERENCE.matcher(comments);
        while (refs.find()) used.add(refs.group(1));
        return used;
    }
}
