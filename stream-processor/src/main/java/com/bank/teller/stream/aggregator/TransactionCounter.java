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
 * 业务办理计数器 — Kafka Streams Processor
 * <p>
 * 从 teller-transactions topic 消费事件，统计各类型业务量。
 */
public class TransactionCounter implements Processor<String, String, Void, Void> {
    private static final Logger log = LoggerFactory.getLogger(TransactionCounter.class);

    private final ObjectMapper objectMapper;
    private final RedisService redisService;
    private ProcessorContext<Void, Void> context;

    public TransactionCounter(ObjectMapper objectMapper, RedisService redisService) {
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
            String businessType = safeString(event, "businessType");
            String businessCode = safeString(event, "businessCode");
            double amount = safeDouble(event, "amount");

            if (tellerId == null || businessType == null) {
                log.warn("Invalid transaction event, missing tellerId or businessType: {}", event);
                return;
            }

            // 写入 Redis 实时计数器
            redisService.incrementTransaction(tellerId, orgId, businessType, businessCode, amount, 1);
            redisService.incrementGlobalTransactionCount();
            redisService.updateTellerActive(tellerId, orgId);

            log.debug("Transaction counted: tellerId={}, type={}, amount={}", tellerId, businessType, amount);
        } catch (Exception e) {
            log.error("Error processing transaction event: {}", record.value(), e);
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

    private double safeDouble(Map<String, Object> map, String key) {
        Object val = map.get(key);
        if (val == null) return 0;
        if (val instanceof Number) return ((Number) val).doubleValue();
        try {
            return Double.parseDouble(val.toString());
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
