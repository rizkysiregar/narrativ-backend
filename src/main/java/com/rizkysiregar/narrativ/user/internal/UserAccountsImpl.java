package com.rizkysiregar.narrativ.user.internal;

import com.rizkysiregar.narrativ.common.util.LikePatterns;
import com.rizkysiregar.narrativ.user.UserAccounts;
import com.rizkysiregar.narrativ.user.UserStatus;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** The user module's API on top of its repository: {@link UserAccounts} and, through it, {@code UserQueries}. */
@Service
@RequiredArgsConstructor
class UserAccountsImpl implements UserAccounts {

    private final UserRepository userRepository;

    @Override
    public Optional<UserEntity> findById(UUID id) {
        return userRepository.findById(id);
    }

    @Override
    public Optional<UserEntity> findActiveById(UUID id) {
        return userRepository.findActiveById(id);
    }

    @Override
    public Optional<UserEntity> findActiveByUsername(String username) {
        return userRepository.findActiveByUsername(username);
    }

    @Override
    public List<UserEntity> findAllById(Iterable<UUID> ids) {
        return userRepository.findAllById(ids);
    }

    @Override
    public UserEntity getReferenceById(UUID id) {
        return userRepository.getReferenceById(id);
    }

    @Override
    public List<String> findReferencedProfileImages(Collection<String> keys) {
        return userRepository.findReferencedProfileImages(keys);
    }

    @Override
    public Page<UserEntity> findActive(String usernameContains, Collection<UUID> excludedIds, Pageable pageable) {
        return userRepository.findAll((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            predicates.add(cb.isFalse(root.get("isDeleted")));
            predicates.add(cb.equal(root.get("status"), UserStatus.ACTIVE));
            if (!excludedIds.isEmpty()) {
                predicates.add(cb.not(root.get("id").in(excludedIds)));
            }

            if (usernameContains != null && !usernameContains.isBlank()) {
                // % and _ typed by the user are matched literally, not as wildcards
                predicates.add(cb.like(
                        cb.lower(root.get("username")),
                        LikePatterns.contains(usernameContains),
                        LikePatterns.ESCAPE
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        }, pageable);
    }

    @Override
    public Page<UserEntity> searchActive(String term, String contains, String prefix, UUID viewerId, Pageable pageable) {
        return userRepository.searchActive(term, contains, prefix, viewerId, pageable);
    }

    @Override
    public Optional<UserEntity> findByUsername(String username) {
        return userRepository.findByUsername(username);
    }

    @Override
    public Optional<UserEntity> findByEmail(String email) {
        return userRepository.findByEmail(email);
    }

    @Override
    public Optional<UserEntity> findByGoogleId(String googleId) {
        return userRepository.findByGoogleId(googleId);
    }

    @Override
    public boolean existsByEmailAndIdNot(String email, UUID id) {
        return userRepository.existsByEmailAndIdNot(email, id);
    }

    @Override
    public UserEntity save(UserEntity user) {
        return userRepository.save(user);
    }
}
