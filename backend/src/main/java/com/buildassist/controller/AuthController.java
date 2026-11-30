package com.buildassist.controller;

import com.buildassist.dto.AuthDtos;
import com.buildassist.dto.AuthDtos.OAuth2UserInfo;
import com.buildassist.model.User;
import com.buildassist.repository.UserRepository;
import com.buildassist.security.SecurityUtils;
import com.buildassist.service.AuthService;
import io.swagger.v3.oas.annotations.security.SecurityRequirements;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Auth", description = "Authentication")
@SecurityRequirements
@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private final AuthService authService;
    private final UserRepository users;

    public AuthController(AuthService authService, UserRepository users) {
        this.authService = authService;
        this.users = users;
    }

    @PostMapping("/register")
    public AuthDtos.MessageResponse register(
            @Valid @RequestBody AuthDtos.RegisterRequest request, HttpServletRequest servletRequest) {
        return authService.register(request.email(), request.password(), servletRequest.getRemoteAddr());
    }

    @PostMapping("/login")
    public AuthDtos.LoginResponse login(
            @Valid @RequestBody AuthDtos.LoginRequest request, HttpServletRequest servletRequest) {
        return authService.login(request.email(), request.password(), servletRequest.getRemoteAddr());
    }

    @PostMapping("/verify-email")
    public AuthDtos.MessageResponse verifyEmail(@Valid @RequestBody AuthDtos.TokenRequest request) {
        return authService.verifyEmail(request.token());
    }

    @PostMapping("/resend-verification")
    public AuthDtos.MessageResponse resendVerification(
            @Valid @RequestBody AuthDtos.EmailRequest request, HttpServletRequest servletRequest) {
        return authService.resendVerification(request.email(), servletRequest.getRemoteAddr());
    }

    @PostMapping("/forgot-password")
    public AuthDtos.MessageResponse forgotPassword(
            @Valid @RequestBody AuthDtos.EmailRequest request, HttpServletRequest servletRequest) {
        return authService.requestPasswordReset(request.email(), servletRequest.getRemoteAddr());
    }

    @PostMapping("/reset-password")
    public AuthDtos.MessageResponse resetPassword(
            @Valid @RequestBody AuthDtos.ResetPasswordRequest request, HttpServletRequest servletRequest) {
        return authService.resetPassword(request.token(), request.password(), servletRequest.getRemoteAddr());
    }

    @GetMapping("/user")
    public OAuth2UserInfo getCurrentUser(Authentication authentication) {
        if (authentication == null) {
            throw new IllegalStateException("No authenticated user");
        }
        Long userId = SecurityUtils.currentUserId();
        User user = users.findById(userId)
                .filter(User::isActive)
                .orElseThrow(() -> new IllegalStateException("No active authenticated user"));
        return new OAuth2UserInfo(user.getEmail(), null, null, user.getId().toString());
    }
}
