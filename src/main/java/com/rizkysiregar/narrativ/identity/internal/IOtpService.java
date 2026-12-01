package com.rizkysiregar.narrativ.identity.internal;

public interface IOtpService {
    public SentOtpDTO sendOtp(String email);
    public ResetTokenDTO verifyOtp(String email, String otp);
}
