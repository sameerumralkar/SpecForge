package dev.specbuilder.logging;

import dev.specbuilder.security.AuditService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.Set;

/**
 * An audit record for every change made through the API (POST, PUT, PATCH, DELETE that succeeded), not only the
 * actions that record their own (sign-ins, users, roles, approvals, repositories…): who changed what, when, through
 * which call. The record names the call and the API operation; bodies are never recorded. A request that already
 * wrote its own audit event isn't recorded twice. Sign-in calls are left out (they record their own).
 * Off with {@code specforge.audit.all-changes: false}.
 */
@Configuration(proxyBeanMethods = false)
public class ChangeAudit implements WebMvcConfigurer {

    private static final Set<String> CHANGES = Set.of("POST", "PUT", "PATCH", "DELETE");

    private final AuditService audit;
    private final boolean enabled;

    public ChangeAudit(AuditService audit, @Value("${specforge.audit.all-changes:true}") boolean enabled) {
        this.audit = audit;
        this.enabled = enabled;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        if (!enabled) return;
        registry.addInterceptor(new HandlerInterceptor() {
            @Override
            public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
                if (ex != null || response.getStatus() >= 400 || !CHANGES.contains(request.getMethod())) return;
                String path = request.getRequestURI();
                if (!path.startsWith("/api/") || path.startsWith("/api/auth/") || request.getAttribute(AuditService.RECORDED) != null) return;
                String operation = handler instanceof HandlerMethod h ? h.getBeanType().getSimpleName() + "." + h.getMethod().getName() : null;
                Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
                audit.record("API_CHANGE", request.getMethod() + " " + path,
                        "status " + response.getStatus() + (operation == null ? "" : "; " + operation) + (pattern == null ? "" : " (" + pattern + ")"));
            }
        }).addPathPatterns("/api/**");
    }
}
