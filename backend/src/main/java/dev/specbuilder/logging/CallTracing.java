package dev.specbuilder.logging;

import org.aopalliance.intercept.MethodInterceptor;
import org.aopalliance.intercept.MethodInvocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.aop.Advisor;
import org.springframework.aop.ClassFilter;
import org.springframework.aop.support.ComposablePointcut;
import org.springframework.aop.support.DefaultPointcutAdvisor;
import org.springframework.aop.support.annotation.AnnotationMatchingPointcut;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Role;
import org.springframework.stereotype.Service;
import org.springframework.web.bind.annotation.RestController;

import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.time.temporal.Temporal;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Traces every call into SpecForge's controllers and services, for troubleshooting: what was called, with which
 * arguments, how long it took, and how it failed. Every line carries the request id and user, like the rest of the log,
 * so one request can be followed from the API call through each service it used.
 * <p>
 * Logged to {@code dev.specbuilder.trace}:
 * <ul>
 *   <li>TRACE: each call in ("→ ProjectService.update(id=3f2a…, …)") and out ("← ProjectService.update 12 ms"), indented
 *   by depth. Off unless Administration → Logs is set to "Trace every call".</li>
 *   <li>DEBUG: a call that failed, with the exception, where it failed (so a validation error shows which service
 *   refused it).</li>
 *   <li>INFO: a call that took {@code specforge.trace.slow-ms} (1 s) or more, always: where the time goes.</li>
 * </ul>
 * Only safe summaries of arguments are written: ids, numbers, true/false, choices, and short names; any other text as
 * its length, objects by their type, lists by their size. Arguments whose name suggests a secret (password, token,
 * secret, credential) are never shown. Request bodies, file contents, source code and schemas are never logged.
 * <p>
 * Applies to the classes annotated {@code @RestController} or {@code @Service} in SpecForge's own packages, through an
 * infrastructure advisor (no AspectJ needed). Calls a class makes to its own methods are not seen (they don't go
 * through the proxy); the log and admin endpoints are left out, so reading the log doesn't fill it.
 */
@Configuration(proxyBeanMethods = false)
public class CallTracing {

    static final Logger log = LoggerFactory.getLogger("dev.specbuilder.trace");

    private static final Set<String> LEFT_OUT = Set.of(LogController.class.getName(), LogService.class.getName());
    private static final Pattern SECRET = Pattern.compile("(?i).*(password|passwd|secret|token|credential|apikey|api_key).*");
    private static final Pattern SHORT_NAME = Pattern.compile("[\\p{L}\\p{N} ._:/@#-]{0,60}");
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[1]);

    @Bean
    @Role(BeanDefinition.ROLE_INFRASTRUCTURE)
    static Advisor callTracingAdvisor(@Value("${specforge.trace.slow-ms:1000}") long slowMs) {
        ClassFilter ours = c -> c.getName().startsWith("dev.specbuilder.") && !LEFT_OUT.contains(c.getName());
        ComposablePointcut pointcut = new ComposablePointcut(new AnnotationMatchingPointcut(RestController.class, true))
                .union(new AnnotationMatchingPointcut(Service.class, true))
                .intersection(ours);
        DefaultPointcutAdvisor advisor = new DefaultPointcutAdvisor(pointcut, new Tracer(slowMs));
        advisor.setOrder(Integer.MIN_VALUE + 100); // outside transactions: the time includes the commit
        return advisor;
    }

    static final class Tracer implements MethodInterceptor {
        private final long slowMs;

        Tracer(long slowMs) {
            this.slowMs = slowMs;
        }

        @Override
        public Object invoke(MethodInvocation call) throws Throwable {
            Method m = call.getMethod();
            String name = m.getDeclaringClass().getSimpleName() + "." + m.getName();
            int[] depth = DEPTH.get();
            String indent = "  ".repeat(Math.min(depth[0], 10));
            if (log.isTraceEnabled()) log.trace("{}→ {}({})", indent, name, arguments(m, call.getArguments()));
            long start = System.nanoTime();
            depth[0]++;
            try {
                Object result = call.proceed();
                long ms = (System.nanoTime() - start) / 1_000_000;
                if (log.isTraceEnabled()) log.trace("{}← {} {} ms{}", indent, name, ms, result(result));
                if (ms >= slowMs) log.info("Slow: {} took {} ms", name, ms);
                return result;
            } catch (Throwable e) {
                long ms = (System.nanoTime() - start) / 1_000_000;
                if (log.isDebugEnabled()) log.debug("{}✗ {} failed after {} ms: {}", indent, name, ms, failure(e));
                if (ms >= slowMs) log.info("Slow: {} took {} ms and failed", name, ms);
                throw e;
            } finally {
                depth[0]--;
                if (depth[0] <= 0) DEPTH.remove();
            }
        }
    }

    /** "id=3f2a9c1b-…, name=Orders, request=ProjectRequest, items=List(3)". */
    static String arguments(Method m, Object[] args) {
        if (args == null || args.length == 0) return "";
        Parameter[] params = m.getParameters();
        List<String> out = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String pname = i < params.length && params[i].isNamePresent() ? params[i].getName() : "arg" + i;
            out.add(pname + "=" + (SECRET.matcher(pname).matches() ? "(hidden)" : summary(args[i])));
        }
        return String.join(", ", out);
    }

    /** A value as it may be logged: never content, only what identifies or sizes it. */
    static String summary(Object v) {
        if (v == null) return "null";
        if (v instanceof UUID || v instanceof Number || v instanceof Boolean || v instanceof Enum<?> || v instanceof Temporal) return String.valueOf(v);
        if (v instanceof CharSequence s) {
            String text = s.toString();
            return SHORT_NAME.matcher(text).matches() ? text : "(text, " + text.length() + " characters)";
        }
        if (v instanceof List<?> l) return "List(" + l.size() + ")";
        if (v instanceof Set<?> set) return "Set(" + set.size() + ")";
        if (v instanceof Collection<?> c) return "Collection(" + c.size() + ")";
        if (v instanceof Map<?, ?> map) return "Map(" + map.size() + ")";
        if (v instanceof byte[] b) return "(" + b.length + " bytes)";
        if (v.getClass().isArray()) return simpleName(v) + "(" + java.lang.reflect.Array.getLength(v) + ")";
        if (v instanceof Optional<?> o) return o.map(x -> "Optional(" + summary(x) + ")").orElse("Optional.empty");
        return simpleName(v);
    }

    private static String result(Object result) {
        if (result == null) return "";
        if (result instanceof Collection<?> c) return " → " + c.size() + " item" + (c.size() == 1 ? "" : "s");
        return "";
    }

    private static String failure(Throwable e) {
        String m = e.getMessage();
        if (m != null && m.length() > 300) m = m.substring(0, 300) + "…";
        return e.getClass().getSimpleName() + (m == null ? "" : ": " + m);
    }

    private static String simpleName(Object v) {
        String n = v.getClass().getSimpleName();
        return n.isEmpty() ? v.getClass().getName() : n;
    }
}
