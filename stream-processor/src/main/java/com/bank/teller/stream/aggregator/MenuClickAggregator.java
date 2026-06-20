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
 * 菜单点击聚合器 — Kafka Streams Processor
 * <p>
 * 从 teller-menu-clicks topic 消费事件，聚合后写入 Redis。
 */
public class MenuClickAggregator implements Processor<String, String, Void, Void> {
    private static final Logger log = LoggerFactory.getLogger(MenuClickAggregator.class);

    private final ObjectMapper objectMapper;
    private final RedisService redisService;
    private ProcessorContext<Void, Void> context;

    public MenuClickAggregator(ObjectMapper objectMapper, RedisService redisService) {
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
            String orgId = safeString(event, "orgId");
            String menuId = safeString(event, "menuId");

            if (tellerId == null || menuId == null) {
                log.warn("Invalid menu click event, missing tellerId or menuId: {}", event);
                return;
            }

            // 写入 Redis 实时计数器
            redisService.incrementMenuClick(tellerId, orgId, menuId, 1);
            redisService.updateTellerActive(tellerId, orgId);

            log.debug("Menu click aggregated: tellerId={}, menuId={}", tellerId, menuId);
        } catch (Exception e) {
            log.error("Error processing menu click event: {}", record.value(), e);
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
