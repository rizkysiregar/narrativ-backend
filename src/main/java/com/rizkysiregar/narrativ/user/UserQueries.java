package com.rizkysiregar.narrativ.user;

import com.rizkysiregar.narrativ.user.entity.UserEntity;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * How other modules read users. The user module owns the users table; nobody outside it uses its repository
 * (docs/modulith-migration.md, Phase 2). "Active" means not deleted by the user and not banned by an admin.
 */
public interface UserQueries {

    Optional<UserEntity> findById(UUID id);

    Optional<UserEntity> findActiveById(UUID id);

    /** Case-insensitive, like every username lookup. */
    Optional<UserEntity> findActiveByUsername(String username);

    List<UserEntity> findAllById(Iterable<UUID> ids);

    /** A reference for a JPA association (D2), without loading the user. */
    UserEntity getReferenceById(UUID id);

    /** Which of the given object keys are still somebody's profile picture (deleted and banned users included). */
    List<String> findReferencedProfileImages(Collection<String> keys);

    /**
     * Active users, optionally only those whose username contains {@code usernameContains} (case-insensitive; % and _
     * are matched literally), never the ones in {@code excludedIds}.
     */
    Page<UserEntity> findActive(String usernameContains, Collection<UUID> excludedIds, Pageable pageable);

    /**
     * Active users whose username or name contains the term, without the people on either side of a block with the
     * viewer, best match first. The patterns come from {@code SearchTerm}. The query reads the social module's
     * user_blocks table (D27).
     */
    Page<UserEntity> searchActive(String term, String contains, String prefix, UUID viewerId, Pageable pageable);
}
