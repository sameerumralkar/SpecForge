package dev.specbuilder.intel.repo;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.Collection;
import java.util.UUID;
import java.util.function.Consumer;

/** Small, separate transactions a scan writes as it goes, so progress shows and a failure keeps what was done. */
@Service
public class ScanRecorder {

    private final RepositoryScans scans;
    private final CodeRepositories repositories;
    private final SourceArtifacts artifacts;

    public ScanRecorder(RepositoryScans scans, CodeRepositories repositories, SourceArtifacts artifacts) {
        this.scans = scans;
        this.repositories = repositories;
        this.artifacts = artifacts;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void update(UUID scanId, Consumer<RepositoryScan> change) {
        scans.findById(scanId).ifPresent(change);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW, readOnly = true)
    public boolean cancelRequested(UUID scanId) {
        return scans.findById(scanId).map(RepositoryScan::isCancelRequested).orElse(true);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void updateRepository(UUID repositoryId, Consumer<CodeRepository> change) {
        repositories.findById(repositoryId).ifPresent(r -> {
            change.accept(r);
            r.touch();
        });
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public SourceArtifact saveArtifact(UUID repositoryId, String path, UUID scanId, Consumer<SourceArtifact> change) {
        SourceArtifact a = artifacts.findByRepositoryIdAndPath(repositoryId, path).orElseGet(() -> new SourceArtifact(repositoryId, path, scanId));
        change.accept(a);
        a.setLastScanId(scanId);
        return artifacts.save(a);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void touchArtifacts(Collection<UUID> ids, UUID scanId) {
        for (SourceArtifact a : artifacts.findAllById(ids)) a.setLastScanId(scanId);
    }

    /**
     * Ends a scan and records it on its repository in one transaction, so nobody sees a finished scan while its
     * repository still shows the commit and status from before.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(UUID scanId, CodeRepository.Status status, String message, UUID repositoryId, Consumer<CodeRepository> change) {
        finish(scanId, status, message);
        repositories.findById(repositoryId).ifPresent(change);
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void finish(UUID scanId, CodeRepository.Status status, String message) {
        scans.findById(scanId).ifPresent(s -> {
            s.setStatus(status);
            s.setFinishedAt(Instant.now());
            s.setProgressMessage(message);
        });
    }
}
