<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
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
import { useAiStore } from './stores/ai'
import { useClinicStore } from './stores/clinic'
import { useNotificationStore } from './stores/notifications'
import { useOpsStore } from './stores/ops'
import type { Role } from './types'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const clinic = useClinicStore()
const ai = useAiStore()
const notifications = useNotificationStore()
const ops = useOpsStore()
const shellMounted = ref(false)
const sidebarCollapsed = ref(false)
const userMenuOpen = ref(false)
const commandQuery = ref('')
const dataBootKey = ref('')

onMounted(() => {
  requestAnimationFrame(() => {
    shellMounted.value = true
  })
  window.addEventListener('auth:expired', handleAuthExpired)
})

onUnmounted(() => {
  window.removeEventListener('auth:expired', handleAuthExpired)
  notifications.closeChannel()
})

const isChromeFree = computed(() => ['login', 'identity', 'unauthorized', 'forbidden', 'not-found', 'server-error'].includes(String(route.name)))
const isPatientShell = computed(() => Boolean(route.meta.patientShell))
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
      { path: '/workspace', label: '全流程总览', role: 'ALL', icon: HomeFilled, hint: '就诊闭环', permission: 'workspace:view' },
      { path: '/patient', label: '患者门户', role: 'PATIENT', icon: FirstAidKit, hint: '预问诊', permission: 'patient:portal' },
      { path: '/doctor', label: '门诊医生', role: 'DOCTOR', icon: Service, hint: '坐诊', permission: 'outpatient:visit' },
    ],
  },
  {
    key: 'execution',
    label: '执行岗位',
    items: [
      { path: '/medical-tech', label: '检查检验', role: 'MEDICAL_TECH', icon: DataAnalysis, hint: '医技', permission: 'medical-tech:task' },
      { path: '/treatment', label: '处置执行', role: 'TREATMENT', icon: Operation, hint: '治疗', permission: 'treatment:task' },
      { path: '/pharmacy', label: '药房发药', role: 'PHARMACY', icon: FirstAidKit, hint: '发药', permission: 'pharmacy:dispense' },
      { path: '/cashier', label: '收费日结', role: 'CASHIER', icon: CreditCard, hint: '费用', permission: 'billing:cashier' },
    ],
  },
  {
    key: 'ops',
    label: '治理运营',
    items: [
      { path: '/admin', label: '管理与AI运营', role: 'ADMIN', icon: OfficeBuilding, hint: 'RAG', permission: 'admin:ops' },
      { path: '/notifications', label: '通知与AI流式', role: 'ALL', icon: ChatLineSquare, hint: '实时', permission: 'notifications:view' },
    ],
  },
]
const allNavItems = computed(() => navGroups.flatMap((group) => group.items))
const commandResults = computed(() => {
  const query = commandQuery.value.trim().toLowerCase()
  if (!query) return []
  return allNavItems.value.filter((item) => canOpen(item) && `${item.label}${item.hint}`.toLowerCase().includes(query)).slice(0, 5)
})

function canOpen(item: { role: string; permission?: string }) {
  const roleAllowed = auth.isActiveRoleAllowed(item.role as Role | 'ALL')
  return roleAllowed && auth.hasPermission(item.permission)
}

function openPath(path: string, item: { role: string; permission?: string }) {
  if (!canOpen(item)) return
  commandQuery.value = ''
  router.push(path)
}

function logout() {
  userMenuOpen.value = false
  notifications.closeChannel()
  auth.logout().finally(() => router.push('/login'))
}

function handleAuthExpired() {
  notifications.closeChannel()
  auth.clearSession()
  router.push({ path: '/login', query: { reason: 'expired' } })
}

function bootstrapAuthenticatedData() {
  if (!auth.session?.accessToken || !auth.activeRole) return
  const key = `${auth.session.accessToken}:${auth.activeRole}`
  if (dataBootKey.value === key) return
  dataBootKey.value = key
  void clinic.initialize()
  if (auth.hasPermission('notifications:view')) {
    void notifications.loadNotifications()
    notifications.connectChannel()
  }
  if (auth.hasPermission('outpatient:visit') || auth.hasPermission('admin:ops') || auth.hasPermission('workspace:view')) {
    void ai.initialize()
  }
  if (auth.hasPermission('admin:ops') || auth.hasPermission('workspace:view')) {
    void ops.initialize()
  }
}

watch(
  () => [auth.session?.accessToken, auth.activeRole, auth.permissions.join(',')],
  bootstrapAuthenticatedData,
  { immediate: true },
)
</script>

<template>
  <RouterView v-if="isChromeFree" />
  <div v-else-if="isPatientShell" class="patient-shell-page">
    <header class="patient-shell-header">
      <div>
        <strong>智慧云脑诊疗平台</strong>
        <span>{{ auth.session?.tenant?.name || '患者门户' }}</span>
      </div>
      <div class="button-row">
        <el-button v-if="auth.hasPermission('notifications:view')" text @click="router.push('/notifications')">通知</el-button>
        <el-button text @click="logout">退出</el-button>
      </div>
    </header>
    <main class="patient-shell-main">
      <RouterView />
    </main>
  </div>
  <div v-else :class="['app-shell', { 'sidebar-collapsed': sidebarCollapsed, 'is-mounted': shellMounted }]">
    <aside class="sidebar">
      <div class="brand-block">
        <div class="brand-mark">
          <el-icon><OfficeBuilding /></el-icon>
        </div>
        <div class="brand-copy">
          <strong>智慧云脑诊疗平台</strong>
          <span>门诊智能工作台</span>
        </div>
      </div>

      <nav class="nav-list" aria-label="主导航">
        <section v-for="group in navGroups" :key="group.key" class="nav-group">
          <p class="nav-group-label">{{ group.label }}</p>
          <RouterLink
            v-for="item in group.items"
            :key="item.path"
            v-show="canOpen(item)"
            :class="['nav-link', { disabled: !canOpen(item) }]"
            :title="sidebarCollapsed ? item.label : undefined"
            :to="canOpen(item) ? item.path : route.fullPath"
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
          <strong>网关 8080</strong>
          <span>{{ auth.serviceModeLabel }}</span>
        </div>
      </div>
    </aside>

    <main class="main-area">
      <header class="topbar">
        <div class="topbar-title">
          <nav class="topbar-breadcrumb">
            <button @click="router.push('/workspace')">智慧门诊</button>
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
              <button v-for="item in commandResults" :key="item.path" @click="openPath(item.path, item)">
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
                <button v-if="auth.hasMultipleRoles" @click="router.push('/identity'); userMenuOpen = false">切换工作身份</button>
                <button v-if="auth.hasPermission('notifications:view')" @click="router.push('/notifications'); userMenuOpen = false">通知中心</button>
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
