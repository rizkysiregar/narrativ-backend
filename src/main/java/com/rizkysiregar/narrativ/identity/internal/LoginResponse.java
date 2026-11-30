package com.rizkysiregar.narrativ.identity.internal;


import com.rizkysiregar.narrativ.user.Role;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
public class LoginResponse {
    private String token;
    private String refreshToken;
    private String username;
    private String userId;
    private Role role;
}
