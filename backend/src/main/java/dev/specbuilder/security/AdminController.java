package dev.specbuilder.security;

import dev.specbuilder.security.AccessAdminService.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

/** Administration: users and their roles, roles and their features, and the audit log. */
@RestController
@RequestMapping("/api/admin")
public class AdminController {

    private final AccessAdminService admin;
    private final AuditService audit;

    public AdminController(AccessAdminService admin, AuditService audit) {
        this.admin = admin;
        this.audit = audit;
    }

    @GetMapping("/features")
    public List<FeatureView> features() {
        return admin.features();
    }

    @GetMapping("/roles")
    public List<RoleView> roles() {
        return admin.roles();
    }

    @PostMapping("/roles")
    public ResponseEntity<RoleView> createRole(@RequestBody RoleRequest request) {
        return ResponseEntity.status(201).body(admin.createRole(request));
    }

    @PutMapping("/roles/{id}")
    public RoleView updateRole(@PathVariable UUID id, @RequestBody RoleRequest request) {
        return admin.updateRole(id, request);
    }

    @DeleteMapping("/roles/{id}")
    public ResponseEntity<Void> deleteRole(@PathVariable UUID id) {
        admin.deleteRole(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/users")
    public List<UserView> users() {
        return admin.users();
    }

    @PostMapping("/users")
    public ResponseEntity<UserView> createUser(@RequestBody UserRequest request) {
        return ResponseEntity.status(201).body(admin.createUser(request));
    }

    @PutMapping("/users/{id}")
    public UserView updateUser(@PathVariable UUID id, @RequestBody UserRequest request) {
        return admin.updateUser(id, request);
    }

    @PostMapping("/users/{id}/unlock")
    public UserView unlock(@PathVariable UUID id) {
        return admin.unlock(id);
    }

    @DeleteMapping("/users/{id}")
    public ResponseEntity<Void> deleteUser(@PathVariable UUID id) {
        admin.deleteUser(id);
        return ResponseEntity.noContent().build();
    }

    @GetMapping("/audit")
    public List<AuditService.AuditView> audit(@RequestParam(defaultValue = "500") int limit) {
        return audit.latest(limit);
    }
}
