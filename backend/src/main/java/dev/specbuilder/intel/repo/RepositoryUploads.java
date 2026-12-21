package dev.specbuilder.intel.repo;

import dev.specbuilder.intel.IntelProperties;
import dev.specbuilder.validation.ValidationErrors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/**
 * The files of an uploaded repository: a folder or a .zip sent from someone's computer, kept in the server's
 * repository workspace ({@code <workspace>/uploads/<repository id>}) and read from there by scans, like a clone.
 * <p>
 * An upload is a zip archive, read as a stream and written file by file. It is only ever unpacked, never run. Every
 * entry must stay inside the repository's folder (no absolute paths, drive letters or "..": no zip slip); folders a
 * scan never reads (build output, dependencies, version control) and files larger than a scan reads are not kept. The
 * upload's size, unpacked, and its number of files are limited ({@code specforge.intel.upload-max-bytes},
 * {@code specforge.intel.max-files}), counted as the bytes are written rather than trusted from the archive. A new
 * upload replaces the previous one only once it has been unpacked completely; if anything fails, the previous files
 * stay as they were. A single top folder that holds everything (as a folder chosen in a browser, or most zips, have) is
 * left out, so paths start where the repository does.
 */
@Service
public class RepositoryUploads {

    private static final Logger log = LoggerFactory.getLogger(RepositoryUploads.class);

    /** What an upload kept: files and bytes, and what was left out (with a few examples). */
    public record Result(int files, long bytes, int skipped, List<String> skippedExamples) {
    }

    private final IntelProperties properties;

    public RepositoryUploads(IntelProperties properties) {
        this.properties = properties;
    }

    /** Where a repository's uploaded files are. */
    public Path folder(UUID repositoryId) {
        return uploads().resolve(repositoryId.toString());
    }

    public boolean has(UUID repositoryId) {
        return Files.isDirectory(folder(repositoryId));
    }

    /** Unpacks the zip into the repository's folder, replacing what was there. */
    public Result store(UUID repositoryId, InputStream zip) {
        long maxBytes = properties.getUploadMaxBytes();
        Path incoming = uploads().resolve(repositoryId + ".incoming-" + UUID.randomUUID());
        int files = 0, skipped = 0;
        long bytes = 0;
        List<String> examples = new ArrayList<>();
        try {
            Files.createDirectories(incoming);
            // The archive itself is limited too (a little above the unpacked limit, for the archive's own records).
            try (ZipInputStream in = new ZipInputStream(new Limited(zip, maxBytes + 64L * 1024 * 1024), StandardCharsets.UTF_8)) {
                ZipEntry e;
                while ((e = in.getNextEntry()) != null) {
                    if (e.isDirectory()) continue;
                    String name = entryName(e.getName());
                    if (excluded(name)) {
                        skipped++;
                        if (examples.size() < 5) examples.add(name + " (a folder scans never read)");
                        continue;
                    }
                    Path target = incoming.resolve(name).normalize();
                    if (!target.startsWith(incoming)) throw ValidationErrors.single("file", "the archive has a path outside its folder: " + e.getName());
                    if (files >= properties.getMaxFiles()) {
                        throw ValidationErrors.single("file", "has more than " + properties.getMaxFiles() + " files to scan: upload a smaller folder, "
                                + "or leave out what isn't source");
                    }
                    Files.createDirectories(target.getParent());
                    long written = copy(in, target, properties.getMaxFileBytes());
                    if (written < 0) {
                        Files.deleteIfExists(target);
                        skipped++;
                        if (examples.size() < 5) examples.add(name + " (larger than " + mb(properties.getMaxFileBytes()) + ", which scans don't read)");
                        continue;
                    }
                    bytes += written;
                    if (bytes > maxBytes) {
                        throw ValidationErrors.single("file", "is larger than " + mb(maxBytes) + " unpacked (specforge.intel.upload-max-bytes)");
                    }
                    files++;
                }
            }
            if (files == 0) throw ValidationErrors.single("file", "has no files to scan" + (skipped > 0 ? " (" + skipped + " left out)" : ""));
            replace(repositoryId, root(incoming));
            log.info("Repository {} uploaded: {} files, {} bytes, {} left out", repositoryId, files, bytes, skipped);
            return new Result(files, bytes, skipped, examples);
        } catch (ZipException e) {
            throw ValidationErrors.single("file", "isn't a readable .zip archive: " + e.getMessage());
        } catch (TooLarge e) {
            throw ValidationErrors.single("file", "is larger than " + mb(maxBytes) + " (specforge.intel.upload-max-bytes)");
        } catch (IOException e) {
            throw new IllegalStateException("The upload could not be stored: " + e.getMessage(), e);
        } finally {
            delete(incoming);
        }
    }

    /** Removes a repository's uploaded files (when the repository is removed). */
    public void delete(UUID repositoryId) {
        delete(folder(repositoryId));
    }

    // ------------------------------------------------------------------ helpers

    private Path uploads() {
        return Path.of(properties.getWorkspace()).toAbsolutePath().normalize().resolve("uploads");
    }

    /** An entry's path, checked: relative, forward slashes, no "..", no drive letter, no control characters. */
    static String entryName(String raw) {
        String name = raw.replace('\\', '/');
        while (name.startsWith("./")) name = name.substring(2);
        boolean bad = name.isEmpty() || name.startsWith("/") || name.matches("^[A-Za-z]:.*") || name.chars().anyMatch(c -> c < 32);
        for (String part : name.split("/")) if (part.equals("..")) bad = true;
        if (bad) throw ValidationErrors.single("file", "the archive has a path SpecForge won't unpack: " + raw);
        return name;
    }

    /** In a folder scans never read, at any depth (the same folders a scan skips). */
    private boolean excluded(String name) {
        String path = "/" + name.toLowerCase(Locale.ROOT);
        for (String d : properties.getDefaultExcludes()) if (path.contains("/" + d.toLowerCase(Locale.ROOT))) return true;
        return false;
    }

    /** Copies one entry; -1 (and stops early) when it is larger than {@code max}. */
    private static long copy(InputStream in, Path target, long max) throws IOException {
        long n = 0;
        byte[] buffer = new byte[64 * 1024];
        try (OutputStream out = Files.newOutputStream(target)) {
            int r;
            while ((r = in.read(buffer)) > 0) {
                n += r;
                if (n > max) return -1;
                out.write(buffer, 0, r);
            }
        }
        return n;
    }

    /** The folder that holds everything: the upload itself, or its single top folder. */
    private static Path root(Path dir) throws IOException {
        Path root = dir;
        while (true) {
            List<Path> children;
            try (Stream<Path> s = Files.list(root)) {
                children = s.toList();
            }
            if (children.size() == 1 && Files.isDirectory(children.get(0))) root = children.get(0);
            else return root;
        }
    }

    /** Puts the new files in place of the old ones: the old are moved aside first, and removed once the new are there. */
    private void replace(UUID repositoryId, Path fresh) throws IOException {
        Path target = folder(repositoryId);
        Path old = uploads().resolve(repositoryId + ".old-" + UUID.randomUUID());
        if (Files.exists(target)) Files.move(target, old, StandardCopyOption.ATOMIC_MOVE);
        try {
            Files.move(fresh, target, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            if (Files.exists(old)) Files.move(old, target, StandardCopyOption.ATOMIC_MOVE);
            throw e;
        }
        delete(old);
    }

    private static void delete(Path dir) {
        if (!Files.exists(dir)) return;
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        } catch (IOException e) {
            log.warn("Could not remove {}: {}", dir, e.toString());
        }
    }

    private static String mb(long bytes) {
        return (bytes / (1024 * 1024)) + " MB";
    }

    private static final class TooLarge extends IOException {
        TooLarge() {
            super("too large");
        }
    }

    /** Stops reading past {@code max} bytes. */
    private static final class Limited extends FilterInputStream {
        private final long max;
        private long read;

        Limited(InputStream in, long max) {
            super(in);
            this.max = max;
        }

        @Override
        public int read() throws IOException {
            int b = super.read();
            if (b >= 0 && ++read > max) throw new TooLarge();
            return b;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            int n = super.read(b, off, len);
            if (n > 0 && (read += n) > max) throw new TooLarge();
            return n;
        }
    }
}
