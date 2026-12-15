package dev.specbuilder.logging;

import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Administration -> Logs: the latest log entries, the log file, and the level of detail. Needs LOG_VIEW. */
@RestController
@RequestMapping("/api/admin/logs")
public class LogController {

    private final LogService logs;

    public LogController(LogService logs) {
        this.logs = logs;
    }

    @GetMapping
    public LogService.LogsView read(@RequestParam(required = false) String level, @RequestParam(required = false) String text,
                                    @RequestParam(required = false) String requestId, @RequestParam(defaultValue = "500") int limit) {
        return logs.read(level, text, requestId, limit);
    }

    /** The current log file, as it is now. */
    @GetMapping("/file")
    public ResponseEntity<Resource> file() {
        Path file = logs.file();
        if (file == null || !Files.isRegularFile(file)) return ResponseEntity.notFound().build();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(file.getFileName().toString()).build().toString())
                .contentType(MediaType.TEXT_PLAIN)
                .body(new FileSystemResource(file));
    }

    @PutMapping("/level")
    public Map<String, String> level(@RequestBody LogService.LevelRequest request) {
        return Map.of("level", logs.setLevel(request));
    }
}
