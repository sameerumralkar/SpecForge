package dev.specbuilder.repository;

import dev.specbuilder.domain.Project;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ProjectRepository extends JpaRepository<Project, UUID> {

    List<Project> findAllByOrderByNameAsc();

    /** Every live project: the library and working copies left out. */
    List<Project> findByLibraryFalseAndDraftFalseOrderByNameAsc();

    long countByLibraryFalseAndDraftFalse();

    /** Whether a live project (not a working copy) other than those in {@code except} has the name, ignoring case. */
    @org.springframework.data.jpa.repository.Query("select count(p) > 0 from Project p where lower(p.name) = lower(:name) "
            + "and p.draft = false and p.id not in :except")
    boolean liveNameTaken(@org.springframework.data.repository.query.Param("name") String name,
                          @org.springframework.data.repository.query.Param("except") java.util.Collection<UUID> except);

    default boolean liveNameTaken(String name) {
        return liveNameTaken(name, List.of(new UUID(0, 0)));
    }

    java.util.Optional<Project> findFirstByLibraryTrue();

    boolean existsByNameIgnoreCase(String name);

    boolean existsByNameIgnoreCaseAndIdNot(String name, UUID id);
}
