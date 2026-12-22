package dev.specbuilder.intel;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Repository intelligence settings (specforge.intel.*).
 * <ul>
 *   <li>{@code localRoots}: folders local repositories may be in. Empty: any folder while sign-in is off (one person on
 *   their own computer); none while sign-in is on, so nobody can read the server's disks through a scan.</li>
 *   <li>{@code gitCredentials}: per Git host, a username and a token for private repositories, given to the server
 *   from its environment (e.g. {@code token: ${BITBUCKET_SCAN_TOKEN}}); a repository names one by its key. Tokens are
 *   never written to the database; a token can also be given with a single scan.</li>
 *   <li>{@code workspace}: where Git repositories are cloned (a copy per repository, refreshed by each scan), and
 *   where uploaded repositories are kept ({@code uploads/}).</li>
 *   <li>{@code uploadMaxBytes}: the largest upload (a folder or .zip from someone's computer), unpacked.</li>
 * </ul>
 */
@ConfigurationProperties("specforge.intel")
public class IntelProperties {

    private List<String> localRoots = new ArrayList<>();
    private String workspace = "./data/repositories";
    private long maxFileBytes = 2 * 1024 * 1024;
    private int maxFiles = 50_000;
    /** The largest upload from someone's computer, unpacked. */
    private long uploadMaxBytes = 500L * 1024 * 1024;
    private int scanThreads = 1;
    private int gitTimeoutSeconds = 300;
    /** Run the semantic analysis after each scan that changed the inventory. Off: it runs only when someone asks (Run analysis). */
    private boolean analyseAfterScan = false;
    /** Folders never read: build output, dependencies, version control. */
    private List<String> defaultExcludes = new ArrayList<>(List.of(".git/", "node_modules/", "target/", "build/", "dist/", "out/",
            ".gradle/", ".idea/", ".vscode/", "vendor/", "bin/", "obj/", ".mvn/", "src/test/", "__tests__/"));
    private Map<String, GitCredential> gitCredentials = new LinkedHashMap<>();
    private Ai ai = new Ai();

    /** An optional semantic adviser (e.g. an AI model): off by default; sending data outside the server needs allowExternal. */
    public static class Ai {
        private boolean enabled;
        private boolean allowExternal;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public boolean isAllowExternal() { return allowExternal; }
        public void setAllowExternal(boolean allowExternal) { this.allowExternal = allowExternal; }
    }

    public Ai getAi() { return ai; }
    public void setAi(Ai ai) { this.ai = ai; }

    public static class GitCredential {
        private String username = "x-token-auth";
        private String token = "";

        public String getUsername() { return username; }
        public void setUsername(String username) { this.username = username; }
        public String getToken() { return token; }
        public void setToken(String token) { this.token = token; }
    }

    public List<String> getLocalRoots() { return localRoots; }
    public void setLocalRoots(List<String> localRoots) { this.localRoots = localRoots; }
    public String getWorkspace() { return workspace; }
    public void setWorkspace(String workspace) { this.workspace = workspace; }
    public long getMaxFileBytes() { return maxFileBytes; }
    public void setMaxFileBytes(long maxFileBytes) { this.maxFileBytes = maxFileBytes; }
    public long getUploadMaxBytes() { return uploadMaxBytes; }
    public void setUploadMaxBytes(long uploadMaxBytes) { this.uploadMaxBytes = uploadMaxBytes; }
    public int getMaxFiles() { return maxFiles; }
    public void setMaxFiles(int maxFiles) { this.maxFiles = maxFiles; }
    public int getScanThreads() { return scanThreads; }
    public void setScanThreads(int scanThreads) { this.scanThreads = scanThreads; }
    public int getGitTimeoutSeconds() { return gitTimeoutSeconds; }
    public boolean isAnalyseAfterScan() { return analyseAfterScan; }
    public void setAnalyseAfterScan(boolean analyseAfterScan) { this.analyseAfterScan = analyseAfterScan; }
    public void setGitTimeoutSeconds(int gitTimeoutSeconds) { this.gitTimeoutSeconds = gitTimeoutSeconds; }
    public List<String> getDefaultExcludes() { return defaultExcludes; }
    public void setDefaultExcludes(List<String> defaultExcludes) { this.defaultExcludes = defaultExcludes; }
    public Map<String, GitCredential> getGitCredentials() { return gitCredentials; }
    public void setGitCredentials(Map<String, GitCredential> gitCredentials) { this.gitCredentials = gitCredentials; }
}
