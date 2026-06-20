package com.bank.teller.stream.aggregator;

import com.bank.teller.stream.config.RedisService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.kafka.streams.processor.api.Processor;
import org.apache.kafka.streams.processor.api.ProcessorContext;
import org.apache.kafka.streams.processor.api.Record;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * 菜单跳转分析器 — Kafka Streams Processor
 * <p>
 * 从 teller-menu-jumps topic 消费事件，构建跳转矩阵。
 * 跳转矩阵反映柜员在菜单间的流转模式。
 */
public class MenuJumpAnalyzer implements Processor<String, String, Void, Void> {
    private static final Logger log = LoggerFactory.getLogger(MenuJumpAnalyzer.class);

    private final ObjectMapper objectMapper;
    private final RedisService redisService;
    private ProcessorContext<Void, Void> context;

    public MenuJumpAnalyzer(ObjectMapper objectMapper, RedisService redisService) {
        this.objectMapper = objectMapper;
        this.redisService = redisService;
    }

    @Override
    public void init(ProcessorContext<Void, Void> context) {
        this.context = context;
    }

    @Override
    public void process(Record<String, String> record) {
        try {
            Map<String, Object> event = objectMapper.readValue(record.value(),
                    new TypeReference<Map<String, Object>>() {
                    });

            String tellerId = safeString(event, "tellerId");
            String fromMenuId = safeString(event, "fromMenuId");
            String fromMenuName = safeString(event, "fromMenuName");
            String toMenuId = safeString(event, "toMenuId");
            String toMenuName = safeString(event, "toMenuName");

            if (tellerId == null || fromMenuId == null || toMenuId == null) {
                log.warn("Invalid menu jump event, missing required fields: {}", event);
                return;
            }

            // 记录跳转到 Redis
            redisService.recordMenuJump(tellerId, fromMenuId, fromMenuName, toMenuId, toMenuName);

            log.debug("Menu jump recorded: tellerId={}, {} -> {}", tellerId, fromMenuName, toMenuName);
        } catch (Exception e) {
            log.error("Error processing menu jump event: {}", record.value(), e);
        }
    }

    @Override
    public void close() {
        // no-op
    }

    private String safeString(Map<String, Object> map, String key) {
        Object val = map.get(key);
        return val != null ? val.toString() : null;
    }
}
