package com.rizkysiregar.narrativ.post.internal;

import com.rizkysiregar.narrativ.common.util.Operation;

import java.util.UUID;

public interface PostService {    CreatePostUploadUrlResponse createUploadUrl(UUID userId, CreatePostUploadUrlRequest request);
    CreatePostResponse addNewPost(UUID userId, AddPostRequest addPostRequest);
    Operation deletePost(UUID postId, UUID userId);
}
