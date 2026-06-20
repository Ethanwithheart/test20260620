<template>
  <el-container style="height: 100vh;">
    <el-header style="padding: 0; background: #fff; border-bottom: 1px solid #e4e7ed; box-shadow: 0 1px 4px rgba(0,0,0,0.06);">
      <div style="display: flex; align-items: center; height: 60px; padding: 0 20px; color: #333;">
        <h2 style="margin: 0; font-size: 20px; color: #303133;">
          <el-icon :size="24" style="margin-right: 8px; vertical-align: middle; color: #409eff;">
            <DataAnalysis />
          </el-icon>
          柜员实时数据统计平台
        </h2>
        <div style="flex: 1"></div>
        <el-menu
          :default-active="currentRoute"
          mode="horizontal"
          :ellipsis="false"
          router
          style="background: transparent; border: none;"
          active-text-color="#409eff"
          text-color="#606266"
        >
          <el-menu-item index="/" style="border: none;">
            <el-icon><Odometer /></el-icon>实时大盘
          </el-menu-item>
          <el-menu-item index="/menu-analysis" style="border: none;">
            <el-icon><Share /></el-icon>跳转分析
          </el-menu-item>
          <el-menu-item index="/ranking" style="border: none;">
            <el-icon><TrendCharts /></el-icon>业务排行
          </el-menu-item>
        </el-menu>
        <div style="margin-left: 20px; display: flex; align-items: center; gap: 10px;">
          <el-tag :type="backendConnected ? 'success' : 'danger'" size="small" effect="light" hit>
            {{ backendConnected ? '后端已连接' : '连接中...' }}
          </el-tag>
          <el-tag type="" size="small" effect="plain" hit style="color: #909399; border-color: #dcdfe6;">
            {{ currentTime }}
          </el-tag>
        </div>
      </div>
    </el-header>

    <el-main style="padding: 20px; background: #f5f7fa;">
      <router-view />
    </el-main>
  </el-container>
</template>

<script setup>
import { ref, computed, onMounted, onUnmounted } from 'vue'
import { useRoute } from 'vue-router'
import { useDemoData } from './composables/useDemoData.js'

const { wsConnected: backendConnected } = useDemoData()

const route = useRoute()
const currentRoute = computed(() => route.path)
const currentTime = ref('')

let timer = null

onMounted(() => {
  updateTime()
  timer = setInterval(updateTime, 1000)
})

onUnmounted(() => {
  if (timer) clearInterval(timer)
})

function updateTime() {
  const now = new Date()
  currentTime.value = now.toLocaleString('zh-CN', {
    year: 'numeric', month: '2-digit', day: '2-digit',
    hour: '2-digit', minute: '2-digit', second: '2-digit'
  })
}
</script>

<style>
body { margin: 0; font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; }
.el-menu--horizontal .el-menu-item:not(.is-disabled):focus,
.el-menu--horizontal .el-menu-item:not(.is-disabled):hover {
  background: #ecf5ff !important;
}
</style>
