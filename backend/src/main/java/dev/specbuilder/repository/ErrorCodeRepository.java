package dev.specbuilder.repository;

import dev.specbuilder.domain.ErrorCode;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ErrorCodeRepository extends JpaRepository<ErrorCode, UUID> {

    List<ErrorCode> findByProjectId(UUID projectId);

    Optional<ErrorCode> findByIdAndProjectId(UUID id, UUID projectId);

    /** The project items copied from or added to these library items. */
    List<ErrorCode> findByLibraryIdIn(java.util.Collection<UUID> libraryIds);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update ErrorCode x set x.libraryId = null where x.libraryId = :libraryId")
    int unlinkLibrary(UUID libraryId);
}
