package com.rizkysiregar.narrativ.feed.internal;

import com.rizkysiregar.narrativ.post.internal.PostMediaRepository;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.post.PostMediaResponse;
import com.rizkysiregar.narrativ.engagement.internal.LikeRepository;
import com.rizkysiregar.narrativ.engagement.internal.CommentRepository;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.social.internal.UserBlockRepository;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.post.PostCountDTO;
import com.rizkysiregar.narrativ.post.PostMediaResponse;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import com.rizkysiregar.narrativ.repository.*;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.user.ProfileImageUrlResolver;
import com.rizkysiregar.narrativ.common.util.Paging;
import com.rizkysiregar.narrativ.common.util.SearchTerm;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
@Slf4j
public class PostFeedServiceImpl implements PostFeedService {

    private final PostPaginationRepository postPaginationRepository;
    private final UserBlockRepository userBlockRepository;
    private final PostMediaRepository postMediaRepository;
    private final LikeRepository likeRepository;
    private final CommentRepository commentRepository;
    private final UserRepository userRepository;
    private final FileStorageService fileStorageService;
    private final ProfileImageUrlResolver profileImageUrlResolver;
    private final RankedFeedService rankedFeedService;

    /**
     * Explore is ranked: the recent posts by engagement and age, new faces before people the viewer follows and
     * their own posts ({@link RankedFeedService}), then the older ones by date. It is only empty when there is no
     * post to show at all. A numbered page is cut from a fresh ranking.
     */
    @Override
    public PaginatedResponse<PostFeedResponse> getExplorePosts(int page, int size, String cursor, UUID userId, boolean mediaOnly) {
        log.debug("FEED.EXPLORE.FETCH page={} size={} cursor={} userId={} mediaOnly={}", page, size, cursor != null, userId, mediaOnly);
        if (cursor != null) {
            Paging.of(0, size);
            Optional<RankedCursor> ranked = RankedCursor.tryDecode(cursor);
            if (ranked.isPresent()) {
                // an expired ranking goes on by date below it, which keeps every post of it out of the next pages
                return rankedFeedService.resume(ranked.get(), userId, size)
                        .map(slice -> exploreFrom(slice, size, userId, mediaOnly))
                        .orElseGet(() -> exploreByDate(ranked.get().afterRanking(), List.of(), size, userId, mediaOnly));
            }
            return exploreByDate(FeedCursor.decode(cursor), List.of(), size, userId, mediaOnly);
        }
        Pageable pageable = Paging.of(page, size);
        return rankedFeedService.start(RankedFeedService.Feed.EXPLORE, userId, mediaOnly, (int) pageable.getOffset(), size)
                .map(slice -> exploreFrom(slice, size, userId, mediaOnly))
                // no Redis, no ranking: explore by date, as it was before
                .orElseGet(() -> exploreByDate(new FeedCursor(LocalDateTime.now().plusDays(1), new UUID(-1L, -1L)),
                        List.of(), size, userId, mediaOnly));
    }

    private PaginatedResponse<PostFeedResponse> exploreFrom(RankedFeedService.Slice slice, int size, UUID viewerId,
                                                            boolean mediaOnly) {
        if (slice.next() != null) {
            return cursorPage(slice.posts(), Set.of(), size, slice.next().encode(), viewerId);
        }
        // the ranking ran out within this page: the older posts by date fill it up
        return exploreByDate(RankedCursor.below(slice.windowStart()), slice.posts(), size, viewerId, mediaOnly);
    }

    /** A page of explore by date after {@code after}, appended to what the page already holds. */
    private PaginatedResponse<PostFeedResponse> exploreByDate(FeedCursor after, List<PostEntity> already, int size,
                                                              UUID viewerId, boolean mediaOnly) {
        int missing = size - already.size();
        // one row more than missing tells whether another page follows
        List<PostEntity> rows = postPaginationRepository.findExplorePostsAfter(
                mediaOnly, viewerId, after.createdAt(), after.id(), PageRequest.of(0, missing + 1));
        boolean hasMore = rows.size() > missing;
        List<PostEntity> byDate = hasMore ? rows.subList(0, missing) : rows;
        List<PostEntity> posts = new ArrayList<>(already);
        posts.addAll(byDate);
        String next = !hasMore ? null : byDate.isEmpty() ? after.encode() : cursorOf(byDate.getLast());
        return cursorPage(posts, Set.of(), size, next, viewerId);
    }

    /**
     * The home feed: the viewer's own posts and those of the people they follow, by date, with a few suggestions
     * (ranked posts of people they do not follow, marked {@code suggested}) after every
     * {@value #HOME_POSTS_PER_ROUND} of them, so the feed keeps showing new people now that there is no explore page.
     * Once the followed posts run out the suggestions fill the pages, so a new user who follows nobody yet does not
     * land on an empty screen. The first page (page 0, no cursor) and every cursor page are built this way; a numbered
     * page after the first is the followed posts only, as before.
     */
    @Override
    public PaginatedResponse<PostFeedResponse> getFollowingPosts(int page, int size, String cursor, UUID viewerId) {
        if (cursor != null) {
            Paging.of(0, size);
            return homePage(HomeCursor.decode(cursor), size, viewerId);
        }
        if (page == 0) {
            Paging.of(0, size);
            return homePage(HomeCursor.start(), size, viewerId);
        }
        return buildPaginatedResponse(postPaginationRepository.findFollowingPosts(Paging.of(page, size), viewerId), viewerId);
    }

    // a round of the home feed: this many followed posts, then this many suggestions
    static final int HOME_POSTS_PER_ROUND = 10;
    static final int SUGGESTIONS_PER_ROUND = 3;

    /**
     * One page of the home feed from {@code at}. The slot counts through a round: below
     * {@link #HOME_POSTS_PER_ROUND} it is the followed posts' turn, after that the suggestions'. A source that ran out
     * leaves the whole page to the other one. The suggestions are only ranked when their first turn comes.
     */
    private PaginatedResponse<PostFeedResponse> homePage(HomeCursor at, int size, UUID viewerId) {
        List<PostEntity> posts = new ArrayList<>(size);
        Set<UUID> suggested = new HashSet<>();
        FeedCursor following = at.following();
        HomeCursor.Suggestions suggestions = at.suggestions();
        int slot = at.slot();
        int roundLength = HOME_POSTS_PER_ROUND + SUGGESTIONS_PER_ROUND;

        while (posts.size() < size && (following != null || !suggestions.done())) {
            int room = size - posts.size();
            if (following == null || (slot >= HOME_POSTS_PER_ROUND && !suggestions.done())) {
                int want = following == null ? room : Math.min(room, roundLength - slot);
                Optional<RankedFeedService.Slice> slice = suggestions.ranking() == null
                        ? rankedFeedService.start(RankedFeedService.Feed.SUGGESTIONS, viewerId, false, 0, want)
                        : rankedFeedService.resume(suggestions.ranking(), viewerId, want);
                // no Redis, or the ranking expired: the feed goes on without suggestions
                List<PostEntity> found = slice.map(RankedFeedService.Slice::posts).orElse(List.of());
                posts.addAll(found);
                found.forEach(post -> suggested.add(post.getId()));
                suggestions = HomeCursor.Suggestions.at(slice.map(RankedFeedService.Slice::next).orElse(null));
                slot = suggestions.done() || slot + found.size() >= roundLength ? 0 : slot + found.size();
            } else {
                if (slot >= HOME_POSTS_PER_ROUND) {
                    // the suggestions ran out within their turn
                    slot = 0;
                }
                int want = suggestions.done() ? room : Math.min(room, HOME_POSTS_PER_ROUND - slot);
                // one row more than wanted tells whether more followed posts follow
                List<PostEntity> rows = postPaginationRepository.findFollowingPostsAfter(
                        viewerId, following.createdAt(), following.id(), PageRequest.of(0, want + 1));
                boolean more = rows.size() > want;
                List<PostEntity> found = more ? rows.subList(0, want) : rows;
                posts.addAll(found);
                following = more ? new FeedCursor(found.getLast().getCreatedAt(), found.getLast().getId()) : null;
                slot += found.size();
            }
        }
        boolean hasMore = following != null || !suggestions.done();
        String next = hasMore ? new HomeCursor(following, suggestions, slot).encode() : null;
        return cursorPage(posts, suggested, size, next, viewerId);
    }

    @Override
    public PaginatedResponse<PostFeedResponse> getAllPostByUserId(int page, int size, String cursor, String username, UUID viewerId, boolean mediaOnly) {
        log.debug("FEED.USER.FETCH page={} size={} cursor={} username={} mediaOnly={}", page, size, cursor != null, username, mediaOnly);

        // checked first, so a bad request never costs a lookup
        FeedCursor after = cursor == null ? null : FeedCursor.decode(cursor);
        Pageable pageable = after == null ? Paging.of(page, size) : Paging.of(0, size);

        UserEntity user = userRepository.findActiveByUsername(username)
                .orElseThrow(() -> new BusinessException(GlobalMessage.USER_NOT_FOUND, HttpStatus.NOT_FOUND));

        if (userBlockRepository.existsBetween(viewerId, user.getId())) {
            throw new BusinessException(GlobalMessage.USER_NOT_FOUND, HttpStatus.NOT_FOUND);
        }

        if (after != null) {
            return afterCursor(size, viewerId, limit -> postPaginationRepository.findAllActivePostsByUserIdAfter(
                    user.getId(), mediaOnly, viewerId, after.createdAt(), after.id(), limit));
        }
        Page<PostEntity> postPage = postPaginationRepository.findAllActivePostsByUserId(pageable, user.getId(), mediaOnly, viewerId);
        return buildPaginatedResponse(postPage, viewerId);
    }

    /**
     * One page after a cursor. One row more than asked is read, which tells whether another page follows without a
     * count query.
     */
    private PaginatedResponse<PostFeedResponse> afterCursor(int size, UUID viewerId,
                                                            Function<Pageable, List<PostEntity>> query) {
        Paging.of(0, size);
        List<PostEntity> rows = query.apply(PageRequest.of(0, size + 1));
        boolean hasMore = rows.size() > size;
        List<PostEntity> posts = hasMore ? rows.subList(0, size) : rows;
        return cursorPage(posts, Set.of(), size, hasMore ? cursorOf(posts.getLast()) : null, viewerId);
    }

    // a page without totals (-1): it is the last one when no cursor follows
    @Override
    public PaginatedResponse<PostFeedResponse> searchPosts(String query, int size, String cursor, UUID viewerId) {
        SearchTerm term = SearchTerm.of(query);
        Paging.of(0, size);
        FeedCursor after = cursor == null
                ? new FeedCursor(LocalDateTime.now().plusDays(1), new UUID(-1L, -1L))
                : FeedCursor.decode(cursor);
        // the length, not the words: what people search for is theirs
        log.debug("POST.SEARCH termLength={} size={} cursor={} viewerId={}", term.value().length(), size, cursor != null, viewerId);

        String tsQuery = term.prefixTsQuery();
        if (tsQuery.isEmpty()) {
            // only punctuation: no word a caption could hold
            return cursorPage(List.of(), Set.of(), size, null, viewerId);
        }
        // one row more than the page tells whether another page follows
        List<PostSearchHit> hits = postPaginationRepository.searchPosts(tsQuery, viewerId, after.createdAt(), after.id(), size + 1);
        boolean hasMore = hits.size() > size;
        List<PostSearchHit> page = hasMore ? hits.subList(0, size) : hits;
        if (page.isEmpty()) {
            return cursorPage(List.of(), Set.of(), size, null, viewerId);
        }
        // loaded with their authors in one go; a post deleted or hidden since the search is left out
        Map<UUID, PostEntity> byId = postPaginationRepository
                .findRankedVisibleByIds(page.stream().map(PostSearchHit::getId).toList(), viewerId).stream()
                .collect(Collectors.toMap(PostEntity::getId, Function.identity()));
        List<PostEntity> posts = page.stream().map(hit -> byId.get(hit.getId())).filter(Objects::nonNull).toList();
        // the cursor is the last hit, found or not, so the next page never repeats this one
        PostSearchHit last = page.getLast();
        String next = hasMore ? new FeedCursor(last.getCreatedAt(), last.getId()).encode() : null;
        return cursorPage(posts, Set.of(), size, next, viewerId);
    }

    private PaginatedResponse<PostFeedResponse> cursorPage(List<PostEntity> posts, Set<UUID> suggestedIds, int size,
                                                           String nextCursor, UUID viewerId) {
        List<PostFeedResponse> content = toFeedResponses(posts, viewerId);
        content.stream().filter(post -> suggestedIds.contains(post.getId())).forEach(post -> post.setSuggested(true));
        return new PaginatedResponse<>(content, -1, size, -1, -1, nextCursor == null, nextCursor);
    }

    private static String cursorOf(PostEntity post) {
        return new FeedCursor(post.getCreatedAt(), post.getId()).encode();
    }

    /**
     * A taken down post stays in the list with its status so the client can filter on it. Its author also gets
     * the reason and keeps seeing his own caption and media; everybody else gets neither, so the content
     * cannot be read through the API.
     */
    private void applyModeration(PostFeedResponse response, PostEntity post, UUID viewerId) {
        response.setModerationStatus(post.getModerationStatus());
        if (post.getModerationStatus() != ModerationStatus.TAKEN_DOWN) {
            return;
        }
        response.setTakenDownAt(post.getModeratedAt());
        if (viewerId != null && viewerId.equals(post.getUser().getId())) {
            response.setTakedownReason(post.getModerationReason());
        } else {
            response.setCaption(null);
            response.setMedia(List.of());
        }
    }

    // a numbered page also hands out the cursor after its last post, so a client can switch to cursors from page 0
    private PaginatedResponse<PostFeedResponse> buildPaginatedResponse(Page<PostEntity> postPage, UUID statusUserId) {
        return new PaginatedResponse<>(
                toFeedResponses(postPage.getContent(), statusUserId),
                postPage.getNumber(),
                postPage.getSize(),
                postPage.getTotalElements(),
                postPage.getTotalPages(),
                postPage.isLast(),
                postPage.isLast() || postPage.isEmpty() ? null : cursorOf(postPage.getContent().getLast()));
    }

    @Override
    public PostFeedResponse getPostById(UUID postId, UUID viewerId) {
        log.debug("POST.FETCH postId={} viewerId={}", postId, viewerId);
        // deleted, banned author and blocked all answer like a post that does not exist
        PostEntity post = postPaginationRepository.findVisibleById(postId, viewerId)
                .orElseThrow(() -> new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND));
        return toFeedResponses(List.of(post), viewerId).getFirst();
    }

    private List<PostFeedResponse> toFeedResponses(List<PostEntity> posts, UUID statusUserId) {
        if (posts.isEmpty()) {
            return List.of();
        }
        List<UUID> postIds = posts.stream().map(PostEntity::getId).toList();
        Map<UUID, Long> likeCounts = likeRepository.countByPostIds(postIds).stream()
                .collect(Collectors.toMap(PostCountDTO::postId, PostCountDTO::count));
        Map<UUID, Long> commentCounts = commentRepository.countByPostIds(postIds, statusUserId).stream()
                .collect(Collectors.toMap(PostCountDTO::postId, PostCountDTO::count));
        Set<UUID> likedPostIds = new HashSet<>(likeRepository.findLikedPostIds(statusUserId, postIds));
        Map<UUID, List<PostMediaResponse>> mediaByPost = postMediaRepository
                .findByPostIdInOrderByPostIdAscPositionAsc(postIds).stream()
                .collect(Collectors.groupingBy(PostMediaEntity::getPostId,
                        Collectors.mapping(m -> new PostMediaResponse(
                                m.getId(), m.getMediaType(), m.getMediaKey(), m.getThumbnailKey()),
                                Collectors.toList())));
        // one presign per author, a page often holds several posts of the same person
        Map<UUID, String> profileImageUrls = new HashMap<>();

        return posts.stream().map(post -> {
            PostFeedResponse response = new PostFeedResponse(
                    post.getId(),
                    post.getUser().getUsername(),
                    post.getCaption(),
                    mediaByPost.getOrDefault(post.getId(), List.of()),
                    post.getCreatedAt(),
                    likeCounts.getOrDefault(post.getId(), 0L),
                    commentCounts.getOrDefault(post.getId(), 0L),
                    likedPostIds.contains(post.getId())
            );
            response.setUserId(post.getUser().getId());
            response.setProfileImageUrl(profileImageUrls.computeIfAbsent(post.getUser().getId(),
                    id -> profileImageUrlResolver.resolve(post.getUser().getProfileImage())));
            applyModeration(response, post, statusUserId);
            response.setMedia(response.getMedia().stream().map(this::presign).toList());
            return response;
        }).toList();
    }

    // the media still carries object keys here; a failed presign keeps the key so one bad object cannot break the feed
    private PostMediaResponse presign(PostMediaResponse media) {
        try {
            String thumbnail = media.thumbnailUrl() == null ? null : fileStorageService.getPresignUrl(media.thumbnailUrl());
            return new PostMediaResponse(media.id(), media.type(), fileStorageService.getPresignUrl(media.url()), thumbnail);
        } catch (Exception e) {
            log.error("POST.MEDIA.PRESIGN.FAILED objectKey={} reason={}", media.url(), e.getMessage());
            return media;
        }
    }
}
