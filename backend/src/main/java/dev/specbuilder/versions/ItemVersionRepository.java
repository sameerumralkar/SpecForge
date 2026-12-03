package dev.specbuilder.versions;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface ItemVersionRepository extends JpaRepository<ItemVersion, UUID> {

    List<ItemVersion> findByProjectIdOrderByKindAscItemKeyAscVersionAsc(UUID projectId);

    List<ItemVersion> findByProjectIdAndKindOrderByVersionDesc(UUID projectId, ItemKind kind);

    boolean existsByProjectId(UUID projectId);
}
