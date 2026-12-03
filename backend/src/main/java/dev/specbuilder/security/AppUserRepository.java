package dev.specbuilder.security;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AppUserRepository extends JpaRepository<AppUser, UUID> {

    Optional<AppUser> findByUsernameKey(String usernameKey);

    List<AppUser> findAllByOrderByUsernameKeyAsc();
}
