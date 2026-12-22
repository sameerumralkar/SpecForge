package dev.specbuilder.intel.repo;

import org.eclipse.jgit.lib.ProgressMonitor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.InetAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.URI;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * What a Git clone or fetch needs to be diagnosed from the log: the network settings Java uses (SpecForge's Git client
 * runs inside Java, so it ignores {@code git config} and the system proxy unless Java is told to use it), whether the
 * host resolves, Git's own progress, and, when it fails, every cause with a hint about what usually causes it.
 * <p>
 * Git's steps are logged as they start (the server's own at DEBUG), and as they end when they took a second or more.
 * <p>
 * Nothing secret is logged: URLs lose any user name or password, proxy settings lose theirs, and tokens are never
 * passed here.
 */
final class GitDiagnostics {

    private static final Logger log = LoggerFactory.getLogger(GitDiagnostics.class);

    private GitDiagnostics() {
    }

    /** The URL without user information, query or fragment. */
    static String redact(String url) {
        if (url == null) return null;
        try {
            URI u = URI.create(url.trim());
            if (u.getScheme() == null || u.getHost() == null) return url.replaceAll("//[^/@]*@", "//");
            return u.getScheme() + "://" + u.getHost() + (u.getPort() >= 0 ? ":" + u.getPort() : "") + (u.getRawPath() == null ? "" : u.getRawPath());
        } catch (IllegalArgumentException e) {
            return url.replaceAll("//[^/@]*@", "//");
        }
    }

    /** The network settings Java will use for this URL, and whether its host resolves (logged before connecting). */
    static void logNetwork(String url) {
        URI uri;
        try {
            uri = URI.create(url.trim());
        } catch (IllegalArgumentException e) {
            return;
        }
        if (uri.getHost() == null || "file".equalsIgnoreCase(uri.getScheme())) return;
        String scheme = uri.getScheme() == null ? "https" : uri.getScheme().toLowerCase(Locale.ROOT);
        log.info("Git network: proxy {}; proxy in the environment: {}; trusted certificates: {}",
                proxyFor(uri), envProxy(scheme), trustStore());
        long t = System.nanoTime();
        try {
            InetAddress[] addresses = InetAddress.getAllByName(uri.getHost());
            log.info("Git network: {} resolves to {} ({} ms)", uri.getHost(),
                    Arrays.stream(addresses).map(InetAddress::getHostAddress).distinct().limit(4).toList(), ms(t));
        } catch (UnknownHostException e) {
            log.warn("Git network: {} does not resolve on this server ({} ms). Check the host name and the server's DNS; "
                    + "behind a proxy, Java needs -Dhttps.proxyHost and -Dhttps.proxyPort", uri.getHost(), ms(t));
        }
    }

    private static String proxyFor(URI uri) {
        List<String> chosen = new ArrayList<>();
        try {
            ProxySelector selector = ProxySelector.getDefault();
            if (selector != null) for (Proxy p : selector.select(uri)) chosen.add(p.type() == Proxy.Type.DIRECT ? "none (direct)" : String.valueOf(p.address()));
        } catch (RuntimeException e) {
            chosen.add("unknown (" + e.getMessage() + ")");
        }
        String props = "https.proxyHost=" + System.getProperty("https.proxyHost", "-") + ", https.proxyPort=" + System.getProperty("https.proxyPort", "-")
                + ", http.proxyHost=" + System.getProperty("http.proxyHost", "-") + ", http.nonProxyHosts=" + System.getProperty("http.nonProxyHosts", "-")
                + ", java.net.useSystemProxies=" + System.getProperty("java.net.useSystemProxies", "false");
        return (chosen.isEmpty() ? "none (direct)" : String.join(", ", chosen)) + " [" + props + "]";
    }

    /** Proxy variables set in the environment (which Java ignores unless told otherwise), without credentials. */
    private static String envProxy(String scheme) {
        Set<String> out = new LinkedHashSet<>();
        for (String name : List.of(scheme.toUpperCase(Locale.ROOT) + "_PROXY", scheme + "_proxy", "NO_PROXY", "no_proxy")) {
            String v = System.getenv(name);
            if (v != null && !v.isBlank()) out.add(name + "=" + redact(v));
        }
        return out.isEmpty() ? "none" : String.join(", ", out) + " (not used by Java unless passed as -Dhttps.proxyHost/-Dhttps.proxyPort)";
    }

    private static String trustStore() {
        String store = System.getProperty("javax.net.ssl.trustStore");
        return store == null ? "Java's own list (" + System.getProperty("java.home") + "/lib/security/cacerts)" : store;
    }

    /** Every cause, outermost first: "TransportException: … <- SSLHandshakeException: …". */
    static String causes(Throwable e) {
        List<String> parts = new ArrayList<>();
        Set<Throwable> seen = new java.util.HashSet<>();
        for (Throwable t = e; t != null && seen.add(t); t = t.getCause()) {
            String part = t.getClass().getSimpleName() + (t.getMessage() == null ? "" : ": " + t.getMessage());
            if (parts.isEmpty() || !parts.getLast().equals(part)) parts.add(part); // Git often wraps a failure in the same one
        }
        return String.join(" <- ", parts);
    }

    /** What usually causes this failure, or null when it isn't recognized. */
    static String hint(Throwable e) {
        String all = causes(e).toLowerCase(Locale.ROOT);
        if (all.contains("pkix") || all.contains("unable to find valid certification path") || all.contains("certificate")
                || all.contains("sslhandshake")) {
            return "the server's certificate isn't trusted by Java. If Bitbucket or Git uses a company certificate authority, import it "
                    + "into a truststore and start SpecForge with -Djavax.net.ssl.trustStore=<file> -Djavax.net.ssl.trustStorePassword=<password>";
        }
        if (all.contains("unknownhost") || all.contains("nodename nor servname") || all.contains("name or service not known")) {
            return "the host name doesn't resolve on the SpecForge server. Check the URL and the server's DNS; behind a proxy, start "
                    + "SpecForge with -Dhttps.proxyHost=<host> -Dhttps.proxyPort=<port>";
        }
        if (all.contains("connect timed out") || all.contains("connection timed out") || all.contains("sockettimeout")
                || all.contains("read timed out")) {
            return "the connection timed out. A firewall or proxy is usually in the way: start SpecForge with -Dhttps.proxyHost and "
                    + "-Dhttps.proxyPort, or raise specforge.intel.git-timeout-seconds for a very large repository";
        }
        if (all.contains("connection refused") || all.contains("connectexception") || all.contains("no route to host")) {
            return "the connection was refused. Check the host and port in the URL, and whether the server needs a proxy";
        }
        if (all.contains("407") || all.contains("proxy authentication")) {
            return "the proxy wants a user name and password: set -Dhttps.proxyUser and -Dhttps.proxyPassword, or ask for an exception";
        }
        if (all.contains("not authorized") || all.contains("authentication is required") || all.contains("401")) {
            return "Git refused the credentials. Check the token, and the user name it was sent with (in the log above): a personal access "
                    + "token on Bitbucket Server or Data Center needs its owner's Bitbucket user name; a Bitbucket Cloud repository, project or "
                    + "workspace access token needs x-token-auth";
        }
        if (all.contains("403") || all.contains("forbidden")) {
            return "the credentials were accepted but may not read this repository: give the token read access to it";
        }
        if (all.contains("remote branch") && all.contains("not found")) {
            return "the branch doesn't exist in the repository: check the branch name, or leave it empty for the default branch";
        }
        if (all.contains("404") || all.contains("not found") || all.contains("repository not found")) {
            return "the repository wasn't found: check the URL (copy the HTTPS clone URL), and that the credentials may see it";
        }
        return null;
    }

    static long ms(long startedNanos) {
        return (System.nanoTime() - startedNanos) / 1_000_000;
    }

    /** Git's progress (counting, receiving, resolving), in the log: each step at INFO, its updates at DEBUG. */
    static final class LoggingProgress implements ProgressMonitor {
        private final String what;
        private String task;
        private int total, done, lastPercent;
        private long started;

        LoggingProgress(String what) {
            this.what = what;
        }

        @Override
        public void start(int totalTasks) {
        }

        @Override
        public void beginTask(String title, int totalWork) {
            task = title;
            total = totalWork;
            done = 0;
            lastPercent = 0;
            started = System.nanoTime();
            // The server's own steps are quick and many: in detailed logging only. Receiving and checking out show at INFO,
            // so a clone that hangs shows where.
            if (title.startsWith("remote:")) log.debug("Git {}: {}{}", what, title, totalWork > 0 ? " (" + totalWork + ")" : "");
            else log.info("Git {}: {}{}", what, title, totalWork > 0 ? " (" + totalWork + ")" : "");
        }

        @Override
        public void update(int completed) {
            done += completed;
            if (total > 0 && log.isDebugEnabled()) {
                int percent = (int) (100L * done / total);
                if (percent >= lastPercent + 10) {
                    lastPercent = percent;
                    log.debug("Git {}: {} {}% ({} of {})", what, task, percent, done, total);
                }
            }
        }

        @Override
        public void endTask() {
            if (task != null) {
                long took = ms(started);
                // Quick steps only in detailed logging; a slow one is worth seeing.
                if (took >= 1000) log.info("Git {}: {} done ({}{} ms)", what, task, total > 0 ? done + " of " + total + ", " : "", took);
                else log.debug("Git {}: {} done ({}{} ms)", what, task, total > 0 ? done + " of " + total + ", " : "", took);
            }
            task = null;
        }

        @Override
        public boolean isCancelled() {
            return false;
        }

        @Override
        public void showDuration(boolean enabled) {
        }
    }
}
