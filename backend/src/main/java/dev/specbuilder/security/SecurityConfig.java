package dev.specbuilder.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.List;

/**
 * Sign-in and role-based access. Every request is checked against {@link AccessRules}; refusals answer with a
 * problem document that says which permission is missing. Sessions are cookies; changes need the XSRF-TOKEN cookie
 * echoed in the X-XSRF-TOKEN header. With specforge.auth.enabled=false everything is open and done as the local user.
 */
@Configuration
@EnableConfigurationProperties(AuthProperties.class)
public class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    SecurityContextRepository securityContextRepository() {
        return new HttpSessionSecurityContextRepository();
    }

    /** Only with a web server: copying a database (storage.DatabaseCopyRunner) runs without one. */
    @Bean
    @org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication
    SecurityFilterChain filterChain(HttpSecurity http, AuthProperties properties, AuthService auth, SecurityContextRepository contexts) throws Exception {
        if (!properties.isEnabled()) {
            http.csrf(c -> c.disable())
                    .headers(h -> h.frameOptions(f -> f.sameOrigin()))
                    .authorizeHttpRequests(a -> a.anyRequest().permitAll())
                    .addFilterBefore(new LocalUserFilter(), AuthorizationFilter.class);
            return http.build();
        }
        http.csrf(c -> c.spa().ignoringRequestMatchers("/h2-console/**"))
                .securityContext(s -> s.securityContextRepository(contexts))
                .headers(h -> h.frameOptions(f -> f.sameOrigin()))
                .formLogin(f -> f.disable())
                .httpBasic(b -> b.disable())
                .logout(l -> l.disable())
                .addFilterBefore(new RefreshUserFilter(auth), AuthorizationFilter.class)
                .authorizeHttpRequests(a -> a.anyRequest().access((authentication, context) ->
                        new AuthorizationDecision(allowed(authentication.get(), context.getRequest()))))
                .exceptionHandling(e -> e
                        .authenticationEntryPoint((request, response, ex) -> problem(response, 401, "Sign in required",
                                "Sign in to use SpecForge."))
                        .accessDeniedHandler((request, response, ex) -> {
                            if (ex instanceof org.springframework.security.web.csrf.CsrfException) {
                                problem(response, 403, "Please reload", "Your session changed: reload the page and try again.");
                            } else if (signedIn(SecurityContextHolder.getContext().getAuthentication())) {
                                problem(response, 403, "Not allowed", missing(request));
                            } else {
                                problem(response, 401, "Sign in required", "Sign in to use SpecForge.");
                            }
                        }));
        return http.build();
    }

    static boolean allowed(Authentication authentication, HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        AccessRules.Need need = AccessRules.need(request.getMethod(), path);
        boolean signedIn = signedIn(authentication);
        return switch (need.kind()) {
            case OPEN -> true;
            case SIGNED_IN -> signedIn;
            case FEATURE -> signedIn && has(authentication, need.feature());
            case ANY_OF -> signedIn && (has(authentication, need.feature())
                    || AccessRules.alternative(request.getMethod(), path).map(f -> has(authentication, f)).orElse(false));
            case DENY -> false;
        };
    }

    private static boolean signedIn(Authentication a) {
        return a != null && a.isAuthenticated() && a.getPrincipal() instanceof SignedInUser;
    }

    private static boolean has(Authentication a, Feature f) {
        return a.getAuthorities().stream().anyMatch(g -> f.authority().equals(g.getAuthority()));
    }

    /** "You need the permission to edit endpoints (ask an admin for a role that has it)." */
    private static String missing(HttpServletRequest request) {
        String path = request.getRequestURI().substring(request.getContextPath().length());
        AccessRules.Need need = AccessRules.need(request.getMethod(), path);
        return need.feature() == null ? "This isn't allowed."
                : "You need the permission to " + need.feature().label().toLowerCase() + ". Ask an admin for a role that has it.";
    }

    static void problem(HttpServletResponse response, int status, String title, String detail) throws IOException {
        response.setStatus(status);
        response.setContentType("application/problem+json");
        response.getWriter().write("{\"status\":" + status + ",\"title\":\"" + title.replace("\"", "'") + "\",\"detail\":\""
                + detail.replace("\"", "'") + "\"}");
    }

    static Authentication authentication(SignedInUser user) {
        List<SimpleGrantedAuthority> authorities = user.features().stream().map(f -> new SimpleGrantedAuthority(f.authority())).toList();
        return UsernamePasswordAuthenticationToken.authenticated(user, null, authorities);
    }

    /** Re-reads the signed-in user each request: role changes apply at once, and a deactivated user is signed out. */
    static class RefreshUserFilter extends OncePerRequestFilter {
        private final AuthService auth;

        RefreshUserFilter(AuthService auth) {
            this.auth = auth;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            Authentication a = SecurityContextHolder.getContext().getAuthentication();
            if (a != null && a.getPrincipal() instanceof SignedInUser u) {
                SignedInUser fresh = auth.refresh(u.id());
                if (fresh == null) {
                    SecurityContextHolder.clearContext();
                    if (request.getSession(false) != null) request.getSession(false).invalidate();
                } else {
                    SecurityContextHolder.getContext().setAuthentication(authentication(fresh));
                }
            }
            chain.doFilter(request, response);
        }
    }

    /** Sign-in off: every request is the local user, who may do everything. */
    static class LocalUserFilter extends OncePerRequestFilter {
        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            SecurityContextHolder.getContext().setAuthentication(authentication(SignedInUser.LOCAL));
            chain.doFilter(request, response);
        }
    }
}
