package com.rizkysiregar.narrativ.social.internal;

import lombok.RequiredArgsConstructor;
import com.rizkysiregar.narrativ.user.ProfileImageUrlResolver;
import com.rizkysiregar.narrativ.user.UserStatus;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.user.PublicUserDTO;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.common.util.LikePatterns;
import com.rizkysiregar.narrativ.common.util.Paging;
import com.rizkysiregar.narrativ.common.util.SearchTerm;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Other users as the viewer sees them: a public profile by id or username, and the user search. Users blocked
 * either way never show up (D21 in docs/modulith-migration.md; moved here from identity's AuthService).
 */
@Service
@Slf4j
@RequiredArgsConstructor
public class PublicUserService {

    private final UserRepository userRepository;
    private final UserBlockRepository userBlockRepository;
    private final ProfileImageUrlResolver profileImageUrlResolver;

    public PublicUserDTO getUserById(String userId, UUID viewerId) {
        log.debug("USER.GET userId={}", userId);
        try {
            UUID id = UUID.fromString(userId);
            if (userBlockRepository.existsBetween(viewerId, id)) {
                throw new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND);
            }
            return userRepository.findActiveById(id)
                    .map(this::toPublicUser)
                    .orElseThrow(() ->
                            new BusinessException(
                                    GlobalMessage.NOT_FOUND,
                                    HttpStatus.NOT_FOUND
                            )
                    );
        } catch (IllegalArgumentException illegalArgumentException) { // not a valid UUID Pattern
            log.warn("USER.GET.REJECTED reason=invalid_id userId={}", userId);
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        } catch (BusinessException e) {
            throw e;
        } catch (Exception e) {
            log.error("USER.GET.FAILED userId={}", userId, e);
            throw new BusinessException(GlobalMessage.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    /** Like {@link #getUserById}, by username (case-insensitive). Blocked either way reads as not found. */
    public PublicUserDTO getUserByUsername(String username, UUID viewerId) {
        log.debug("USER.GET username={}", username);
        return userRepository.findActiveByUsername(username)
                .filter(user -> !userBlockRepository.existsBetween(viewerId, user.getId()))
                .map(this::toPublicUser)
                .orElseThrow(() -> new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND));
    }

    public PaginatedResponse<PublicUserDTO> search(UserSearchRequest request, UUID viewerId, Pageable pageable) {
        log.debug("USER.SEARCH request={}", request);

        // the people the viewer blocked or was blocked by never show up
        List<UUID> hiddenUserIds = userBlockRepository.findRelatedUserIds(viewerId);

        Page<UserEntity> users = userRepository.findAll((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();

            predicates.add(cb.isFalse(root.get("isDeleted")));
            predicates.add(cb.equal(root.get("status"), UserStatus.ACTIVE));
            if (!hiddenUserIds.isEmpty()) {
                predicates.add(cb.not(root.get("id").in(hiddenUserIds)));
            }

            if (request.username() != null && !request.username().isBlank()) {
                // % and _ typed by the user are matched literally, not as wildcards
                predicates.add(cb.like(
                        cb.lower(root.get("username")),
                        LikePatterns.contains(request.username()),
                        LikePatterns.ESCAPE
                ));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        }, pageable);

        if (users.isEmpty()) {
            throw new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND);
        }

        List<PublicUserDTO> usersContent = users.getContent().stream()
                .map(this::toPublicUser)
                .toList();

        return new PaginatedResponse<>(
                usersContent,
                users.getNumber(),
                users.getSize(),
                users.getTotalElements(),
                users.getTotalPages(),
                users.isLast()
        );
    }

    /**
     * Active users whose username or name contains {@code query}, best match first (see
     * UserRepository#searchActive), without the people on either side of a block. No match is an empty page, not
     * a 404 like {@link #search}.
     */
    public PaginatedResponse<PublicUserDTO> searchUsers(String query, UUID viewerId, int page, int size) {
        SearchTerm term = SearchTerm.of(query);
        Pageable pageable = Paging.of(page, size);
        log.debug("USER.SEARCH.TERM termLength={} page={} size={} viewerId={}", term.value().length(), page, size, viewerId);

        Page<UserEntity> users = userRepository.searchActive(
                term.value(), term.containsPattern(), term.prefixPattern(), viewerId, pageable);
        return new PaginatedResponse<>(
                users.getContent().stream().map(this::toPublicUser).toList(),
                users.getNumber(),
                users.getSize(),
                users.getTotalElements(),
                users.getTotalPages(),
                users.isLast()
        );
    }

    private PublicUserDTO toPublicUser(UserEntity user) {
        return PublicUserDTO.from(user).withProfileImageUrl(profileImageUrlResolver.resolve(user.getProfileImage()));
    }
}
