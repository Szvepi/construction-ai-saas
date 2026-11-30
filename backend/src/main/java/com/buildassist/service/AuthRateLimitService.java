package com.buildassist.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthRateLimitService {
    private final JdbcTemplate jdbc;

    public AuthRateLimitService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void check(String action, String clientIp, String email, int maxRequests) {
        int ipCount = increment(action + ":ip:" + digest(clientIp == null ? "unknown" : clientIp));
        int emailCount = increment(action + ":email:" + digest(email == null ? "" : email.toLowerCase()));
        if (ipCount > maxRequests || emailCount > maxRequests) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Túl sok kérés érkezett. Próbáld újra később.");
        }
    }

    private int increment(String key) {
        Integer count = jdbc.queryForObject("""
                INSERT INTO auth_rate_limits (bucket_key, window_started_at, request_count)
                VALUES (?, NOW(), 1)
                ON CONFLICT (bucket_key) DO UPDATE
                SET request_count = CASE
                        WHEN auth_rate_limits.window_started_at <= NOW() - INTERVAL '15 minutes' THEN 1
                        ELSE auth_rate_limits.request_count + 1
                    END,
                    window_started_at = CASE
                        WHEN auth_rate_limits.window_started_at <= NOW() - INTERVAL '15 minutes' THEN NOW()
                        ELSE auth_rate_limits.window_started_at
                    END
                RETURNING request_count
                """, Integer.class, key);
        return count == null ? 0 : count;
    }

    private String digest(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }
}
