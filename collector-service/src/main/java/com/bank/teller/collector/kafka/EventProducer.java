package com.bank.teller.collector.kafka;

import com.bank.teller.collector.config.KafkaConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 事件生产者 — 将各类事件路由到对应 Kafka Topic
 */
@Component
public class EventProducer {
    private static final Logger log = LoggerFactory.getLogger(EventProducer.class);

    private final KafkaTemplate<String, String> kafkaTemplate;
    private final ObjectMapper objectMapper;

    private final Map<String, String> topicMapping = new ConcurrentHashMap<>();

    public EventProducer(KafkaTemplate<String, String> kafkaTemplate, ObjectMapper objectMapper) {
        this.kafkaTemplate = kafkaTemplate;
        this.objectMapper = objectMapper;

        topicMapping.put("menu_click", KafkaConfig.TOPIC_MENU_CLICKS);
        topicMapping.put("transaction", KafkaConfig.TOPIC_TRANSACTIONS);
        topicMapping.put("menu_jump", KafkaConfig.TOPIC_MENU_JUMPS);
    }

    /**
     * 发送事件到对应的 Kafka topic
     *
     * @param tellerId  teller ID（用作 key 保证同一柜员事件有序）
     * @param eventType 事件类型: menu_click | transaction | menu_jump
     * @param event     事件对象
     */
    public void send(String tellerId, String eventType, Object event) {
        String topic = topicMapping.get(eventType);
        if (topic == null) {
            log.warn("Unknown event type: {}, dropping event", eventType);
            return;
        }

        try {
            String json = objectMapper.writeValueAsString(event);
            kafkaTemplate.send(topic, tellerId, json)
                    .whenComplete((result, ex) -> {
                        if (ex != null) {
                            log.error("Failed to send event to topic={}, tellerId={}", topic, tellerId, ex);
                        } else {
                            log.debug("Event sent to topic={}, partition={}, offset={}",
                                    topic, result.getRecordMetadata().partition(),
                                    result.getRecordMetadata().offset());
                        }
                    });
        } catch (Exception e) {
            log.error("Failed to serialize event for topic={}, tellerId={}", topic, tellerId, e);
        }
    }
}
