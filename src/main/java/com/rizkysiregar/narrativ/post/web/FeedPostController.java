package com.rizkysiregar.narrativ.post.web;

import com.rizkysiregar.narrativ.common.security.UserPrincipal;
import com.rizkysiregar.narrativ.post.internal.CreatePostResponse;
import com.rizkysiregar.narrativ.post.internal.CreatePostUploadUrlResponse;
import com.rizkysiregar.narrativ.post.internal.AddPostRequest;
import com.rizkysiregar.narrativ.post.internal.CreatePostUploadUrlRequest;
import com.rizkysiregar.narrativ.post.internal.PostService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/posts")
public class FeedPostController {

    private final PostService postService;

    public FeedPostController(PostService postService) {
        this.postService = postService;
    }

    @Operation(summary = "Get presigned upload URL for post media. Client uploads the file directly to object storage using this URL.")
    @PostMapping(value = "/upload-url", consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('USER')")
    public CreatePostUploadUrlResponse createUploadUrl(
            @RequestBody CreatePostUploadUrlRequest request,
            @AuthenticationPrincipal UserPrincipal userPrincipal
    ) {
        return postService.createUploadUrl(userPrincipal.getUserId(), request);
    }

    @Operation(summary = "Create a new post: a caption (max 500 chars), up to 5 media uploaded via presigned URL (images and videos can be mixed), or both. A post needs a caption or at least one media.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @PreAuthorize("hasRole('USER')")
    public CreatePostResponse upload(
            @RequestBody AddPostRequest addPostRequest,
            @AuthenticationPrincipal UserPrincipal userPrincipal
    ) {
        return postService.addNewPost(userPrincipal.getUserId(), addPostRequest);
    }

    @Operation(summary = "Soft delete own feed post")
    @DeleteMapping("/{postId}")
    @PreAuthorize("hasRole('USER')")
    public com.rizkysiregar.narrativ.common.util.Operation deletePost(
            @PathVariable UUID postId,
            @AuthenticationPrincipal UserPrincipal userPrincipal
    ) {
        return postService.deletePost(postId, userPrincipal.getUserId());
    }

}
