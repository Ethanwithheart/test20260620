# 柜员实时数据统计平台

银行柜员在日常业务中有大量操作：点击菜单、办理业务、在菜单之间跳转。本平台实时采集、聚合、可视化这些操作数据，为管理决策提供数据支撑。

## 架构总览

```
                              ┌─  ── REST / WebSocket ── ─┐
[Python 模拟数据源]   ──→   [FastAPI 后端服务]  ←──→  [Vue3 + ECharts 前端]
  (内置模拟器)                  │                               │
                               │  内存存储 (MemStore)           │
                               ├─ click_counts                 │
                               ├─ txn_counts                   │
                               ├─ jump_counts                  │
                               ├─ teller_active                │
                               └─ events (明细)                │
                                      │                        │
                               WebSocket 推送                  │
                               (1s/5s/10s 间隔) ──────────────┘
```

**设计原则:** 后端用单进程 Python FastAPI + 内存存储，零外部依赖即可运行。生产环境可升级为 Kafka + Redis + ClickHouse 架构（项目包含对应设计方案）。

## 项目结构

```
teller-stats-platform/
├── backend-python/              # Python FastAPI 全栈后端
│   └── main.py                  # 单文件后端（~526 行）
├── query-service/
│   └── dashboard-web/           # Vue3 + ECharts 前端大屏（Vite）
│       ├── src/
│       │   ├── composables/
│       │   │   └── useDemoData.js   # 后端数据源（WebSocket + REST 回退）
│       │   ├── views/
│       │   │   ├── Overview.vue     # 实时大盘（4 卡片 + 柱状图 + 饼图 + 活动日志）
│       │   │   ├── MenuAnalysis.vue # 跳转分析（Sankey 图 + Top10 表 + 入口排行）
│       │   │   └── Ranking.vue      # 业务排行（柜员排行表 + 柱状图 + 详情抽屉）
│       │   ├── router/index.js
│       │   ├── App.vue
│       │   └── main.js
│       ├── vite.config.js           # 代理后端 :8088
│       ├── index.html
│       └── package.json
├── teller-sdk/                  # Java 客户端 SDK（备选方案，可用于生产集成）
├── collector-service/           # Java 收集服务（备选方案，Docker 部署用）
├── stream-processor/            # Java 流处理器（备选方案）
├── simulator/                   # Java 数据模拟器（备选方案）
├── docker-compose.yml           # Kafka + Redis + ClickHouse（生产可选）
├── clickhouse-init/             # ClickHouse 建表脚本（生产可选）
├── pom.xml                      # Maven 父 POM（用于备选 Java 方案）
└── README.md
```

## 快速开始

> **前置条件**: Python 3.11+, Node.js 18+

### 1. 启动后端

```bash
cd teller-stats-platform/backend-python
pip3 install fastapi uvicorn websockets
python3 main.py
```

后端自动启动三项功能：
- `FastAPI REST API` — 6 个统计查询端点（http://localhost:8088）
- `WebSocket 推送` — 实时数据推送到前端（ws://localhost:8088/ws）
- `内置模拟器` — 每 200-800ms 生成一条柜员事件

### 2. 启动前端

```bash
cd teller-stats-platform/query-service/dashboard-web
npm install
npm run dev
```

### 3. 打开浏览器

访问 **http://localhost:5173** 即可看到完整 Dashboard。

> Vite 开发服务器自动代理 `/api` 和 `/ws` 到后端 `:8088`，无需额外配置。

## 页面说明

| 页面 | 路由 | 功能 |
|---|---|---|
| **实时大盘** | `/` | 四张统计卡片（在线柜员/业务量/点击/状态）+ 菜单点击柱状图 + 业务类型饼图 + 实时活动日志 |
| **跳转分析** | `/menu-analysis` | Sankey 桑基图展示菜单间跳转流量 + Top10 跳转路径表 + 高频入口菜单排行 |
| **业务排行** | `/ranking` | 柜员按业务量排行表 + Top10 柱状图 + 点击查看详情抽屉 |

## API 文档

### REST API（后端 :8088）

| 端点 | 方法 | 说明 |
|---|---|---|
| `/api/v1/stats/overview` | GET | 实时大盘（在线数、业务量、点击） |
| `/api/v1/stats/menu-clicks?topN=20` | GET | 菜单点击排行 |
| `/api/v1/stats/menu-jumps` | GET | 菜单跳转矩阵（Sankey 数据源） |
| `/api/v1/stats/tellers/{id}` | GET | 柜员个人统计（含各业务类型明细） |
| `/api/v1/stats/orgs/{id}/ranking?topN=20` | GET | 机构内柜员排名 |
| `/api/v1/events/batch` | POST | 批量事件上报（SDK 集成用） |
| `/api/v1/health` | GET | 健康检查 |

### WebSocket 推送

| 频道 (channel) | 频率 | 数据说明 |
|---|---|---|
| `overview` | 1s | 实时大盘数据 |
| `menu-clicks` | 5s | 菜单点击排行（含 `data` 和 `timestamp`） |
| `menu-jumps` | 10s | 跳转矩阵 |

WebSocket 协议：`ws://host/ws`，消息格式为 JSON：
```json
{ "channel": "overview", "data": { "activeTellers": 10, ... } }
```

## 后端实现架构

### MemStore — 内存存储

单文件后端 `main.py` 中的核心类，等效替代 Kafka + Redis + ClickHouse：

| MemStore 属性 | 用途 | 等效生产组件 |
|---|---|---|
| `click_counts` (dict) | 菜单点击计数 | Redis ZSet |
| `txn_counts` (dict) | 各业务类型计数 | Redis Hash |
| `txn_amounts` (dict) | 各业务金额汇总 | Redis Hash |
| `jump_counts` (dict) | 跳转矩阵计数 | Redis Hash |
| `teller_active` (dict) | 柜员活跃时间戳 | Redis ZSet |
| `events` (list) | 明细事件日志 | ClickHouse |

所有写入操作通过 `asyncio.Lock` 保证线程安全。

### 数据流

```
内置模拟器 (Simulator) ──每 200-800ms 生成事件──→ MemStore
                                                    │
                                           ┌────────┴────────┐
                                     REST API 查询      WebSocket 推送
                                    (按需调用)         (1s/5s/10s 广播)
                                           │                │
                                           └──── 前端 ──────┘
```

### Sankey 种子数据

平台预设了 24 条真实银行柜员跳转路径，涵盖五大业务链路：

| 链路 | 高频路径 | 频次 |
|---|---|---|
| 存取款 | 存款 → 取款 → 查询 | 47 → 35 |
| 开户 | 开户 → 存款 → 转账 | 31 → 18 |
| 挂失 | 挂失 → 查询 → 开户 | 19 → 14 |
| 理财 | 理财 → 查询 → 存款 | 25 → 16 |
| 对公 | 对公 → 转账 → 外汇 | 21 → 10 |

详见 `backend-python/main.py` 中 `seed_jump_data()` 函数。

## ECharts 图表说明

### Sankey 桑基图（跳转分析页）

核心数据结构：
```
nodes = [ { name: "存款业务" }, { name: "取款业务" }, ... ]
links = [ { source: "存款业务", target: "取款业务", value: 47 }, ... ]
```

关键配置：
- `layout: 'none'` — 按节点出现顺序排列，不自动布局
- `emphasis.focus: 'adjacency'` — 悬停节点时高亮关联路径
- `nodeAlign: 'left'` — 源节点靠左对齐

## 验证清单

| 检查项 | 命令 | 预期结果 |
|---|---|---|
| 后端运行 | `curl -s http://localhost:8088/api/v1/health` | `{"status":"UP"}` |
| 大盘 API | `curl -s http://localhost:8088/api/v1/stats/overview` | JSON 含统计指标 |
| 跳转矩阵 | `curl -s http://localhost:8088/api/v1/stats/menu-jumps` | JSON 数组（含种子数据） |
| WebSocket | `ws://localhost:8088/ws` | 连接成功 |
| Dashboard | 浏览器打开 http://localhost:5173 | 页面正常，数据实时刷新 |

## 技术栈（当前实现）

| 层级 | 技术 |
|---|---|
| 后端框架 | Python 3.11+, FastAPI 0.138, uvicorn |
| 实时推送 | WebSocket (原生 async) |
| 存储 | 进程内 dict (MemStore) |
| 数据模拟 | 内置 Simulator (asyncio) |
| 前端框架 | Vue 3 + Vite 5 |
| UI 组件 | Element Plus |
| 图表 | ECharts 5 (Sankey / Bar / Pie) |

## 技术栈（生产方案）

如需生产部署，项目包含完整的 Java 生产方案（见各 `*-service/` 模块）：

| 层级 | 技术 |
|---|---|
| 客户端 SDK | Java 17, OkHttp, Jackson |
| 后端框架 | Spring Boot 3.2, Maven |
| 消息队列 | Apache Kafka |
| 流处理 | Kafka Streams |
| 实时缓存 | Redis 7.2 |
| 时序存储 | ClickHouse |
| 实时推送 | STOMP + WebSocket (SockJS) |

使用生产方案时启动基础设施：
```bash
docker compose up -d
```
