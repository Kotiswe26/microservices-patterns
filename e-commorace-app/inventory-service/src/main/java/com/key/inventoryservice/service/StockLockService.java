package com.key.inventoryservice.service;

import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.concurrent.TimeUnit;

@Service
@RequiredArgsConstructor
public class StockLockService {

    private static final String LOCK_PREFIX = "lock:stock:";

    private final StringRedisTemplate redisTemplate;

    /**
     * Attempts to acquire a distributed Redis lock for the given product so that concurrent
     * stock mutations (e.g. reservation) serialize on the same product ID. Uses
     * {@code SET key value NX PX ttl} semantics via {@code setIfAbsent}; the lock key expires
     * automatically after {@code ttl} to prevent deadlocks if the holder crashes.
     *
     * <pre>
     * productId, ttl
     *     |
     *     v
     * key = "lock:stock:" + productId
     *     |
     *     v
     * redisTemplate.opsForValue().setIfAbsent(key, "1", ttl)
     *     |
     *     v
     * acquired == TRUE?....return true
     *     |
     *     v
     * else....return false
     * </pre>
     *
     * @param productId the product whose stock is being locked
     * @param ttl maximum time the lock is held before Redis auto-expires it
     * @return {@code true} if the lock was acquired, {@code false} if another holder owns it
     */
    public boolean tryLock(Long productId, Duration ttl) {
        String key = LOCK_PREFIX + productId;
        Boolean acquired = redisTemplate.opsForValue()
                .setIfAbsent(key, "1", ttl.toMillis(), TimeUnit.MILLISECONDS);
        return Boolean.TRUE.equals(acquired);
    }

    /**
     * Removes the distributed Redis lock for the given product, allowing other threads or
     * service instances to acquire it. Should be called in a {@code finally} block after
     * {@link #tryLock(Long, Duration)} succeeds so the lock is always released.
     *
     * <pre>
     * productId
     *     |
     *     v
     * key = "lock:stock:" + productId
     *     |
     *     v
     * redisTemplate.delete(key)
     *     |
     *     v
     * (lock released; no return value)
     * </pre>
     *
     * @param productId the product whose stock lock should be released
     */
    public void unlock(Long productId) {
        redisTemplate.delete(LOCK_PREFIX + productId);
    }
}
