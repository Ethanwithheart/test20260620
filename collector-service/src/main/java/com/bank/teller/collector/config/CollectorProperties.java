package com.bank.teller.collector.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

@Data
@Configuration
@ConfigurationProperties(prefix = "teller.collector")
public class CollectorProperties {
    /** Kafka topic 映射：event type → topic name */
    private Map<String, String> topics = Map.of(
            "menu_click", "teller-menu-clicks",
            "transaction", "teller-transactions",
            "menu_jump", "teller-menu-jumps"
    );

    /** 每个 tellerId 每秒最多上报事件数 */
    private int rateLimitPerTeller = 50;

    /** 事件批量接收最大 size */
    private int maxBatchSize = 500;

    /** 事件 body 最大字节数 */
    private int maxEventSizeBytes = 65536;
}
