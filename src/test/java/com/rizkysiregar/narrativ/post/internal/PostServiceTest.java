package com.rizkysiregar.narrativ.post.internal;

import com.rizkysiregar.narrativ.user.UserQueries;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.post.events.PostCreatedEvent;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.storage.ObjectStat;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.common.util.Operation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class PostServiceTest {

    @Mock
    private MediaCleanupService mediaCleanupService;
    @Mock
    private PostCrudRepository postCrudRepository;
    @Mock
    private PostMediaRepository postMediaRepository;
    @Mock
    private UserQueries userQueries;
    @Mock
    private FileStorageService fileStorageService;
    @Mock
    private PostEventPublisher postEventPublisher;

    @Spy
    private Clock clock = Clock.systemDefaultZone();

    @InjectMocks
    private PostServiceImpl postService;

    private static PostMediaEntity media(UUID postId, int position, String key, MediaType type, String thumbnailKey) {
        return PostMediaEntity.builder().id(UUID.randomUUID()).postId(postId).position(position)
                .mediaKey(key).mediaType(type).thumbnailKey(thumbnailKey).createdAt(LocalDateTime.now()).build();
    }

    // explore serves these posts from a ranking that holds more after them

    private static PostEntity post(UserEntity author, LocalDateTime createdAt) {
        return PostEntity.builder().id(UUID.randomUUID()).user(author).caption("c").createdAt(createdAt).build();
    }

    private static AddPostRequest request(String caption, String... mediaKeys) {
        return AddPostRequest.builder().caption(caption).mediaKeys(List.of(mediaKeys)).build();
    }

    private UserEntity author(UUID userId) {
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");
        return user;
    }

    // ------------------------------------------------------------ takedown in the feed

    // ------------------------------------------------------------ one post by id

    // --- search ---

    // --- home feed: followed posts with suggestions mixed in ---

    @Test
    void addNewPost_isRefusedWhenTheSizeCannotBeChecked() {
        UUID userId = UUID.randomUUID();
        String objectKey = userId + "/POST_FEED/" + UUID.randomUUID() + ".jpg";
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(author(userId)));
        when(fileStorageService.statObject(objectKey))
                .thenThrow(new BusinessException(GlobalMessage.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR));

        BusinessException ex = assertThrows(BusinessException.class,
                () -> postService.addNewPost(userId, request("caption", objectKey)));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, ex.getHttpStatus());
        verify(fileStorageService, times(3)).statObject(objectKey);
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void testCreateUploadUrl_Success() throws Exception {
        // Arrange
        UUID userId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");

        when(userQueries.findActiveById(userId))
                .thenReturn(Optional.of(user));
        when(fileStorageService.getPresignUploadUrl(anyString(), eq("video/mp4")))
                .thenReturn("http://minio/presigned-url");

        // Act
        CreatePostUploadUrlResponse response = postService.createUploadUrl(
                userId, CreatePostUploadUrlRequest.builder().contentType("video/mp4").build());

        // Assert
        assertNotNull(response);
        assertEquals("http://minio/presigned-url", response.getPresignedUrl());
        assertTrue(response.getObjectKey().startsWith(userId + "/POST_FEED/"));
        assertTrue(response.getObjectKey().endsWith(".mp4"));
        assertEquals(900L, response.getExpiresInSeconds());
        // a video's POST form is capped at 50 MB by storage itself
        verify(fileStorageService).getPresignUploadForm(response.getObjectKey(), "video/mp4", 50L * 1024 * 1024);
        verify(fileStorageService).getPresignUploadUrl(eq(response.getObjectKey()), eq("video/mp4"));
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"image/avif", "image/svg+xml", "image/heic", "image/", "text/html"})
    void createUploadUrl_refusesATypeThatAPostCouldNotUseAnyway(String contentType) {
        UUID userId = UUID.randomUUID();
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(author(userId)));

        BusinessException e = assertThrows(BusinessException.class, () -> postService.createUploadUrl(
                userId, CreatePostUploadUrlRequest.builder().contentType(contentType).build()));

        assertEquals(HttpStatus.BAD_REQUEST, e.getHttpStatus());
        verifyNoInteractions(fileStorageService);
    }

    @Test
    void createUploadUrl_capsAnImageAtFiveMegabytes() throws Exception {
        UUID userId = UUID.randomUUID();
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(author(userId)));

        CreatePostUploadUrlResponse response = postService.createUploadUrl(
                userId, CreatePostUploadUrlRequest.builder().contentType("image/webp").build());

        verify(fileStorageService).getPresignUploadForm(response.getObjectKey(), "image/webp", 5L * 1024 * 1024);
    }

    @Test
    void testCreateUploadUrl_UnsupportedContentType_ThrowsBadRequest() throws Exception {
        // Arrange
        UUID userId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");

        when(userQueries.findActiveById(userId))
                .thenReturn(Optional.of(user));

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class,
                () -> postService.createUploadUrl(
                        userId, CreatePostUploadUrlRequest.builder().contentType("application/pdf").build()));
        assertEquals(GlobalMessage.BAD_REQUEST.getMessage(), ex.getMessage());
        verify(fileStorageService, never()).getPresignUploadUrl(anyString(), anyString());
    }

    @Test
    void testAddNewPost_Success() throws Exception {
        // Arrange
        UUID userId = UUID.randomUUID();
        String objectKey = userId + "/POST_FEED/" + UUID.randomUUID() + ".jpg";
        AddPostRequest request = request("My first post", objectKey);

        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");
        user.setEmail("test@mail.com");

        when(userQueries.findActiveById(userId))
                .thenReturn(Optional.of(user));
        when(fileStorageService.statObject(objectKey))
                .thenReturn(ObjectStat.builder().size(1024L).contentType("image/jpeg").build());

        PostEntity postEntity = PostEntity.builder()
                .id(UUID.randomUUID())
                .caption("My first post")
                .user(user)
                .createdAt(LocalDateTime.now())
                .build();

        when(postCrudRepository.save(any(PostEntity.class))).thenReturn(postEntity);
        when(postMediaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        // Act
        CreatePostResponse result = postService.addNewPost(userId, request);

        // Assert
        assertNotNull(result);
        assertEquals(GlobalMessage.CREATED.getMessage(), result.getStatus());
        verify(fileStorageService, times(1)).statObject(objectKey);
        verify(userQueries).findActiveById(userId);
        verify(postCrudRepository, times(1))
                .save(any(PostEntity.class));
        ArgumentCaptor<PostCreatedEvent> event = ArgumentCaptor.forClass(PostCreatedEvent.class);
        verify(postEventPublisher).publishPostCreatedEvent(event.capture());
        assertEquals(userId, event.getValue().getAuthorId());
        assertEquals(1, event.getValue().getMediaCount());
    }

    @Test
    void addNewPost_captionOnly_savesPostWithoutMedia() {
        UUID userId = UUID.randomUUID();
        UserEntity user = author(userId);
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(user));
        when(postCrudRepository.save(any(PostEntity.class))).thenReturn(PostEntity.builder()
                .id(UUID.randomUUID()).caption("just words").user(user).createdAt(LocalDateTime.now()).build());

        CreatePostResponse result = postService.addNewPost(userId, AddPostRequest.builder().caption("just words").build());

        assertEquals(GlobalMessage.CREATED.getMessage(), result.getStatus());
        verifyNoInteractions(fileStorageService, postMediaRepository);
        ArgumentCaptor<PostCreatedEvent> event = ArgumentCaptor.forClass(PostCreatedEvent.class);
        verify(postEventPublisher).publishPostCreatedEvent(event.capture());
        assertEquals(0, event.getValue().getMediaCount());
        verify(postEventPublisher, never()).publishVideoThumbnailRequested(any());
    }

    @Test
    void addNewPost_mixedMedia_keepsOrderAndRequestsThumbnailPerVideo() {
        UUID userId = UUID.randomUUID();
        UserEntity user = author(userId);
        String photo = userId + "/POST_FEED/a.jpg";
        String clip1 = userId + "/POST_FEED/b.mp4";
        String clip2 = userId + "/POST_FEED/c.mov";
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(user));
        when(fileStorageService.statObject(anyString()))
                .thenReturn(ObjectStat.builder().size(1024L).contentType("x").build());
        when(postCrudRepository.save(any(PostEntity.class))).thenReturn(PostEntity.builder()
                .id(UUID.randomUUID()).user(user).createdAt(LocalDateTime.now()).build());
        when(postMediaRepository.saveAll(anyList())).thenAnswer(inv -> {
            List<PostMediaEntity> items = inv.getArgument(0);
            items.forEach(item -> item.setId(UUID.randomUUID()));
            return items;
        });

        postService.addNewPost(userId, request(null, photo, clip1, clip2));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<PostMediaEntity>> saved = ArgumentCaptor.forClass(List.class);
        verify(postMediaRepository).saveAll(saved.capture());
        assertEquals(List.of(photo, clip1, clip2), saved.getValue().stream().map(PostMediaEntity::getMediaKey).toList());
        assertEquals(List.of(0, 1, 2), saved.getValue().stream().map(PostMediaEntity::getPosition).toList());
        assertEquals(List.of(MediaType.IMAGE, MediaType.VIDEO, MediaType.VIDEO),
                saved.getValue().stream().map(PostMediaEntity::getMediaType).toList());
        verify(postEventPublisher, times(2)).publishVideoThumbnailRequested(any());
        ArgumentCaptor<PostCreatedEvent> created = ArgumentCaptor.forClass(PostCreatedEvent.class);
        verify(postEventPublisher).publishPostCreatedEvent(created.capture());
        assertEquals(3, created.getValue().getMediaCount());
    }

    @Test
    void addNewPost_noCaptionAndNoMedia_isRejected() {
        UUID userId = UUID.randomUUID();
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(author(userId)));

        for (AddPostRequest bad : List.of(new AddPostRequest(), request("   "))) {
            BusinessException ex = assertThrows(BusinessException.class, () -> postService.addNewPost(userId, bad));
            assertEquals(GlobalMessage.BAD_REQUEST.getMessage(), ex.getMessage());
        }
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void addNewPost_moreThanFiveMedia_isRejected() {
        UUID userId = UUID.randomUUID();
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(author(userId)));
        String[] keys = new String[6];
        for (int i = 0; i < keys.length; i++) {
            keys[i] = userId + "/POST_FEED/" + i + ".jpg";
        }

        BusinessException ex = assertThrows(BusinessException.class,
                () -> postService.addNewPost(userId, request("caption", keys)));

        assertEquals(GlobalMessage.BAD_REQUEST.getMessage(), ex.getMessage());
        verify(fileStorageService, never()).statObject(anyString());
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void addNewPost_duplicateMediaKey_isRejected() {
        UUID userId = UUID.randomUUID();
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(author(userId)));

        assertThrows(BusinessException.class, () -> postService.addNewPost(userId,
                request("caption", userId + "/POST_FEED/a.jpg", userId + "/POST_FEED/a.jpg")));
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void addNewPost_captionOver500Chars_isRejected() {
        UUID userId = UUID.randomUUID();
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(author(userId)));

        assertThrows(BusinessException.class,
                () -> postService.addNewPost(userId, request("a".repeat(501))));
        verify(postCrudRepository, never()).save(any());

        // exactly 500 is fine
        when(postCrudRepository.save(any(PostEntity.class))).thenReturn(PostEntity.builder()
                .id(UUID.randomUUID()).user(author(userId)).createdAt(LocalDateTime.now()).build());
        postService.addNewPost(userId, request("a".repeat(500)));
        verify(postCrudRepository).save(any());
    }

    @Test
    void addNewPost_secondMediaOwnedByOtherUser_savesNothing() {
        UUID userId = UUID.randomUUID();
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(author(userId)));
        when(fileStorageService.statObject(userId + "/POST_FEED/a.jpg"))
                .thenReturn(ObjectStat.builder().size(1024L).contentType("image/jpeg").build());

        BusinessException ex = assertThrows(BusinessException.class, () -> postService.addNewPost(userId,
                request("caption", userId + "/POST_FEED/a.jpg", "other/POST_FEED/b.jpg")));

        assertEquals(GlobalMessage.ACCESS_DENIED.getMessage(), ex.getMessage());
        verify(postCrudRepository, never()).save(any());
        verifyNoInteractions(postMediaRepository);
    }

    @Test
    void addNewPost_requestsThumbnailForVideo() {
        UUID userId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");
        String objectKey = userId + "/POST_FEED/clip.mp4";
        AddPostRequest request = request("clip", objectKey);
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(user));
        when(fileStorageService.statObject(objectKey))
                .thenReturn(ObjectStat.builder().size(1024L).contentType("video/mp4").build());
        PostEntity saved = PostEntity.builder().id(UUID.randomUUID()).caption("clip")
                .user(user).createdAt(LocalDateTime.now()).build();
        when(postCrudRepository.save(any(PostEntity.class))).thenReturn(saved);
        when(postMediaRepository.saveAll(anyList())).thenAnswer(inv -> {
            List<PostMediaEntity> items = inv.getArgument(0);
            items.forEach(item -> item.setId(UUID.randomUUID()));
            return items;
        });

        postService.addNewPost(userId, request);

        ArgumentCaptor<VideoThumbnailRequestedEvent> requested =
                ArgumentCaptor.forClass(VideoThumbnailRequestedEvent.class);
        verify(postEventPublisher).publishVideoThumbnailRequested(requested.capture());
        assertEquals(saved.getId(), requested.getValue().getPostId());
        assertNotNull(requested.getValue().getMediaId());
        assertEquals(userId + "/POST_FEED/clip_thumb.jpg", requested.getValue().getThumbnailObjectKey());
    }

    @Test
    void addNewPost_doesNotRequestThumbnailForImage() {
        UUID userId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");
        String objectKey = userId + "/POST_FEED/photo.jpg";
        AddPostRequest request = request(null, objectKey);
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(user));
        when(fileStorageService.statObject(objectKey))
                .thenReturn(ObjectStat.builder().size(1024L).contentType("image/jpeg").build());
        when(postCrudRepository.save(any(PostEntity.class))).thenReturn(PostEntity.builder()
                .id(UUID.randomUUID()).user(user).createdAt(LocalDateTime.now()).build());
        when(postMediaRepository.saveAll(anyList())).thenAnswer(inv -> inv.getArgument(0));

        postService.addNewPost(userId, request);

        verify(postEventPublisher, never()).publishVideoThumbnailRequested(any());
    }

    @Test
    void testAddNewPost_UserNotFound_ThrowsBadRequest() {
        // Arrange
        UUID userId = UUID.randomUUID();
        AddPostRequest request = request("caption", userId + "/POST_FEED/x.jpg");

        when(userQueries.findActiveById(userId))
                .thenReturn(Optional.empty());

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () ->
                postService.addNewPost(userId, request));
        assertEquals(GlobalMessage.BAD_REQUEST.getMessage(), ex.getMessage());
        verify(fileStorageService, never()).statObject(anyString());
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void testAddNewPost_BlankObjectKey_ThrowsBadRequest() {
        // Arrange
        UUID userId = UUID.randomUUID();
        AddPostRequest request = request("caption", " ");

        when(userQueries.findActiveById(userId))
                .thenReturn(Optional.of(new UserEntity()));

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () ->
                postService.addNewPost(userId, request));
        assertEquals(GlobalMessage.BAD_REQUEST.getMessage(), ex.getMessage());
        verify(fileStorageService, never()).statObject(anyString());
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void testAddNewPost_ObjectKeyOwnedByOtherUser_ThrowsAccessDenied() {
        // Arrange
        UUID userId = UUID.randomUUID();
        AddPostRequest request = request("caption", "otheruser/POST_FEED/" + UUID.randomUUID() + ".jpg");

        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");

        when(userQueries.findActiveById(userId))
                .thenReturn(Optional.of(user));

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () ->
                postService.addNewPost(userId, request));
        assertEquals(GlobalMessage.ACCESS_DENIED.getMessage(), ex.getMessage());
        verify(fileStorageService, never()).statObject(anyString());
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void addNewPost_keyUnderTheUsername_isRejected() {
        // media is filed under the user id; a key under a username may belong to whoever held that username before
        UUID userId = UUID.randomUUID();
        UserEntity user = author(userId);
        when(userQueries.findActiveById(userId)).thenReturn(Optional.of(user));

        BusinessException ex = assertThrows(BusinessException.class, () ->
                postService.addNewPost(userId, request("caption", "testuser/POST_FEED/" + UUID.randomUUID() + ".jpg")));
        assertEquals(GlobalMessage.ACCESS_DENIED.getMessage(), ex.getMessage());
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void testAddNewPost_ImageTooLarge_ThrowsBadRequestFileTooLarge() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String objectKey = userId + "/POST_FEED/" + UUID.randomUUID() + ".jpg";
        AddPostRequest request = request("caption", objectKey);

        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");

        when(userQueries.findActiveById(userId))
                .thenReturn(Optional.of(user));
        when(fileStorageService.statObject(objectKey))
                .thenReturn(ObjectStat.builder()
                        .size(6L * 1024 * 1024) // 6MB
                        .contentType("image/jpeg")
                        .build());

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () ->
                postService.addNewPost(userId, request));
        assertEquals(GlobalMessage.BAD_REQUEST_FILE_TO_LARGE.getMessage(), ex.getMessage());
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void testAddNewPost_VideoTooLarge_ThrowsBadRequestFileTooLarge() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String objectKey = userId + "/POST_FEED/" + UUID.randomUUID() + ".mp4";
        AddPostRequest request = request("caption", objectKey);

        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");

        when(userQueries.findActiveById(userId))
                .thenReturn(Optional.of(user));
        when(fileStorageService.statObject(objectKey))
                .thenReturn(ObjectStat.builder()
                        .size(51L * 1024 * 1024) // 51MB
                        .contentType("video/mp4")
                        .build());

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () ->
                postService.addNewPost(userId, request));
        assertEquals(GlobalMessage.BAD_REQUEST_FILE_TO_LARGE.getMessage(), ex.getMessage());
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void testAddNewPost_UnsupportedObjectType_ThrowsBadRequest() {
        // Arrange
        UUID userId = UUID.randomUUID();
        String objectKey = userId + "/POST_FEED/" + UUID.randomUUID() + ".bin";
        AddPostRequest request = request("caption", objectKey);

        UserEntity user = new UserEntity();
        user.setId(userId);
        user.setUsername("testuser");

        when(userQueries.findActiveById(userId))
                .thenReturn(Optional.of(user));

        // Act & Assert
        BusinessException ex = assertThrows(BusinessException.class, () ->
                postService.addNewPost(userId, request));
        assertEquals(GlobalMessage.BAD_REQUEST.getMessage(), ex.getMessage());
        verify(postCrudRepository, never()).save(any());
    }

    @Test
    void testDeletePost_OwnActivePost_SoftDeletes() {
        UUID postId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UserEntity user = new UserEntity();
        user.setId(userId);
        PostEntity post = PostEntity.builder()
                .id(postId)
                .user(user)
                .createdAt(LocalDateTime.now())
                .build();

        when(postCrudRepository.findByIdAndIsDeletedFalse(postId)).thenReturn(Optional.of(post));
        when(postMediaRepository.findByPostIdOrderByPositionAsc(postId)).thenReturn(List.of(
                media(postId, 0, "object/a.jpg", MediaType.IMAGE, null),
                media(postId, 1, "object/b.mp4", MediaType.VIDEO, "object/b_thumb.jpg")));

        Operation result = postService.deletePost(postId, userId);

        assertEquals(Operation.DELETED, result);
        assertTrue(post.isDeleted());
        verify(postCrudRepository).save(post);
        // the rows go with the post, the files follow in the background
        verify(postMediaRepository).deleteAllByPostId(postId);
        verify(mediaCleanupService).deleteObjects(List.of("object/a.jpg", "object/b.mp4", "object/b_thumb.jpg"));
        verifyNoInteractions(fileStorageService);
    }

    @Test
    void testDeletePost_OtherUsersPost_ThrowsAccessDenied() {
        UUID postId = UUID.randomUUID();
        UserEntity owner = new UserEntity();
        owner.setId(UUID.randomUUID());
        PostEntity post = PostEntity.builder()
                .id(postId)
                .user(owner)
                .createdAt(LocalDateTime.now())
                .build();

        when(postCrudRepository.findByIdAndIsDeletedFalse(postId)).thenReturn(Optional.of(post));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> postService.deletePost(postId, UUID.randomUUID()));

        assertEquals(GlobalMessage.ACCESS_DENIED.getMessage(), exception.getMessage());
        verify(postCrudRepository, never()).save(any());
    }
}
