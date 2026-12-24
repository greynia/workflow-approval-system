package com.eva.workflow.approval.infrastructure.security;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class JwtProviderTest {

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
        assertThatCode(() -> new JwtProvider(new JwtProperties("a-private-secret-that-is-long-enough", 3600, 604800)))
                .doesNotThrowAnyException();
    }
}
