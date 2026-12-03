package dev.specbuilder.repository;

import dev.specbuilder.domain.DbView;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface DbViewRepository extends JpaRepository<DbView, UUID> {

    List<DbView> findByProjectIdOrderByPositionAscNameAsc(UUID projectId);
}
