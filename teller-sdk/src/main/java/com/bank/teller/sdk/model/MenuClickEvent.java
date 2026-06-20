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
 * 菜单点击事件
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@JsonInclude(JsonInclude.Include.NON_NULL)
public class MenuClickEvent {
    @Builder.Default
    private String eventId = UUID.randomUUID().toString().replace("-", "");
    private String tellerId;
    private String tellerName;
    private String orgId;
    private String orgName;
    private String workstationId;

    private String menuId;
    private String menuName;
    private String menuPath;

    private Integer durationMs; // 停留时长(ms)

    @Builder.Default
    @JsonFormat(pattern = "yyyy-MM-dd'T'HH:mm:ss.SSS")
    private LocalDateTime eventTime = LocalDateTime.now();
}
