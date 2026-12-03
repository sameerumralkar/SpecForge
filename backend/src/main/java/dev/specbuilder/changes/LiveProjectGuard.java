package dev.specbuilder.changes;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Every change to a project through the API passes {@link ChangeService#checkWrite} first. */
@Configuration
public class LiveProjectGuard implements WebMvcConfigurer, HandlerInterceptor {

    private static final Pattern PROJECT = Pattern.compile("^/api/projects/([0-9a-fA-F-]{36})(/.*)?$");

    private final ChangeService changes;

    public LiveProjectGuard(ChangeService changes) {
        this.changes = changes;
    }

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        registry.addInterceptor(this).addPathPatterns("/api/projects/**");
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        String method = request.getMethod();
        if ("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method)) return true;
        Matcher m = PROJECT.matcher(request.getRequestURI().substring(request.getContextPath().length()));
        if (m.matches()) {
            changes.checkWrite(UUID.fromString(m.group(1)), method, m.group(2) == null ? "" : m.group(2));
        }
        return true;
    }
}
