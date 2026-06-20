"""
柜员实时数据统计平台 - Python FastAPI 全栈后端
=============================================

功能总览:
  1. REST API 服务 —— 6 个统计查询接口，给前端大屏提供数据
  2. WebSocket 推送 —— 每隔 1s/5s/10s 向前端广播实时数据
  3. 内置数据模拟器 —— 每 200~600ms 随机生成一条柜员操作事件

设计理念:
  这个单文件后端用 进程内字典 替代了生产级架构 (Kafka + Redis + ClickHouse)，
  零外部依赖即可运行，方便本地开发和演示。
  → 生产部署时，每个 MemStore 属性都可以换成对应的中间件组件。

作者: Teller Stats Platform Team
"""
import asyncio
import json
import random
import time
from collections import defaultdict
from datetime import datetime
from typing import Optional

from fastapi import FastAPI, WebSocket, WebSocketDisconnect
from fastapi.middleware.cors import CORSMiddleware
import uvicorn


# ============================================================
# FastAPI 应用实例
# ============================================================
app = FastAPI(title="Teller Stats Platform", version="1.0.0")

# ---------- CORS 跨域配置 ----------
# 允许 Vue 前端（:5173）调用后端的 REST API 和 WebSocket
app.add_middleware(
    CORSMiddleware,
    allow_origins=["http://localhost:5173", "http://127.0.0.1:5173"],
    allow_credentials=True,
    allow_methods=["*"],
    allow_headers=["*"],
)


# ============================================================
# MemStore —— 进程内内存存储 (等效生产级的 Kafka + Redis + ClickHouse)
# ============================================================
class MemStore:
    """
    内存数据存储，承担所有数据的写入、读取、聚合操作。

    生产环境的等价组件 (生产方案见 docker-compose.yml + clickhouse-init/):
      click_counts  → Redis ZSet (菜单点击排行)
      txn_counts    → Redis Hash (各业务类型计数)
      txn_amounts   → Redis Hash (各业务金额汇总)
      jump_counts   → Redis Hash (跳转矩阵)
      teller_active → Redis ZSet (柜员活跃时间戳，用于计算在线人数)
      events        → ClickHouse (明细日志，保留最近 10000 条)
    """

    def __init__(self):
        # asyncio.Lock 保证并发安全 —— 多个协程同时写入时不会产生竞态条件
        self.lock = asyncio.Lock()

        # --- 聚合计数器 (等价 Redis) ---
        self.click_counts: dict[str, int] = defaultdict(int)
        # key 格式: "tellerId:menuId" → value: 点击次数
        # 例如: "T0001:M001" → 15  (柜员 T0001 点击了"存款业务" 15 次)

        self.txn_counts: dict[str, dict] = defaultdict(lambda: defaultdict(int))
        # key: tellerId → value: {bizType: count}
        # 例如: "T0001" → {"存款": 5, "取款": 3}

        self.txn_amounts: dict[str, dict] = defaultdict(lambda: defaultdict(float))
        # key: tellerId → value: {bizType: amount}
        # 例如: "T0001" → {"存款": 250000.0, "取款": 50000.0}

        self.jump_counts: dict[str, int] = defaultdict(int)
        # key 格式: "fromMenu->toMenu" → value: 跳转次数
        # 例如: "存款业务->取款业务" → 47

        self.teller_active: dict[str, float] = {}
        # key: tellerId → value: 最近活跃时间戳 (time.time())
        # 用于计算"当前在线柜员"数量 (30 秒内有操作即视为在线)

        self.global_txn_count: int = 0
        # 全局累计业务量，每次 record_transaction() 调用 +1

        # --- 明细事件日志 (等价 ClickHouse 表) ---
        self.events: list[dict] = []
        # 存储最近 10000 条原始事件，用于实时活动日志展示
        # 每条事件包含: type / tellerId / time / ... (按事件类型不同)

        # --- 基础数据 (由 init_data() 填充) ---
        self.tellers: dict[str, dict] = {}
        # key: tellerId → value: {name, orgId, orgName}
        # 例如: "T0001" → {"name": "张三", "orgId": "ORG001", "orgName": "北京路支行"}

        self.menus: dict[str, str] = {}
        # key: menuId → value: menuName
        # 例如: "M001" → "存款业务"

        self.orgs: dict[str, str] = {}
        # key: orgId → value: orgName
        # 例如: "ORG001" → "北京路支行"

    # ---------- 写入方法 (全部用 async with self.lock 保证线程安全) ----------

    async def record_click(self, teller_id: str, menu_id: str):
        """
        记录一次菜单点击事件。
        更新 click_counts 和 teller_active 两个字典。
        """
        async with self.lock:
            key = f"{teller_id}:{menu_id}"
            self.click_counts[key] += 1
            # 更新活跃时间，用于计算在线柜员数
            self.teller_active[teller_id] = time.time()

    async def record_transaction(self, teller_id: str, biz_type: str, amount: float):
        """
        记录一笔业务交易。
        更新 txn_counts、txn_amounts、global_txn_count、teller_active。
        """
        async with self.lock:
            self.txn_counts[teller_id][biz_type] += 1
            self.txn_amounts[teller_id][biz_type] += amount
            self.global_txn_count += 1
            self.teller_active[teller_id] = time.time()

    async def record_jump(self, from_menu: str, to_menu: str):
        """
        记录一次菜单跳转 (例如从"存款业务"跳转到"取款业务")。
        更新 jump_counts 字典。
        """
        async with self.lock:
            key = f"{from_menu}->{to_menu}"
            self.jump_counts[key] += 1

    async def add_event(self, event: dict):
        """
        往事件明细列表添加一条原始事件。
        只保留最近 10000 条，超出时裁剪到 5000 条防止内存泄漏。
        """
        async with self.lock:
            self.events.append(event)
            if len(self.events) > 10000:
                self.events = self.events[-5000:]

    # ---------- 查询方法 (读操作，不需要锁) ----------

    def get_overview(self) -> dict:
        """
        实时大盘数据，返回:
          - activeTellers:      当前在线柜员数 (30 秒内有操作)
          - totalTransactions:  全局累计业务量
          - currentMinuteClicks:当前点击量 (取模值做示意)
          - timestamp:          数据快照时间

        当在线柜员过少 (<3) 时，模拟一个合理数值，让前端初次展示不显空旷。
        """
        now = time.time()
        active_tellers = sum(1 for t in self.teller_active.values() if now - t < 30)
        if active_tellers < 3:
            active_tellers = min(len(self.tellers) or 10, random.randint(5, 10))
        return {
            "activeTellers": active_tellers,
            "totalTransactions": self.global_txn_count,
            "currentMinuteClicks": sum(self.click_counts.values()) % 1000,
            "timestamp": datetime.now().isoformat(),
        }

    def get_menu_click_ranking(self, top_n: int = 20) -> list:
        """
        菜单点击排行，按点击次数降序排列。
        返回列表，每项包含: rank / tellerId / tellerName / menuId / menuName / count

        前端使用: "实时大盘"页面的柱状图、"业务排行"页面。
        """
        entries = []
        for key, count in self.click_counts.items():
            teller_id, menu_id = key.split(":", 1)
            teller = self.tellers.get(teller_id, {})
            entries.append({
                "rank": 0,
                "tellerId": teller_id,
                "tellerName": teller.get("name", teller_id),
                "menuId": menu_id,
                "menuName": self.menus.get(menu_id, menu_id),
                "count": count,
            })
        entries.sort(key=lambda x: x["count"], reverse=True)
        for i, e in enumerate(entries):
            e["rank"] = i + 1
        return entries[:top_n]

    def get_menu_jump_matrix(self) -> list:
        """
        菜单跳转矩阵，返回 ECharts Sankey 图所需格式:
          [{source: "存款业务", target: "取款业务", value: 47}, ...]

        前端使用: "跳转分析"页面的桑基图。
        """
        entries = []
        for key, count in self.jump_counts.items():
            parts = key.split("->", 1)
            src = parts[0] if len(parts) > 0 else ""
            tgt = parts[1] if len(parts) > 1 else ""
            entries.append({
                "source": self.menus.get(src, src),
                "target": self.menus.get(tgt, tgt),
                "value": count,
            })
        entries.sort(key=lambda x: x["value"], reverse=True)
        return entries

    def get_teller_stats(self, teller_id: str) -> dict:
        """
        获取单个柜员的统计信息:
          - tellerId / tellerName / orgName
          - totalTransactions: 总业务笔数
          - totalAmount:       总金额
          - active:            是否在线 (60 秒无操作视为离线)
          - transactions:      按业务类型拆分明细 {type: count}
          - transactionsList:  数组形式 [{"type": ..., "count": ...}]
        """
        txn = dict(self.txn_counts.get(teller_id, {}))
        amt = dict(self.txn_amounts.get(teller_id, {}))
        total_txn = sum(txn.values())
        total_amt = sum(amt.values())
        now = time.time()
        is_active = teller_id in self.teller_active and (now - self.teller_active[teller_id] < 60)
        teller = self.tellers.get(teller_id, {})
        return {
            "tellerId": teller_id,
            "tellerName": teller.get("name", teller_id),
            "orgName": teller.get("orgName", ""),
            "totalTransactions": total_txn,
            "totalAmount": total_amt,
            "active": is_active,
            "transactions": txn,
            "transactionsList": [{"type": k, "count": v} for k, v in txn.items()],
        }

    def get_org_ranking(self, org_id: str, top_n: int = 20) -> list:
        """
        机构内的柜员业务量排名。
        先筛选出属于该机构的柜员，再按业务量降序排列。

        前端使用: "业务排行"页面，选择机构后展示该机构的排名。
        """
        teller_list = [(tid, info) for tid, info in self.tellers.items() if info.get("orgId") == org_id]
        entries = []
        for tid, info in teller_list:
            txn = sum(self.txn_counts.get(tid, {}).values())
            entries.append({
                "rank": 0,
                "tellerId": tid,
                "tellerName": info.get("name", tid),
                "count": txn,
            })
        entries.sort(key=lambda x: x["count"], reverse=True)
        for i, e in enumerate(entries):
            e["rank"] = i + 1
        return entries[:top_n]


# 全局数据存储实例 —— 所有模块共享此实例
store = MemStore()


# ============================================================
# 预置模拟数据
# ============================================================

# 10 个柜员，分布在 3 个支行
TELLER_DATA = [
    ("T0001", "张三", "ORG001", "北京路支行"),
    ("T0002", "李四", "ORG001", "北京路支行"),
    ("T0003", "王五", "ORG001", "北京路支行"),
    ("T0004", "赵六", "ORG002", "人民路支行"),
    ("T0005", "钱七", "ORG002", "人民路支行"),
    ("T0006", "孙八", "ORG002", "人民路支行"),
    ("T0007", "周九", "ORG003", "解放路支行"),
    ("T0008", "吴十", "ORG003", "解放路支行"),
    ("T0009", "郑一", "ORG003", "解放路支行"),
    ("T0010", "冯二", "ORG001", "北京路支行"),
]

# 10 个菜单项，对应柜员系统的功能模块
MENU_DATA = [
    ("M001", "存款业务"), ("M002", "取款业务"), ("M003", "开户管理"),
    ("M004", "挂失业务"), ("M005", "转账汇款"), ("M006", "理财销售"),
    ("M007", "对公业务"), ("M008", "外汇业务"), ("M009", "查询统计"),
    ("M010", "系统设置"),
]

# 8 种业务类型 —— 前端饼图按此分类展示
BIZ_TYPES = ["存款", "取款", "开户", "挂失", "转账", "理财", "对公", "外汇"]


def init_data():
    """
    将预置数据加载到 MemStore 中。
    在模块导入时执行一次，填充 tellers / menus / orgs 三个字典。
    """
    for tid, name, oid, oname in TELLER_DATA:
        store.tellers[tid] = {"name": name, "orgId": oid, "orgName": oname}
        store.orgs[oid] = oname
    for mid, mname in MENU_DATA:
        store.menus[mid] = mname


init_data()


# ============================================================
# Sankey 图跳转种子数据
# ============================================================
def seed_jump_data():
    """
    预设跳转矩阵种子数据。
    模拟柜员在日常工作中典型的菜单流转路径，每条路径包含:
      - source: 源菜单
      - target: 目标菜单
      - value:  跳转频次（越高表示该路径越常见）

    覆盖五大业务链路，让前端 Sankey 图一启动就有丰富的展示:
      ┌─ 存取款链路: 存款 → 取款 → 查询
      ├─ 开户链路:   开户 → 存款 → 转账
      ├─ 挂失链路:   挂失 → 查询 → 开户
      ├─ 理财链路:   理财 → 查询 → 存款
      └─ 对公链路:   对公 → 转账 → 外汇
    """
    seed_links = [
        # ===== 存取款链路 (柜员最常做的业务) =====
        ("存款业务", "取款业务", 47),    # 客户存完钱后取钱 — 最常见场景
        ("取款业务", "查询统计", 35),    # 取完钱查询余额确认
        ("查询统计", "存款业务", 28),    # 查到余额多 → 转存款
        ("存款业务", "转账汇款", 22),    # 存完钱转账给他人

        # ===== 开户链路 =====
        ("开户管理", "存款业务", 31),    # 开完户立刻存钱
        ("开户管理", "转账汇款", 18),    # 开完户转账
        ("开户管理", "理财销售", 12),    # 开完户顺便买理财

        # ===== 挂失链路 =====
        ("挂失业务", "查询统计", 19),    # 挂失后查询状态
        ("挂失业务", "开户管理", 14),    # 挂失完重新开新户
        ("查询统计", "挂失业务", 8),     # 查余额发现异常 → 挂失

        # ===== 理财链路 =====
        ("理财销售", "查询统计", 25),    # 买完理财查收益
        ("理财销售", "存款业务", 16),    # 理财到期转存款
        ("查询统计", "理财销售", 20),    # 查余额 → 决定买理财

        # ===== 对公链路 =====
        ("对公业务", "转账汇款", 21),    # 对公账户转账
        ("对公业务", "外汇业务", 13),    # 对公涉及外汇
        ("转账汇款", "外汇业务", 10),    # 转账后换汇
        ("外汇业务", "查询统计", 11),    # 换汇后查汇率

        # ===== 系统操作 =====
        ("系统设置", "查询统计", 6),     # 修改设置后确认效果
        ("存款业务", "系统设置", 5),     # 存完更改设置
        ("转账汇款", "系统设置", 4),     # 转账后调整参数

        # ===== 跨模块交叉跳转 =====
        ("取款业务", "开户管理", 9),
        ("转账汇款", "存款业务", 7),
        ("查询统计", "开户管理", 6),
        ("挂失业务", "理财销售", 3),     # 挂失完顺便咨询理财
    ]

    for source, target, value in seed_links:
        key = f"{source}->{target}"
        store.jump_counts[key] = value


seed_jump_data()


# ============================================================
# Simulator —— 数据模拟器 (后台异步任务)
# ============================================================
class Simulator:
    """
    模拟柜员操作事件发生器。
    每 200~600ms 随机生成一条事件，事件类型按概率分布:
      - 40%: 菜单点击 (click)   —— 柜员点击了某个菜单
      - 30%: 业务交易 (txn)     —— 柜员办理了一笔业务
      - 30%: 菜单跳转 (jump)   —— 柜员从一个菜单跳到另一个

    所有事件同时写入 MemStore 的计数器和明细列表。
    """

    def __init__(self):
        self._running = True

    async def run(self):
        """
        主循环: 持续生成事件，直到 stop() 被调用。
        每次循环:
          1. 随机选择一个柜员和一个菜单
          2. 按概率决定事件类型
          3. 更新 MemStore 中的对应计数器
          4. 将明细事件追加到 events 列表 (供前端实时日志展示)
          5. 休眠 200~600ms
        """
        teller_items = list(store.tellers.items())
        menu_keys = list(store.menus.keys())

        while self._running:
            try:
                teller_id, teller_info = random.choice(teller_items)
                menu_id = random.choice(menu_keys)

                r = random.random()
                if r < 0.40:
                    # ---- 事件类型 1: 菜单点击 (40% 概率) ----
                    await store.record_click(teller_id, menu_id)
                    await store.add_event({
                        "type": "click",
                        "tellerId": teller_id,
                        "tellerName": teller_info["name"],
                        "menuId": menu_id,
                        "menuName": store.menus[menu_id],
                        "time": datetime.now().isoformat(),
                    })

                elif r < 0.70:
                    # ---- 事件类型 2: 业务交易 (30% 概率) ----
                    biz = random.choice(BIZ_TYPES)
                    amount = round(random.uniform(100, 100000), 2)
                    await store.record_transaction(teller_id, biz, amount)
                    await store.add_event({
                        "type": "txn",
                        "tellerId": teller_id,
                        "tellerName": teller_info["name"],
                        "businessType": biz,
                        "amount": amount,
                        "time": datetime.now().isoformat(),
                    })

                else:
                    # ---- 事件类型 3: 菜单跳转 (30% 概率) ----
                    to_menu = random.choice(menu_keys)
                    while to_menu == menu_id:
                        # 保证跳转到不同菜单 (不能从 A 跳到 A 自己)
                        to_menu = random.choice(menu_keys)
                    await store.record_jump(menu_id, to_menu)
                    store.teller_active[teller_id] = time.time()
                    await store.add_event({
                        "type": "jump",
                        "tellerId": teller_id,
                        "tellerName": teller_info["name"],
                        "fromMenu": store.menus[menu_id],
                        "toMenu": store.menus[to_menu],
                        "time": datetime.now().isoformat(),
                    })

                # 休眠: 200~600ms 随机间隔，模拟真实操作节奏
                await asyncio.sleep(random.uniform(0.15, 0.6))

            except Exception as e:
                print(f"[simulator] 模拟器异常: {e}")
                await asyncio.sleep(1)

    def stop(self):
        """"""
        self._running = False


# ============================================================
# ConnectionManager —— WebSocket 推送管理器
# ============================================================
class ConnectionManager:
    """
    管理所有 WebSocket 客户端连接，支持广播消息。

    工作流程:
      1. 前端页面打开时，建立 WebSocket 连接 (ws://localhost:8088/ws)
      2. ConnectionManager 记录该连接
      3. ws_push_loop() 定时调用 broadcast() 推送数据
      4. 前端关闭/刷新页面时，连接断开，自动清理

    广播频率:
      - overview:    每秒推送       (显示在线柜员、业务量、点击量)
      - menu-clicks: 每 5 秒推送    (菜单点击排行柱状图)
      - menu-jumps:  每 10 秒推送   (Sankey 跳转矩阵)
    """

    def __init__(self):
        self._connections: list[WebSocket] = []

    async def connect(self, ws: WebSocket):
        """接受一个新 WebSocket 连接"""
        await ws.accept()
        self._connections.append(ws)

    def disconnect(self, ws: WebSocket):
        """移除断开的 WebSocket 连接"""
        if ws in self._connections:
            self._connections.remove(ws)

    async def broadcast(self, channel: str, data: dict):
        """
        向所有已连接的客户端广播一条消息。
        消息格式: {"channel": "overview", "data": {...}}
        断开的连接会被自动检测并清理。
        """
        message = json.dumps({"channel": channel, "data": data}, ensure_ascii=False)
        dead = []
        for ws in self._connections:
            try:
                await ws.send_text(message)
            except Exception:
                dead.append(ws)
        for ws in dead:
            self.disconnect(ws)


manager = ConnectionManager()


# ============================================================
# WebSocket 连接端点
# ============================================================
@app.websocket("/ws")
async def websocket_endpoint(ws: WebSocket):
    """
    WebSocket 接入点。

    客户端连接方式:
      const ws = new WebSocket('ws://localhost:8088/ws')

    通信协议:
      - 服务端主动推送 JSON 消息: {"channel": "...", "data": {...}}
      - 客户端可发送 "ping" 做心跳检测，服务端回复 "pong"

    前端 useDemoData.js 中会尝试 WebSocket 连接，失败则回退到 REST API 轮询。
    """
    await manager.connect(ws)
    try:
        while True:
            data = await ws.receive_text()
            if data == "ping":
                await ws.send_text('{"channel":"pong"}')
    except WebSocketDisconnect:
        manager.disconnect(ws)
    except Exception:
        manager.disconnect(ws)


async def ws_push_loop():
    """
    后台推送循环 (由 startup 事件启动)。
    每秒检查一次:
      - 如果没有客户端连接，跳过本轮推送
      - 始终推送 overview (每秒)
      - 每 5 秒推送 menu-clicks
      - 每 10 秒推送 menu-jumps

    推送时机基于 time.time() 取模判断，保证所有客户端同步收到更新。
    """
    while True:
        try:
            if not manager._connections:
                await asyncio.sleep(1)
                continue

            # ---- 频道 1: overview (1 秒间隔) ----
            overview = store.get_overview()
            await manager.broadcast("overview", overview)

            # ---- 频道 2: menu-clicks (5 秒间隔) ----
            if int(time.time()) % 5 == 0:
                clicks = store.get_menu_click_ranking(20)
                await manager.broadcast("menu-clicks", {
                    "data": clicks,
                    "timestamp": datetime.now().isoformat(),
                })

            # ---- 频道 3: menu-jumps (10 秒间隔) ----
            if int(time.time()) % 10 == 0:
                jumps = store.get_menu_jump_matrix()
                await manager.broadcast("menu-jumps", {
                    "data": jumps,
                    "timestamp": datetime.now().isoformat(),
                })

            await asyncio.sleep(1)
        except Exception as e:
            print(f"[ws-push] 推送异常: {e}")
            await asyncio.sleep(1)


# ============================================================
# REST API 路由
# ============================================================

@app.post("/api/v1/events/batch")
async def receive_batch(data: list[dict]):
    """
    [POST] 批量事件上报端点
    供 SDK (Java OkHttp / 前端) 批量上报柜员操作事件。

    请求体: JSON 数组，每项一个事件对象。
    自动根据事件字段推断事件类型:
      - 含 businessType 或 businessCode → 业务交易 (txn)
      - 含 fromMenuId 或 toMenuId     → 菜单跳转 (jump)
      - 含 menuId                     → 菜单点击 (click)

    返回: 服务器接受的合法事件数量 {code: 200, message: "OK", accepted: N}
    """
    accepted = 0
    for event in data:
        try:
            event_type = None
            if "businessType" in event or "businessCode" in event:
                event_type = "txn"
            elif "fromMenuId" in event or "toMenuId" in event:
                event_type = "jump"
            elif "menuId" in event:
                event_type = "click"

            teller_id = event.get("tellerId", "")
            if not teller_id:
                continue

            if event_type == "click":
                await store.record_click(teller_id, event.get("menuId", ""))
            elif event_type == "txn":
                await store.record_transaction(
                    teller_id,
                    event.get("businessType", "unknown"),
                    float(event.get("amount", 0)),
                )
            elif event_type == "jump":
                await store.record_jump(
                    event.get("fromMenuId", ""),
                    event.get("toMenuId", ""),
                )
            accepted += 1
        except Exception:
            pass

    return {"code": 200, "message": "OK", "accepted": accepted}


@app.get("/api/v1/stats/overview")
async def get_overview():
    """
    [GET] 实时大盘数据
    前端 Overview.vue 使用:
      - activeTellers:      顶部卡片1 — 在线柜员数
      - totalTransactions:  顶部卡片2 — 累计业务量
      - currentMinuteClicks:顶部卡片3 — 当前点击数
    """
    return store.get_overview()


@app.get("/api/v1/stats/menu-clicks")
async def get_menu_clicks(date: Optional[str] = None, topN: int = 20):
    """
    [GET] 菜单点击排行
    前端 Overview.vue 柱状图使用。
    可选参数:
      - date: 日期筛选 (预留，当前未实现按日过滤)
      - topN: 返回前 N 条 (默认 20)
    """
    return store.get_menu_click_ranking(topN)


@app.get("/api/v1/stats/menu-jumps")
async def get_menu_jumps(date: Optional[str] = None):
    """
    [GET] 菜单跳转矩阵
    前端 MenuAnalysis.vue 的 Sankey 桑基图使用。
    返回 [{source, target, value}, ...] 格式可以直接喂给 ECharts。
    """
    return store.get_menu_jump_matrix()


@app.get("/api/v1/stats/tellers/{teller_id}")
async def get_teller_stats(teller_id: str):
    """
    [GET] 柜员个人统计详情
    前端 Ranking.vue 点击"查看详情"时调用 (请求抽屉弹窗数据)。
    返回该柜员的各业务类型笔数和金额。
    """
    return store.get_teller_stats(teller_id)


@app.get("/api/v1/stats/orgs/{org_id}/ranking")
async def get_org_ranking(org_id: str, date: Optional[str] = None, topN: int = 20):
    """
    [GET] 机构内柜员业务排名
    前端 Ranking.vue 下拉选择机构后调用。
    返回按业务量降序排列的柜员列表。
    """
    return store.get_org_ranking(org_id, topN)


@app.get("/api/v1/health")
async def health():
    """健康检查端点"""
    return {"status": "UP", "service": "teller-stats-python"}


@app.get("/api/v1/events/health")
async def collector_health():
    """事件采集服务的健康检查（兼容 collector-service 的端点名）"""
    return {"status": "UP", "service": "collector-service (python)"}


# ============================================================
# 应用启动入口
# ============================================================
if __name__ == "__main__":
    simulator = Simulator()

    @app.on_event("startup")
    async def startup():
        """
        应用启动时的初始化工作:
          1. 启动后台数据模拟器 (持续生成事件)
          2. 启动 WebSocket 推送循环 (定时广播数据到前端)
        两者都是 asyncio.create_task 创建的后台协程。
        """
        asyncio.create_task(simulator.run())
        asyncio.create_task(ws_push_loop())
        print("✅ 数据模拟器已启动 (200-600ms 间隔)")
        print("✅ WebSocket 推送已启动 (1s 间隔)")
        print(f"📊 柜员数: {len(store.tellers)}, 菜单数: {len(store.menus)}")

    @app.on_event("shutdown")
    async def shutdown():
        """应用关闭时的清理工作: 停止模拟器"""
        simulator.stop()
        print("🛑 服务已关闭")

    # ---- 控制台启动信息 ----
    print("=" * 50)
    print("  柜员实时数据统计平台 - Python 后端")
    print("=" * 50)
    print(f"  REST API: http://localhost:8088/api/v1/stats/overview")
    print(f"  WebSocket: ws://localhost:8088/ws")
    print(f"  事件上报: POST http://localhost:8088/api/v1/events/batch")
    print(f"  前端地址: http://localhost:5173")
    print("=" * 50)

    # 启动 uvicorn 服务器: 监听所有网卡 0.0.0.0:8088
    uvicorn.run(app, host="0.0.0.0", port=8088, log_level="info")
