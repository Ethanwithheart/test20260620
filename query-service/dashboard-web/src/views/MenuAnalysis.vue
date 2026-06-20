<template>
  <div>
    <!-- ========== Sankey 图卡片 ========== -->
    <el-card shadow="hover">
      <template #header>
        <div style="display: flex; justify-content: space-between; align-items: center;">
          <span><strong>菜单跳转分析 (Sankey 图)</strong></span>
          <div>
            <el-tag type="warning" size="small">2秒刷新</el-tag>
            <el-tag type="info" size="small" style="margin-left: 8px;">反映菜单间回跳路径</el-tag>
          </div>
        </div>
      </template>
      <!-- Sankey 图渲染容器，高度 600px -->
      <div ref="sankeyChartRef" style="height: 600px;"></div>
    </el-card>

    <!-- ========== 下方两列布局 ========== -->
    <el-row :gutter="20" style="margin-top: 20px;">
      <!-- 左侧：跳转路径 Top 10 表格 -->
      <el-col :span="14">
        <el-card shadow="hover">
          <template #header>
            <span><strong>跳转路径 Top 10</strong></span>
          </template>
          <!-- 从跳转矩阵中取前 10 条，通过 computed 自动更新 -->
          <el-table :data="topJumpPaths" size="small" stripe>
            <el-table-column type="index" label="排名" width="60" />
            <el-table-column prop="source" label="源菜单" min-width="120" />
            <el-table-column label="→" width="40" align="center">
              <template #default>→</template>
            </el-table-column>
            <el-table-column prop="target" label="目标菜单" min-width="120" />
            <el-table-column prop="value" label="跳转次数" width="120" sortable />
          </el-table>
        </el-card>
      </el-col>
      <!-- 右侧：高频入口菜单柱状图 -->
      <el-col :span="10">
        <el-card shadow="hover">
          <template #header>
            <span><strong>高频入口菜单</strong></span>
          </template>
          <div ref="entryChartRef" style="height: 400px;"></div>
        </el-card>
      </el-col>
    </el-row>
  </div>
</template>

<script setup>
// =====================================================================
// 一、导入依赖
// =====================================================================
import { ref, computed, onMounted, onUnmounted, nextTick } from 'vue'
import * as echarts from 'echarts'          // ECharts 核心库，提供 Sankey / Bar 等图表类型
import { useDemoData } from '../composables/useDemoData.js'

// 从共享数据源获取跳转矩阵数据（由后端 WebSocket 或轮询更新）
const { jumpMatrix } = useDemoData()

// =====================================================================
// 二、DOM 引用和图表实例变量
// =====================================================================
const sankeyChartRef = ref(null)   // <div ref="sankeyChartRef"> 的引用，ECharts 挂载到这个 DOM 上
const entryChartRef  = ref(null)   // 入口柱状图的 DOM 引用

let sankeyChart = null  // Sankey 图 ECharts 实例（由 echarts.init() 创建）
let entryChart  = null  // 入口柱状图 ECharts 实例
let chartTimer  = null  // 定时刷新定时器的句柄

// =====================================================================
// 三、计算属性
// =====================================================================
/**
 * topJumpPaths — 跳转路径 Top 10
 *
 * jumpMatrix 是后端返回的完整跳转矩阵数组，结构：
 *   [ { source: "存款业务", target: "取款业务", value: 23 }, ... ]
 *
 * 这里用 computed 实时取前 10 条，表格自动跟随刷新。
 */
const topJumpPaths = computed(() => jumpMatrix.value.slice(0, 10))

// =====================================================================
// 四、图表初始化
// =====================================================================
/**
 * initCharts() — 初始化两个 ECharts 实例并设置基础配置
 *
 * ECharts 的初始化和更新分两步：
 *   1. echarts.init(dom) — 创建实例
 *   2. setOption({...})  — 设置配置和数据
 *
 * 【关键】：Sankey 图需要的数据分为 nodes 和 links 两个数组，
 *   初始化时先给空的 []，之后 updateCharts() 再填充实际数据。
 */
function initCharts() {
  // --- 4.1 初始化 Sankey 图 ---
  if (sankeyChartRef.value) {
    // echarts.init() 将图表绑定到 DOM 元素上
    sankeyChart = echarts.init(sankeyChartRef.value)

    // setOption() 配置图表的"骨架"——数据后续再填
    sankeyChart.setOption({
      // tooltip：鼠标悬停时显示的提示框
      tooltip: {
        trigger: 'item',  // 在节点或连线上触发
        formatter: (p) => {
          // p.dataType === 'node'   → 鼠标放在节点（菜单）上
          // p.dataType === 'edge'   → 鼠标放在连线（跳转路径）上
          if (p.dataType === 'node') return p.name
          return `${p.source} → ${p.target}<br/>次数: ${p.value}`
        }
      },

      series: [{
        // ---- 图表类型：Sankey（桑基图 / 能量流图） ----
        type: 'sankey',

        // layout: 'none' → 使用数据中的位置，不自动布局
        // 另一种是 layout: 'force'（力导向），自动排布但结果不稳定。
        // 这里选 'none' 让 ECharts 按节点出现顺序自动排列。
        layout: 'none',

        // emphasis.focus: 'adjacency' → 鼠标悬停一个节点时，
        // 只高亮与该节点直接相连的节点和连线，其余变灰。
        // 这解决数据量大时看不清某一节点流向的问题。
        emphasis: { focus: 'adjacency' },

        // nodeAlign: 'left' → 所有源节点靠左对齐
        // 可选值：'left' | 'right' | 'justify'
        // 'left' 适合展示"从哪些菜单出发"的场景
        nodeAlign: 'left',

        // lineStyle: 连线的样式配置
        lineStyle: {
          color: 'gradient',  // 连线颜色渐变，从源节点色过渡到目标节点色
          curveness: 0.5      // 连线弯曲度：0 为直线，1 为最弯
        },

        // data 和 links 初始为空，由 updateCharts() 更新
        data: [],
        links: []
      }]
    })

    // resize 由 onMounted/onUnmounted 统一管理（见下文）
  }

  // --- 4.2 初始化入口柱状图 ---
  if (entryChartRef.value) {
    entryChart = echarts.init(entryChartRef.value)
    entryChart.setOption({
      tooltip: { trigger: 'axis' },
      grid: { left: '3%', right: '4%', bottom: '3%', containLabel: true },
      xAxis: { type: 'value' },
      yAxis: { type: 'category', data: [] },
      series: [{
        type: 'bar',
        data: [],
        itemStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 1, 0, [
            { offset: 0, color: '#4facfe' },
            { offset: 1, color: '#00f2fe' }
          ])
        },
        label: { show: true, position: 'right' }
      }]
    })
    window.addEventListener('resize', () => entryChart?.resize())
  }
}

// =====================================================================
// 五、更新图表数据（核心逻辑）
// =====================================================================
/**
 * updateCharts() — 用 jumpMatrix 最新数据刷新两个图表
 *
 * 这个函数由定时器每 3 秒调用一次。
 * 它不重新创建图表，只更新 setOption() 中的 data 部分，
 * ECharts 会自动做 diff 动画过渡。
 */
function updateCharts() {
  if (!sankeyChart || !jumpMatrix.value.length) return

  // ========== 5.1 构建 Sankey 图的 nodes 和 links ==========

  // 第 1 步：收集所有不重复的节点名称
  //
  // jumpMatrix 的数据结构:
  //   { source: "存款业务", target: "取款业务", value: 23 }
  //
  // 我们需要从 source 和 target 中提取所有菜单名作为节点。
  // 使用 Set 自动去重。
  const nodesSet = new Set()
  jumpMatrix.value.forEach(d => {
    nodesSet.add(d.source)   // 源菜单名
    nodesSet.add(d.target)   // 目标菜单名
  })

  // 第 2 步：将 Set 转为 ECharts 需要的节点格式
  // ECharts nodes 只需要 { name: "xxx" } 格式
  const nodes = Array.from(nodesSet).map(name => ({ name }))

  // 第 3 步：构建链接（限制前 30 条，避免太多连线看不清）
  //
  // ECharts links 格式：
  //   { source: "存款业务", target: "取款业务", value: 23 }
  // 这与后端返回的格式完全一致，直接透传即可。
  const links = jumpMatrix.value.slice(0, 30).map(d => ({
    source: d.source,
    target: d.target,
    value: d.value
  }))

  // 第 4 步：通过 setOption 增量更新数据
  // 只传 series[0].data 和 series[0].links，不会覆盖其他配置
  sankeyChart.setOption({
    series: [{
      data: nodes,   // 节点列表：[{name:"存款业务"}, {name:"取款业务"}, ...]
      links: links   // 连线列表：[{source, target, value}, ...]
    }]
  })

  // ========== 5.2 更新入口柱状图 ==========
  if (entryChart) {
    // 按 source 汇总：每个菜单作为"入口"的总跳转次数
    const entryMap = new Map()
    jumpMatrix.value.forEach(d => {
      entryMap.set(d.source, (entryMap.get(d.source) || 0) + d.value)
    })

    // 按跳转量降序排列，取前 10
    const sorted = Array.from(entryMap.entries())
      .sort((a, b) => b[1] - a[1])
      .slice(0, 10)

    // 柱状图的 Y 轴是类别轴（从上到下），数据要反转使最大的在顶部
    entryChart.setOption({
      yAxis: { data: sorted.map(d => d[0]).reverse() },
      series: [{ data: sorted.map(d => d[1]).reverse() }]
    })
  }

  // 手动触发重绘，确保尺寸正确
  sankeyChart.resize()
  entryChart?.resize()
}

// =====================================================================
// 六、生命周期：挂载 → 初始化 → 定时刷新 → 卸载时清理
// =====================================================================
function onWindowResize() {
  sankeyChart?.resize()
  entryChart?.resize()
}

onMounted(async () => {
  // await nextTick() 确保 DOM (sankeyChartRef.value) 已经渲染完成
  await nextTick()

  // 初始化图表骨架
  initCharts()

  // 延迟 600ms 首次填充数据（等后端数据到位）
  setTimeout(updateCharts, 600)

  // 每 3 秒刷新一次
  chartTimer = setInterval(updateCharts, 3000)
  window.addEventListener('resize', onWindowResize)
})

onUnmounted(() => {
  // 清理定时器和 resize 监听，防止泄漏
  if (chartTimer) clearInterval(chartTimer)
  window.removeEventListener('resize', onWindowResize)

  // 销毁 ECharts 实例，释放 WebGL / Canvas 资源
  sankeyChart?.dispose()
  entryChart?.dispose()
})
</script>
