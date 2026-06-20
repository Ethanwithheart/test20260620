package com.bank.teller.query.websocket;

import com.bank.teller.query.service.StatsQueryService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.Map;

/**
 * WebSocket 实时推送服务
 * <p>
 * 定时从 Redis 读取最新统计数据，推送到订阅的 Dashboard 客户端。
 * <p>
 * 推送频道：
 * - /topic/overview   — 实时大盘（1s 间隔）
 * - /topic/menu-clicks — 菜单点击排行（5s 间隔）
 * - /topic/menu-jumps  — 跳转矩阵（10s 间隔）
 */
@Component
public class RealTimePushService {
    private static final Logger log = LoggerFactory.getLogger(RealTimePushService.class);

    private final SimpMessagingTemplate messagingTemplate;
    private final StatsQueryService statsQueryService;

    public RealTimePushService(SimpMessagingTemplate messagingTemplate,
                               StatsQueryService statsQueryService) {
        this.messagingTemplate = messagingTemplate;
        this.statsQueryService = statsQueryService;
    }

    /**
     * 每 1 秒推送实时大盘数据
     */
    @Scheduled(fixedRate = 1000)
    public void pushOverview() {
        try {
            Map<String, Object> overview = statsQueryService.getRealtimeOverview();
            messagingTemplate.convertAndSend("/topic/overview", overview);
        } catch (Exception e) {
            log.error("Error pushing overview", e);
        }
    }

    /**
     * 每 5 秒推送菜单点击排行
     */
    @Scheduled(fixedRate = 5000)
    public void pushMenuClicks() {
        try {
            var clicks = statsQueryService.getMenuClickRanking(
                    java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")),
                    20);
            messagingTemplate.convertAndSend("/topic/menu-clicks", Map.of(
                    "data", clicks,
                    "timestamp", java.time.LocalDateTime.now().toString()
            ));
        } catch (Exception e) {
            log.error("Error pushing menu clicks", e);
        }
    }

    /**
     * 每 10 秒推送菜单跳转矩阵
     */
    @Scheduled(fixedRate = 10000)
    public void pushMenuJumps() {
        try {
            var jumps = statsQueryService.getMenuJumpMatrix(
                    java.time.LocalDate.now().format(java.time.format.DateTimeFormatter.ofPattern("yyyyMMdd")));
            messagingTemplate.convertAndSend("/topic/menu-jumps", Map.of(
                    "data", jumps,
                    "timestamp", java.time.LocalDateTime.now().toString()
            ));
        } catch (Exception e) {
            log.error("Error pushing menu jumps", e);
        }
    }
}
