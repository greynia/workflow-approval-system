package com.eva.workflow.approval.infrastructure.security;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.Set;
import java.util.UUID;

import javax.crypto.SecretKey;

import org.springframework.stereotype.Component;

import com.eva.workflow.approval.application.auth.AuthenticatedEmployee;
import com.eva.workflow.approval.common.RolePermissions;
import com.eva.workflow.approval.infrastructure.persistence.jpa.entity.EmployeeEntity;
import java.util.List;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.io.DecodingException;
import io.jsonwebtoken.io.Decoders;
import io.jsonwebtoken.security.Keys;

@Component
public class JwtProvider {

    private static final String SESSION_VERSION_CLAIM = "sessionVersion";

    /** For tokens issued before they carried a version. No employee has it, so they are refused. */
    private static final int NO_SESSION_VERSION = -1;

    /** Values that have been published in this repository, so anyone could sign a token with them. */
    private static final Set<String> PUBLISHED_SECRETS = Set.of(
            "change-this-secret-key-to-at-least-32-bytes",
            "replace-with-a-local-secret-key-at-least-32-bytes"
    );

    private final JwtProperties jwtProperties;
    private final SecretKey secretKey;

    public JwtProvider(JwtProperties jwtProperties) {
        this.jwtProperties = jwtProperties;
        this.secretKey = buildSecretKey(jwtProperties.secret());
    }

    public String generateToken(EmployeeEntity employee) {
        Instant now = Instant.now();
        Instant expiry = now.plusSeconds(jwtProperties.expirationSeconds());

        return Jwts.builder()
                .id(UUID.randomUUID().toString())
                .subject(String.valueOf(employee.getId()))
                .claim("email", employee.getEmail())
                .claim("name", employee.getName())
                .claim("role", employee.getRole().name())
                .claim("permissions", RolePermissions.of(employee.getRole()))
                .claim(SESSION_VERSION_CLAIM, employee.getSessionVersion())
                .issuedAt(Date.from(now))
                .expiration(Date.from(expiry))
                .signWith(secretKey)
                .compact();
    }

    public AccessToken parseToken(String token) {
        Claims claims = Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .getPayload();

        List<String> permissions = claims.get("permissions", List.class);
        AuthenticatedEmployee employee = new AuthenticatedEmployee(
                Long.valueOf(claims.getSubject()),
                claims.get("email", String.class),
                claims.get("name", String.class),
                com.eva.workflow.approval.common.enums.UserRole.valueOf(claims.get("role", String.class)),
                permissions != null ? permissions : List.of()
        );
        Integer sessionVersion = claims.get(SESSION_VERSION_CLAIM, Integer.class);
        return new AccessToken(employee, sessionVersion != null ? sessionVersion : NO_SESSION_VERSION);
    }

    private SecretKey buildSecretKey(String secret) {
        if (secret == null || secret.isBlank() || PUBLISHED_SECRETS.contains(secret.trim())) {
            throw new IllegalStateException(
                    "No private JWT secret is configured. Set APP_JWT_SECRET (or app.jwt.secret in"
                            + " application-local.properties), for example to the output of: openssl rand -base64 32");
        }

        byte[] rawSecret = secret.getBytes(StandardCharsets.UTF_8);

        try {
            byte[] decoded = Decoders.BASE64.decode(secret);
            if (decoded.length >= 32) {
                return Keys.hmacShaKeyFor(decoded);
            }
        } catch (DecodingException ignored) {
            // Fall back to treating the configured value as a plain-text secret.
        }

        if (rawSecret.length >= 32) {
            return Keys.hmacShaKeyFor(rawSecret);
        }

        throw new IllegalArgumentException("JWT secret must be at least 32 bytes as plain text or Base64-decoded key material");
    }
}
