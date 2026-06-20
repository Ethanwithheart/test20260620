<template>
  <div>
    <el-card shadow="hover">
      <template #header>
        <div style="display: flex; justify-content: space-between; align-items: center;">
          <span><strong>柜员业务排行</strong></span>
          <el-tag type="success" size="small">按业务量降序</el-tag>
        </div>
      </template>

      <el-table :data="rankingList" stripe highlight-current-row :loading="loading">
        <el-table-column label="排名" width="70" type="index" />
        <el-table-column property="tellerId" label="柜员编号" width="110" />
        <el-table-column property="tellerName" label="姓名" width="90" />
        <el-table-column property="totalTransactions" label="业务量" width="120" sortable />
        <el-table-column property="totalAmount" label="总金额(元)" width="150" sortable>
          <template #default="scope">
            {{ (scope.row.totalAmount || 0).toFixed(2) }}
          </template>
        </el-table-column>
        <el-table-column label="状态" width="90">
          <template #default="scope">
            <el-tag :type="scope.row.active ? 'success' : 'info'" size="small">
              {{ scope.row.active ? '在线' : '离线' }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="操作" min-width="110">
          <template #default="scope">
            <el-button type="primary" link size="small" @click="showDetail(scope.row.tellerId)">
              查看详情
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </el-card>

    <el-card shadow="hover" style="margin-top: 20px;">
      <template #header>
        <span><strong>Top 10 业务量排行</strong></span>
      </template>
      <div ref="rankChartRef" style="height: 400px;"></div>
    </el-card>

    <el-drawer v-model="drawerVisible" :title="'柜员 ' + (detailTeller?.tellerName || detailTeller?.tellerId) + ' 统计'" size="400px">
      <template v-if="detailTeller">
        <el-descriptions :column="1" border>
          <el-descriptions-item label="柜员编号">{{ detailTeller.tellerId }}</el-descriptions-item>
          <el-descriptions-item label="姓名">{{ detailTeller.tellerName }}</el-descriptions-item>
          <el-descriptions-item label="所属机构">{{ detailTeller.orgName }}</el-descriptions-item>
          <el-descriptions-item label="今日业务量">{{ detailTeller.totalTransactions }}</el-descriptions-item>
          <el-descriptions-item label="总金额">{{ (detailTeller.totalAmount || 0).toFixed(2) }} 元</el-descriptions-item>
          <el-descriptions-item label="状态">
            <el-tag :type="detailTeller.active ? 'success' : 'info'" size="small">
              {{ detailTeller.active ? '在线' : '离线' }}
            </el-tag>
          </el-descriptions-item>
        </el-descriptions>

        <h4 style="margin-top: 20px;">各业务类型明细</h4>
        <el-table :data="detailTeller.transactionsList || []" size="small" stripe>
          <el-table-column property="type" label="业务类型" />
          <el-table-column property="count" label="数量" />
        </el-table>
      </template>
    </el-drawer>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import * as echarts from 'echarts'
import { useDemoData } from '../composables/useDemoData.js'

const { tellerStatsMap } = useDemoData()

const loading = ref(false)
const rankingList = ref([])
const drawerVisible = ref(false)
const detailTeller = ref(null)
const rankChartRef = ref(null)
let rankChart = null
let timer = null

async function loadRankings() {
  loading.value = true
  try {
    // 从后端获取所有柜员数据
    const tellerIds = ['T0001', 'T0002', 'T0003', 'T0004', 'T0005',
                       'T0006', 'T0007', 'T0008', 'T0009', 'T0010']

    const results = await Promise.allSettled(
      tellerIds.map(id =>
        fetch(`/api/v1/stats/tellers/${id}`).then(r => r.json())
      )
    )

    const list = []
    results.forEach(r => {
      if (r.status === 'fulfilled' && r.value) {
        list.push(r.value)
        // 同步到 map
        tellerStatsMap[r.value.tellerId] = r.value
      }
    })

    list.sort((a, b) => (b.totalTransactions || 0) - (a.totalTransactions || 0))
    rankingList.value = list
  } catch (e) {
    console.error('Failed to load rankings:', e)
  } finally {
    loading.value = false
  }
}

function updateChart() {
  if (!rankChart || !rankingList.value.length) return

  const top10 = rankingList.value.slice(0, 10)
  rankChart.setOption({
    xAxis: { type: 'category', data: top10.map(d => d.tellerName || d.tellerId) },
    yAxis: { type: 'value' },
    series: [{
      type: 'bar',
      data: top10.map(d => d.totalTransactions || 0),
      itemStyle: {
        color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
          { offset: 0, color: '#43e97b' }, { offset: 1, color: '#38f9d7' }
        ])
      },
      label: { show: true, position: 'top' }
    }]
  })
  rankChart.resize()
}

async function showDetail(tellerId) {
  drawerVisible.value = true
  detailTeller.value = null
  try {
    const res = await fetch(`/api/v1/stats/tellers/${tellerId}`)
    if (res.ok) {
      detailTeller.value = await res.json()
    }
  } catch (e) {
    console.error(e)
  }
}

onMounted(async () => {
  await nextTick()
  if (rankChartRef.value) {
    rankChart = echarts.init(rankChartRef.value)
    rankChart.setOption({
      tooltip: { trigger: 'axis' },
      grid: { left: '3%', right: '4%', bottom: '3%', containLabel: true }
    })
  }

  await loadRankings()
  updateChart()

  timer = setInterval(async () => {
    await loadRankings()
    updateChart()
  }, 10000)

  window.addEventListener('resize', onResize)
})

onUnmounted(() => {
  if (timer) clearInterval(timer)
  window.removeEventListener('resize', onResize)
  rankChart?.dispose()
})

function onResize() {
  rankChart?.resize()
}
</script>
