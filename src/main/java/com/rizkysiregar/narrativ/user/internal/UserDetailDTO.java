package com.rizkysiregar.narrativ.user.internal;

import com.rizkysiregar.narrativ.user.entity.UserEntity;

public record UserDetailDTO(
        String id,
        String username,
        String email,
        String firstName,
        String lastName,
        String fullName,
        String phoneNumber,
        String profileImageUrl,
        String bio
) {
    public UserDetailDTO withProfileImageUrl(String url) {
        return new UserDetailDTO(id, username, email, firstName, lastName, fullName, phoneNumber, url, bio);
    }

    public static UserDetailDTO from(UserEntity userEntity) {
        return new UserDetailDTO(
                userEntity.getId().toString(),
                userEntity.getUsername(),
                userEntity.getEmail(),
                userEntity.getFirstName(),
                userEntity.getLastName(),
                userEntity.getFirstName() + " " + userEntity.getLastName(),
                userEntity.getPhoneNumber(),
                userEntity.getProfileImage(),
                userEntity.getBio()
        );
    }
}
