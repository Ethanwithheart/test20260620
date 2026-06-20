package com.bank.teller.query.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 实时数据查询服务
 * <p>
 * 从 Redis 读取聚合后的实时指标。
 */
@Service
public class StatsQueryService {
    private static final Logger log = LoggerFactory.getLogger(StatsQueryService.class);

    private final RedisTemplate<String, String> redisTemplate;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter MINUTE_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    public StatsQueryService(RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    /**
     * 获取实时概览（大盘数据）
     */
    public Map<String, Object> getRealtimeOverview() {
        String date = LocalDate.now().format(DATE_FMT);
        Map<String, Object> overview = new LinkedHashMap<>();

        // 活跃柜员数
        String activeKey = "teller:active:" + date;
        Long activeCount = redisTemplate.opsForZSet().size(activeKey);
        overview.put("activeTellers", activeCount != null ? activeCount : 0);

        // 今日总交易量
        String globalTxnKey = "global:txn:today:" + date;
        String txnVal = redisTemplate.opsForValue().get(globalTxnKey);
        overview.put("totalTransactions", txnVal != null ? Long.parseLong(txnVal) : 0);

        // 当前分钟点击量
        String nowMinute = LocalDateTime.now().format(MINUTE_FMT);
        String clickKey = "teller:click:" + date + ":" + nowMinute;
        Long clickCount = redisTemplate.opsForZSet().size(clickKey);
        overview.put("currentMinuteClicks", clickCount != null ? clickCount : 0);

        // 当前时间
        overview.put("timestamp", LocalDateTime.now().toString());

        return overview;
    }

    /**
     * 获取菜单点击排行
     */
    public List<Map<String, Object>> getMenuClickRanking(String date, int topN) {
        String key = "teller:click:today:" + date;
        Set<ZSetOperations.TypedTuple<String>> tuples =
                redisTemplate.opsForZSet().reverseRangeWithScores(key, 0, topN - 1);

        if (tuples == null) return Collections.emptyList();

        List<Map<String, Object>> result = new ArrayList<>();
        int rank = 1;
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            if (tuple.getValue() == null) continue;
            String[] parts = tuple.getValue().split(":", 2);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("rank", rank++);
            item.put("tellerId", parts.length > 0 ? parts[0] : tuple.getValue());
            item.put("menuId", parts.length > 1 ? parts[1] : "");
            item.put("count", tuple.getScore() != null ? tuple.getScore().longValue() : 0);
            result.add(item);
        }
        return result;
    }

    /**
     * 获取菜单跳转矩阵
     */
    public List<Map<String, Object>> getMenuJumpMatrix(String date) {
        String key = "menu:jump:matrix:" + date;
        Map<Object, Object> entries = redisTemplate.opsForHash().entries(key);

        if (entries.isEmpty()) return Collections.emptyList();

        List<Map<String, Object>> result = new ArrayList<>();
        for (Map.Entry<Object, Object> entry : entries.entrySet()) {
            String pair = entry.getKey().toString();
            String[] menus = pair.split("->", 2);
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("source", menus.length > 0 ? menus[0] : "");
            item.put("target", menus.length > 1 ? menus[1] : "");
            item.put("value", Long.parseLong(entry.getValue().toString()));
            result.add(item);
        }

        // 按跳转量降序排列
        result.sort((a, b) -> Long.compare(
                (Long) b.get("value"), (Long) a.get("value")));

        return result;
    }

    /**
     * 获取柜员个人统计
     */
    public Map<String, Object> getTellerStats(String tellerId) {
        String date = LocalDate.now().format(DATE_FMT);
        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("tellerId", tellerId);
        stats.put("date", date);

        // 今日各业务量
        String txnKey = "teller:txn:today:" + date + ":" + tellerId;
        Map<Object, Object> txnMap = redisTemplate.opsForHash().entries(txnKey);
        stats.put("transactions", txnMap);

        // 今日业务总笔数
        long totalTxn = txnMap.values().stream()
                .mapToLong(v -> Long.parseLong(v.toString()))
                .sum();
        stats.put("totalTransactions", totalTxn);

        // 今日金额汇总
        String amtKey = "teller:amount:today:" + date + ":" + tellerId;
        Map<Object, Object> amtMap = redisTemplate.opsForHash().entries(amtKey);
        double totalAmount = amtMap.values().stream()
                .mapToDouble(v -> Double.parseDouble(v.toString()) / 100.0)
                .sum();
        stats.put("totalAmount", totalAmount);

        // 活跃状态
        String activeKey = "teller:active:" + date;
        Double score = redisTemplate.opsForZSet().score(activeKey, tellerId);
        stats.put("active", score != null);

        return stats;
    }

    /**
     * 获取机构排名
     */
    public List<Map<String, Object>> getOrgRanking(String orgId, String date, int topN) {
        String key = "org:txn:today:" + date + ":" + orgId;
        Set<ZSetOperations.TypedTuple<String>> tuples =
                redisTemplate.opsForZSet().reverseRangeWithScores(key, 0, topN - 1);

        if (tuples == null) return Collections.emptyList();

        List<Map<String, Object>> result = new ArrayList<>();
        int rank = 1;
        for (ZSetOperations.TypedTuple<String> tuple : tuples) {
            if (tuple.getValue() == null) continue;
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("rank", rank++);
            item.put("tellerId", tuple.getValue());
            item.put("count", tuple.getScore() != null ? tuple.getScore().longValue() : 0);
            result.add(item);
        }
        return result;
    }
}
