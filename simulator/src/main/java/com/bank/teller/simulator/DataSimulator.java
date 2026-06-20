package com.bank.teller.simulator;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 柜员事件数据模拟器
 * <p>
 * 模拟多个柜员同时产生菜单点击、业务办理、菜单跳转事件，
 * 批量发送到 collector-service 用于端到端测试。
 * <p>
 * 使用方式：
 * <pre>
 * mvn compile exec:java -pl simulator \
 *   -Dexec.args="http://localhost:8081 50 600" \
 *   -Dexec.classpathScope=compile
 * </pre>
 * 参数: 收集器地址 并行柜员数 运行秒数
 */
public class DataSimulator {
    private static final ObjectMapper objectMapper = new ObjectMapper()
            .registerModule(new JavaTimeModule());
    private static final Random random = ThreadLocalRandom.current();
    private static final AtomicInteger eventCounter = new AtomicInteger(0);
    private static volatile boolean running = true;

    // 模拟数据
    private static final String[] TELLER_IDS = {
            "T0001", "T0002", "T0003", "T0004", "T0005",
            "T0006", "T0007", "T0008", "T0009", "T0010",
            "T0011", "T0012", "T0013", "T0014", "T0015",
            "T0016", "T0017", "T0018", "T0019", "T0020"
    };
    private static final String[] TELLER_NAMES = {
            "张三", "李四", "王五", "赵六", "钱七",
            "孙八", "周九", "吴十", "郑一", "冯二",
            "陈三", "褚四", "卫五", "蒋六", "沈七",
            "韩八", "杨九", "朱一", "秦二", "许三"
    };
    private static final String[] ORG_IDS = {"ORG001", "ORG002", "ORG003"};
    private static final String[] ORG_NAMES = {"北京路支行", "人民路支行", "解放路支行"};

    private static final String[][] MENU_TREE = {
            {"M001", "存款业务", "/deposit"},
            {"M002", "取款业务", "/withdraw"},
            {"M003", "开户管理", "/account/open"},
            {"M004", "挂失业务", "/report/loss"},
            {"M005", "转账汇款", "/transfer"},
            {"M006", "理财销售", "/wealth"},
            {"M007", "对公业务", "/corporate"},
            {"M008", "外汇业务", "/forex"},
            {"M009", "查询统计", "/query"},
            {"M010", "系统设置", "/settings"}
    };
    private static final String[] BUSINESS_TYPES =
            {"存款", "取款", "开户", "挂失", "转账", "理财", "对公", "外汇"};
    private static final String[] BUSINESS_CODES =
            {"DEP", "WIT", "ACC", "LOS", "TRF", "WEA", "COR", "FOR"};

    private final String collectorUrl;
    private final int tellerCount;
    private final int durationSeconds;

    public DataSimulator(String collectorUrl, int tellerCount, int durationSeconds) {
        this.collectorUrl = collectorUrl;
        this.tellerCount = Math.min(tellerCount, TELLER_IDS.length);
        this.durationSeconds = durationSeconds;
    }

    public static void main(String[] args) throws Exception {
        String url = args.length > 0 ? args[0] : "http://localhost:8081";
        int tellers = args.length > 1 ? Integer.parseInt(args[1]) : 10;
        int duration = args.length > 2 ? Integer.parseInt(args[2]) : 60;

        System.out.println("╔══════════════════════════════════════════════╗");
        System.out.println("║  柜员事件数据模拟器                          ║");
        System.out.println("╠══════════════════════════════════════════════╣");
        System.out.println("║  Collector: " + padRight(url, 34) + "║");
        System.out.println("║  Tellers:   " + padRight(String.valueOf(tellers), 34) + "║");
        System.out.println("║  Duration:  " + padRight(duration + "s", 34) + "║");
        System.out.println("╚══════════════════════════════════════════════╝");

        new DataSimulator(url, tellers, duration).start();
    }

    private static String padRight(String s, int len) {
        StringBuilder sb = new StringBuilder(s);
        while (sb.length() < len) sb.append(' ');
        return sb.toString();
    }

    public void start() throws Exception {
        // 为每个柜员启动模拟线程
        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < tellerCount; i++) {
            int idx = i;
            Thread t = new Thread(() -> simulateTeller(idx), "sim-teller-" + idx);
            threads.add(t);
            t.start();
        }

        // 进度显示
        long startTime = System.currentTimeMillis();
        long endTime = startTime + durationSeconds * 1000L;
        while (System.currentTimeMillis() < endTime) {
            Thread.sleep(1000);
            long elapsed = (System.currentTimeMillis() - startTime) / 1000;
            int sent = eventCounter.get();
            System.out.printf("[%ds/%ds] 已发送 %d 条事件 (%.0f 条/秒)%n",
                    elapsed, durationSeconds, sent, (double) sent / Math.max(elapsed, 1));
        }

        running = false;
        for (Thread t : threads) {
            t.join(2000);
        }

        System.out.printf("%n✅ 模拟完成！共发送 %d 条事件%n", eventCounter.get());
    }

    private void simulateTeller(int tellerIndex) {
        String tellerId = TELLER_IDS[tellerIndex];
        String tellerName = TELLER_NAMES[tellerIndex];
        String orgId = ORG_IDS[tellerIndex % ORG_IDS.length];
        String orgName = ORG_NAMES[tellerIndex % ORG_IDS.length];
        String wsId = "WS-" + (1000 + tellerIndex);

        while (running) {
            try {
                // 每次产生 1-5 条事件
                int batchSize = random.nextInt(1, 5);
                List<Map<String, Object>> batch = new ArrayList<>(batchSize);

                for (int i = 0; i < batchSize; i++) {
                    int eventType = random.nextInt(10);

                    if (eventType < 5) {
                        // 50% 菜单点击
                        batch.add(createMenuClick(tellerId, tellerName, orgId, orgName, wsId));
                    } else if (eventType < 8) {
                        // 30% 业务办理
                        batch.add(createTransaction(tellerId, tellerName, orgId, orgName, wsId));
                    } else {
                        // 20% 菜单跳转
                        batch.add(createMenuJump(tellerId, tellerName, orgId, orgName, wsId));
                    }
                }

                // 发送批量
                sendBatch(batch);
                eventCounter.addAndGet(batch.size());

                // 随机间隔 200-2000ms
                Thread.sleep(random.nextInt(200, 2000));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception e) {
                System.err.println("[" + tellerId + "] Error: " + e.getMessage());
            }
        }
    }

    private Map<String, Object> createMenuClick(String tellerId, String tellerName,
                                                String orgId, String orgName, String wsId) {
        int menuIdx = random.nextInt(MENU_TREE.length);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", UUID.randomUUID().toString().replace("-", ""));
        event.put("tellerId", tellerId);
        event.put("tellerName", tellerName);
        event.put("orgId", orgId);
        event.put("orgName", orgName);
        event.put("workstationId", wsId);
        event.put("menuId", MENU_TREE[menuIdx][0]);
        event.put("menuName", MENU_TREE[menuIdx][1]);
        event.put("menuPath", MENU_TREE[menuIdx][2]);
        event.put("durationMs", random.nextInt(500, 30000));
        event.put("eventTime", LocalDateTime.now().toString());
        return event;
    }

    private Map<String, Object> createTransaction(String tellerId, String tellerName,
                                                  String orgId, String orgName, String wsId) {
        int bizIdx = random.nextInt(BUSINESS_TYPES.length);
        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", UUID.randomUUID().toString().replace("-", ""));
        event.put("tellerId", tellerId);
        event.put("tellerName", tellerName);
        event.put("orgId", orgId);
        event.put("orgName", orgName);
        event.put("workstationId", wsId);
        event.put("businessType", BUSINESS_TYPES[bizIdx]);
        event.put("businessCode", BUSINESS_CODES[bizIdx]);
        event.put("amount", Math.round(random.nextDouble() * 100000 * 100.0) / 100.0);
        event.put("customerId", "CUST" + (100000 + random.nextInt(900000)));
        event.put("durationMs", random.nextInt(10000, 300000));
        event.put("eventTime", LocalDateTime.now().toString());
        return event;
    }

    private Map<String, Object> createMenuJump(String tellerId, String tellerName,
                                               String orgId, String orgName, String wsId) {
        int fromIdx = random.nextInt(MENU_TREE.length);
        int toIdx = random.nextInt(MENU_TREE.length);
        // 避免跳到自身
        while (toIdx == fromIdx) toIdx = random.nextInt(MENU_TREE.length);

        Map<String, Object> event = new LinkedHashMap<>();
        event.put("eventId", UUID.randomUUID().toString().replace("-", ""));
        event.put("tellerId", tellerId);
        event.put("tellerName", tellerName);
        event.put("orgId", orgId);
        event.put("orgName", orgName);
        event.put("workstationId", wsId);
        event.put("fromMenuId", MENU_TREE[fromIdx][0]);
        event.put("fromMenuName", MENU_TREE[fromIdx][1]);
        event.put("toMenuId", MENU_TREE[toIdx][0]);
        event.put("toMenuName", MENU_TREE[toIdx][1]);
        event.put("durationMs", random.nextInt(100, 5000));
        event.put("eventTime", LocalDateTime.now().toString());
        return event;
    }

    private void sendBatch(List<Map<String, Object>> batch) {
        try {
            String json = objectMapper.writeValueAsString(batch);
            URI uri = new URI(collectorUrl + "/api/v1/events/batch");
            HttpURLConnection conn = (HttpURLConnection) uri.toURL().openConnection();
            conn.setRequestMethod("POST");
            conn.setRequestProperty("Content-Type", "application/json");
            conn.setRequestProperty("X-Source", "simulator");
            conn.setDoOutput(true);
            conn.setConnectTimeout(3000);
            conn.setReadTimeout(5000);

            try (OutputStream os = conn.getOutputStream()) {
                os.write(json.getBytes());
                os.flush();
            }

            int code = conn.getResponseCode();
            if (code != 200) {
                System.err.println("Send failed, status=" + code);
            }
            conn.disconnect();
        } catch (Exception e) {
            // Simulator 内部错误不需要抛到外层
            System.err.println("Send error: " + e.getMessage());
        }
    }
}
