package dev.specbuilder.logging;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * One log line per API call: method, path, status, time and who (from {@link UserLogFilter}). Every line logged while
 * the call runs carries its request id, which also goes back in the X-Request-Id header and in error responses, so a
 * problem someone sees can be found in the log. Bodies and query strings are never logged.
 * <p>
 * Levels: ERROR for server errors, WARN for refused access (403) and slow calls (2 s or more), INFO for every change
 * (POST, PUT, PATCH, DELETE) and other refusals (4xx), DEBUG for successful reads.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
public class RequestLogFilter extends OncePerRequestFilter {

    public static final String REQUEST_ID = "requestId";
    public static final String USER = "user";
    public static final String HEADER = "X-Request-Id";
    private static final Pattern VALID_ID = Pattern.compile("[A-Za-z0-9._-]{1,40}");
    private static final long SLOW_MS = 2000;
    private static final Logger log = LoggerFactory.getLogger("dev.specbuilder.request");

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String incoming = request.getHeader(HEADER);
        String id = incoming != null && VALID_ID.matcher(incoming).matches() ? incoming : UUID.randomUUID().toString().substring(0, 8);
        MDC.put(REQUEST_ID, id);
        response.setHeader(HEADER, id);
        long start = System.nanoTime();
        Throwable failure = null;
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException e) {
            failure = e;
            throw e;
        } finally {
            long ms = (System.nanoTime() - start) / 1_000_000;
            int status = failure != null && response.getStatus() < 400 ? 500 : response.getStatus();
            write(request.getMethod(), request.getRequestURI(), status, ms, failure);
            MDC.remove(REQUEST_ID);
            MDC.remove(USER);
        }
    }

    private static void write(String method, String path, int status, long ms, Throwable failure) {
        String line = "{} {} -> {} in {} ms";
        Object[] args = {method, path, status, ms};
        boolean change = !method.equals("GET") && !method.equals("HEAD") && !method.equals("OPTIONS");
        if (status >= 500) {
            if (failure != null) log.error(line + " ({})", method, path, status, ms, failure.toString());
            else log.error(line, args);
        } else if (status == 403 || ms >= SLOW_MS) {
            log.warn(line + (ms >= SLOW_MS ? " (slow)" : ""), args);
        } else if (status >= 400) {
            // Not signed in yet is normal on the first page load.
            if (status == 401 && path.equals("/api/auth/me")) log.debug(line, args);
            else log.info(line, args);
        } else if (change) {
            log.info(line, args);
        } else {
            log.debug(line, args);
        }
    }
}
