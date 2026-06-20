package com.bank.teller.stream.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Data
@Configuration
@ConfigurationProperties(prefix = "teller.stream")
public class StreamProperties {
    /** 窗口大小（分钟），用于菜单点击和交易聚合 */
    private int windowMinutes = 1;

    /** TopN 排行数量 */
    private int topN = 20;
}
