package com.eva.workflow.approval.api.controller;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.eva.workflow.approval.api.dto.auth.EmployeeResponse;
import com.eva.workflow.approval.api.dto.auth.LoginRequest;
import com.eva.workflow.approval.api.dto.auth.LoginResponse;
import com.eva.workflow.approval.application.auth.AuthResult;
import com.eva.workflow.approval.application.auth.AuthService;
import com.eva.workflow.approval.application.auth.AuthenticatedEmployee;
import com.eva.workflow.approval.infrastructure.security.AuthProperties;
import com.eva.workflow.approval.infrastructure.security.JwtProperties;
import com.eva.workflow.approval.infrastructure.security.SecurityConstants;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;

@RestController
@RequestMapping("/api/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final JwtProperties jwtProperties;
    private final AuthProperties authProperties;

    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody LoginRequest request) {
        AuthResult result = authService.login(request);

        ResponseCookie accessCookie = sessionCookie(SecurityConstants.TOKEN_COOKIE_NAME, result.accessToken(), jwtProperties.expirationSeconds());
        ResponseCookie refreshCookie = sessionCookie(SecurityConstants.REFRESH_TOKEN_COOKIE_NAME, result.refreshToken(), jwtProperties.refreshExpirationSeconds());

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, accessCookie.toString())
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .body(new LoginResponse(result.employeeId(), result.name(), result.role(), result.permissions(), result.preferredLocale()));
    }

    @PostMapping("/refresh")
    public ResponseEntity<Void> refresh(HttpServletRequest request) {
        AuthResult result = authService.refresh(resolveCookie(request, SecurityConstants.REFRESH_TOKEN_COOKIE_NAME));

        ResponseCookie accessCookie = sessionCookie(SecurityConstants.TOKEN_COOKIE_NAME, result.accessToken(), jwtProperties.expirationSeconds());
        ResponseCookie refreshCookie = sessionCookie(SecurityConstants.REFRESH_TOKEN_COOKIE_NAME, result.refreshToken(), jwtProperties.refreshExpirationSeconds());

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, accessCookie.toString())
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .build();
    }

    @PostMapping("/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        authService.logout(resolveCookie(request, SecurityConstants.REFRESH_TOKEN_COOKIE_NAME));

        ResponseCookie accessCookie = sessionCookie(SecurityConstants.TOKEN_COOKIE_NAME, "", 0);
        ResponseCookie refreshCookie = sessionCookie(SecurityConstants.REFRESH_TOKEN_COOKIE_NAME, "", 0);

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, accessCookie.toString())
                .header(HttpHeaders.SET_COOKIE, refreshCookie.toString())
                .build();
    }

    @GetMapping("/me")
    public ResponseEntity<EmployeeResponse> me(Authentication authentication) {
        AuthenticatedEmployee authenticatedEmployee = (AuthenticatedEmployee) authentication.getPrincipal();
        return ResponseEntity.ok(authService.getCurrentEmployee(authenticatedEmployee));
    }

    private ResponseCookie sessionCookie(String name, String value, long maxAgeSeconds) {
        return ResponseCookie.from(name, value)
                .httpOnly(true)
                .secure(authProperties.secureCookies())
                .sameSite("Lax")
                .path("/")
                .maxAge(maxAgeSeconds)
                .build();
    }

    private String resolveCookie(HttpServletRequest request, String cookieName) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return null;
        }
        for (Cookie cookie : cookies) {
            if (cookieName.equals(cookie.getName())) {
                return cookie.getValue();
            }
        }
        return null;
    }
}
