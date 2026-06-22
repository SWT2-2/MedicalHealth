<script setup lang="ts">
import { computed, onMounted, ref } from 'vue'
import { RouterView, useRoute, useRouter } from 'vue-router'
import {
  ArrowLeftBold,
  ArrowRightBold,
  Bell,
  AlarmClock,
  CreditCard,
  ChatLineSquare,
  DataAnalysis,
  FirstAidKit,
  HomeFilled,
  OfficeBuilding,
  Operation,
  Search,
  Service,
  SwitchButton,
  CircleCheckFilled,
  UserFilled,
} from '@element-plus/icons-vue'
import { useAuthStore } from './stores/auth'
import { useNotificationStore } from './stores/notifications'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const notifications = useNotificationStore()
const shellMounted = ref(false)
const sidebarCollapsed = ref(false)
const userMenuOpen = ref(false)
const commandQuery = ref('')

onMounted(() => {
  requestAnimationFrame(() => {
    shellMounted.value = true
  })
})

const isLogin = computed(() => route.name === 'login')
const roleViewLabels: Record<string, string> = {
  ALL: '全院总览',
  PATIENT: '患者视图',
  DOCTOR: '门诊医生视图',
  MEDICAL_TECH: '医技视图',
  TREATMENT: '处置视图',
  PHARMACY: '药房视图',
  CASHIER: '收费视图',
  ADMIN: '管理视图',
}
const currentViewLabel = computed(() => {
  const role = String(route.meta.role || auth.activeRole)
  return roleViewLabels[role] || auth.activeRoleLabel
})
const navGroups = [
  {
    key: 'flow',
    label: '业务闭环',
    items: [
      { path: '/workspace', label: '全流程总览', role: 'ALL', icon: HomeFilled, hint: 'VisitCase' },
      { path: '/patient', label: '患者移动端', role: 'PATIENT', icon: FirstAidKit, hint: '预问诊' },
      { path: '/doctor', label: '门诊医生', role: 'DOCTOR', icon: Service, hint: '坐诊' },
    ],
  },
  {
    key: 'execution',
    label: '执行岗位',
    items: [
      { path: '/medical-tech', label: '检查检验', role: 'MEDICAL_TECH', icon: DataAnalysis, hint: '医技' },
      { path: '/treatment', label: '处置执行', role: 'TREATMENT', icon: Operation, hint: '治疗' },
      { path: '/pharmacy', label: '药房发药', role: 'PHARMACY', icon: FirstAidKit, hint: '发药' },
      { path: '/cashier', label: '收费日结', role: 'CASHIER', icon: CreditCard, hint: '费用' },
    ],
  },
  {
    key: 'ops',
    label: '治理运营',
    items: [
      { path: '/admin', label: '管理与AI运营', role: 'ADMIN', icon: OfficeBuilding, hint: 'RAG' },
      { path: '/notifications', label: '通知与AI流式', role: 'ALL', icon: ChatLineSquare, hint: '实时' },
    ],
  },
]
const allNavItems = computed(() => navGroups.flatMap((group) => group.items))
const commandResults = computed(() => {
  const query = commandQuery.value.trim().toLowerCase()
  if (!query) return []
  return allNavItems.value.filter((item) => `${item.label}${item.hint}`.toLowerCase().includes(query)).slice(0, 5)
})

function canOpen(role: string) {
  return role === 'ALL' || auth.activeRole === role || auth.activeRole === 'ADMIN'
}

function openPath(path: string, role: string) {
  if (!canOpen(role)) return
  commandQuery.value = ''
  router.push(path)
}

function logout() {
  userMenuOpen.value = false
  auth.logout()
  router.push('/login')
}
</script>

<template>
  <RouterView v-if="isLogin" />
  <div v-else :class="['app-shell', { 'sidebar-collapsed': sidebarCollapsed, 'is-mounted': shellMounted }]">
    <aside class="sidebar">
      <div class="brand-block">
        <div class="brand-mark">
          <el-icon><OfficeBuilding /></el-icon>
        </div>
        <div class="brand-copy">
          <strong>智慧云脑诊疗平台</strong>
          <span>Outpatient AI Console</span>
        </div>
      </div>

      <nav class="nav-list" aria-label="主导航">
        <section v-for="group in navGroups" :key="group.key" class="nav-group">
          <p class="nav-group-label">{{ group.label }}</p>
          <RouterLink
            v-for="item in group.items"
            :key="item.path"
            :class="['nav-link', { disabled: !canOpen(item.role) }]"
            :title="sidebarCollapsed ? item.label : undefined"
            :to="canOpen(item.role) ? item.path : route.fullPath"
          >
            <el-icon><component :is="item.icon" /></el-icon>
            <span class="nav-text">{{ item.label }}</span>
            <small>{{ item.hint }}</small>
          </RouterLink>
        </section>
      </nav>

      <button class="sidebar-collapse" :title="sidebarCollapsed ? '展开导航' : '收起导航'" @click="sidebarCollapsed = !sidebarCollapsed">
        <el-icon><component :is="sidebarCollapsed ? ArrowRightBold : ArrowLeftBold" /></el-icon>
      </button>

      <div class="sidebar-status">
        <span class="pulse-dot" />
        <div>
          <strong>Gateway 8080</strong>
          <span>{{ auth.demoMode ? '演示数据联动' : '真实网关联调' }}</span>
        </div>
      </div>
    </aside>

    <main class="main-area">
      <header class="topbar">
        <div class="topbar-title">
          <nav class="topbar-breadcrumb">
            <button @click="router.push('/workspace')">CloudClinic</button>
            <span>/</span>
            <strong>{{ route.meta.title || '智慧门诊工作台' }}</strong>
          </nav>
          <h1>{{ route.meta.title || '智慧门诊工作台' }}</h1>
        </div>
        <div class="topbar-actions">
          <div class="command-box">
            <el-icon><Search /></el-icon>
            <input v-model="commandQuery" placeholder="搜索页面、岗位或流程" />
            <kbd>⌘K</kbd>
            <div v-if="commandResults.length" class="command-menu">
              <button v-for="item in commandResults" :key="item.path" @click="openPath(item.path, item.role)">
                <el-icon><component :is="item.icon" /></el-icon>
                <span>{{ item.label }}</span>
                <small>{{ item.hint }}</small>
              </button>
            </div>
          </div>
          <el-tag effect="plain" round>
            <el-icon><CircleCheckFilled /></el-icon>
            {{ currentViewLabel }}
          </el-tag>
          <el-tag type="warning" effect="light" round>
            <el-icon><AlarmClock /></el-icon>
            {{ auth.traceId }}
          </el-tag>
          <el-badge :value="notifications.unreadCount" :hidden="notifications.unreadCount === 0">
            <el-button :icon="Bell" circle @click="router.push('/notifications')" />
          </el-badge>
          <div class="user-menu" @mouseleave="userMenuOpen = false">
            <button class="user-trigger" @click="userMenuOpen = !userMenuOpen">
              <el-icon><UserFilled /></el-icon>
            </button>
            <Transition name="popover">
              <div v-if="userMenuOpen" class="user-popover">
                <div class="user-popover-head">
                  <span>{{ auth.accountName.slice(0, 1) }}</span>
                  <div>
                    <strong>{{ auth.accountName }}</strong>
                    <small>{{ auth.activeRoleLabel }}</small>
                  </div>
                </div>
                <button @click="router.push('/admin'); userMenuOpen = false">角色与权限</button>
                <button @click="router.push('/notifications'); userMenuOpen = false">通知游标</button>
                <button class="danger" @click="logout">
                  <el-icon><SwitchButton /></el-icon>
                  退出登录
                </button>
              </div>
            </Transition>
          </div>
        </div>
      </header>

      <RouterView v-slot="{ Component }">
        <Transition name="page-slide" mode="out-in">
          <component :is="Component" :key="route.path" />
        </Transition>
      </RouterView>
    </main>
  </div>
</template>
