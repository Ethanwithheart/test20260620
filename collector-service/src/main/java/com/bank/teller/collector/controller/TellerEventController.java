package com.bank.teller.collector.controller;

import com.bank.teller.collector.config.CollectorProperties;
import com.bank.teller.collector.config.RateLimiter;
import com.bank.teller.collector.kafka.EventDeserializer;
import com.bank.teller.collector.kafka.EventProducer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 事件收集 REST 端点
 * <p>
 * 接收 SDK 批量上报的事件，校验并写入 Kafka。
 */
@RestController
@RequestMapping("/api/v1/events")
public class TellerEventController {
    private static final Logger log = LoggerFactory.getLogger(TellerEventController.class);

    private final EventDeserializer deserializer;
    private final EventProducer producer;
    private final RateLimiter rateLimiter;
    private final CollectorProperties properties;

    public TellerEventController(EventDeserializer deserializer, EventProducer producer,
                                 RateLimiter rateLimiter, CollectorProperties properties) {
        this.deserializer = deserializer;
        this.producer = producer;
        this.rateLimiter = rateLimiter;
        this.properties = properties;
    }

    /**
     * 批量上报事件
     * <p>
     * POST /api/v1/events/batch
     * Content-Type: application/json
     * Body: [ { event1 }, { event2 }, ... ]
     */
    @PostMapping("/batch")
    public ResponseEntity<Map<String, Object>> receiveBatch(
            @RequestBody List<Map<String, Object>> events,
            @RequestHeader("X-Source") String source) {

        if (events == null || events.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("code", 400, "message", "Empty event list"));
        }

        if (events.size() > properties.getMaxBatchSize()) {
            return ResponseEntity.badRequest().body(Map.of(
                    "code", 400,
                    "message", "Batch size exceeds maximum: " + properties.getMaxBatchSize()
            ));
        }

        int received = events.size();
        int accepted = 0;
        int rejected = 0;
        int rateLimited = 0;

        for (Map<String, Object> raw : events) {
            // 1. 解析并校验
            EventDeserializer.ParsedEvent parsed = deserializer.parse(raw);
            if (parsed == null) {
                rejected++;
                continue;
            }

            // 2. 限流
            if (!rateLimiter.tryAcquire(parsed.tellerId())) {
                rateLimited++;
                continue;
            }

            // 3. 写入 Kafka
            producer.send(parsed.tellerId(), parsed.eventType(), parsed.raw());
            accepted++;
        }

        log.info("Batch received: total={}, accepted={}, rejected={}, rateLimited={}",
                received, accepted, rejected, rateLimited);

        return ResponseEntity.ok(Map.of(
                "code", 200,
                "message", "OK",
                "accepted", accepted,
                "rejected", rejected,
                "rateLimited", rateLimited
        ));
    }

    /**
     * 健康检查
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "service", "collector-service"
        ));
    }
}
