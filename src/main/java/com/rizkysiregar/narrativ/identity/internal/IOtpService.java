package com.rizkysiregar.narrativ.identity.internal;

import com.rizkysiregar.narrativ.identity.internal.ResetTokenDTO;
import com.rizkysiregar.narrativ.identity.internal.SentOtpDTO;

public interface IOtpService {
    public SentOtpDTO sendOtp(String email);
    public ResetTokenDTO verifyOtp(String email, String otp);
}
