package com.rizkysiregar.narrativ.parameter.internal;

import com.rizkysiregar.narrativ.parameter.internal.ParameterEntity;

import java.time.LocalDateTime;

public record AdminParameterDTO(
        Long id,
        String paramKey,
        String paramValue,
        String description,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static AdminParameterDTO from(ParameterEntity entity) {
        return new AdminParameterDTO(entity.getId(), entity.getParamKey(), entity.getParamValue(),
                entity.getDescription(), entity.getCreatedAt(), entity.getUpdatedAt());
    }
}
