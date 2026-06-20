package com.bank.teller.query.controller;

import com.bank.teller.query.service.StatsQueryService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * 统计查询 REST API
 */
@RestController
@RequestMapping("/api/v1/stats")
@CrossOrigin(origins = "*")
public class StatsController {

    private final StatsQueryService statsQueryService;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");

    public StatsController(StatsQueryService statsQueryService) {
        this.statsQueryService = statsQueryService;
    }

    /**
     * 实时概览（大盘数据）
     * GET /api/v1/stats/overview
     */
    @GetMapping("/overview")
    public ResponseEntity<Map<String, Object>> overview() {
        return ResponseEntity.ok(statsQueryService.getRealtimeOverview());
    }

    /**
     * 菜单点击排行
     * GET /api/v1/stats/menu-clicks?date=20240620&topN=20
     */
    @GetMapping("/menu-clicks")
    public ResponseEntity<List<Map<String, Object>>> menuClicks(
            @RequestParam(required = false) String date,
            @RequestParam(defaultValue = "20") int topN) {
        if (date == null) date = LocalDate.now().format(DATE_FMT);
        return ResponseEntity.ok(statsQueryService.getMenuClickRanking(date, topN));
    }

    /**
     * 菜单跳转矩阵
     * GET /api/v1/stats/menu-jumps?date=20240620
     */
    @GetMapping("/menu-jumps")
    public ResponseEntity<List<Map<String, Object>>> menuJumps(
            @RequestParam(required = false) String date) {
        if (date == null) date = LocalDate.now().format(DATE_FMT);
        return ResponseEntity.ok(statsQueryService.getMenuJumpMatrix(date));
    }

    /**
     * 柜员个人统计
     * GET /api/v1/stats/tellers/{tellerId}
     */
    @GetMapping("/tellers/{tellerId}")
    public ResponseEntity<Map<String, Object>> tellerStats(@PathVariable String tellerId) {
        return ResponseEntity.ok(statsQueryService.getTellerStats(tellerId));
    }

    /**
     * 机构排名
     * GET /api/v1/stats/orgs/{orgId}/ranking?date=20240620&topN=20
     */
    @GetMapping("/orgs/{orgId}/ranking")
    public ResponseEntity<List<Map<String, Object>>> orgRanking(
            @PathVariable String orgId,
            @RequestParam(required = false) String date,
            @RequestParam(defaultValue = "20") int topN) {
        if (date == null) date = LocalDate.now().format(DATE_FMT);
        return ResponseEntity.ok(statsQueryService.getOrgRanking(orgId, date, topN));
    }

    /**
     * 健康检查
     */
    @GetMapping("/health")
    public ResponseEntity<Map<String, String>> health() {
        return ResponseEntity.ok(Map.of(
                "status", "UP",
                "service", "query-service"
        ));
    }
}
