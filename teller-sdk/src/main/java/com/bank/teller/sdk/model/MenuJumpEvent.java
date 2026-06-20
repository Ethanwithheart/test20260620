package com.bank.teller.sdk.model;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * 菜单跳转事件
 * 记录柜员从菜单 A 跳转到菜单 B 的行为
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MenuJumpEvent {
    @Builder.Default
    private String eventId = UUID.randomUUID().toString().replace("-", "");
    private String tellerId;
    private String tellerName;
    private String orgId;
    private String orgName;
    private String workstationId;

    private String fromMenuId;
    private String fromMenuName;
    private String toMenuId;
    private String toMenuName;

    private Integer durationMs;     // 从 fromMenu 到 toMenu 经过的毫秒数

    @Builder.Default
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS")
    private LocalDateTime eventTime = LocalDateTime.now();
}
