package dev.specbuilder.database;

import dev.specbuilder.database.DatabaseService.*;
import dev.specbuilder.database.DbModel.TableDef;
import dev.specbuilder.database.DbModel.ViewDef;
import dev.specbuilder.domain.DbDialect;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** A project's database design: tables, views, the database it is for, and its DDL. */
@RestController
@RequestMapping("/api/projects/{projectId}/database")
public class DatabaseController {

    private final DatabaseService database;

    public DatabaseController(DatabaseService database) {
        this.database = database;
    }

    @GetMapping
    public DatabaseView view(@PathVariable UUID projectId) {
        return database.view(projectId);
    }

    @PutMapping("/dialect")
    public DatabaseView dialect(@PathVariable UUID projectId, @RequestBody DialectRequest request) {
        return database.setDialect(projectId, request);
    }

    /** The objects the project's Persist rules save: what "Create from objects" offers first. */
    @GetMapping("/persisted-objects")
    public List<String> persisted(@PathVariable UUID projectId) {
        return database.persisted(projectId);
    }

    @PostMapping("/from-objects")
    public ResponseEntity<FromObjectsResult> fromObjects(@PathVariable UUID projectId, @RequestBody(required = false) FromObjects request) {
        return ResponseEntity.status(201).body(database.fromObjects(projectId, request));
    }

    @PostMapping("/tables")
    public ResponseEntity<TableView> createTable(@PathVariable UUID projectId, @RequestBody TableDef request) {
        return ResponseEntity.status(201).body(database.createTable(projectId, request));
    }

    @PutMapping("/tables/{id}")
    public TableView updateTable(@PathVariable UUID projectId, @PathVariable UUID id, @RequestBody TableDef request) {
        return database.updateTable(projectId, id, request);
    }

    @DeleteMapping("/tables/{id}")
    public ResponseEntity<Void> deleteTable(@PathVariable UUID projectId, @PathVariable UUID id) {
        database.deleteTable(projectId, id);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/views")
    public ResponseEntity<ViewView> createView(@PathVariable UUID projectId, @RequestBody ViewDef request) {
        return ResponseEntity.status(201).body(database.createView(projectId, request));
    }

    @PutMapping("/views/{id}")
    public ViewView updateView(@PathVariable UUID projectId, @PathVariable UUID id, @RequestBody ViewDef request) {
        return database.updateView(projectId, id, request);
    }

    @DeleteMapping("/views/{id}")
    public ResponseEntity<Void> deleteView(@PathVariable UUID projectId, @PathVariable UUID id) {
        database.deleteView(projectId, id);
        return ResponseEntity.noContent().build();
    }

    /** The DDL for a database (default: the project's), as text; {@code download=true} saves it as a .sql file. */
    @GetMapping(value = "/ddl", produces = "text/plain")
    public ResponseEntity<String> ddl(@PathVariable UUID projectId, @RequestParam(required = false) DbDialect dialect,
                                      @RequestParam(defaultValue = "false") boolean download) {
        String sql = database.ddl(projectId, dialect);
        ResponseEntity.BodyBuilder ok = ResponseEntity.ok().contentType(new MediaType("text", "plain", java.nio.charset.StandardCharsets.UTF_8));
        if (download) {
            String name = "schema-" + (dialect == null ? "database" : dialect.name().toLowerCase()) + ".sql";
            ok.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment().filename(name).build().toString());
        }
        return ok.body(sql);
    }
}
