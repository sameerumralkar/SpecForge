package dev.specbuilder.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.annotation.Order;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Puts who is calling into the log context, once Spring Security knows (it runs just after the security filters):
 * every line logged for the call then names them.
 */
@Component
@Order(-99) // Spring Security's filter chain is -100
public class UserLogFilter extends OncePerRequestFilter {

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Authentication a = SecurityContextHolder.getContext().getAuthentication();
        if (a != null && a.isAuthenticated()) {
            String who = a.getPrincipal() instanceof dev.specbuilder.security.SignedInUser u ? u.username() : a.getName();
            if (who != null && !"anonymousUser".equals(who)) MDC.put(RequestLogFilter.USER, who);
        }
        chain.doFilter(request, response);
    }
}
