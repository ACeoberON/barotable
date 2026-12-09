package com.barotable.api;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

@Component
class LoginAttempts {

    static final String BLOCKED_MESSAGE = "로그인 시도가 너무 많아요. 5분 뒤에 다시 시도해 주세요";

    private final Map<String, Integer> failures = new HashMap<>();
    private final Map<String, LocalDateTime> blockedUntil = new HashMap<>();

    static String key(String email, HttpServletRequest req) {
        return email + "|" + req.getRemoteAddr();
    }

    boolean isBlocked(String email) {
        LocalDateTime until = blockedUntil.get(email);
        if (until == null) return false;
        if (LocalDateTime.now().isBefore(until)) return true;
        failures.remove(email);
        blockedUntil.remove(email);
        return false;
    }

    void recordFailure(String email) {
        int count = failures.getOrDefault(email, 0) + 1;
        failures.put(email, count);
        if (count >= 5) blockedUntil.put(email, LocalDateTime.now().plusMinutes(5));
    }

    void reset(String email) {
        failures.remove(email);
        blockedUntil.remove(email);
    }
}
