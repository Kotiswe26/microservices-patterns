package com.key.authservice.service;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;

@Slf4j
@Service
@RequiredArgsConstructor
public class TokenBlacklistService {

    public static final String BLACKLIST_PREFIX = "blacklist:jti:";

    private final StringRedisTemplate redisTemplate;

    /**
     * Stores a revoked JWT identifier ({@code jti}) in Redis so that subsequent requests
     * carrying that token are rejected until the key expires. The entry is written with key
     * {@code blacklist:jti:{jti}} and value {@code "revoked"}, using {@code ttlSeconds} as the
     * Redis TTL. No-op when {@code jti} is null or {@code ttlSeconds} is zero or negative.
     *
     * <pre>
     * jti, ttlSeconds
     *     |
     *     v
     * jti == null OR ttlSeconds &lt;= 0?
     *     |
     *     v
     * yes....return (no Redis write)
     *     |
     *     v
     * key = "blacklist:jti:" + jti
     *     |
     *     v
     * redis SET key "revoked" EX ttlSeconds
     *     |
     *     v
     * log.info("Token blacklisted")
     * </pre>
     *
     * @param jti unique JWT ID claim to revoke
     * @param ttlSeconds remaining seconds until the token would naturally expire
     */
    public void blacklistToken(String jti, long ttlSeconds) {
        if (jti == null || ttlSeconds <= 0) {
            return;
        }
        redisTemplate.opsForValue().set(BLACKLIST_PREFIX + jti, "revoked", Duration.ofSeconds(ttlSeconds));
        log.info("Token blacklisted: jti={}, TTL={}s", jti, ttlSeconds);
    }

    /**
     * Checks whether a JWT identifier ({@code jti}) has been revoked and is still present in
     * the Redis blacklist. Returns {@code false} immediately when {@code jti} is null; otherwise
     * queries Redis for the key {@code blacklist:jti:{jti}} and returns {@code true} if it exists.
     *
     * <pre>
     * jti
     *     |
     *     v
     * jti == null?
     *     |
     *     v
     * yes....return false
     *     |
     *     v
     * key = "blacklist:jti:" + jti
     *     |
     *     v
     * redisTemplate.hasKey(key)
     *     |
     *     v
     * return true if key exists, else false
     * </pre>
     *
     * @param jti unique JWT ID claim to look up
     * @return {@code true} if the token is blacklisted, {@code false} otherwise
     */
    public boolean isBlacklisted(String jti) {
        if (jti == null) {
            return false;
        }
        return Boolean.TRUE.equals(redisTemplate.hasKey(BLACKLIST_PREFIX + jti));
    }
}
