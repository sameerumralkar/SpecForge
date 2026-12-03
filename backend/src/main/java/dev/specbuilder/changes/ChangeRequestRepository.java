package dev.specbuilder.changes;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ChangeRequestRepository extends JpaRepository<ChangeRequest, UUID> {

    List<ChangeRequest> findAllByOrderByCreatedAtDesc();

    List<ChangeRequest> findByStatusInOrderByCreatedAtDesc(Collection<ChangeRequest.Status> statuses);

    /** The open change on a live project, or of a working copy. */
    @Query("select c from ChangeRequest c where (c.projectId = :id or c.draftId = :id) and c.status in :open order by c.createdAt desc")
    List<ChangeRequest> findOpenFor(@Param("id") UUID projectOrDraftId, @Param("open") Collection<ChangeRequest.Status> open);

    default Optional<ChangeRequest> openFor(UUID projectOrDraftId) {
        return findOpenFor(projectOrDraftId, OPEN).stream().findFirst();
    }

    List<ChangeRequest> findByDraftId(UUID draftId);

    List<ChangeRequest.Status> OPEN = List.of(ChangeRequest.Status.DRAFT, ChangeRequest.Status.SUBMITTED, ChangeRequest.Status.REJECTED);
}
