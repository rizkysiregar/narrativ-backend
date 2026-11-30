package com.rizkysiregar.narrativ.feed.internal;

import com.rizkysiregar.narrativ.engagement.internal.CommentRepository;
import com.rizkysiregar.narrativ.social.internal.UserBlockRepository;
import com.rizkysiregar.narrativ.post.internal.PostMediaRepository;
import com.rizkysiregar.narrativ.engagement.internal.LikeRepository;
import com.rizkysiregar.narrativ.user.ProfileImageUrlResolver;
import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.common.web.PaginatedResponse;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import com.rizkysiregar.narrativ.post.ModerationStatus;
import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class PostFeedServiceTest {

    @Mock
    private PostPaginationRepository postPaginationRepository;
    @Mock
    private UserBlockRepository userBlockRepository;
    @Mock
    private PostMediaRepository postMediaRepository;
    @Mock
    private CommentRepository commentRepository;
    @Mock
    private UserRepository userRepository;
    @Mock
    private LikeRepository likeRepository;
    @Mock
    private FileStorageService fileStorageService;
    @Mock
    private ProfileImageUrlResolver profileImageUrlResolver;
    @Mock
    private RankedFeedService rankedFeedService;

    @InjectMocks
    private PostFeedServiceImpl postFeedService;

    private static PostMediaEntity media(UUID postId, int position, String key, MediaType type, String thumbnailKey) {
        return PostMediaEntity.builder().id(UUID.randomUUID()).postId(postId).position(position)
                .mediaKey(key).mediaType(type).thumbnailKey(thumbnailKey).createdAt(LocalDateTime.now()).build();
    }

    private static final LocalDateTime WINDOW_START = LocalDateTime.of(2026, 11, 11, 10, 0);

    // explore serves these posts from a ranking that holds more after them
    private void rankedPage(PostEntity... posts) {
        when(rankedFeedService.start(any(), any(), anyBoolean(), anyInt(), anyInt())).thenReturn(Optional.of(
                new RankedFeedService.Slice(List.of(posts), new RankedCursor(UUID.randomUUID(), posts.length, WINDOW_START), WINDOW_START)));
    }

    private static PostEntity post(UserEntity author, LocalDateTime createdAt) {
        return PostEntity.builder().id(UUID.randomUUID()).user(author).caption("c").createdAt(createdAt).build();
    }

    private static UserEntity someone() {
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername("u" + user.getId().toString().substring(0, 8));
        return user;
    }

    private UserEntity author(UUID userId) {
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");
        return user;
    }

    // ------------------------------------------------------------ takedown in the feed

    private PostEntity takenDownPost(UserEntity author) {
        return PostEntity.builder().id(UUID.randomUUID()).user(author).caption("secret caption")
                .createdAt(LocalDateTime.now())
                .moderationStatus(ModerationStatus.TAKEN_DOWN)
                .moderatedAt(Instant.parse("2026-11-08T01:00:00Z"))
                .moderationReason("melanggar aturan komunitas")
                .build();
    }

    // ------------------------------------------------------------ one post by id

    private UserEntity authorEntity() {
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        author.setUsername("author");
        return author;
    }

    // --- search ---

    private static PostSearchHit hit(PostEntity post) {
        return new PostSearchHit() {
            @Override
            public UUID getId() {
                return post.getId();
            }

            @Override
            public LocalDateTime getCreatedAt() {
                return post.getCreatedAt();
            }
        };
    }

    // --- home feed: followed posts with suggestions mixed in ---

    private static List<PostEntity> followedPosts(UserEntity author, LocalDateTime newest, int count) {
        return java.util.stream.IntStream.range(0, count)
                .mapToObj(i -> post(author, newest.minusMinutes(i))).toList();
    }

    private static RankedFeedService.Slice suggestionSlice(RankedCursor next, PostEntity... posts) {
        return new RankedFeedService.Slice(List.of(posts), next, WINDOW_START);
    }

    @Test
    void testExplorePosts_ReturnsPaginatedResponse() {
        // Arrange
        int page = 0;
        int size = 2;
        UUID userId = UUID.randomUUID();
        UserEntity alice = new UserEntity();
        alice.setUsername("alice");
        UserEntity bob = new UserEntity();
        bob.setUsername("bob");
        PostEntity p1 = PostEntity.builder().id(UUID.randomUUID()).user(alice).caption("hello")
                .createdAt(LocalDateTime.now()).build();
        PostEntity p2 = PostEntity.builder().id(UUID.randomUUID()).user(bob).caption("world")
                .createdAt(LocalDateTime.now().minusMinutes(1)).build();
        List<PostEntity> posts = List.of(p1, p2);
        RankedCursor next = new RankedCursor(UUID.randomUUID(), 2, WINDOW_START);
        when(rankedFeedService.start(RankedFeedService.Feed.EXPLORE, userId, false, 0, size))
                .thenReturn(Optional.of(new RankedFeedService.Slice(posts, next, WINDOW_START)));

        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(any())).thenReturn(List.of(
                media(p1.getId(), 0, "img1.jpg", MediaType.IMAGE, null),
                media(p2.getId(), 0, "img2.jpg", MediaType.IMAGE, null)));

        try {
            when(fileStorageService.getPresignUrl("img1.jpg")).thenReturn("img1.jpg");
            when(fileStorageService.getPresignUrl("img2.jpg")).thenReturn("img2.jpg");
        } catch (Exception e) {
            // do nothing
        }

        // Act
        PaginatedResponse<PostFeedResponse> response = postFeedService.getExplorePosts(page, size, userId, false);

        // Assert
        assertNotNull(response);
        assertEquals(size, response.getPageSize());
        assertEquals(posts.size(), response.getContent().size());
        // a ranked page has no totals; the next one is cut from the same ranking
        assertEquals(-1, response.getTotalElements());
        assertFalse(response.isLast());
        assertEquals(next.encode(), response.getNextCursor());
        // image url should be kept as is
        assertEquals("img1.jpg", response.getContent().get(0).getMedia().get(0).url());
        assertEquals("img2.jpg", response.getContent().get(1).getMedia().get(0).url());

        verify(postPaginationRepository, never()).findExplorePostsAfter(anyBoolean(), any(), any(), any(), any());
        verify(postPaginationRepository, never()).findFollowingPosts(any(Pageable.class), any(UUID.class));
    }

    @Test
    void feedCarriesTheAuthorsProfilePictureResolvedOncePerAuthor() {
        UUID viewerId = UUID.randomUUID();
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        author.setUsername("followed");
        author.setProfileImage(author.getId() + "/PROFILE_PICTURE/me.jpg");
        PostEntity first = PostEntity.builder().id(UUID.randomUUID()).user(author).caption("a").createdAt(LocalDateTime.now()).build();
        PostEntity second = PostEntity.builder().id(UUID.randomUUID()).user(author).caption("b").createdAt(LocalDateTime.now()).build();
        when(postPaginationRepository.findFollowingPostsAfter(eq(viewerId), any(), any(), any()))
                .thenReturn(List.of(first, second));
        when(profileImageUrlResolver.resolve(author.getProfileImage())).thenReturn("https://signed/me.jpg");

        PaginatedResponse<PostFeedResponse> response = postFeedService.getFollowingPosts(0, 10, viewerId);

        assertEquals("https://signed/me.jpg", response.getContent().get(0).getProfileImageUrl());
        assertEquals("https://signed/me.jpg", response.getContent().get(1).getProfileImageUrl());
        verify(profileImageUrlResolver, times(1)).resolve(author.getProfileImage());
    }

    @Test
    void numberedPageHandsOutTheCursorOfItsLastPost() {
        UUID viewerId = UUID.randomUUID();
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(author).caption("a")
                .createdAt(LocalDateTime.of(2026, 11, 18, 10, 0, 0, 123456000)).build();
        // a numbered page after the first: the followed posts only, as before
        PageRequest pageable = PageRequest.of(1, 1);
        when(postPaginationRepository.findFollowingPosts(pageable, viewerId))
                .thenReturn(new PageImpl<>(List.of(post), pageable, 5));

        PaginatedResponse<PostFeedResponse> response = postFeedService.getFollowingPosts(1, 1, viewerId);

        assertEquals(new FeedCursor(post.getCreatedAt(), post.getId()).encode(), response.getNextCursor());
    }

    @Test
    void cursorPageReadsOneRowMoreToKnowWhetherAnotherPageFollows() {
        UUID viewerId = UUID.randomUUID();
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        LocalDateTime now = LocalDateTime.of(2026, 11, 18, 10, 0);
        PostEntity p1 = PostEntity.builder().id(UUID.randomUUID()).user(author).caption("1").createdAt(now.minusMinutes(1)).build();
        PostEntity p2 = PostEntity.builder().id(UUID.randomUUID()).user(author).caption("2").createdAt(now.minusMinutes(2)).build();
        PostEntity p3 = PostEntity.builder().id(UUID.randomUUID()).user(author).caption("3").createdAt(now.minusMinutes(3)).build();
        FeedCursor after = new FeedCursor(now, UUID.randomUUID());
        when(postPaginationRepository.findFollowingPostsAfter(viewerId, after.createdAt(), after.id(), PageRequest.of(0, 3)))
                .thenReturn(List.of(p1, p2, p3));

        PaginatedResponse<PostFeedResponse> response = postFeedService.getFollowingPosts(0, 2, after.encode(), viewerId);

        assertEquals(2, response.getContent().size());
        assertFalse(response.isLast());
        assertEquals(-1, response.getTotalElements());
        assertEquals(new HomeCursor(new FeedCursor(p2.getCreatedAt(), p2.getId()), HomeCursor.Suggestions.NOT_STARTED, 2),
                HomeCursor.decode(response.getNextCursor()));
        verify(postPaginationRepository, never()).findFollowingPosts(any(), any());
    }

    @Test
    void lastCursorPageHasNoNextCursor() {
        UUID viewerId = UUID.randomUUID();
        FeedCursor after = new FeedCursor(LocalDateTime.now(), UUID.randomUUID());
        when(postPaginationRepository.findExplorePostsAfter(false, viewerId, after.createdAt(), after.id(), PageRequest.of(0, 11)))
                .thenReturn(List.of());

        PaginatedResponse<PostFeedResponse> response = postFeedService.getExplorePosts(0, 10, after.encode(), viewerId, false);

        assertTrue(response.isLast());
        assertNull(response.getNextCursor());
    }

    // ------------------------------------------------------------ ranked explore and home suggestions

    @Test
    void explore_whenTheRankingRunsOutTheOlderPostsFillThePageByDate() {
        UUID viewerId = UUID.randomUUID();
        UserEntity author = someone();
        PostEntity ranked = post(author, WINDOW_START.plusDays(1));
        PostEntity older1 = post(author, WINDOW_START.minusDays(1));
        PostEntity older2 = post(author, WINDOW_START.minusDays(2));
        when(rankedFeedService.start(RankedFeedService.Feed.EXPLORE, viewerId, false, 0, 2))
                .thenReturn(Optional.of(new RankedFeedService.Slice(List.of(ranked), null, WINDOW_START)));
        // strictly below the ranked window, one row more than the room left
        when(postPaginationRepository.findExplorePostsAfter(false, viewerId, WINDOW_START, new UUID(0L, 0L), PageRequest.of(0, 2)))
                .thenReturn(List.of(older1, older2));

        PaginatedResponse<PostFeedResponse> response = postFeedService.getExplorePosts(0, 2, viewerId, false);

        assertEquals(List.of(ranked.getId(), older1.getId()), response.getContent().stream().map(PostFeedResponse::getId).toList());
        assertFalse(response.isLast());
        assertEquals(new FeedCursor(older1.getCreatedAt(), older1.getId()).encode(), response.getNextCursor());
    }

    @Test
    void explore_aRankedCursorGoesOnWithTheSameRanking() {
        UUID viewerId = UUID.randomUUID();
        RankedCursor cursor = new RankedCursor(UUID.randomUUID(), 10, WINDOW_START);
        RankedCursor next = new RankedCursor(cursor.snapshotId(), 20, WINDOW_START);
        PostEntity post = post(someone(), WINDOW_START.plusDays(1));
        when(rankedFeedService.resume(cursor, viewerId, 10))
                .thenReturn(Optional.of(new RankedFeedService.Slice(List.of(post), next, WINDOW_START)));

        PaginatedResponse<PostFeedResponse> response = postFeedService.getExplorePosts(0, 10, cursor.encode(), viewerId, false);

        assertEquals(post.getId(), response.getContent().getFirst().getId());
        assertEquals(next.encode(), response.getNextCursor());
        verify(rankedFeedService, never()).start(any(), any(), anyBoolean(), anyInt(), anyInt());
    }

    @Test
    void explore_anExpiredRankingGoesOnByDateBelowIt() {
        UUID viewerId = UUID.randomUUID();
        RankedCursor cursor = new RankedCursor(UUID.randomUUID(), 10, WINDOW_START);
        when(rankedFeedService.resume(cursor, viewerId, 10)).thenReturn(Optional.empty());

        PaginatedResponse<PostFeedResponse> response = postFeedService.getExplorePosts(0, 10, cursor.encode(), viewerId, false);

        assertTrue(response.isLast());
        // nothing of the ranking can come again: only posts older than its window
        verify(postPaginationRepository).findExplorePostsAfter(false, viewerId, WINDOW_START, new UUID(0L, 0L), PageRequest.of(0, 11));
    }

    @Test
    void explore_withoutRedisFallsBackToTheDateOrder() {
        UUID viewerId = UUID.randomUUID();
        PostEntity post = post(someone(), LocalDateTime.now());
        when(rankedFeedService.start(RankedFeedService.Feed.EXPLORE, viewerId, false, 0, 10)).thenReturn(Optional.empty());
        when(postPaginationRepository.findExplorePostsAfter(eq(false), eq(viewerId), any(), any(), eq(PageRequest.of(0, 11))))
                .thenReturn(List.of(post));

        PaginatedResponse<PostFeedResponse> response = postFeedService.getExplorePosts(0, 10, viewerId, false);

        assertEquals(post.getId(), response.getContent().getFirst().getId());
        assertTrue(response.isLast());
    }

    @Test
    void explore_aNumberedPageIsCutFurtherIntoAFreshRanking() {
        UUID viewerId = UUID.randomUUID();
        when(rankedFeedService.start(RankedFeedService.Feed.EXPLORE, viewerId, false, 20, 10))
                .thenReturn(Optional.of(new RankedFeedService.Slice(List.of(), null, WINDOW_START)));

        postFeedService.getExplorePosts(2, 10, viewerId, false);

        verify(rankedFeedService).start(RankedFeedService.Feed.EXPLORE, viewerId, false, 20, 10);
    }

    @Test
    void home_aNumberedPageAfterTheFirstGetsNoSuggestions() {
        UUID viewerId = UUID.randomUUID();
        PageRequest pageable = PageRequest.of(1, 10);
        when(postPaginationRepository.findFollowingPosts(pageable, viewerId)).thenReturn(Page.empty(pageable));

        PaginatedResponse<PostFeedResponse> response = postFeedService.getFollowingPosts(1, 10, viewerId);

        assertTrue(response.isLast());
        verifyNoInteractions(rankedFeedService);
    }

    @Test
    void aMangledCursorIsABadRequest() {
        UUID viewerId = UUID.randomUUID();
        BusinessException ex = assertThrows(BusinessException.class,
                () -> postFeedService.getFollowingPosts(0, 10, "not-a-cursor", viewerId));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getHttpStatus());
        verifyNoInteractions(postPaginationRepository);
    }

    @Test
    void testFollowingPosts_InvalidPaginationRejected() {
        UUID viewerId = UUID.randomUUID();
        assertThrows(BusinessException.class, () -> postFeedService.getFollowingPosts(-1, 10, viewerId));
        assertThrows(BusinessException.class, () -> postFeedService.getFollowingPosts(0, 0, viewerId));
        assertThrows(BusinessException.class, () -> postFeedService.getFollowingPosts(0, 101, viewerId));
        verifyNoInteractions(postPaginationRepository);
    }

    @Test
    void testGetAllPostByUserId_Success() {
        // Arrange
        int page = 0;
        int size = 2;
        String username = "testuser";
        UUID userId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername(username);
        UUID viewerId = UUID.randomUUID();

        PostEntity p1 = PostEntity.builder().id(UUID.randomUUID()).user(user).caption("hello")
                .createdAt(LocalDateTime.now()).build();
        List<PostEntity> posts = List.of(p1);
        Page<PostEntity> postPage = new PageImpl<>(posts, PageRequest.of(page, size), posts.size());

        when(userRepository.findActiveByUsername(username)).thenReturn(Optional.of(user));
        when(postPaginationRepository.findAllActivePostsByUserId(any(Pageable.class), eq(userId), eq(false), any()))
                .thenReturn(postPage);
        when(likeRepository.findLikedPostIds(viewerId, List.of(p1.getId())))
                .thenReturn(List.of(p1.getId()));

        // Act
        PaginatedResponse<PostFeedResponse> response = postFeedService.getAllPostByUserId(page, size, username, viewerId, false);

        // Assert
        assertNotNull(response);
        assertEquals(username, response.getContent().get(0).getUsername());
        assertTrue(response.getContent().get(0).isLiked());
        verify(userRepository).findActiveByUsername(username);
        verify(postPaginationRepository).findAllActivePostsByUserId(any(Pageable.class), eq(userId), eq(false), any());
    }

    @Test
    void testGetAllPostByUserId_UserNotFound_ThrowsBusinessException() {
        // Arrange
        String username = "nouser";
        when(userRepository.findActiveByUsername(username)).thenReturn(Optional.empty());

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class,
                () -> postFeedService.getAllPostByUserId(0, 10, username, UUID.randomUUID(), false));
        assertEquals(GlobalMessage.USER_NOT_FOUND.getMessage(), ex.getMessage());
    }

    @Test
    void testMediaOnly_PassedToRepository() {
        UUID viewerId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(UUID.randomUUID());
        user.setUsername("author");
        when(userRepository.findActiveByUsername("author")).thenReturn(Optional.of(user));
        when(rankedFeedService.start(RankedFeedService.Feed.EXPLORE, viewerId, true, 0, 10))
                .thenReturn(Optional.of(new RankedFeedService.Slice(List.of(), null, WINDOW_START)));
        when(postPaginationRepository.findAllActivePostsByUserId(any(Pageable.class), eq(user.getId()), eq(true), any()))
                .thenReturn(Page.empty(PageRequest.of(0, 10)));

        postFeedService.getExplorePosts(0, 10, viewerId, true);
        postFeedService.getAllPostByUserId(0, 10, "author", viewerId, true);

        verify(postPaginationRepository).findExplorePostsAfter(true, viewerId, WINDOW_START, new UUID(0L, 0L), PageRequest.of(0, 11));
        verify(postPaginationRepository).findAllActivePostsByUserId(any(Pageable.class), eq(user.getId()), eq(true), any());
    }

    @Test
    void feed_captionOnlyPost_hasEmptyMedia() throws Exception {
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        author.setUsername("author");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(author).caption("hello")
                .createdAt(LocalDateTime.now()).build();
        rankedPage(post);

        PostFeedResponse item = postFeedService.getExplorePosts(0, 10, UUID.randomUUID(), false).getContent().get(0);

        assertTrue(item.getMedia().isEmpty());
        verify(fileStorageService, never()).getPresignUrl(any());
    }

    @Test
    void feed_takenDownPost_isListedWithStatusButWithoutContentForOtherUsers() throws Exception {
        UUID viewerId = UUID.randomUUID();
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        author.setUsername("author");
        PostEntity post = takenDownPost(author);
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(any()))
                .thenReturn(List.of(media(post.getId(), 0, "media.jpg", MediaType.VIDEO, "thumb.jpg")));
        // explore leaves taken down posts out; the home feed lists them
        when(postPaginationRepository.findFollowingPostsAfter(eq(viewerId), any(), any(), any()))
                .thenReturn(List.of(post));

        PostFeedResponse item = postFeedService.getFollowingPosts(0, 10, viewerId).getContent().get(0);

        assertEquals(ModerationStatus.TAKEN_DOWN, item.getModerationStatus());
        assertEquals(Instant.parse("2026-11-08T01:00:00Z"), item.getTakenDownAt());
        assertNull(item.getTakedownReason());
        assertNull(item.getCaption());
        assertTrue(item.getMedia().isEmpty());
        verify(fileStorageService, never()).getPresignUrl(any());
    }

    @Test
    void feed_takenDownPost_authorStillSeesHisContentAndTheReason() throws Exception {
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        author.setUsername("author");
        PostEntity post = takenDownPost(author);
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(any()))
                .thenReturn(List.of(media(post.getId(), 0, "media.jpg", MediaType.VIDEO, "thumb.jpg")));
        when(postPaginationRepository.findAllActivePostsByUserId(any(Pageable.class), eq(author.getId()), eq(false), any()))
                .thenReturn(new PageImpl<>(List.of(post), PageRequest.of(0, 10), 1));
        when(userRepository.findActiveByUsername("author")).thenReturn(Optional.of(author));
        when(fileStorageService.getPresignUrl("media.jpg")).thenReturn("signed-media");
        when(fileStorageService.getPresignUrl("thumb.jpg")).thenReturn("signed-thumb");

        PostFeedResponse item = postFeedService.getAllPostByUserId(0, 10, "author", author.getId(), false).getContent().get(0);

        assertEquals(ModerationStatus.TAKEN_DOWN, item.getModerationStatus());
        assertEquals("melanggar aturan komunitas", item.getTakedownReason());
        assertEquals("secret caption", item.getCaption());
        assertEquals("signed-media", item.getMedia().get(0).url());
        assertEquals("signed-thumb", item.getMedia().get(0).thumbnailUrl());
    }

    @Test
    void feed_activePost_hasActiveStatusAndNoTakedownFields() throws Exception {
        UserEntity author = new UserEntity();
        author.setId(UUID.randomUUID());
        author.setUsername("author");
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(author).caption("hello")
                .createdAt(LocalDateTime.now()).build();
        rankedPage(post);
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(any()))
                .thenReturn(List.of(media(post.getId(), 0, "img.jpg", MediaType.IMAGE, null)));
        when(fileStorageService.getPresignUrl("img.jpg")).thenReturn("signed-img");

        PostFeedResponse item = postFeedService.getExplorePosts(0, 10, UUID.randomUUID(), false).getContent().get(0);

        assertEquals(ModerationStatus.ACTIVE, item.getModerationStatus());
        assertNull(item.getTakedownReason());
        assertNull(item.getTakenDownAt());
        assertEquals("hello", item.getCaption());
        assertEquals("signed-img", item.getMedia().get(0).url());
    }

    @Test
    void feedsRejectAPageOrSizeOutsideTheLimitsWithoutTouchingTheDatabase() {
        UUID userId = UUID.randomUUID();

        assertThrows(BusinessException.class, () -> postFeedService.getExplorePosts(-1, 10, userId, false));
        assertThrows(BusinessException.class, () -> postFeedService.getExplorePosts(0, 0, userId, false));
        assertThrows(BusinessException.class, () -> postFeedService.getExplorePosts(0, 51, userId, false));
        assertThrows(BusinessException.class, () -> postFeedService.getFollowingPosts(0, 51, userId));
        assertThrows(BusinessException.class, () -> postFeedService.getAllPostByUserId(-1, 10, "someone", userId, false));
        assertThrows(BusinessException.class, () -> postFeedService.getAllPostByUserId(0, 100000, "someone", userId, false));
        verifyNoInteractions(postPaginationRepository, userRepository, rankedFeedService);
    }

    @Test
    void getPostById_returnsAMediaPostWithCountsAndPresignedMedia() throws Exception {
        UUID viewerId = UUID.randomUUID();
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(authorEntity()).caption("hello")
                .createdAt(LocalDateTime.now()).build();
        when(postPaginationRepository.findVisibleById(post.getId(), viewerId)).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(any()))
                .thenReturn(List.of(media(post.getId(), 0, "img.jpg", MediaType.IMAGE, null)));
        when(fileStorageService.getPresignUrl("img.jpg")).thenReturn("signed-img");

        PostFeedResponse item = postFeedService.getPostById(post.getId(), viewerId);

        assertEquals(post.getId(), item.getId());
        assertEquals("author", item.getUsername());
        assertEquals("hello", item.getCaption());
        assertEquals("signed-img", item.getMedia().get(0).url());
        assertEquals(ModerationStatus.ACTIVE, item.getModerationStatus());
    }

    @Test
    void getPostById_returnsACaptionOnlyPostWithoutMedia() throws Exception {
        UUID viewerId = UUID.randomUUID();
        PostEntity post = PostEntity.builder().id(UUID.randomUUID()).user(authorEntity()).caption("just words")
                .createdAt(LocalDateTime.now()).build();
        when(postPaginationRepository.findVisibleById(post.getId(), viewerId)).thenReturn(Optional.of(post));

        PostFeedResponse item = postFeedService.getPostById(post.getId(), viewerId);

        assertEquals("just words", item.getCaption());
        assertTrue(item.getMedia().isEmpty());
        verify(fileStorageService, never()).getPresignUrl(any());
    }

    @Test
    void getPostById_aPostTheViewerCannotSeeIsNotFound() {
        UUID postId = UUID.randomUUID();
        UUID viewerId = UUID.randomUUID();
        when(postPaginationRepository.findVisibleById(postId, viewerId)).thenReturn(Optional.empty());

        BusinessException error = assertThrows(BusinessException.class, () -> postFeedService.getPostById(postId, viewerId));

        assertEquals(HttpStatus.NOT_FOUND, error.getHttpStatus());
    }

    @Test
    void getPostById_takenDownPostHidesItsContentFromOthers() {
        PostEntity post = takenDownPost(authorEntity());
        UUID viewerId = UUID.randomUUID();
        when(postPaginationRepository.findVisibleById(post.getId(), viewerId)).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(any()))
                .thenReturn(List.of(media(post.getId(), 0, "media.jpg", MediaType.IMAGE, null)));

        PostFeedResponse item = postFeedService.getPostById(post.getId(), viewerId);

        assertEquals(ModerationStatus.TAKEN_DOWN, item.getModerationStatus());
        assertNull(item.getCaption());
        assertNull(item.getTakedownReason());
        assertTrue(item.getMedia().isEmpty());
    }

    @Test
    void getPostById_takenDownPostShowsTheAuthorHisContentAndTheReason() throws Exception {
        UserEntity author = authorEntity();
        PostEntity post = takenDownPost(author);
        when(postPaginationRepository.findVisibleById(post.getId(), author.getId())).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(any()))
                .thenReturn(List.of(media(post.getId(), 0, "media.jpg", MediaType.IMAGE, null)));
        when(fileStorageService.getPresignUrl("media.jpg")).thenReturn("signed-media");

        PostFeedResponse item = postFeedService.getPostById(post.getId(), author.getId());

        assertEquals("secret caption", item.getCaption());
        assertEquals("melanggar aturan komunitas", item.getTakedownReason());
        assertEquals("signed-media", item.getMedia().get(0).url());
    }

    @Test
    void searchPosts_asksForThePrefixOfEveryWordAndKeepsTheOrderOfTheHits() {
        UUID viewerId = UUID.randomUUID();
        UserEntity author = someone();
        PostEntity newer = post(author, LocalDateTime.of(2026, 11, 20, 10, 0));
        PostEntity older = post(author, LocalDateTime.of(2026, 11, 19, 10, 0));
        when(postPaginationRepository.searchPosts(eq("kopi:* & susu:*"), eq(viewerId), any(), any(), eq(11)))
                .thenReturn(List.of(hit(newer), hit(older)));
        // the visible posts come back in no particular order
        when(postPaginationRepository.findRankedVisibleByIds(List.of(newer.getId(), older.getId()), viewerId))
                .thenReturn(List.of(older, newer));

        PaginatedResponse<PostFeedResponse> result = postFeedService.searchPosts(" Kopi #susu ", 10, null, viewerId);

        assertEquals(List.of(newer.getId(), older.getId()), result.getContent().stream().map(PostFeedResponse::getId).toList());
        assertTrue(result.isLast());
        assertNull(result.getNextCursor());
    }

    @Test
    void searchPosts_aFullPageEndsWithTheCursorOfItsLastHit() {
        UUID viewerId = UUID.randomUUID();
        UserEntity author = someone();
        PostEntity first = post(author, LocalDateTime.of(2026, 11, 20, 10, 0));
        PostEntity second = post(author, LocalDateTime.of(2026, 11, 19, 10, 0));
        PostEntity beyond = post(author, LocalDateTime.of(2026, 11, 18, 10, 0));
        when(postPaginationRepository.searchPosts(anyString(), eq(viewerId), any(), any(), eq(3)))
                .thenReturn(List.of(hit(first), hit(second), hit(beyond)));
        // the last hit of the page was deleted in between: it is left out, the cursor still points past it
        when(postPaginationRepository.findRankedVisibleByIds(List.of(first.getId(), second.getId()), viewerId))
                .thenReturn(List.of(first));

        PaginatedResponse<PostFeedResponse> result = postFeedService.searchPosts("coffee", 2, null, viewerId);

        assertEquals(List.of(first.getId()), result.getContent().stream().map(PostFeedResponse::getId).toList());
        assertFalse(result.isLast());
        assertEquals(new FeedCursor(second.getCreatedAt(), second.getId()).encode(), result.getNextCursor());
    }

    @Test
    void searchPosts_goesOnAfterTheCursor() {
        UUID viewerId = UUID.randomUUID();
        FeedCursor cursor = new FeedCursor(LocalDateTime.of(2026, 11, 19, 10, 0), UUID.randomUUID());
        when(postPaginationRepository.searchPosts("coffee:*", viewerId, cursor.createdAt(), cursor.id(), 11))
                .thenReturn(List.of());

        PaginatedResponse<PostFeedResponse> result = postFeedService.searchPosts("coffee", 10, cursor.encode(), viewerId);

        assertTrue(result.getContent().isEmpty());
        assertTrue(result.isLast());
        verify(postPaginationRepository, never()).findRankedVisibleByIds(any(), any());
    }

    @Test
    void searchPosts_onlyPunctuationFindsNothingWithoutAQuery() {
        PaginatedResponse<PostFeedResponse> result = postFeedService.searchPosts("#!?", 10, null, UUID.randomUUID());

        assertTrue(result.getContent().isEmpty());
        verify(postPaginationRepository, never()).searchPosts(any(), any(), any(), any(), anyInt());
    }

    @Test
    void searchPosts_aTermOfOneLetterIsABadRequest() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> postFeedService.searchPosts("k", 10, null, UUID.randomUUID()));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getHttpStatus());
    }

    @Test
    void searchPosts_aPageTooLargeIsABadRequest() {
        BusinessException ex = assertThrows(BusinessException.class,
                () -> postFeedService.searchPosts("coffee", 51, null, UUID.randomUUID()));
        assertEquals(HttpStatus.BAD_REQUEST, ex.getHttpStatus());
    }

    @Test
    void home_theFirstPageIsFollowedPostsOnlyWhileTheirTurnLasts() {
        UUID viewerId = UUID.randomUUID();
        List<PostEntity> rows = followedPosts(someone(), LocalDateTime.of(2026, 11, 20, 10, 0), 11);
        when(postPaginationRepository.findFollowingPostsAfter(eq(viewerId), any(), any(), eq(PageRequest.of(0, 11))))
                .thenReturn(rows);

        PaginatedResponse<PostFeedResponse> page = postFeedService.getFollowingPosts(0, 10, viewerId);

        assertEquals(10, page.getContent().size());
        assertTrue(page.getContent().stream().noneMatch(PostFeedResponse::isSuggested));
        assertEquals(-1, page.getTotalElements());
        HomeCursor next = HomeCursor.decode(page.getNextCursor());
        assertEquals(new FeedCursor(rows.get(9).getCreatedAt(), rows.get(9).getId()), next.following());
        assertEquals(10, next.slot());
        assertEquals(HomeCursor.Suggestions.NOT_STARTED, next.suggestions());
        // the suggestions are not ranked before their turn
        verifyNoInteractions(rankedFeedService);
    }

    @Test
    void home_afterTenFollowedPostsComeThreeSuggestionsThenTheFollowedPostsGoOn() {
        UUID viewerId = UUID.randomUUID();
        UserEntity author = someone();
        FeedCursor after = new FeedCursor(LocalDateTime.of(2026, 11, 20, 10, 0), UUID.randomUUID());
        RankedCursor ranking = new RankedCursor(UUID.randomUUID(), 3, WINDOW_START);
        PostEntity s1 = post(someone(), LocalDateTime.now());
        PostEntity s2 = post(someone(), LocalDateTime.now());
        PostEntity s3 = post(someone(), LocalDateTime.now());
        when(rankedFeedService.start(RankedFeedService.Feed.SUGGESTIONS, viewerId, false, 0, 3))
                .thenReturn(Optional.of(suggestionSlice(ranking, s1, s2, s3)));
        List<PostEntity> rows = followedPosts(author, after.createdAt().minusMinutes(1), 8);
        when(postPaginationRepository.findFollowingPostsAfter(viewerId, after.createdAt(), after.id(), PageRequest.of(0, 8)))
                .thenReturn(rows);

        PaginatedResponse<PostFeedResponse> page = postFeedService.getFollowingPosts(0, 10,
                new HomeCursor(after, HomeCursor.Suggestions.NOT_STARTED, 10).encode(), viewerId);

        List<Boolean> marks = page.getContent().stream().map(PostFeedResponse::isSuggested).toList();
        assertEquals(List.of(true, true, true, false, false, false, false, false, false, false), marks);
        HomeCursor next = HomeCursor.decode(page.getNextCursor());
        assertEquals(7, next.slot());
        assertEquals(ranking, next.suggestions().ranking());
        assertEquals(rows.get(6).getId(), next.following().id());
    }

    @Test
    void home_aRoundCutByThePageEndGoesOnOnTheNextPage() {
        UUID viewerId = UUID.randomUUID();
        FeedCursor after = new FeedCursor(LocalDateTime.of(2026, 11, 20, 10, 0), UUID.randomUUID());
        RankedCursor ranking = new RankedCursor(UUID.randomUUID(), 4, WINDOW_START);
        RankedCursor further = new RankedCursor(ranking.snapshotId(), 6, WINDOW_START);
        when(rankedFeedService.resume(ranking, viewerId, 2))
                .thenReturn(Optional.of(suggestionSlice(further, post(someone(), LocalDateTime.now()), post(someone(), LocalDateTime.now()))));
        when(postPaginationRepository.findFollowingPostsAfter(viewerId, after.createdAt(), after.id(), PageRequest.of(0, 3)))
                .thenReturn(followedPosts(someone(), after.createdAt().minusMinutes(1), 3));

        // one suggestion of the round was on the last page
        PaginatedResponse<PostFeedResponse> page = postFeedService.getFollowingPosts(0, 4,
                new HomeCursor(after, HomeCursor.Suggestions.at(ranking), 11).encode(), viewerId);

        assertEquals(List.of(true, true, false, false), page.getContent().stream().map(PostFeedResponse::isSuggested).toList());
        assertEquals(2, HomeCursor.decode(page.getNextCursor()).slot());
    }

    @Test
    void home_whenTheFollowedPostsRunOutSuggestionsFillThePage() {
        UUID viewerId = UUID.randomUUID();
        List<PostEntity> rows = followedPosts(someone(), LocalDateTime.of(2026, 11, 20, 10, 0), 2);
        when(postPaginationRepository.findFollowingPostsAfter(eq(viewerId), any(), any(), eq(PageRequest.of(0, 11))))
                .thenReturn(rows);
        RankedCursor ranking = new RankedCursor(UUID.randomUUID(), 8, WINDOW_START);
        PostEntity[] suggestionsFound = followedPosts(someone(), LocalDateTime.now(), 8).toArray(PostEntity[]::new);
        when(rankedFeedService.start(RankedFeedService.Feed.SUGGESTIONS, viewerId, false, 0, 8))
                .thenReturn(Optional.of(suggestionSlice(ranking, suggestionsFound)));

        PaginatedResponse<PostFeedResponse> page = postFeedService.getFollowingPosts(0, 10, viewerId);

        assertEquals(10, page.getContent().size());
        assertEquals(2, page.getContent().stream().filter(post -> !post.isSuggested()).count());
        HomeCursor next = HomeCursor.decode(page.getNextCursor());
        assertNull(next.following());
        assertEquals(ranking, next.suggestions().ranking());
        assertFalse(page.isLast());
    }

    @Test
    void home_somebodyWhoFollowsNobodyGetsSuggestionsAtOnce() {
        UUID viewerId = UUID.randomUUID();
        when(postPaginationRepository.findFollowingPostsAfter(eq(viewerId), any(), any(), any())).thenReturn(List.of());
        PostEntity suggestion = post(someone(), LocalDateTime.now());
        when(rankedFeedService.start(RankedFeedService.Feed.SUGGESTIONS, viewerId, false, 0, 10))
                .thenReturn(Optional.of(suggestionSlice(null, suggestion)));

        PaginatedResponse<PostFeedResponse> page = postFeedService.getFollowingPosts(0, 10, viewerId);

        assertEquals(List.of(suggestion.getId()), page.getContent().stream().map(PostFeedResponse::getId).toList());
        assertTrue(page.getContent().getFirst().isSuggested());
        // both sources are used up
        assertTrue(page.isLast());
        assertNull(page.getNextCursor());
    }

    @Test
    void home_withoutSuggestionsTheFollowedPostsFillEveryPage() {
        UUID viewerId = UUID.randomUUID();
        FeedCursor after = new FeedCursor(LocalDateTime.of(2026, 11, 20, 10, 0), UUID.randomUUID());
        // no Redis: no ranking
        when(rankedFeedService.start(any(), any(), anyBoolean(), anyInt(), anyInt())).thenReturn(Optional.empty());
        List<PostEntity> rows = followedPosts(someone(), after.createdAt().minusMinutes(1), 11);
        when(postPaginationRepository.findFollowingPostsAfter(viewerId, after.createdAt(), after.id(), PageRequest.of(0, 11)))
                .thenReturn(rows);

        PaginatedResponse<PostFeedResponse> page = postFeedService.getFollowingPosts(0, 10,
                new HomeCursor(after, HomeCursor.Suggestions.NOT_STARTED, 10).encode(), viewerId);

        assertEquals(10, page.getContent().size());
        assertTrue(page.getContent().stream().noneMatch(PostFeedResponse::isSuggested));
        HomeCursor next = HomeCursor.decode(page.getNextCursor());
        assertTrue(next.suggestions().done());
        assertFalse(page.isLast());
    }

    @Test
    void home_anExpiredRankingEndsTheSuggestionsAndTheFeedIfNothingElseIsLeft() {
        UUID viewerId = UUID.randomUUID();
        RankedCursor ranking = new RankedCursor(UUID.randomUUID(), 10, WINDOW_START);
        when(rankedFeedService.resume(ranking, viewerId, 10)).thenReturn(Optional.empty());

        PaginatedResponse<PostFeedResponse> page = postFeedService.getFollowingPosts(0, 10,
                new HomeCursor(null, HomeCursor.Suggestions.at(ranking), 0).encode(), viewerId);

        assertTrue(page.getContent().isEmpty());
        assertTrue(page.isLast());
    }

    @Test
    void home_aDateCursorOfTheOldHomeFeedGoesOnInTheFollowedPosts() {
        UUID viewerId = UUID.randomUUID();
        FeedCursor old = new FeedCursor(LocalDateTime.of(2026, 11, 20, 10, 0), UUID.randomUUID());
        when(postPaginationRepository.findFollowingPostsAfter(viewerId, old.createdAt(), old.id(), PageRequest.of(0, 11)))
                .thenReturn(followedPosts(someone(), old.createdAt().minusMinutes(1), 11));

        PaginatedResponse<PostFeedResponse> page = postFeedService.getFollowingPosts(0, 10, old.encode(), viewerId);

        assertEquals(10, page.getContent().size());
        verifyNoInteractions(rankedFeedService);
    }

    @Test
    void home_aRankedCursorOfTheOldHomeFeedGoesOnInTheSuggestions() {
        UUID viewerId = UUID.randomUUID();
        RankedCursor old = new RankedCursor(UUID.randomUUID(), 10, WINDOW_START);
        PostEntity suggestion = post(someone(), LocalDateTime.now());
        when(rankedFeedService.resume(old, viewerId, 10)).thenReturn(Optional.of(suggestionSlice(null, suggestion)));

        PaginatedResponse<PostFeedResponse> page = postFeedService.getFollowingPosts(0, 10, old.encode(), viewerId);

        assertTrue(page.getContent().getFirst().isSuggested());
        assertTrue(page.isLast());
        verify(postPaginationRepository, never()).findFollowingPostsAfter(any(), any(), any(), any());
    }

    @Test
    void home_theFeedCarriesTheViewersLikesAndPresignedMedia() throws Exception {
        UUID viewerId = UUID.randomUUID();
        UserEntity author = someone();
        author.setUsername("followed");
        PostEntity post = post(author, LocalDateTime.now());
        when(postPaginationRepository.findFollowingPostsAfter(eq(viewerId), any(), any(), any())).thenReturn(List.of(post));
        when(rankedFeedService.start(any(), any(), anyBoolean(), anyInt(), anyInt())).thenReturn(Optional.empty());
        when(postMediaRepository.findByPostIdInOrderByPostIdAscPositionAsc(any()))
                .thenReturn(List.of(media(post.getId(), 0, "image.jpg", MediaType.IMAGE, null)));
        when(likeRepository.findLikedPostIds(viewerId, List.of(post.getId()))).thenReturn(List.of(post.getId()));
        when(fileStorageService.getPresignUrl("image.jpg")).thenReturn("signed-image.jpg");

        PaginatedResponse<PostFeedResponse> page = postFeedService.getFollowingPosts(0, 10, viewerId);

        assertEquals("followed", page.getContent().getFirst().getUsername());
        assertEquals("signed-image.jpg", page.getContent().getFirst().getMedia().getFirst().url());
        assertTrue(page.getContent().getFirst().isLiked());
    }
}
