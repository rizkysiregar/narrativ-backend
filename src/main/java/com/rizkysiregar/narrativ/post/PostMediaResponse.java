package com.rizkysiregar.narrativ.post;

import java.util.UUID;

public record PostMediaResponse(UUID id, MediaType type, String url, String thumbnailUrl) {}
