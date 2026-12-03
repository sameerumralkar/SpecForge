package dev.specbuilder.repository;

import dev.specbuilder.domain.Flow;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface FlowRepository extends JpaRepository<Flow, UUID> {

    List<Flow> findByProjectIdOrderByPositionAscNameAsc(UUID projectId);
}
