package com.rizkysiregar.narrativ.post;

import com.rizkysiregar.narrativ.post.MediaType;

import java.util.UUID;

public record PostMediaResponse(UUID id, MediaType type, String url, String thumbnailUrl) {}
