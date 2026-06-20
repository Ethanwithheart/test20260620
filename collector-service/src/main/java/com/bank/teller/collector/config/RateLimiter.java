package com.bank.teller.collector.config;

import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 按 tellerId 的速率限制器（滑动窗口实现）
 * <p>
 * 防止单个柜员客户端异常大量上报拖垮服务。
 * 每个 teller 每秒最多 N 个事件（详见 CollectorProperties.rateLimitPerTeller）。
 */
@Component
public class RateLimiter {

    private final int permitsPerSecond;
    private final ConcurrentMap<String, Window> windows = new ConcurrentHashMap<>();

    public RateLimiter(CollectorProperties properties) {
        this.permitsPerSecond = properties.getRateLimitPerTeller();
    }

    /**
     * 检查是否允许该 teller 上报事件
     *
     * @return true 如果允许
     */
    public boolean tryAcquire(String tellerId) {
        Window window = windows.computeIfAbsent(tellerId, k -> new Window(permitsPerSecond));
        return window.tryAcquire();
    }

    /**
     * 清理不活跃的 teller 计数器（可定时调用）
     */
    public void cleanUp() {
        long now = System.currentTimeMillis();
        windows.entrySet().removeIf(e -> (now - e.getValue().lastUpdate) > 60_000);
    }

    private static class Window {
        private final int maxPermits;
        private final AtomicInteger counter = new AtomicInteger(0);
        private volatile long windowStart = System.currentTimeMillis();
        private volatile long lastUpdate = System.currentTimeMillis();

        Window(int maxPermits) {
            this.maxPermits = maxPermits;
        }

        boolean tryAcquire() {
            long now = System.currentTimeMillis();
            // 每秒重置窗口
            if (now - windowStart > 1000) {
                synchronized (this) {
                    if (now - windowStart > 1000) {
                        counter.set(0);
                        windowStart = now;
                    }
                }
            }
            lastUpdate = now;
            return counter.incrementAndGet() <= maxPermits;
        }
    }
}
