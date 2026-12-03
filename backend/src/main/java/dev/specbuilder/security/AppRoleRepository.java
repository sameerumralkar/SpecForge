package dev.specbuilder.security;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppRoleRepository extends JpaRepository<AppRole, UUID> {

    List<AppRole> findAllByOrderByPositionAscNameAsc();

    Optional<AppRole> findByNameIgnoreCase(String name);
}
