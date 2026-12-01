package com.rizkysiregar.narrativ.user.internal;

import com.rizkysiregar.narrativ.user.entity.UserEntity;
import com.rizkysiregar.narrativ.user.Role;
import com.rizkysiregar.narrativ.user.UserStatus;

import java.time.Instant;

public record AdminUserDetailDTO(
        String id,
        String username,
        String email,
        String firstName,
        String lastName,
        String fullName,
        String phoneNumber,
        String profileImageUrl,
        String bio,
        Role role,
        boolean deleted,
        UserStatus status,
        Instant bannedAt,
        String bannedBy,
        String banReason,
        boolean seeded,
        Stats stats
) {
    /** Raw row counts for the admin detail view; null in list and update responses. */
    public record Stats(long postCount, long commentCount, long followerCount, long followingCount) {}

    public AdminUserDetailDTO withProfileImageUrl(String url) {
        return new AdminUserDetailDTO(id, username, email, firstName, lastName, fullName, phoneNumber, url, bio, role,
                deleted, status, bannedAt, bannedBy, banReason, seeded, stats);
    }

    public static AdminUserDetailDTO from(UserEntity userEntity) {
        return from(userEntity, null);
    }

    public static AdminUserDetailDTO from(UserEntity userEntity, Stats stats) {
        return new AdminUserDetailDTO(
                userEntity.getId().toString(),
                userEntity.getUsername(),
                userEntity.getEmail(),
                userEntity.getFirstName(),
                userEntity.getLastName(),
                userEntity.getFirstName() + " " + userEntity.getLastName(),
                userEntity.getPhoneNumber(),
                userEntity.getProfileImage(),
                userEntity.getBio(),
                userEntity.getRole(),
                userEntity.isDeleted(),
                userEntity.getStatus(),
                userEntity.getBannedAt(),
                userEntity.getBannedBy() == null ? null : userEntity.getBannedBy().toString(),
                userEntity.getBanReason(),
                userEntity.isSeeded(),
                stats
        );
    }
}
