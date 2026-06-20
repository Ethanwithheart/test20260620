package com.bank.teller.sdk;

import com.bank.teller.sdk.model.MenuClickEvent;
import com.bank.teller.sdk.model.MenuJumpEvent;
import com.bank.teller.sdk.model.TransactionEvent;
import com.bank.teller.sdk.sender.BatchEventSender;

/**
 * 柜员事件采集器 — 主入口
 * <p>
 * 厂商将 SDK 嵌入桌面客户端后，只需调用本类的静态方法即可完成埋点。
 * 采集器自动在后台缓存、批量发送事件到收集服务。
 * <p>
 * 使用示例：
 * <pre>{@code
 * TellerEventCollector.init("http://collector:8080");
 *
 * // 菜单点击
 * TellerEventCollector.menuClick("T001", "M001", "存款业务", null);
 *
 * // 业务办理
 * TellerEventCollector.transaction("T001", "存款", "DEPOSIT_001", new BigDecimal("10000.00"));
 *
 * // 菜单跳转
 * TellerEventCollector.menuJump("T001", "M001", "存款菜单", "M002", "取款菜单", 3000);
 *
 * // 应用关闭时
 * TellerEventCollector.shutdown();
 * }</pre>
 * <p>
 * 注意：init() 只需调用一次；shutdown() 在 JVM 关闭前调用以确保数据发送完毕。
 */
public class TellerEventCollector {

    private static BatchEventSender sender;
    private static volatile boolean initialized = false;

    private TellerEventCollector() {
    }

    /**
     * 初始化采集器
     *
     * @param collectorUrl 收集服务地址，例如 "http://localhost:8080"
     */
    public static synchronized void init(String collectorUrl) {
        if (initialized) {
            return;
        }
        sender = new BatchEventSender(collectorUrl);
        initialized = true;
    }

    /**
     * 初始化采集器（自定义参数）
     *
     * @param collectorUrl    收集服务地址
     * @param batchSize       每批最大事件数
     * @param flushIntervalMs 刷新间隔（毫秒）
     */
    public static synchronized void init(String collectorUrl, int batchSize, int flushIntervalMs) {
        if (initialized) {
            return;
        }
        sender = new BatchEventSender(collectorUrl, batchSize, flushIntervalMs);
        initialized = true;
    }

    // ---- 事件采集方法 ----

    /**
     * 采集菜单点击事件
     */
    public static void menuClick(MenuClickEvent event) {
        checkInit();
        sender.enqueue(event);
    }

    /**
     * 采集菜单点击事件（便捷方法）
     */
    public static void menuClick(String tellerId, String menuId, String menuName,
                                 Integer durationMs) {
        checkInit();
        MenuClickEvent event = MenuClickEvent.builder()
                .tellerId(tellerId)
                .menuId(menuId)
                .menuName(menuName)
                .durationMs(durationMs)
                .build();
        sender.enqueue(event);
    }

    /**
     * 采集业务办理事件
     */
    public static void transaction(TransactionEvent event) {
        checkInit();
        sender.enqueue(event);
    }

    /**
     * 采集业务办理事件（便捷方法）
     */
    public static void transaction(String tellerId, String businessType, String businessCode,
                                   java.math.BigDecimal amount) {
        checkInit();
        TransactionEvent event = TransactionEvent.builder()
                .tellerId(tellerId)
                .businessType(businessType)
                .businessCode(businessCode)
                .amount(amount)
                .build();
        sender.enqueue(event);
    }

    /**
     * 采集菜单跳转事件
     */
    public static void menuJump(MenuJumpEvent event) {
        checkInit();
        sender.enqueue(event);
    }

    /**
     * 采集菜单跳转事件（便捷方法）
     */
    public static void menuJump(String tellerId, String fromMenuId, String fromMenuName,
                                String toMenuId, String toMenuName, Integer durationMs) {
        checkInit();
        MenuJumpEvent event = MenuJumpEvent.builder()
                .tellerId(tellerId)
                .fromMenuId(fromMenuId)
                .fromMenuName(fromMenuName)
                .toMenuId(toMenuId)
                .toMenuName(toMenuName)
                .durationMs(durationMs)
                .build();
        sender.enqueue(event);
    }

    /**
     * 关闭采集器，发送所有剩余数据
     */
    public static void shutdown() {
        if (sender != null) {
            sender.shutdown();
        }
        initialized = false;
    }

    private static void checkInit() {
        if (!initialized || sender == null) {
            throw new IllegalStateException(
                    "TellerEventCollector not initialized. Call TellerEventCollector.init(url) first.");
        }
    }
}
