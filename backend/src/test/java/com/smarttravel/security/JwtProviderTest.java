package com.smarttravel.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JwtProviderTest {

    @Test
    void generateAndValidateTokenSucceedsWithConfiguredSecret() {
        JwtProvider provider = new JwtProvider();
        ReflectionTestUtils.setField(provider, "jwtSecret", "unit-test-only-jwt-signing-key-at-least-32-bytes");
        ReflectionTestUtils.setField(provider, "jwtExpirationMs", 60_000L);

        UserPrincipal principal = new UserPrincipal(
                1L, "Test User", "tester@smarttravel.local", "pw", true, Collections.emptyList());
        Authentication auth = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());

        String token = provider.generateJwtToken(auth);

        assertTrue(provider.validateJwtToken(token));
        assertEquals("tester@smarttravel.local", provider.getEmailFromJwtToken(token));
    }

    @Test
    void generateTokenFailsFastWhenSecretMissingOrTooShort() {
        JwtProvider provider = new JwtProvider();
        ReflectionTestUtils.setField(provider, "jwtSecret", "");
        ReflectionTestUtils.setField(provider, "jwtExpirationMs", 60_000L);

        UserPrincipal principal = new UserPrincipal(
                1L, "Test User", "tester@smarttravel.local", "pw", true, Collections.emptyList());
        Authentication auth = new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());

        assertThrows(IllegalStateException.class, () -> provider.generateJwtToken(auth));

        ReflectionTestUtils.setField(provider, "jwtSecret", "short-key");
        assertThrows(IllegalStateException.class, () -> provider.generateJwtToken(auth));
    }
}
