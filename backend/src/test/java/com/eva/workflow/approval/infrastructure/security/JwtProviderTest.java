package com.eva.workflow.approval.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;

class JwtProviderTest {

    private static final String PRIVATE_SECRET = "a-private-secret-that-is-long-enough";

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
            "",
            "   ",
            "change-this-secret-key-to-at-least-32-bytes",
            "replace-with-a-local-secret-key-at-least-32-bytes"
    })
    void refusesToStartWithoutAPrivateSecret(String secret) {
        assertThatThrownBy(() -> new JwtProvider(new JwtProperties(secret, 3600, 604800)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("APP_JWT_SECRET");
    }

    @Test
    void acceptsAPrivateSecret() {
        assertThatCode(() -> new JwtProvider(new JwtProperties(PRIVATE_SECRET, 3600, 604800)))
                .doesNotThrowAnyException();
    }

    @Test
    void aTokenFromBeforeSessionVersionsMatchesNoSession() {
        String token = Jwts.builder()
                .subject("7")
                .claim("role", "EMPLOYEE")
                .signWith(Keys.hmacShaKeyFor(PRIVATE_SECRET.getBytes(StandardCharsets.UTF_8)))
                .compact();

        AccessToken accessToken = new JwtProvider(new JwtProperties(PRIVATE_SECRET, 3600, 604800)).parseToken(token);

        assertThat(accessToken.employee().employeeId()).isEqualTo(7L);
        assertThat(accessToken.sessionVersion()).isNegative();
    }
}
