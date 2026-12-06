package com.globallogix.auth.controller;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Component
public class RefreshCookies {
    static final String NAME = "refresh";
    private static final String PATH = "/";
    private static final String LEGACY_PATH = "/api/auth";

    private final boolean secure;
    private final Duration lifetime;

    public RefreshCookies(@Value("${auth.refresh-cookie.secure}") boolean secure,
                          @Value("${jwt.expiration.refresh}") long lifetimeMillis) {
        this.secure = secure;
        this.lifetime = Duration.ofMillis(lifetimeMillis);
    }

    public String[] issue(String token) {
        return new String[]{cookie(token, PATH, lifetime), cookie("", LEGACY_PATH, Duration.ZERO)};
    }

    public String[] clear() {
        return new String[]{cookie("", PATH, Duration.ZERO), cookie("", LEGACY_PATH, Duration.ZERO)};
    }

    private String cookie(String value, String path, Duration maxAge) {
        return ResponseCookie.from(NAME, value)
                .httpOnly(true)
                .secure(secure)
                .sameSite("Lax")
                .path(path)
                .maxAge(maxAge)
                .build().toString();
    }
}
