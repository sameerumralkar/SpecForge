package dev.specbuilder.security;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Signing in and out, who is signed in, and changing one's own password. */
@RestController
@RequestMapping("/api/auth")
public class AuthController {

    public record Method(AppUser.Source source, String label) {
    }

    public record Me(boolean authEnabled, boolean approval, boolean signedIn, SignedInUser user, List<Method> methods) {
    }

    public record SignIn(String username, String password, AppUser.Source source) {
    }

    public record PasswordChange(String currentPassword, String newPassword) {
    }

    private final AuthService auth;
    private final Access access;
    private final AuthProperties properties;
    private final SecurityContextRepository contexts;
    private final AuditService audit;

    public AuthController(AuthService auth, Access access, AuthProperties properties, SecurityContextRepository contexts, AuditService audit) {
        this.auth = auth;
        this.access = access;
        this.properties = properties;
        this.contexts = contexts;
        this.audit = audit;
    }

    /** The ways to sign in, for the sign-in page. Also hands out the XSRF-TOKEN cookie the page needs to sign in. */
    @GetMapping("/methods")
    public List<Method> methods(CsrfToken csrf) {
        touch(csrf);
        List<Method> out = new ArrayList<>();
        out.add(new Method(AppUser.Source.BUILTIN, "SpecForge account"));
        if (properties.getLdap().isEnabled()) out.add(new Method(AppUser.Source.LDAP, properties.getLdap().getLabel()));
        if (properties.getBitbucket().isEnabled()) out.add(new Method(AppUser.Source.BITBUCKET, properties.getBitbucket().getLabel()));
        return out;
    }

    @GetMapping("/me")
    public Me me(CsrfToken csrf) {
        touch(csrf);
        SignedInUser u = access.current();
        return new Me(properties.isEnabled(), properties.approvalOn(), u != null, u, properties.isEnabled() ? methods(null) : List.of());
    }

    @PostMapping("/login")
    public ResponseEntity<?> login(@RequestBody SignIn body, HttpServletRequest request, HttpServletResponse response) {
        if (!properties.isEnabled()) return ResponseEntity.ok(me(null));
        SignedInUser user;
        try {
            user = auth.signIn(body.username(), body.password(), body.source());
        } catch (AuthService.SignInFailed e) {
            return ResponseEntity.status(401).body(Map.of("status", 401, "title", "Sign-in failed", "detail", e.getMessage()));
        }
        HttpSession old = request.getSession(false);
        if (old != null) old.invalidate();
        request.getSession(true);
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(SecurityConfig.authentication(user));
        SecurityContextHolder.setContext(context);
        contexts.saveContext(context, request, response);
        return ResponseEntity.ok(new Me(true, properties.approvalOn(), true, user, methods(null)));
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        String who = access.username();
        HttpSession session = request.getSession(false);
        if (session != null) session.invalidate();
        SecurityContextHolder.clearContext();
        if (who != null && properties.isEnabled()) audit.recordAs(who, "SIGN_OUT", null, null);
        return ResponseEntity.noContent().build();
    }

    @PostMapping("/password")
    public ResponseEntity<Void> changePassword(@RequestBody PasswordChange body) {
        SignedInUser u = access.current();
        auth.changeOwnPassword(u.id(), body.currentPassword(), body.newPassword());
        return ResponseEntity.noContent().build();
    }

    private static void touch(CsrfToken csrf) {
        if (csrf != null) csrf.getToken();
    }
}
