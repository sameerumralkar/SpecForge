package dev.specbuilder.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Sign-in settings (specforge.auth.*). Built-in accounts are always available; Bitbucket sign-in is turned on
 * here. {@code enabled=false} turns sign-in off (one person on their own computer): everyone is a local admin.
 */
@ConfigurationProperties("specforge.auth")
public class AuthProperties {

    /** Sign-in and role-based access. Off: no sign-in, everything allowed, no approval. */
    private boolean enabled = true;
    /** Four-eyes approval: live projects change only through approved changes. */
    private boolean fourEyes = true;
    /** The role given to Bitbucket users on their first sign-in. */
    private String defaultRole = "Viewer";
    /** The first admin's password; empty: a random one, written to the log and to data/initial-admin-password.txt. */
    private String initialAdminPassword = "";
    /** Failed sign-ins before a built-in account is locked, and for how many minutes. */
    private int maxFailedAttempts = 5;
    private int lockMinutes = 15;
    private final Bitbucket bitbucket = new Bitbucket();

    public static class Bitbucket {
        public enum Type { DATACENTER, CLOUD }

        private boolean enabled;
        /** DATACENTER (Bitbucket Server/Data Center) or CLOUD (bitbucket.org). */
        private Type type = Type.DATACENTER;
        /** Data Center: e.g. https://bitbucket.example.com. Cloud: https://api.bitbucket.org (the default). */
        private String url = "";
        private int timeoutSeconds = 10;
        private String label = "Bitbucket";

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public Type getType() { return type; }
        public void setType(Type type) { this.type = type; }
        public String getUrl() { return url; }
        public void setUrl(String url) { this.url = url; }
        public int getTimeoutSeconds() { return timeoutSeconds; }
        public void setTimeoutSeconds(int timeoutSeconds) { this.timeoutSeconds = timeoutSeconds; }
        public String getLabel() { return label; }
        public void setLabel(String label) { this.label = label; }
    }

    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public boolean isFourEyes() { return fourEyes; }
    public void setFourEyes(boolean fourEyes) { this.fourEyes = fourEyes; }
    public String getDefaultRole() { return defaultRole; }
    public void setDefaultRole(String defaultRole) { this.defaultRole = defaultRole; }
    public String getInitialAdminPassword() { return initialAdminPassword; }
    public void setInitialAdminPassword(String initialAdminPassword) { this.initialAdminPassword = initialAdminPassword; }
    public int getMaxFailedAttempts() { return maxFailedAttempts; }
    public void setMaxFailedAttempts(int maxFailedAttempts) { this.maxFailedAttempts = maxFailedAttempts; }
    public int getLockMinutes() { return lockMinutes; }
    public void setLockMinutes(int lockMinutes) { this.lockMinutes = lockMinutes; }
    public Bitbucket getBitbucket() { return bitbucket; }

    /** Approval applies only when people sign in. */
    public boolean approvalOn() {
        return enabled && fourEyes;
    }
}
