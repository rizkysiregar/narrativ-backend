package com.rizkysiregar.narrativ.post;

import com.rizkysiregar.narrativ.post.entity.PostEntity;
import com.rizkysiregar.narrativ.post.entity.PostMediaEntity;

import java.util.List;

/** What {@link PostCommands#hardDelete} removed: the post as it was and its media in display order. */
public record HardDeletedPost(PostEntity post, List<PostMediaEntity> media) {
}
