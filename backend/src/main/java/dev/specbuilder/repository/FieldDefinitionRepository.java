package dev.specbuilder.repository;

import dev.specbuilder.domain.FieldDefinition;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FieldDefinitionRepository extends JpaRepository<FieldDefinition, UUID> {

    List<FieldDefinition> findByProjectId(UUID projectId);

    Optional<FieldDefinition> findByIdAndProjectId(UUID id, UUID projectId);

    /** The project items copied from or added to these library items. */
    List<FieldDefinition> findByCanonicalFieldId(UUID canonicalFieldId);

    List<FieldDefinition> findByLibraryIdIn(java.util.Collection<UUID> libraryIds);

    @org.springframework.data.jpa.repository.Modifying
    @org.springframework.data.jpa.repository.Query("update FieldDefinition x set x.libraryId = null where x.libraryId = :libraryId")
    int unlinkLibrary(UUID libraryId);
}
