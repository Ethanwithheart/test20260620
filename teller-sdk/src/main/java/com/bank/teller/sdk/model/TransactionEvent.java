package com.bank.teller.sdk.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 业务办理事件
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class TransactionEvent {
    @Builder.Default
    private String eventId = UUID.randomUUID().toString().replace("-", "");
    private String tellerId;
    private String tellerName;
    private String orgId;
    private String orgName;
    private String workstationId;

    private String businessType;    // 业务大类，如 "存款", "取款", "开户", "挂失"
    private String businessCode;    // 业务编码
    private BigDecimal amount;      // 金额（如有）
    private String customerId;      // 客户 ID（已脱敏）

    private Integer durationMs;     // 办理耗时(ms)

    @Builder.Default
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS")
    private LocalDateTime eventTime = LocalDateTime.now();
}
