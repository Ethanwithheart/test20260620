/**
 * 后端数据源
 * 从 FastAPI 后端通过 REST API 和 WebSocket 获取实时数据
 */
import { ref, reactive, onUnmounted } from 'vue'

const API_BASE = '/api/v1/stats'
const WS_URL = `ws://${location.host}/ws`

// ====== 响应式状态 ======
const overview = reactive({
  activeTellers: 0,
  totalTransactions: 0,
  currentMinuteClicks: 0
})

const menuClickRanking = ref([])
const jumpMatrix = ref([])
const tellerStatsMap = reactive({})
const recentActivities = ref([])

// ====== WebSocket 连接 ======
let ws = null
let wsReconnectTimer = null
let wsConnected = ref(false)

function connectWS() {
  if (ws && ws.readyState === WebSocket.OPEN) return

  try {
    ws = new WebSocket(WS_URL)

    ws.onopen = () => {
      wsConnected.value = true
      if (wsReconnectTimer) {
        clearTimeout(wsReconnectTimer)
        wsReconnectTimer = null
      }
    }

    ws.onmessage = (event) => {
      try {
        const msg = JSON.parse(event.data)
        const channel = msg.channel
        const data = msg.data

        if (channel === 'overview') {
          Object.assign(overview, data)
        } else if (channel === 'menu-clicks') {
          menuClickRanking.value = data.data || []
        } else if (channel === 'menu-jumps') {
          jumpMatrix.value = data.data || []
        }
      } catch (e) {
        // ignore parse errors
      }
    }

    ws.onclose = () => {
      wsConnected.value = false
      ws = null
      wsReconnectTimer = setTimeout(connectWS, 3000)
    }

    ws.onerror = () => {
      ws.close()
    }
  } catch (e) {
    wsReconnectTimer = setTimeout(connectWS, 3000)
  }
}

// ====== REST API 回退轮询 ======
let pollTimer = null

async function fetchOverview() {
  try {
    const res = await fetch(`${API_BASE}/overview`)
    if (res.ok) {
      const data = await res.json()
      Object.assign(overview, data)
    }
  } catch (e) {
    // 忽略
  }
}

async function fetchClicks() {
  try {
    const res = await fetch(`${API_BASE}/menu-clicks?topN=20`)
    if (res.ok) {
      menuClickRanking.value = await res.json()
    }
  } catch (e) {
    // 忽略
  }
}

async function fetchJumps() {
  try {
    const res = await fetch(`${API_BASE}/menu-jumps`)
    if (res.ok) {
      jumpMatrix.value = await res.json()
    }
  } catch (e) {
    // 忽略
  }
}

function simulateRecentActivity() {
  // 从排行榜数据生成活动日志
  if (menuClickRanking.value.length > 0) {
    const item = menuClickRanking.value[Math.floor(Math.random() * Math.min(menuClickRanking.value.length, 5))]
    recentActivities.value.unshift({
      time: new Date().toLocaleTimeString(),
      event: `柜员 ${item.tellerName || item.tellerId} 点击了「${item.menuName || item.menuId}」`,
      tellerId: item.tellerId,
      type: 'click'
    })
  }
  if (recentActivities.value.length > 30) recentActivities.value.length = 30
}

// ====== 启动连接 ======
let initialized = false

export function useDemoData() {
  if (!initialized) {
    initialized = true
    connectWS()

    // 初始加载
    fetchOverview()
    fetchClicks()
    fetchJumps()

    // 轮询作为备份 (3s)
    pollTimer = setInterval(() => {
      if (!wsConnected.value) {
        fetchOverview()
      }
      simulateRecentActivity()
    }, 3000)

    // 菜单点击和跳转 5s 轮询
    setInterval(() => {
      if (!wsConnected.value) {
        fetchClicks()
        fetchJumps()
      }
    }, 5000)
  }

  return {
    overview,
    menuClickRanking,
    jumpMatrix,
    recentActivities,
    tellerStatsMap,
    wsConnected
  }
}
