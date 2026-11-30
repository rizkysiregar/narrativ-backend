package com.rizkysiregar.narrativ.post.internal;

import com.rizkysiregar.narrativ.user.internal.UserRepository;
import com.rizkysiregar.narrativ.common.constant.GlobalMessage;
import com.rizkysiregar.narrativ.storage.ObjectStorageTypeGroup;
import com.rizkysiregar.narrativ.common.exception.BusinessException;
import com.rizkysiregar.narrativ.post.events.PostCreatedEvent;
import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;
import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.post.MediaType;
import com.rizkysiregar.narrativ.repository.*;
import com.rizkysiregar.narrativ.storage.FileStorageService;
import com.rizkysiregar.narrativ.storage.UploadedObjectStats;
import com.rizkysiregar.narrativ.common.util.AfterCommit;
import com.rizkysiregar.narrativ.common.util.Operation;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
@Slf4j
public class PostServiceImpl implements PostService {

    private final MediaCleanupService mediaCleanupService;
    private final PostCrudRepository postCrudRepository;
    private final PostMediaRepository postMediaRepository;
    private final UserRepository userRepository;
    private final FileStorageService fileStorageService;
    private final PostEventPublisher postEventPublisher;

    private static final int MAX_MEDIA_PER_POST = 5;
    private static final int MAX_CAPTION_LENGTH = 500;
    private static final long MAX_IMAGE_SIZE = 5L * 1024 * 1024;
    private static final long MAX_VIDEO_SIZE = 50L * 1024 * 1024;
    private static final List<String> ALLOWED_VIDEO_TYPES = List.of("video/mp4", "video/quicktime", "video/webm");
    private static final Map<String, String> CONTENT_TYPE_EXTENSIONS = Map.of(
            "image/jpeg", ".jpg",
            "image/png", ".png",
            "image/webp", ".webp",
            "image/gif", ".gif",
            "video/mp4", ".mp4",
            "video/quicktime", ".mov",
            "video/webm", ".webm"
    );
    private static final long PRESIGN_UPLOAD_EXPIRY_SECONDS = 15L * 60;

    @Override
    public CreatePostUploadUrlResponse createUploadUrl(UUID userId, CreatePostUploadUrlRequest request) {
        log.debug("POST.UPLOAD.URL.REQUESTED userId={}", userId);

        UserEntity user = userRepository.findActiveById(userId)
                .orElseThrow(() -> {
                    log.warn("POST.UPLOAD.URL.REJECTED reason=user_not_active userId={}", userId);
                    return new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
                });

        String contentType = request.getContentType();
        if (contentType == null || !isAllowedContentType(contentType)) {
            log.warn("POST.UPLOAD.URL.REJECTED reason=unsupported_content_type contentType={}", contentType);
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }

        String extension = CONTENT_TYPE_EXTENSIONS.get(contentType);
        if (extension == null) {
            // derive from image sub type, e.g. image/avif -> .avif
            extension = "." + contentType.substring(contentType.indexOf('/') + 1);
        }

        // format it: userId/POST_FEED/{uuid}{ext}. The id, not the username: a username can be changed and then
        // taken by somebody else, who would otherwise own the folder of the earlier holder
        String objectKey = String.format("%s/%s/%s%s",
                user.getId(),
                ObjectStorageTypeGroup.POST_FEED,
                UUID.randomUUID(),
                extension);

        try {
            String presignedUrl = fileStorageService.getPresignUploadUrl(objectKey, contentType);
            long maxBytes = ALLOWED_VIDEO_TYPES.contains(contentType) ? MAX_VIDEO_SIZE : MAX_IMAGE_SIZE;
            return CreatePostUploadUrlResponse.builder()
                    .presignedUrl(presignedUrl)
                    .uploadForm(fileStorageService.getPresignUploadForm(objectKey, contentType, maxBytes))
                    .objectKey(objectKey)
                    .expiresInSeconds(PRESIGN_UPLOAD_EXPIRY_SECONDS)
                    .build();
        } catch (Exception e) {
            log.error("POST.UPLOAD.URL.FAILED userId={} reason={}", userId, e.getMessage());
            throw new BusinessException(GlobalMessage.INTERNAL_ERROR, HttpStatus.INTERNAL_SERVER_ERROR);
        }
    }

    @Override
    @Transactional
    public CreatePostResponse addNewPost(UUID userId, AddPostRequest request) {
        log.debug("POST.CREATE.START userId={}", userId);

        UserEntity user = userRepository.findActiveById(userId)
                .orElseThrow(() -> {
                    log.warn("POST.CREATE.REJECTED reason=user_not_active userId={}", userId);
                    return new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
                });

        String caption = request.getCaption() == null || request.getCaption().isBlank() ? null : request.getCaption();
        if (caption != null && caption.length() > MAX_CAPTION_LENGTH) {
            log.warn("POST.CREATE.REJECTED reason=caption_too_long length={}", caption.length());
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }

        List<String> mediaKeys = request.getMediaKeys() == null ? List.of() : request.getMediaKeys();
        // a post needs a caption or at least one media; the keys must be distinct
        if ((caption == null && mediaKeys.isEmpty())
                || mediaKeys.size() > MAX_MEDIA_PER_POST
                || new HashSet<>(mediaKeys).size() != mediaKeys.size()) {
            log.warn("POST.CREATE.REJECTED reason=invalid_content hasCaption={} mediaCount={}", caption != null, mediaKeys.size());
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }

        List<MediaType> mediaTypes = new ArrayList<>();
        for (String objectKey : mediaKeys) {
            mediaTypes.add(validateMedia(user, objectKey));
        }

        Map<String, Object> emailProps = new HashMap<>();
        emailProps.put("username", user.getUsername());
        emailProps.put("isSuccess", true);
        // the email shows this as the post title; a media-only post has no caption
        emailProps.put("postTitle", caption != null ? caption : "Untitled post (" + mediaKeys.size() + " media)");

        PostEntity postEntity = postCrudRepository.save(
                PostEntity.builder()
                        .caption(caption)
                        .createdAt(LocalDateTime.now())
                        .user(user)
                        .build()
        );

        LocalDateTime now = LocalDateTime.now();
        List<PostMediaEntity> items = new ArrayList<>();
        for (int i = 0; i < mediaKeys.size(); i++) {
            items.add(PostMediaEntity.builder()
                    .postId(postEntity.getId())
                    .position(i)
                    .mediaKey(mediaKeys.get(i))
                    .mediaType(mediaTypes.get(i))
                    .createdAt(now)
                    .build());
        }
        List<PostMediaEntity> savedItems = items.isEmpty() ? List.of() : postMediaRepository.saveAll(items);
        log.info("POST.CREATED postId={} userId={} mediaCount={}", postEntity.getId(), userId, savedItems.size());

        // event to publish
        PostCreatedEvent event = PostCreatedEvent.builder()
                .postId(postEntity.getId())
                .authorId(user.getId())
                .username(postEntity.getUser().getUsername())
                .caption(postEntity.getCaption())
                .mediaCount(savedItems.size())
                .createdAt(postEntity.getCreatedAt())
                .email(user.getEmail())
                .emailProps(emailProps)
                .build();

        // Only once the post and its media are committed: the consumers and the media worker look them up by id.
        AfterCommit.run("publish events of post " + postEntity.getId(), () -> {
            // broadcast post created event, currently the consumer are: notification and email
            postEventPublisher.publishPostCreatedEvent(event);

            // The videos are saved with a null thumbnail. The media worker generates one asynchronously and
            // reports back via VideoThumbnailResultConsumer.
            for (PostMediaEntity item : savedItems) {
                if (item.getMediaType() == MediaType.VIDEO) {
                    postEventPublisher.publishVideoThumbnailRequested(
                            VideoThumbnailRequestedEvent.of(postEntity.getId(), item.getId(), item.getMediaKey()));
                }
            }
        });

        return CreatePostResponse.builder()
                .status(GlobalMessage.CREATED.getMessage())
                .build();
    }

    /** Checks one uploaded object belongs to the user and fits the size limit; returns its media type. */
    private MediaType validateMedia(UserEntity user, String objectKey) {
        if (objectKey == null || objectKey.isBlank()) {
            log.warn("POST.MEDIA.REJECTED reason=empty_key");
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }

        // object must belong to this user and to POST_FEED group
        String expectedPrefix = user.getId() + "/" + ObjectStorageTypeGroup.POST_FEED + "/";
        if (!objectKey.startsWith(expectedPrefix)) {
            log.warn("POST.MEDIA.REJECTED reason=not_owner objectKey={} userId={}", objectKey, user.getId());
            throw new BusinessException(GlobalMessage.ACCESS_DENIED, HttpStatus.FORBIDDEN);
        }

        // The media type is derived from the object key extension (the backend generated it from the requested
        // content type, which the presigned upload enforces). Size is a hard rule, so an object whose size storage
        // cannot tell right now is refused rather than accepted unchecked.
        MediaType mediaType = resolveMediaTypeFromKey(objectKey);
        if (mediaType == null) {
            log.warn("POST.MEDIA.REJECTED reason=unsupported_extension objectKey={}", objectKey);
            throw new BusinessException(GlobalMessage.BAD_REQUEST, HttpStatus.BAD_REQUEST);
        }

        long size = UploadedObjectStats.statOrRefuse(fileStorageService, objectKey).getSize();
        if (mediaType == MediaType.IMAGE && size > MAX_IMAGE_SIZE) {
            log.warn("POST.MEDIA.REJECTED reason=image_too_large objectKey={} bytes={}", objectKey, size);
            throw new BusinessException(GlobalMessage.BAD_REQUEST_FILE_TO_LARGE, HttpStatus.BAD_REQUEST);
        }
        if (mediaType == MediaType.VIDEO && size > MAX_VIDEO_SIZE) {
            log.warn("POST.MEDIA.REJECTED reason=video_too_large objectKey={} bytes={}", objectKey, size);
            throw new BusinessException(GlobalMessage.BAD_REQUEST_FILE_TO_LARGE, HttpStatus.BAD_REQUEST);
        }
        return mediaType;
    }

    @Override
    @Transactional
    public Operation deletePost(UUID postId, UUID userId) {
        log.info("POST.DELETED postId={} userId={}", postId, userId);

        PostEntity post = postCrudRepository.findByIdAndIsDeletedFalse(postId)
                .orElseThrow(() -> new BusinessException(GlobalMessage.NOT_FOUND, HttpStatus.NOT_FOUND));

        if (!post.getUser().getId().equals(userId)) {
            throw new BusinessException(GlobalMessage.ACCESS_DENIED, HttpStatus.FORBIDDEN);
        }

        post.setDeleted(true);
        postCrudRepository.save(post);

        // the rows go with the post: a file that cannot be deleted right now is then an orphan for the cleanup job,
        // not a file that stays linked to a deleted post forever
        List<String> objectKeys = new ArrayList<>();
        for (PostMediaEntity item : postMediaRepository.findByPostIdOrderByPositionAsc(post.getId())) {
            objectKeys.add(item.getMediaKey());
            if (item.getThumbnailKey() != null) {
                objectKeys.add(item.getThumbnailKey());
            }
        }
        postMediaRepository.deleteAllByPostId(post.getId());
        if (!objectKeys.isEmpty()) {
            AfterCommit.run("delete media of post " + post.getId(), () -> mediaCleanupService.deleteObjects(objectKeys));
        }

        return Operation.DELETED;
    }

    private boolean isAllowedContentType(String contentType) {
        return contentType.startsWith("image/") || ALLOWED_VIDEO_TYPES.contains(contentType);
    }

    private MediaType resolveMediaTypeFromKey(String objectKey) {
        String lower = objectKey.toLowerCase();
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")
                || lower.endsWith(".webp") || lower.endsWith(".gif")) {
            return MediaType.IMAGE;
        }
        if (lower.endsWith(".mp4") || lower.endsWith(".mov") || lower.endsWith(".webm")) {
            return MediaType.VIDEO;
        }
        return null;
    }
}
