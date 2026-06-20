-- 柜员实时统计平台 ClickHouse 建表脚本
-- 明细表：存储所有原始事件
CREATE TABLE IF NOT EXISTS teller_stats.teller_events
(
    event_time       DateTime,
    event_id         String,
    teller_id        String,
    teller_name      String,
    org_id           String,
    org_name         String,
    workstation_id   String,
    event_type       Enum8('menu_click' = 1, 'transaction' = 2, 'menu_jump' = 3),
    menu_id          String,
    menu_name        String,
    menu_path        String,
    business_type    String,
    business_code    String,
    amount           Decimal(18, 2),
    from_menu_id     String,
    from_menu_name   String,
    to_menu_id       String,
    to_menu_name     String,
    duration_ms      Int32,
    extra            String
)
ENGINE = MergeTree()
PARTITION BY toYYYYMMDD(event_time)
ORDER BY (event_time, teller_id, event_id)
TTL event_time + INTERVAL 90 DAY DELETE
SETTINGS index_granularity = 8192;

-- 物化视图：按分钟聚合菜单点击
CREATE MATERIALIZED VIEW IF NOT EXISTS teller_stats.mv_menu_click_minute
ENGINE = AggregatingMergeTree()
PARTITION BY toYYYYMMDD(window_start)
ORDER BY (window_start, org_id, menu_id)
POPULATE
AS
SELECT
    toStartOfMinute(event_time) AS window_start,
    org_id,
    org_name,
    menu_id,
    menu_name,
    teller_id,
    count()                       AS click_count,
    uniqExact(teller_id)          AS unique_tellers
FROM teller_stats.teller_events
WHERE event_type = 'menu_click'
GROUP BY window_start, org_id, org_name, menu_id, menu_name, teller_id;

-- 物化视图：按分钟聚合业务量
CREATE MATERIALIZED VIEW IF NOT EXISTS teller_stats.mv_transaction_minute
ENGINE = AggregatingMergeTree()
PARTITION BY toYYYYMMDD(window_start)
ORDER BY (window_start, org_id, business_type)
POPULATE
AS
SELECT
    toStartOfMinute(event_time) AS window_start,
    org_id,
    org_name,
    business_type,
    business_code,
    teller_id,
    count()                       AS txn_count,
    sum(amount)                   AS total_amount
FROM teller_stats.teller_events
WHERE event_type = 'transaction'
GROUP BY window_start, org_id, org_name, business_type, business_code, teller_id;

-- 物化视图：按小时聚合跳转矩阵
CREATE MATERIALIZED VIEW IF NOT EXISTS teller_stats.mv_menu_jump_hourly
ENGINE = SummingMergeTree()
PARTITION BY toYYYYMMDD(window_start)
ORDER BY (window_start, org_id, from_menu_id, to_menu_id)
POPULATE
AS
SELECT
    toStartOfHour(event_time) AS window_start,
    org_id,
    org_name,
    from_menu_id,
    from_menu_name,
    to_menu_id,
    to_menu_name,
    count()                   AS jump_count
FROM teller_stats.teller_events
WHERE event_type = 'menu_jump'
GROUP BY window_start, org_id, org_name, from_menu_id, from_menu_name, to_menu_id, to_menu_name;
