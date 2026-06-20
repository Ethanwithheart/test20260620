package com.bank.teller.stream.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ZSetOperations;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.Set;

/**
 * Redis 操作服务
 * <p>
 * 封装所有与实时统计相关的 Redis 读写操作。
 * Key 设计规则：
 * - teller:click:menu:{date}:{minute}   → ZSet(tellerId, count)  —— 按分钟菜单点击
 * - teller:txn:today:{tellerId}         → Hash{type: count}       —— 柜员今日各业务量
 * - menu:jump:matrix:{date}             → Hash{"from->to": count} —— 跳转矩阵
 * - teller:active                       → ZSet(tellerId, timestamp) —— 活跃柜员
 * - org:txn:today:{orgId}               → ZSet(tellerId, count)  —— 机构今日排名
 */
@Component
public class RedisService {
    private static final Logger log = LoggerFactory.getLogger(RedisService.class);

    private final RedisTemplate<String, String> redisTemplate;

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter MINUTE_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmm");

    public RedisService(RedisTemplate<String, String> redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    // ========== 菜单点击 ==========

    /**
     * 累加柜员菜单点击次数（按分钟窗口）
     */
    public void incrementMenuClick(String tellerId, String orgId, String menuId, long count) {
        String now = LocalDateTime.now().format(MINUTE_FMT);
        String date = LocalDate.now().format(DATE_FMT);

        // 按分钟统计：teller:click:{date}:{minute}
        String minuteKey = "teller:click:" + date + ":" + now;
        redisTemplate.opsForZSet().incrementScore(minuteKey, tellerId + ":" + menuId, count);
        redisTemplate.expire(minuteKey, java.time.Duration.ofHours(2));

        // 今日汇总：teller:click:today:{date}
        String dayKey = "teller:click:today:" + date;
        redisTemplate.opsForZSet().incrementScore(dayKey, tellerId + ":" + menuId, count);
        redisTemplate.expire(dayKey, java.time.Duration.ofDays(2));

        // 机构维度：org:click:{date}:{orgId}
        String orgKey = "org:click:" + date + ":" + orgId;
        redisTemplate.opsForZSet().incrementScore(orgKey, menuId, count);
        redisTemplate.expire(orgKey, java.time.Duration.ofDays(2));
    }

    // ========== 业务办理 ==========

    /**
     * 累加柜员业务量
     */
    public void incrementTransaction(String tellerId, String orgId, String businessType,
                                     String businessCode, double amount, long count) {
        String date = LocalDate.now().format(DATE_FMT);

        // 今日各类型业务量：teller:txn:today:{tellerId}
        String txnKey = "teller:txn:today:" + date + ":" + tellerId;
        redisTemplate.opsForHash().increment(txnKey, businessType, count);
        redisTemplate.expire(txnKey, java.time.Duration.ofDays(2));

        // 今日金额：teller:amount:today:{tellerId}
        String amtKey = "teller:amount:today:" + date + ":" + tellerId;
        redisTemplate.opsForHash().increment(amtKey, businessType, Math.round(amount * 100));
        redisTemplate.expire(amtKey, java.time.Duration.ofDays(2));

        // 机构维度排名：org:txn:today:{date}:{orgId}
        String orgRankKey = "org:txn:today:" + date + ":" + orgId;
        redisTemplate.opsForZSet().incrementScore(orgRankKey, tellerId, count);
        redisTemplate.expire(orgRankKey, java.time.Duration.ofDays(2));
    }

    // ========== 菜单跳转 ==========

    /**
     * 记录菜单跳转（源→目标矩阵）
     */
    public void recordMenuJump(String tellerId, String fromMenuId, String fromMenuName,
                               String toMenuId, String toMenuName) {
        String date = LocalDate.now().format(DATE_FMT);
        String matrixKey = "menu:jump:matrix:" + date;

        String pair = fromMenuId + "->" + toMenuId;
        redisTemplate.opsForHash().increment(matrixKey, pair, 1);
        redisTemplate.expire(matrixKey, java.time.Duration.ofDays(7));

        // 个人跳转计数
        String tellerJumpKey = "teller:jump:today:" + date + ":" + tellerId;
        redisTemplate.opsForHash().increment(tellerJumpKey, pair, 1);
        redisTemplate.expire(tellerJumpKey, java.time.Duration.ofDays(2));
    }

    // ========== 活跃柜员 ==========

    /**
     * 更新柜员最后活跃时间
     */
    public void updateTellerActive(String tellerId, String orgId) {
        String date = LocalDate.now().format(DATE_FMT);
        String activeKey = "teller:active:" + date;
        long now = System.currentTimeMillis() / 1000;
        redisTemplate.opsForZSet().add(activeKey, tellerId, now);
        redisTemplate.expire(activeKey, java.time.Duration.ofDays(2));
    }

    // ========== 查询方法 ==========

    /**
     * 获取 TopN 菜单点击排行
     */
    public Set<ZSetOperations.TypedTuple<String>> getTopMenuClicks(String date, int topN) {
        String key = "teller:click:today:" + date;
        return redisTemplate.opsForZSet().reverseRangeWithScores(key, 0, topN - 1);
    }

    /**
     * 获取跳转矩阵数据
     */
    public Map<Object, Object> getMenuJumpMatrix(String date) {
        String key = "menu:jump:matrix:" + date;
        return redisTemplate.opsForHash().entries(key);
    }

    /**
     * 获取活跃柜员数量
     */
    public long getActiveTellerCount(String date) {
        String key = "teller:active:" + date;
        Long count = redisTemplate.opsForZSet().size(key);
        return count != null ? count : 0;
    }

    /**
     * 获取今日总业务量
     */
    public long getTodayTotalTransactions() {
        String date = LocalDate.now().format(DATE_FMT);
        // 扫描所有 teller:txn:today 前缀
        // 简化做法：使用一个全局计数器
        String globalKey = "global:txn:today:" + date;
        String val = redisTemplate.opsForValue().get(globalKey);
        return val != null ? Long.parseLong(val) : 0;
    }

    /**
     * 全局交易量递增
     */
    public void incrementGlobalTransactionCount() {
        String date = LocalDate.now().format(DATE_FMT);
        String key = "global:txn:today:" + date;
        redisTemplate.opsForValue().increment(key);
        redisTemplate.expire(key, java.time.Duration.ofDays(2));
    }
}
