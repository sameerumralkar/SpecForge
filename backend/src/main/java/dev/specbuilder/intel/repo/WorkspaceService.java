package dev.specbuilder.intel.repo;

import dev.specbuilder.intel.IntelProperties;
import dev.specbuilder.security.AuthProperties;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.ResetCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.api.errors.TransportException;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.storage.file.FileRepositoryBuilder;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * The files a scan reads. A local repository is read where it is (inside an allowed folder); a Git repository is
 * cloned (shallow, one branch) into the workspace and refreshed on later scans; an uploaded one is read from where
 * its upload was unpacked ({@link RepositoryUploads}). A token for a private repository comes
 * with the scan or from a secret the server holds; it is used for that clone or fetch only and never stored. Nothing
 * in the repository is run: no hooks, no builds, no scripts.
 */
@Service
public class WorkspaceService {

    private static final Logger log = LoggerFactory.getLogger(WorkspaceService.class);

    /**
     * A token given with one scan, and the user name it is sent with: the signed-in SpecForge user (a personal access
     * token on Bitbucket Server or Data Center goes with its owner's user name) unless another was given; with nobody
     * signed in, x-token-auth (Bitbucket Cloud's name for repository, project and workspace access tokens).
     */
    public record GitToken(String username, String token) {
        public static final String CLOUD_USER = "x-token-auth";

        public static GitToken of(String username, String token) {
            if (token == null || token.isBlank()) return null;
            return new GitToken(username == null || username.isBlank() ? CLOUD_USER : username.trim(), token);
        }

        @Override
        public String toString() {
            return "GitToken[" + username + ", token hidden]";
        }
    }

    /** Where to read, at which commit (null when the folder isn't a Git checkout) and branch. */
    public record Workspace(Path root, String commitId, String branch) {
    }

    public static class WorkspaceException extends Exception {
        public WorkspaceException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    private final IntelProperties properties;
    private final AuthProperties auth;
    private final RepositoryUploads uploads;

    public WorkspaceService(IntelProperties properties, AuthProperties auth, RepositoryUploads uploads) {
        this.properties = properties;
        this.auth = auth;
        this.uploads = uploads;
    }

    /** Why a local folder may not be scanned, or null when it may. */
    public String localFolderProblem(String location) {
        Path path;
        try {
            path = Path.of(location).toAbsolutePath().normalize();
        } catch (RuntimeException e) {
            return "is not a valid folder path";
        }
        if (!Files.isDirectory(path)) return "is not a folder on the SpecForge server";
        List<String> roots = properties.getLocalRoots() == null ? List.of() : properties.getLocalRoots();
        if (roots.isEmpty()) {
            return auth.isEnabled() ? "local folders can't be scanned on this server: an administrator lists the allowed folders in "
                    + "specforge.intel.local-roots (or register the repository by its Git URL)" : null;
        }
        try {
            Path real = path.toRealPath();
            for (String root : roots) {
                Path r = Path.of(root).toAbsolutePath().normalize();
                if (Files.isDirectory(r) && real.startsWith(r.toRealPath())) return null;
            }
        } catch (IOException e) {
            return "can't be read: " + e.getMessage();
        }
        return "is outside the folders this server may scan (specforge.intel.local-roots)";
    }

    /** Why a Git URL may not be used, or null when it may. */
    public String gitUrlProblem(String url) {
        String u = url.trim();
        String lower = u.toLowerCase(Locale.ROOT);
        if (lower.startsWith("git@") || lower.startsWith("ssh://")) {
            return "SSH URLs aren't supported: use the HTTPS URL, with a token for a private repository";
        }
        if (lower.startsWith("file:")) {
            String path;
            try {
                path = Path.of(URI.create(u)).toString();
            } catch (RuntimeException e) {
                return "is not a valid file URL";
            }
            String problem = localFolderProblem(path);
            return problem == null ? null : "points at a folder that " + problem.replaceFirst("^is ", "is ");
        }
        if (!lower.startsWith("https://") && !lower.startsWith("http://")) return "must start with https:// (or http://, or file://)";
        try {
            URI uri = URI.create(u);
            if (uri.getUserInfo() != null && uri.getUserInfo().contains(":")) {
                return "must not contain a password or token: give the token with the scan, or name a server secret";
            }
            if (uri.getHost() == null) return "has no host";
        } catch (IllegalArgumentException e) {
            return "is not a valid URL";
        }
        return null;
    }

    public Workspace prepare(CodeRepository repo, GitToken token) throws WorkspaceException {
        return switch (repo.getType()) {
            case LOCAL -> local(repo);
            case GIT -> git(repo, token);
            case UPLOAD -> {
                if (!uploads.has(repo.getId())) {
                    log.warn("Upload: nothing has been uploaded for this repository yet");
                    throw new WorkspaceException("Nothing has been uploaded yet: upload the folder or .zip first.", null);
                }
                log.info("Upload: reading the uploaded files in {}", uploads.folder(repo.getId()));
                yield new Workspace(uploads.folder(repo.getId()), null, null);
            }
        };
    }

    private Workspace local(CodeRepository repo) throws WorkspaceException {
        String problem = localFolderProblem(repo.getLocation());
        if (problem != null) {
            log.warn("Folder {} can't be scanned: {} (allowed folders: {})", repo.getLocation(), problem,
                    properties.getLocalRoots() == null || properties.getLocalRoots().isEmpty() ? "none set" : properties.getLocalRoots());
            throw new WorkspaceException("The folder " + problem + ".", null);
        }
        Path root = Path.of(repo.getLocation()).toAbsolutePath().normalize();
        String commit = null;
        String branch = null;
        if (Files.isDirectory(root.resolve(".git"))) {
            try (Repository r = new FileRepositoryBuilder().setGitDir(root.resolve(".git").toFile()).setMustExist(true).build()) {
                ObjectId head = r.resolve("HEAD");
                commit = head == null ? null : head.name();
                branch = r.getBranch();
            } catch (IOException | RuntimeException e) {
                log.debug("{} is not a readable Git checkout: {}", root, e.toString());
            }
        }
        log.info("Folder {}: {}", root, commit == null ? "not a Git checkout" : "Git checkout on " + branch + " at " + shortId(commit));
        return new Workspace(root, commit, branch);
    }

    private Workspace git(CodeRepository repo, GitToken token) throws WorkspaceException {
        String url = GitDiagnostics.redact(repo.getLocation());
        String problem = gitUrlProblem(repo.getLocation());
        if (problem != null) {
            log.warn("Git: the URL {} can't be used: {}", url, problem);
            throw new WorkspaceException("The URL " + problem + ".", null);
        }
        Path dir = Path.of(properties.getWorkspace()).toAbsolutePath().normalize().resolve(repo.getId().toString());
        CredentialsProvider credentials = credentials(repo, token);
        String wanted = blankToNull(repo.getBranch());
        log.info("Git: {} branch {}, credentials: {}, timeout {} s, workspace {}", url, wanted == null ? "(the default)" : wanted,
                describeCredentials(repo, token), properties.getGitTimeoutSeconds(), dir);
        GitDiagnostics.logNetwork(repo.getLocation());
        long t = System.nanoTime();
        String step = "clone";
        try {
            if (Files.isDirectory(dir.resolve(".git"))) {
                try (Git git = Git.open(dir.toFile())) {
                    String current = git.getRepository().getBranch();
                    if (wanted == null || wanted.equals(current)) {
                        String branch = wanted == null ? current : wanted;
                        step = "fetch";
                        log.info("Git: fetching {} into the existing clone (at {})", branch, shortId(head(git)));
                        git.fetch().setRemote("origin").setCredentialsProvider(credentials).setTimeout(properties.getGitTimeoutSeconds())
                                .setProgressMonitor(new GitDiagnostics.LoggingProgress("fetch"))
                                .setRefSpecs(new RefSpec("+refs/heads/" + branch + ":refs/remotes/origin/" + branch)).setDepth(1).call();
                        git.reset().setMode(ResetCommand.ResetType.HARD).setRef("refs/remotes/origin/" + branch).call();
                        git.clean().setCleanDirectories(true).setForce(true).call();
                        String commit = head(git);
                        log.info("Git: fetched {} at {} in {} ms", branch, shortId(commit), GitDiagnostics.ms(t));
                        return new Workspace(dir, commit, branch);
                    }
                    log.info("Git: the existing clone is on {}, not {}: cloning again", current, wanted);
                }
                delete(dir); // another branch: start again
            }
            Files.createDirectories(dir.getParent());
            log.info("Git: cloning (shallow, one branch)");
            var clone = Git.cloneRepository().setURI(repo.getLocation().trim()).setDirectory(dir.toFile()).setDepth(1)
                    .setCredentialsProvider(credentials).setTimeout(properties.getGitTimeoutSeconds()).setCloneAllBranches(false)
                    .setProgressMonitor(new GitDiagnostics.LoggingProgress("clone"));
            if (wanted != null) clone.setBranch(wanted).setBranchesToClone(List.of("refs/heads/" + wanted));
            try (Git git = clone.call()) {
                String commit = head(git);
                String branch = git.getRepository().getBranch();
                log.info("Git: cloned {} at {} in {} ms", branch, shortId(commit), GitDiagnostics.ms(t));
                return new Workspace(dir, commit, branch);
            }
        } catch (TransportException e) {
            delete(dir);
            String hint = GitDiagnostics.hint(e);
            log.warn("Git: {} of {} failed after {} ms: {}{}", step, url, GitDiagnostics.ms(t), GitDiagnostics.causes(e),
                    hint == null ? "" : ". Likely cause: " + hint);
            log.debug("Git: {} failure in full", step, e);
            String m = String.valueOf(e.getMessage());
            if (m.contains("not authorized") || m.contains("Authentication") || m.contains("401") || m.contains("403")) {
                throw new WorkspaceException("Git refused access: give a token with read access with the scan, or name a server secret."
                        + (hint == null ? "" : " Likely cause: " + hint + "."), e);
            }
            throw new WorkspaceException("Git could not be reached or refused: " + rootMessage(e) + (hint == null ? "" : ". Likely cause: " + hint + "."), e);
        } catch (GitAPIException | IOException | RuntimeException e) {
            delete(dir);
            String hint = GitDiagnostics.hint(e);
            log.warn("Git: {} of {} failed after {} ms: {}{}", step, url, GitDiagnostics.ms(t), GitDiagnostics.causes(e),
                    hint == null ? "" : ". Likely cause: " + hint, e);
            throw new WorkspaceException("The repository could not be cloned or updated: " + rootMessage(e)
                    + (hint == null ? "" : ". Likely cause: " + hint + "."), e);
        }
    }

    /** Which credentials a clone uses, never their value. */
    private String describeCredentials(CodeRepository repo, GitToken token) {
        if (token != null) return "a token given with this scan (user name " + token.username() + ")";
        if (repo.getCredentialRef() != null) {
            IntelProperties.GitCredential c = properties.getGitCredentials().get(repo.getCredentialRef());
            return "server secret '" + repo.getCredentialRef() + "'" + (c == null ? " (not set)" : " (user name " + c.getUsername() + ")");
        }
        return "none (a public repository)";
    }

    /** The message of the cause that says what actually went wrong, with the outer one when it adds something. */
    private static String rootMessage(Throwable e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String outer = String.valueOf(e.getMessage());
        if (root == e) return outer;
        if (root.getMessage() == null || outer.contains(root.getMessage())) return outer + " (" + root.getClass().getSimpleName() + ")";
        return outer + " (" + root.getClass().getSimpleName() + ": " + root.getMessage() + ")";
    }

    private static String shortId(String commit) {
        return commit == null ? "no commit" : commit.substring(0, Math.min(12, commit.length()));
    }

    private CredentialsProvider credentials(CodeRepository repo, GitToken token) throws WorkspaceException {
        if (token != null) return new UsernamePasswordCredentialsProvider(token.username(), token.token());
        if (repo.getCredentialRef() != null) {
            IntelProperties.GitCredential c = properties.getGitCredentials().get(repo.getCredentialRef());
            if (c == null || c.getToken() == null || c.getToken().isBlank()) {
                throw new WorkspaceException("The server secret '" + repo.getCredentialRef() + "' isn't set (specforge.intel.git-credentials."
                        + repo.getCredentialRef() + ".token).", null);
            }
            return new UsernamePasswordCredentialsProvider(c.getUsername(), c.getToken());
        }
        return null;
    }

    private static String head(Git git) throws IOException {
        ObjectId id = git.getRepository().resolve("HEAD");
        return id == null ? null : id.name();
    }

    /** Removes a repository's clone (when the repository is removed, or a clone failed half way). */
    public void delete(CodeRepository repo) {
        if (repo.getType() == CodeRepository.Type.GIT) {
            delete(Path.of(properties.getWorkspace()).toAbsolutePath().normalize().resolve(repo.getId().toString()));
        }
        if (repo.getType() == CodeRepository.Type.UPLOAD) uploads.delete(repo.getId());
    }

    private static void delete(Path dir) {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            log.warn("Could not remove the workspace {}: {}", dir, e.toString());
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
