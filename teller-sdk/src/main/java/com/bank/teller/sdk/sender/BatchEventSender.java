package com.bank.teller.sdk.sender;

import com.bank.teller.sdk.model.MenuClickEvent;
import com.bank.teller.sdk.model.MenuJumpEvent;
import com.bank.teller.sdk.model.TransactionEvent;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import okhttp3.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 批量事件上报器
 * <p>
 * 将事件聚合后批量发送到收集服务。
 * 内部维护定时器，每 5 秒或缓冲区满 100 条时自动推送。
 * 发送失败时自动降级（丢弃缓冲区中新数据），不阻塞业务线程。
 * 所有操作异步非阻塞，在独立线程池中执行。
 */
public class BatchEventSender {
    private static final Logger log = LoggerFactory.getLogger(BatchEventSender.class);

    private static final int DEFAULT_FLUSH_INTERVAL_MS = 5000;
    private static final int DEFAULT_BATCH_SIZE = 100;
    private static final int DEFAULT_QUEUE_CAPACITY = 10000;
    private static final long SHUTDOWN_TIMEOUT_MS = 3000;

    private final String collectorUrl;
    private final int batchSize;
    private final BlockingQueue<Object> eventQueue;
    private final OkHttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final ScheduledExecutorService scheduler;
    private final ExecutorService sendExecutor;
    private final AtomicBoolean running = new AtomicBoolean(true);

    public BatchEventSender(String collectorUrl) {
        this(collectorUrl, DEFAULT_BATCH_SIZE, DEFAULT_FLUSH_INTERVAL_MS);
    }

    public BatchEventSender(String collectorUrl, int batchSize, int flushIntervalMs) {
        this.collectorUrl = collectorUrl.endsWith("/") ? collectorUrl + "api/v1/events/batch"
                : collectorUrl + "/api/v1/events/batch";
        this.batchSize = batchSize;
        this.eventQueue = new LinkedBlockingQueue<>(DEFAULT_QUEUE_CAPACITY);

        this.httpClient = new OkHttpClient.Builder()
                .connectTimeout(5, TimeUnit.SECONDS)
                .writeTimeout(10, TimeUnit.SECONDS)
                .readTimeout(10, TimeUnit.SECONDS)
                .retryOnConnectionFailure(false)
                .build();

        this.objectMapper = new ObjectMapper();
        this.objectMapper.registerModule(new JavaTimeModule());

        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "teller-sdk-flusher");
            t.setDaemon(true);
            return t;
        });

        this.sendExecutor = Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "teller-sdk-sender");
            t.setDaemon(true);
            return t;
        });

        // 定时刷新
        scheduler.scheduleAtFixedRate(this::flush, flushIntervalMs, flushIntervalMs, TimeUnit.MILLISECONDS);

        log.info("BatchEventSender initialized, collectorUrl={}, batchSize={}, flushInterval={}ms",
                this.collectorUrl, batchSize, flushIntervalMs);
    }

    // ---- 公开 API ----

    public boolean enqueue(MenuClickEvent event) {
        return tryEnqueue(event);
    }

    public boolean enqueue(TransactionEvent event) {
        return tryEnqueue(event);
    }

    public boolean enqueue(MenuJumpEvent event) {
        return tryEnqueue(event);
    }

    public void shutdown() {
        running.set(false);
        scheduler.shutdown();
        flush(); // 最后一次刷新
        sendExecutor.shutdown();
        try {
            sendExecutor.awaitTermination(SHUTDOWN_TIMEOUT_MS, TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        log.info("BatchEventSender shutdown complete");
    }

    // ---- 内部实现 ----

    private boolean tryEnqueue(Object event) {
        if (!running.get()) {
            log.warn("Sender already shutdown, dropping event: {}", event);
            return false;
        }
        boolean offered = eventQueue.offer(event);
        if (!offered) {
            log.warn("Event queue full (capacity {}), dropping event. Consider increasing capacity or flush rate.",
                    DEFAULT_QUEUE_CAPACITY);
        }
        // 立即触发 flush（如果达到 batch 大小）
        if (eventQueue.size() >= batchSize) {
            sendExecutor.submit(this::flush);
        }
        return offered;
    }

    private void flush() {
        if (eventQueue.isEmpty()) return;

        List<Object> batch = new ArrayList<>(batchSize);
        eventQueue.drainTo(batch, batchSize);

        if (batch.isEmpty()) return;

        sendExecutor.submit(() -> sendBatch(batch));
    }

    private void sendBatch(List<Object> batch) {
        try {
            String json = objectMapper.writeValueAsString(batch);
            RequestBody body = RequestBody.create(json, MediaType.parse("application/json"));
            Request request = new Request.Builder()
                    .url(collectorUrl)
                    .post(body)
                    .addHeader("X-Source", "teller-sdk")
                    .build();

            try (Response response = httpClient.newCall(request).execute()) {
                if (response.isSuccessful()) {
                    log.debug("Batch sent successfully, size={}", batch.size());
                } else {
                    log.error("Failed to send batch, status={}, body={}",
                            response.code(), response.body() != null ? response.body().string() : "null");
                }
            }
        } catch (IOException e) {
            log.error("Error sending batch to {}", collectorUrl, e);
            // 失败降级：直接丢弃批次，不阻塞业务
        }
    }
}
