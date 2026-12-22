package dev.specbuilder.logging;

import dev.specbuilder.security.AuditService;
import dev.specbuilder.validation.ValidationErrors;
import org.springframework.boot.logging.LogLevel;
import org.springframework.boot.logging.LoggerConfiguration;
import org.springframework.boot.logging.LoggingSystem;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The application log for admins: the latest entries of the log file, filtered by level, text or request, and the level
 * of detail (INFO, or DEBUG or TRACE until the next restart).
 */
@Service
public class LogService {

    /** One log entry; {@code message} includes the stack trace, if there is one. */
    public record LogEntry(String time, String level, String user, String requestId, String logger, String message) {
    }

    /** {@code available}: there is a log file; {@code level}: SpecForge's level now (INFO, DEBUG or TRACE). */
    public record LogsView(boolean available, String file, String level, List<LogEntry> entries, boolean more) {
    }

    public record LevelRequest(String level) {
    }

    static final String SPECFORGE = "dev.specbuilder";
    private static final int TAIL_BYTES = 4 * 1024 * 1024;
    private static final List<String> LEVELS = List.of("TRACE", "DEBUG", "INFO", "WARN", "ERROR");
    private static final Pattern LINE = Pattern.compile(
            "^(\\d{4}-\\d\\d-\\d\\dT\\S+)\\s+(TRACE|DEBUG|INFO|WARN|ERROR)\\s+\\[([^|\\]]*)\\|([^\\]]*)]\\s+(\\S+)\\s*:\\s?(.*)$");

    private final Environment env;
    private final LoggingSystem logging;
    private final AuditService audit;

    public LogService(Environment env, LoggingSystem logging, AuditService audit) {
        this.env = env;
        this.logging = logging;
        this.audit = audit;
    }

    /** The file the log is written to now: the logging system's own file appender, else logging.file.name. */
    public Path file() {
        try {
            if (org.slf4j.LoggerFactory.getILoggerFactory() instanceof ch.qos.logback.classic.LoggerContext context) {
                var root = context.getLogger(org.slf4j.Logger.ROOT_LOGGER_NAME);
                for (var it = root.iteratorForAppenders(); it.hasNext(); ) {
                    if (it.next() instanceof ch.qos.logback.core.FileAppender<?> f && f.getFile() != null) {
                        return Path.of(f.getFile()).toAbsolutePath().normalize();
                    }
                }
            }
        } catch (LinkageError e) {
            // Not Logback: fall back to the setting.
        }
        String name = env.getProperty("logging.file.name");
        return name == null || name.isBlank() ? null : Path.of(name).toAbsolutePath().normalize();
    }

    /**
     * The newest entries first, at most {@code limit}: those at {@code minLevel} or above, containing {@code text}
     * (anywhere, ignoring case), of {@code requestId}. Reads the last 4 MB of the file.
     */
    public LogsView read(String minLevel, String text, String requestId, int limit) {
        Path file = file();
        String level = level();
        if (file == null || !Files.isRegularFile(file)) return new LogsView(false, file == null ? null : file.toString(), level, List.of(), false);
        int min = minLevel == null || minLevel.isBlank() ? 0 : LEVELS.indexOf(minLevel.toUpperCase(Locale.ROOT));
        String needle = text == null || text.isBlank() ? null : text.toLowerCase(Locale.ROOT);
        String request = requestId == null || requestId.isBlank() ? null : requestId.trim();
        int max = Math.max(1, Math.min(limit <= 0 ? 500 : limit, 2000));

        List<LogEntry> all = parse(tail(file));
        List<LogEntry> out = new ArrayList<>();
        for (int i = all.size() - 1; i >= 0 && out.size() <= max; i--) {
            LogEntry e = all.get(i);
            if (LEVELS.indexOf(e.level()) < min) continue;
            if (request != null && !request.equals(e.requestId())) continue;
            if (needle != null && !(e.message() + " " + e.logger() + " " + e.user()).toLowerCase(Locale.ROOT).contains(needle)) continue;
            out.add(e);
        }
        boolean more = out.size() > max;
        return new LogsView(true, file.toString(), level, more ? out.subList(0, max) : out, more);
    }

    /**
     * SpecForge's own level now: INFO (normal), DEBUG (detailed: every read and more detail) or TRACE (also every call
     * into each controller and service, with its arguments and time: see {@link CallTracing}).
     */
    public String level() {
        LoggerConfiguration c = logging.getLoggerConfiguration(SPECFORGE);
        String level = c == null || c.getEffectiveLevel() == null ? "INFO" : c.getEffectiveLevel().name();
        return level.equals("TRACE") || level.equals("DEBUG") ? level : "INFO";
    }

    /** INFO, DEBUG or TRACE for SpecForge's loggers, until the next restart. */
    public String setLevel(LevelRequest request) {
        String wanted = request == null || request.level() == null ? "" : request.level().toUpperCase(Locale.ROOT);
        if (!wanted.equals("INFO") && !wanted.equals("DEBUG") && !wanted.equals("TRACE")) {
            throw ValidationErrors.single("level", "choose INFO, DEBUG or TRACE");
        }
        String before = level();
        if (before.equals(wanted)) return before;
        logging.setLogLevel(SPECFORGE, LogLevel.valueOf(wanted));
        audit.record("LOG_LEVEL_CHANGED", SPECFORGE, before + " -> " + wanted + " (until the next restart)");
        return level();
    }

    private static String tail(Path file) {
        try (RandomAccessFile f = new RandomAccessFile(file.toFile(), "r")) {
            long length = f.length();
            long from = Math.max(0, length - TAIL_BYTES);
            byte[] bytes = new byte[(int) (length - from)];
            f.seek(from);
            f.readFully(bytes);
            String text = new String(bytes, StandardCharsets.UTF_8);
            // Start at a whole line.
            return from > 0 && text.indexOf('\n') >= 0 ? text.substring(text.indexOf('\n') + 1) : text;
        } catch (IOException e) {
            throw new IllegalStateException("can't read the log file " + file + ": " + e.getMessage(), e);
        }
    }

    /** Entries in order; lines that don't start an entry (stack traces) belong to the one before. */
    static List<LogEntry> parse(String text) {
        List<LogEntry> out = new ArrayList<>();
        String[] f = null;
        StringBuilder message = null;
        for (String line : text.split("\\R")) {
            Matcher m = LINE.matcher(line);
            if (m.matches()) {
                if (f != null) out.add(entry(f, message));
                f = new String[]{m.group(1), m.group(2), m.group(3), m.group(4), m.group(5)};
                message = new StringBuilder(m.group(6));
            } else if (f != null && !line.isEmpty()) {
                message.append('\n').append(line);
            }
        }
        if (f != null) out.add(entry(f, message));
        return out;
    }

    private static LogEntry entry(String[] f, StringBuilder message) {
        return new LogEntry(f[0], f[1], blankDash(f[2]), blankDash(f[3]), f[4], message.toString());
    }

    private static String blankDash(String s) {
        return s == null || s.isBlank() || s.equals("-") ? null : s;
    }

}
