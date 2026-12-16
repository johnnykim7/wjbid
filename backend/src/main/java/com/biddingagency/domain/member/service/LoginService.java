package com.biddingagency.domain.member.service;

import com.biddingagency.domain.member.AuthError;
import com.biddingagency.domain.member.AuthFlowException;
import com.biddingagency.security.CustomUserDetails;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;

/** 틀림 기록이 롤백되지 않도록 거래 밖에서 인증하고, 기록은 LoginAttemptService 의 거래로 남긴다. */
@Service
@RequiredArgsConstructor
public class LoginService {

    private final AuthenticationManager authenticationManager;
    private final LoginAttemptService loginAttemptService;

    public Authentication authenticate(String email, String password) {
        loginAttemptService.assertNotLocked(email);
        Authentication authentication;
        try {
            authentication = authenticationManager.authenticate(
                    new UsernamePasswordAuthenticationToken(email, password));
        } catch (BadCredentialsException e) {
            loginAttemptService.recordFailure(email);
            throw e;
        }
        loginAttemptService.clear(email);
        // 비밀번호가 맞은 사람에게만 알린다. 먼저 보면 가입 여부가 남에게 드러난다 (CR-228, BIZ-175)
        if (authentication.getPrincipal() instanceof CustomUserDetails user && user.getMember().isPendingApproval()) {
            throw new AuthFlowException(AuthError.SIGNUP_APPROVAL_PENDING);
        }
        return authentication;
    }
}
