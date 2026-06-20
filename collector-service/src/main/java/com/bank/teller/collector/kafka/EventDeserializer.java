package com.bank.teller.collector.kafka;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.util.Iterator;
import java.util.Map;

/**
 * 事件反序列化 + 校验器
 * <p>
 * 将上报的批量事件解析为统一格式，校验必填字段。
 */
@Component
public class EventDeserializer {
    private static final Logger log = LoggerFactory.getLogger(EventDeserializer.class);

    private final ObjectMapper objectMapper;

    public EventDeserializer(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    /**
     * 解析并校验单条事件
     *
     * @return { "tellerId": ..., "eventType": ..., "event": {原始JSON} } 或 null（无效时）
     */
    public ParsedEvent parse(Map<String, Object> raw) {
        try {
            String tellerId = getRequired(raw, "tellerId");
            if (tellerId == null) return null;

            String eventType = detectEventType(raw);
            if (eventType == null) {
                log.warn("Unknown event type, fields: {}", raw.keySet());
                return null;
            }

            // 可选：校验必填字段
            if ("menu_click".equals(eventType)) {
                if (raw.get("menuId") == null) {
                    log.warn("menu_click event missing menuId");
                    return null;
                }
            } else if ("transaction".equals(eventType)) {
                if (raw.get("businessType") == null) {
                    log.warn("transaction event missing businessType");
                    return null;
                }
            } else if ("menu_jump".equals(eventType)) {
                if (raw.get("fromMenuId") == null || raw.get("toMenuId") == null) {
                    log.warn("menu_jump event missing fromMenuId or toMenuId");
                    return null;
                }
            }

            return new ParsedEvent(tellerId, eventType, raw);
        } catch (Exception e) {
            log.error("Failed to parse event: {}", raw, e);
            return null;
        }
    }

    /**
     * 根据事件字段自动检测事件类型
     */
    private String detectEventType(Map<String, Object> raw) {
        if (raw.containsKey("businessType") || raw.containsKey("businessCode")) {
            return "transaction";
        }
        if (raw.containsKey("fromMenuId") || raw.containsKey("toMenuId")) {
            return "menu_jump";
        }
        if (raw.containsKey("menuId") || raw.containsKey("menuName")) {
            return "menu_click";
        }
        return null;
    }

    private String getRequired(Map<String, Object> raw, String key) {
        Object val = raw.get(key);
        if (val == null) return null;
        return val.toString().trim();
    }

    /**
     * 解析结果
     */
    public record ParsedEvent(String tellerId, String eventType, Map<String, Object> raw) {
    }
}
