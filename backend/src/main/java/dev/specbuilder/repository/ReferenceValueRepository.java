package dev.specbuilder.repository;

import dev.specbuilder.domain.ReferenceKind;
import dev.specbuilder.domain.ReferenceValue;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.UUID;

public interface ReferenceValueRepository extends JpaRepository<ReferenceValue, UUID> {

    List<ReferenceValue> findByKindOrderByPositionAscCodeAsc(ReferenceKind kind);

    List<ReferenceValue> findAllByOrderByKindAscPositionAscCodeAsc();

    /** How many capabilities, in every project, hold each code of a kind: [code, count]. */
    @Query(value = "select code, count(*) from capability_channel group by code", nativeQuery = true)
    List<Object[]> channelUse();

    @Query(value = "select code, count(*) from capability_segment group by code", nativeQuery = true)
    List<Object[]> segmentUse();

    @Query(value = "select code, count(*) from capability_entity group by code", nativeQuery = true)
    List<Object[]> entityUse();

    @Query(value = "select application, count(*) from endpoint where application is not null group by application", nativeQuery = true)
    List<Object[]> applicationUse();

    @Query(value = "select repository, count(*) from endpoint where repository is not null group by repository", nativeQuery = true)
    List<Object[]> repositoryUse();

    @Modifying
    @Query(value = "update endpoint set application = :to where application = :from", nativeQuery = true)
    int renameApplication(String from, String to);

    /** Repositories follow their application's new code. */
    @Modifying
    @Query(value = "update reference_value set parent_code = :to where kind = 'REPOSITORY' and parent_code = :from", nativeQuery = true)
    int renameRepositoriesApplication(String from, String to);

    @Modifying
    @Query(value = "update endpoint set repository = :to where repository = :from", nativeQuery = true)
    int renameRepository(String from, String to);

    @Modifying
    @Query(value = "update capability_channel set code = :to where code = :from", nativeQuery = true)
    int renameChannel(String from, String to);

    @Modifying
    @Query(value = "update capability_segment set code = :to where code = :from", nativeQuery = true)
    int renameSegment(String from, String to);

    @Modifying
    @Query(value = "update capability_entity set code = :to where code = :from", nativeQuery = true)
    int renameEntity(String from, String to);
}
