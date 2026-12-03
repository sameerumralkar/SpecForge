package dev.specbuilder.repository;

import dev.specbuilder.domain.DbTable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DbTableRepository extends JpaRepository<DbTable, UUID> {

    List<DbTable> findByProjectIdOrderByPositionAscNameAsc(UUID projectId);
}
