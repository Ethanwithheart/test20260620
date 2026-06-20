import { createRouter, createWebHistory } from 'vue-router'

const routes = [
  {
    path: '/',
    name: 'Overview',
    component: () => import('../views/Overview.vue')
  },
  {
    path: '/menu-analysis',
    name: 'MenuAnalysis',
    component: () => import('../views/MenuAnalysis.vue')
  },
  {
    path: '/ranking',
    name: 'Ranking',
    component: () => import('../views/Ranking.vue')
  }
]

const router = createRouter({
  history: createWebHistory(),
  routes
})

export default router
