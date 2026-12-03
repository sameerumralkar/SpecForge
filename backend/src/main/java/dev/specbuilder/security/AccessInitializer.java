package dev.specbuilder.security;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

/**
 * On first start: the four roles (Viewer, SA Maker, SA Checker, Admin) with their usual features, and, when sign-in
 * is on and nobody can sign in yet, an "admin" account. Its password is specforge.auth.initial-admin-password, or a
 * random one written to the log and to initial-admin-password.txt in the data folder; it must be changed at first sign-in.
 */
@Component
@Order(0)
public class AccessInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AccessInitializer.class);

    private final AppRoleRepository roles;
    private final AppUserRepository users;
    private final PasswordEncoder encoder;
    private final AuthProperties properties;
    private final String dataDir;
    @org.springframework.beans.factory.annotation.Autowired
    private AuditEventRepository audit;

    public AccessInitializer(AppRoleRepository roles, AppUserRepository users, PasswordEncoder encoder, AuthProperties properties,
                             @Value("${specforge.data-dir:./data}") String dataDir) {
        this.roles = roles;
        this.users = users;
        this.encoder = encoder;
        this.properties = properties;
        this.dataDir = dataDir;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        if (roles.count() == 0) {
            role("Viewer", "Sees projects, reports and generated output; changes nothing.", Feature.VIEWER, 0);
            role("SA Maker", "Solution architect who designs: makes changes in a working copy and submits them for approval.", Feature.MAKER, 1);
            role("SA Checker", "Solution architect who reviews: approves or rejects changes made by others.", Feature.CHECKER, 2);
            role("Admin", "Manages users, roles, reference data and the audit log; can also make and check changes.", Feature.ADMIN, 3);
            log.info("Made the roles Viewer, SA Maker, SA Checker and Admin");
        }
        // An edition's own features, the first time this database runs with the edition: SA Maker and Admin get them.
        for (Feature f : Feature.editionFeatures()) {
            if (audit.existsByActionAndTarget("FEATURE_ADDED", f.name())) continue;
            for (String name : List.of("SA Maker", "Admin")) {
                roles.findByNameIgnoreCase(name).ifPresent(r -> {
                    Set<Feature> features = EnumSet.noneOf(Feature.class);
                    features.addAll(r.getFeatures());
                    features.add(f);
                    r.setFeatures(features);
                });
            }
            audit.save(new AuditEvent("SpecForge", "FEATURE_ADDED", f.name(), "given to SA Maker and Admin"));
            log.info("Added the feature {} to SA Maker and Admin", f.label());
        }
        if (properties.isEnabled() && users.count() == 0) {
            boolean given = !properties.getInitialAdminPassword().isBlank();
            String password = given ? properties.getInitialAdminPassword() : randomPassword();
            AppUser admin = new AppUser();
            admin.setUsername("admin");
            admin.setDisplayName("Administrator");
            admin.setSource(AppUser.Source.BUILTIN);
            admin.setPasswordHash(encoder.encode(password));
            admin.setMustChangePassword(true);
            roles.findByNameIgnoreCase("Admin").ifPresent(r -> admin.getRoles().add(r));
            users.save(admin);
            if (!given) {
                try {
                    Path file = Path.of(dataDir, "initial-admin-password.txt");
                    Files.createDirectories(file.getParent());
                    Files.writeString(file, "SpecForge's first sign-in: username admin, password " + password
                            + "\nYou'll be asked to change it. Delete this file afterwards.\n");
                } catch (Exception e) {
                    log.warn("Could not write the first admin password to a file: {}", e.getMessage());
                }
            }
            log.info("""

                    ==========================================================
                      SpecForge sign-in: username admin, password {}
                      (change it at first sign-in; it is also in
                      {}/initial-admin-password.txt)
                    ==========================================================""", given ? "(as configured)" : password, dataDir);
        }
    }

    private void role(String name, String description, Set<Feature> features, int position) {
        AppRole r = new AppRole();
        r.setName(name);
        r.setDescription(description);
        r.setSystemRole(true);
        r.setPosition(position);
        r.setFeatures(features);
        roles.save(r);
    }

    private static String randomPassword() {
        String letters = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKLMNPQRSTUVWXYZ";
        String digits = "23456789";
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 14; i++) {
            String from = i % 4 == 3 ? digits : letters;
            sb.append(from.charAt(random.nextInt(from.length())));
        }
        return sb.toString();
    }
}
