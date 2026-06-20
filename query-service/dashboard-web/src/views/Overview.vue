<template>
  <div>
    <!-- 顶部统计卡片 -->
    <el-row :gutter="20" style="margin-bottom: 20px;">
      <el-col :span="6">
        <el-card shadow="hover">
          <div style="display: flex; align-items: center;">
            <div style="width: 50px; height: 50px; border-radius: 10px; background: linear-gradient(135deg, #667eea 0%, #764ba2 100%); display: flex; align-items: center; justify-content: center; margin-right: 15px;">
              <el-icon :size="24" color="#fff"><User /></el-icon>
            </div>
            <div>
              <div style="font-size: 12px; color: #999;">在线柜员</div>
              <div style="font-size: 28px; font-weight: bold; color: #333;">{{ overview.activeTellers }}</div>
            </div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover">
          <div style="display: flex; align-items: center;">
            <div style="width: 50px; height: 50px; border-radius: 10px; background: linear-gradient(135deg, #f093fb 0%, #f5576c 100%); display: flex; align-items: center; justify-content: center; margin-right: 15px;">
              <el-icon :size="24" color="#fff"><Document /></el-icon>
            </div>
            <div>
              <div style="font-size: 12px; color: #999;">今日业务量</div>
              <div style="font-size: 28px; font-weight: bold; color: #333;">{{ overview.totalTransactions }}</div>
            </div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover">
          <div style="display: flex; align-items: center;">
            <div style="width: 50px; height: 50px; border-radius: 10px; background: linear-gradient(135deg, #4facfe 0%, #00f2fe 100%); display: flex; align-items: center; justify-content: center; margin-right: 15px;">
              <el-icon :size="24" color="#fff"><Mouse /></el-icon>
            </div>
            <div>
              <div style="font-size: 12px; color: #999;">当前分钟点击</div>
              <div style="font-size: 28px; font-weight: bold; color: #333;">{{ overview.currentMinuteClicks }}</div>
            </div>
          </div>
        </el-card>
      </el-col>
      <el-col :span="6">
        <el-card shadow="hover">
          <div style="display: flex; align-items: center;">
            <div style="width: 50px; height: 50px; border-radius: 10px; background: linear-gradient(135deg, #43e97b 0%, #38f9d7 100%); display: flex; align-items: center; justify-content: center; margin-right: 15px;">
              <el-icon :size="24" color="#fff"><Connection /></el-icon>
            </div>
            <div>
              <div style="font-size: 12px; color: #999;">最新事件</div>
              <div style="font-size: 14px; font-weight: bold; color: #67c23a;">
                <el-tag type="success" size="small" effect="dark">实时生成</el-tag>
              </div>
            </div>
          </div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 主体: 点击排行 + 今日业务分布 -->
    <el-row :gutter="20">
      <el-col :span="14">
        <el-card shadow="hover">
          <template #header>
            <div style="display: flex; justify-content: space-between; align-items: center;">
              <span><strong>菜单点击排行 (实时)</strong></span>
              <el-tag type="info" size="small">1秒刷新</el-tag>
            </div>
          </template>
          <div ref="clickChartRef" style="height: 420px;"></div>
        </el-card>
      </el-col>
      <el-col :span="10">
        <el-card shadow="hover">
          <template #header>
            <span><strong>业务类型分布</strong></span>
          </template>
          <div ref="pieChartRef" style="height: 420px;"></div>
        </el-card>
      </el-col>
    </el-row>

    <!-- 实时活动日志 -->
    <el-row :gutter="20" style="margin-top: 20px;">
      <el-col :span="24">
        <el-card shadow="hover">
          <template #header>
            <div style="display: flex; justify-content: space-between; align-items: center;">
              <span><strong>实时活动日志</strong></span>
              <div>
                <el-tag type="success" size="small">200ms 生成间隔</el-tag>
              </div>
            </div>
          </template>
          <el-table :data="recentActivities" max-height="250" size="small" stripe>
            <el-table-column prop="time" label="时间" width="110" />
            <el-table-column prop="event" label="事件" min-width="350" />
            <el-table-column prop="tellerId" label="柜员" width="100" />
            <el-table-column label="类型" width="80">
              <template #default="scope">
                <el-tag :type="scope.row.type === 'click' ? '' : scope.row.type === 'txn' ? 'success' : 'warning'"
                        size="small">
                  {{ scope.row.type === 'click' ? '点击' : scope.row.type === 'txn' ? '业务' : '跳转' }}
                </el-tag>
              </template>
            </el-table-column>
          </el-table>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
import { ref, onMounted, onUnmounted, nextTick } from 'vue'
import * as echarts from 'echarts'
import { useDemoData } from '../composables/useDemoData.js'

const { overview, menuClickRanking, recentActivities } = useDemoData()

const BUSINESS_TYPES = ['存款', '取款', '开户', '挂失', '转账', '理财', '对公', '外汇']
const pieValues = BUSINESS_TYPES.map((_, i) => 30 + i * 8) // 渐进式底座

const clickChartRef = ref(null)
const pieChartRef = ref(null)
let clickChart = null
let pieChart = null
let chartTimer = null

function initCharts() {
  if (clickChartRef.value) {
    clickChart = echarts.init(clickChartRef.value)
    clickChart.setOption({
      tooltip: { trigger: 'axis' },
      grid: { left: '3%', right: '4%', bottom: '3%', containLabel: true },
      xAxis: { type: 'category', data: [], axisLabel: { rotate: 40, fontSize: 11 } },
      yAxis: { type: 'value' },
      series: [{
        name: '点击次数', type: 'bar', data: [],
        itemStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: '#667eea' }, { offset: 1, color: '#764ba2' }
          ])
        },
        label: { show: true, position: 'top', fontSize: 10 }
      }]
    })
  }

  if (pieChartRef.value) {
    pieChart = echarts.init(pieChartRef.value)
    pieChart.setOption({
      tooltip: { trigger: 'item', formatter: '{b}: {c} ({d}%)' },
      series: [{
        type: 'pie',
        radius: ['35%', '60%'],
        center: ['50%', '50%'],
        data: BUSINESS_TYPES.map(name => ({ name, value: 0 })),
        emphasis: { label: { show: true, fontSize: 14, fontWeight: 'bold' } },
        label: { show: true, formatter: '{b}\n{d}%' }
      }]
    })
  }
}

function updateCharts() {
  if (!clickChart) return
  const top10 = menuClickRanking.value.slice(0, 10)
  if (!top10.length) return

  clickChart.setOption({
    xAxis: { data: top10.map(d => (d.tellerName || d.tellerId).slice(0, 8)) },
    series: [{ data: top10.map(d => d.count) }]
  })

  // 饼图 - 用随机游走增量替代完全随机，避免剧烈抖动
  if (pieChart) {
    // 微调每个值（±5），保持平滑变化
    pieValues.forEach((val, i) => {
      pieValues[i] = Math.max(5, val + Math.floor(Math.random() * 11 - 5))
    })
    pieChart.setOption({
      series: [{
        data: BUSINESS_TYPES.map((name, i) => ({
          name,
          value: pieValues[i]
        }))
      }]
    })
  }

  // 自适应
  clickChart.resize()
  pieChart?.resize()
}

onMounted(async () => {
  await nextTick()
  initCharts()
  setTimeout(updateCharts, 500)
  chartTimer = setInterval(updateCharts, 2000)

  window.addEventListener('resize', onResize)
})

onUnmounted(() => {
  if (chartTimer) clearInterval(chartTimer)
  window.removeEventListener('resize', onResize)
  clickChart?.dispose()
  pieChart?.dispose()
})

function onResize() {
  clickChart?.resize()
  pieChart?.resize()
}
</script>
