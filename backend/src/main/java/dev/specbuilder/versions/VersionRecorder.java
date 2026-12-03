package dev.specbuilder.versions;

import dev.specbuilder.security.Access;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Versions direct edits: after each successful change to a live project through the API, its changed items get their
 * next version. (Approved changes are versioned by the approval itself; working copies never.) On start, live projects
 * without versions get version 1 of everything.
 */
@Configuration
@Order(100)
public class VersionRecorder implements WebMvcConfigurer, HandlerInterceptor, ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(VersionRecorder.class);
    private static final Pattern PROJECT = Pattern.compile("^/api/projects/([0-9a-fA-F-]{36})(/.*)?$");

    private final VersionService versions;
    private final Access access;
    private final dev.specbuilder.repository.ProjectRepository projects;

    public VersionRecorder(VersionService versions, Access access, dev.specbuilder.repository.ProjectRepository projects) {
        this.versions = versions;
        this.access = access;
        this.projects = projects;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/projects/**");
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response, Object handler, Exception ex) {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method) || ex != null || response.getStatus() >= 400) return;
        Matcher m = PROJECT.matcher(request.getRequestURI().substring(request.getContextPath().length()));
        if (!m.matches()) return;
        String rest = m.group(2) == null ? "" : m.group(2);
        if (rest.startsWith("/generations") || rest.startsWith("/versions") || ("DELETE".equals(method) && rest.isEmpty())) return;
        try {
            versions.record(UUID.fromString(m.group(1)), access.username(), null, null);
        } catch (RuntimeException e) {
            log.warn("Could not record versions for project {}: {}", m.group(1), e.getMessage());
        }
    }

    @Override
    public void run(ApplicationArguments args) {
        projects.findAll().stream().filter(p -> !p.isDraft()).forEach(p -> versions.baseline(p.getId(), "SpecForge"));
    }
}
