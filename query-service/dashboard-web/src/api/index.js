import axios from 'axios'

const API_BASE = '/api/v1/stats'

export default {
  // 获取实时概览
  getOverview() {
    return axios.get(`${API_BASE}/overview`).then(res => res.data)
  },

  // 获取菜单点击排行
  getMenuClicks(date, topN = 20) {
    return axios.get(`${API_BASE}/menu-clicks`, { params: { date, topN } }).then(res => res.data)
  },

  // 获取菜单跳转矩阵
  getMenuJumps(date) {
    return axios.get(`${API_BASE}/menu-jumps`, { params: { date } }).then(res => res.data)
  },

  // 获取柜员个人统计
  getTellerStats(tellerId) {
    return axios.get(`${API_BASE}/tellers/${tellerId}`).then(res => res.data)
  },

  // 获取机构排名
  getOrgRanking(orgId, date, topN = 20) {
    return axios.get(`${API_BASE}/orgs/${orgId}/ranking`, { params: { date, topN } }).then(res => res.data)
  }
}
