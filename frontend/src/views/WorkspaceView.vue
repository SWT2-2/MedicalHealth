<script setup lang="ts">
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  Bell,
  Box,
  Coin,
  Connection,
  DataLine,
  DocumentChecked,
  Finished,
  FirstAidKit,
  Histogram,
  House,
  MagicStick,
  Operation,
  Refresh,
  Search,
  Select,
  Setting,
  Switch,
  Tickets,
  TrendCharts,
  WarningFilled,
} from '@element-plus/icons-vue'
import AiStreamPanel from '@/components/AiStreamPanel.vue'
import NotificationCenter from '@/components/NotificationCenter.vue'
import { roleOptions } from '@/api/roles'
import { roleAiScenario } from '@/api/modules'
import type { RoleCode, WorkItem } from '@/api/types'
import { useAuthStore } from '@/stores/auth'
import { useWorkspaceStore } from '@/stores/workspace'

type WorkspaceModule = 'primary' | 'ai' | 'notices'
type ActionMeta = { key: string; label: string; type?: 'primary' | 'success' | 'warning' }
type RoleMeta = {
  title: string
  subtitle: string
  icon: unknown
  tone: string
  modules: string[]
  actions: ActionMeta[]
  pipeline: string[]
}

const auth = useAuthStore()
const workspace = useWorkspaceStore()
const router = useRouter()
const activeModule = ref<WorkspaceModule>('primary')
const activeFilter = ref('全部')
const keyword = ref('')
const drawerVisible = ref(false)
const detail = ref<WorkItem>()

const roleMeta: Record<RoleCode, RoleMeta> = {
  PATIENT: {
    title: '患者工作台',
    subtitle: '预问诊、分诊、挂号、缴费、通知补拉',
    icon: House,
    tone: 'patient',
    modules: ['全部', '预问诊', '挂号候诊', '缴费通知'],
    actions: [{ key: 'triage', label: 'AI 分诊', type: 'primary' }, { key: 'pay', label: '模拟支付', type: 'success' }],
    pipeline: ['建档', '预问诊', '排班', '支付', '候诊'],
  },
  DOCTOR: {
    title: '医生工作台',
    subtitle: '候诊接诊、诊断、医嘱、处方、病历归档',
    icon: FirstAidKit,
    tone: 'doctor',
    modules: ['全部', '候诊接诊', '诊断医嘱', '处方病历'],
    actions: [{ key: 'ai', label: 'AI 建议', type: 'primary' }, { key: 'confirm', label: '确认医嘱', type: 'success' }],
    pipeline: ['叫号', '接诊', '诊断', '医嘱', '病历'],
  },
  MEDICAL_TECH: {
    title: '医技工作台',
    subtitle: '检查检验任务、AI 初报、最终结果确认',
    icon: Histogram,
    tone: 'tech',
    modules: ['全部', '检查任务', '检验任务', 'AI 报告'],
    actions: [{ key: 'ai', label: '生成初报', type: 'primary' }, { key: 'complete', label: '写最终结果', type: 'success' }],
    pipeline: ['接单', '采样', '执行', '初报', '终报'],
  },
  EXAM_DOCTOR: {
    title: '检查医生工作台',
    subtitle: '影像检查任务、影像 AI 分析、检查终报确认',
    icon: Histogram,
    tone: 'tech',
    modules: ['全部', '检查任务', '影像分析', '检查终报'],
    actions: [{ key: 'ai', label: '生成检查初报', type: 'primary' }, { key: 'complete', label: '写检查终报', type: 'success' }],
    pipeline: ['接单', '设备检查', '影像 AI', '复核', '检查终报'],
  },
  LAB_DOCTOR: {
    title: '检验医生工作台',
    subtitle: '取样化验任务、AI 初步检验报告、检验终报确认',
    icon: Histogram,
    tone: 'tech',
    modules: ['全部', '检验任务', '样本处理', '检验终报'],
    actions: [{ key: 'ai', label: '生成检验初报', type: 'primary' }, { key: 'complete', label: '写检验终报', type: 'success' }],
    pipeline: ['接单', '采样', '化验', '复核', '检验终报'],
  },
  TREATMENT: {
    title: '处置工作台',
    subtitle: '处置执行、记录更正、人工闭合',
    icon: Operation,
    tone: 'treatment',
    modules: ['全部', '待执行', '执行记录', '闭合处理'],
    actions: [{ key: 'record', label: '记执行', type: 'primary' }, { key: 'complete', label: '闭合', type: 'success' }],
    pipeline: ['接单', '开始', '记录', '复核', '闭合'],
  },
  PHARMACY: {
    title: '药房工作台',
    subtitle: '处方待发、配药、发药、退药闭环',
    icon: Box,
    tone: 'pharmacy',
    modules: ['全部', '待发药', '配药发药', '退药'],
    actions: [{ key: 'dispense', label: '发药', type: 'success' }, { key: 'return', label: '退药', type: 'warning' }],
    pipeline: ['接单', '审方', '配药', '发药', '追踪'],
  },
  CASHIER: {
    title: '收费员工作台',
    subtitle: '收费单、支付、退款、发票、日结',
    icon: Coin,
    tone: 'cashier',
    modules: ['全部', '收费支付', '退款发票', '日结'],
    actions: [{ key: 'pay', label: '收款', type: 'success' }, { key: 'invoice', label: '发票', type: 'primary' }],
    pipeline: ['建单', '收款', '票据', '退款', '日结'],
  },
  ADMIN: {
    title: '管理工作台',
    subtitle: '基础资料、AI 排班、知识库、运维事件聚合',
    icon: Tickets,
    tone: 'admin',
    modules: ['全部', '基础资料', 'AI 排班', '知识库运维'],
    actions: [{ key: 'schedule', label: 'AI 排班', type: 'primary' }, { key: 'rag', label: 'RAG 查询', type: 'success' }],
    pipeline: ['主数据', '排班', '知识库', '事件', '审计'],
  },
}

const meta = computed(() => roleMeta[auth.activeRole])
const streamScenario = computed(() => roleAiScenario[auth.activeRole])
const selectedRoleLabel = computed(() => roleOptions.find((item) => item.code === auth.activeRole)?.label ?? auth.activeRole)
const filters = computed(() => meta.value.modules)
const money = computed(() => workspace.items.reduce((sum, item) => sum + (item.amount ?? 0), 0))
const highPriorityItems = computed(() => workspace.items.filter((item) => item.priority === 'high'))
const filteredItems = computed(() => {
  const needle = keyword.value.trim().toLowerCase()
  return workspace.items.filter((item) => {
    const matchesFilter = activeFilter.value === '全部'
      || item.title.includes(activeFilter.value)
      || item.status.includes(activeFilter.value)
      || item.summary.includes(activeFilter.value)
    const haystack = `${item.id} ${item.title} ${item.patient ?? ''} ${item.status} ${item.summary}`.toLowerCase()
    return matchesFilter && (!needle || haystack.includes(needle))
  })
})
const selectedItem = computed(() => detail.value ?? workspace.selected ?? filteredItems.value[0])
const statusCounts = computed(() => [
  { label: '待处理事项', value: workspace.items.length, icon: DocumentChecked, hint: '跨服务任务' },
  { label: '高优先级', value: highPriorityItems.value.length, icon: TrendCharts, hint: '需优先处理' },
  { label: '关联金额', value: `¥${money.value}`, icon: Coin, hint: '收费/退款合计' },
  { label: '链路状态', value: workspace.loading ? '同步中' : '就绪', icon: Connection, hint: 'Gateway 数据' },
])
const queueHealth = computed(() => [
  { label: 'SLA 风险', value: highPriorityItems.value.length ? `${highPriorityItems.value.length} 项` : '正常', type: highPriorityItems.value.length ? 'danger' : 'success' },
  { label: '通知通道', value: 'WebSocket + 补拉', type: 'success' },
  { label: '审计链路', value: 'TraceId 已开启', type: 'info' },
])
const moduleCards = computed(() => [
  { key: 'primary' as const, title: '业务队列', description: `${selectedRoleLabel.value}待办、状态、金额和责任方`, icon: DataLine },
  { key: 'ai' as const, title: 'AI 辅助', description: '场景化流式生成、结果留痕和业务回写', icon: MagicStick },
  { key: 'notices' as const, title: '通知中心', description: '实时事件、游标补拉、已读写回', icon: Bell },
])

onMounted(() => {
  void workspace.load(auth.activeRole)
})

watch(() => auth.activeRole, (role) => {
  activeModule.value = 'primary'
  activeFilter.value = '全部'
  keyword.value = ''
  detail.value = undefined
  void workspace.load(role)
})

async function switchRole(role: RoleCode) {
  await auth.switchRole(role)
}

function openDetail(item: WorkItem) {
  detail.value = item
  drawerVisible.value = true
}

async function runAction(item: WorkItem, action: string) {
  detail.value = item
  await workspace.run(auth.activeRole, item, action)
}

function priorityType(priority?: WorkItem['priority']) {
  if (priority === 'high') return 'danger'
  if (priority === 'low') return 'info'
  return 'warning'
}

async function logout() {
  await auth.logout()
  await router.push('/login')
}
</script>

<template>
  <main class="workspace-shell" :class="`tone-${meta.tone}`">
    <aside class="side-nav">
      <div class="product-mark">
        <span class="product-icon">
          <el-icon><component :is="meta.icon" /></el-icon>
        </span>
        <div>
          <strong>智慧云脑</strong>
          <span>{{ selectedRoleLabel }}</span>
        </div>
      </div>

      <nav class="module-nav" aria-label="工作台模块">
        <button data-testid="workspace-module-primary" :class="{ active: activeModule === 'primary' }" type="button" @click="activeModule = 'primary'">
          <el-icon><DataLine /></el-icon>
          <span>业务队列</span>
        </button>
        <button data-testid="workspace-module-ai" :class="{ active: activeModule === 'ai' }" type="button" @click="activeModule = 'ai'">
          <el-icon><MagicStick /></el-icon>
          <span>AI 辅助</span>
        </button>
        <button data-testid="workspace-module-notices" :class="{ active: activeModule === 'notices' }" type="button" @click="activeModule = 'notices'">
          <el-icon><Bell /></el-icon>
          <span>通知中心</span>
        </button>
      </nav>

      <div class="role-switcher">
        <span>当前角色</span>
        <el-select :model-value="auth.activeRole" @change="(value: string | number | boolean) => switchRole(value as RoleCode)">
          <el-option v-for="item in roleOptions" :key="item.code" :value="item.code" :label="item.label" />
        </el-select>
      </div>
    </aside>

    <section class="workspace-main">
      <header class="topbar">
        <div class="topbar-title">
          <el-icon><component :is="meta.icon" /></el-icon>
          <div>
            <h1>{{ meta.title }}</h1>
            <p>{{ meta.subtitle }}</p>
          </div>
        </div>
        <div class="topbar-actions">
          <NotificationCenter />
          <el-button :icon="Refresh" @click="workspace.load(auth.activeRole)">刷新</el-button>
          <el-button :icon="Switch" @click="logout">退出</el-button>
        </div>
      </header>

      <section class="workspace-hero">
        <div>
          <span class="section-kicker">Command Workspace</span>
          <h2>{{ meta.title }}总览</h2>
          <p>{{ meta.subtitle }}。当前视图聚合待办、AI 辅助、通知补拉和跨服务链路状态。</p>
        </div>
        <div class="workspace-health">
          <div v-for="item in queueHealth" :key="item.label">
            <span>{{ item.label }}</span>
            <el-tag :type="item.type as 'success' | 'danger' | 'info'" effect="light">{{ item.value }}</el-tag>
          </div>
        </div>
      </section>

      <section class="pipeline-strip" aria-label="业务流程">
        <span v-for="step in meta.pipeline" :key="step">{{ step }}</span>
      </section>

      <section class="workspace-module-grid" aria-label="工作区模块">
        <button
          v-for="card in moduleCards"
          :key="card.key"
          type="button"
          :class="{ active: activeModule === card.key }"
          @click="activeModule = card.key"
        >
          <el-icon><component :is="card.icon" /></el-icon>
          <strong>{{ card.title }}</strong>
          <span>{{ card.description }}</span>
        </button>
      </section>

      <section class="metric-grid">
        <div v-for="item in statusCounts" :key="item.label" class="metric-card">
          <el-icon><component :is="item.icon" /></el-icon>
          <span>{{ item.label }}</span>
          <strong>{{ item.value }}</strong>
          <small>{{ item.hint }}</small>
        </div>
      </section>

      <section v-show="activeModule === 'primary'" class="work-surface">
        <div class="surface-head">
          <div>
            <h2>实时任务队列</h2>
            <p>{{ filteredItems.length }} / {{ workspace.items.length }} 条事项</p>
          </div>
          <div class="toolbar">
            <el-segmented v-model="activeFilter" :options="filters" />
            <el-input v-model="keyword" class="search-input" :prefix-icon="Search" placeholder="搜索患者、单号、状态" clearable />
          </div>
        </div>

        <div class="work-layout">
          <el-table :data="filteredItems" class="work-table" v-loading="workspace.loading" @row-click="openDetail">
            <el-table-column prop="id" label="单号" width="132" />
            <el-table-column label="事项" min-width="210">
              <template #default="{ row }">
                <div class="task-cell">
                  <strong>{{ row.title }}</strong>
                  <span>{{ row.summary }}</span>
                </div>
              </template>
            </el-table-column>
            <el-table-column prop="patient" label="患者" width="108">
              <template #default="{ row }">{{ row.patient || '系统' }}</template>
            </el-table-column>
            <el-table-column prop="status" label="状态" min-width="150">
              <template #default="{ row }">
                <el-tag :type="priorityType(row.priority)" effect="light">{{ row.status }}</el-tag>
              </template>
            </el-table-column>
            <el-table-column prop="updatedAt" label="更新时间" width="158" />
            <el-table-column label="操作" width="220" fixed="right">
              <template #default="{ row }">
                <div class="row-actions">
                  <el-button
                    v-for="action in meta.actions"
                    :key="action.key"
                    size="small"
                    :type="action.type"
                    @click.stop="runAction(row, action.key)"
                  >
                    {{ action.label }}
                  </el-button>
                </div>
              </template>
            </el-table-column>
          </el-table>

          <aside class="detail-card" v-if="selectedItem">
            <div class="detail-card-head">
              <span>{{ selectedItem.id }}</span>
              <el-tag :type="priorityType(selectedItem.priority)" effect="light">{{ selectedItem.status }}</el-tag>
            </div>
            <h3>{{ selectedItem.title }}</h3>
            <p>{{ selectedItem.summary }}</p>
            <dl>
              <div>
                <dt>患者</dt>
                <dd>{{ selectedItem.patient || '系统任务' }}</dd>
              </div>
              <div>
                <dt>负责方</dt>
                <dd>{{ selectedItem.owner || selectedItem.department || selectedRoleLabel }}</dd>
              </div>
              <div>
                <dt>金额</dt>
                <dd>{{ selectedItem.amount ? `¥${selectedItem.amount}` : '无' }}</dd>
              </div>
              <div>
                <dt>更新时间</dt>
                <dd>{{ selectedItem.updatedAt }}</dd>
              </div>
            </dl>
            <div class="button-row">
              <el-button :icon="WarningFilled" text type="warning">风险标记</el-button>
              <el-button :icon="Setting" text>处理策略</el-button>
              <el-button
                v-for="action in meta.actions"
                :key="action.key"
                :type="action.type"
                @click="runAction(selectedItem, action.key)"
              >
                {{ action.label }}
              </el-button>
            </div>
          </aside>
        </div>
      </section>

      <section v-show="activeModule === 'ai'" class="work-surface">
        <AiStreamPanel
          :scenario="streamScenario"
          :title="meta.title"
          :business-type="auth.activeRole"
          :business-id="selectedItem?.id"
          :placeholder="`输入${meta.subtitle}相关上下文`"
        />
      </section>

      <section v-show="activeModule === 'notices'" class="work-surface notice-surface">
        <div class="surface-head">
          <div>
            <h2>通知与补拉</h2>
            <p>WebSocket 与游标补拉协同</p>
          </div>
          <NotificationCenter />
        </div>
        <div class="notice-explainer">
          <div>
            <el-icon><Select /></el-icon>
            <strong>实时通道</strong>
            <span>/ws/notifications</span>
          </div>
          <div>
            <el-icon><Refresh /></el-icon>
            <strong>断线补拉</strong>
            <span>/api/notifications/pull</span>
          </div>
          <div>
            <el-icon><Finished /></el-icon>
            <strong>已读写回</strong>
            <span>/api/notifications/read</span>
          </div>
        </div>
      </section>
    </section>

    <el-drawer v-model="drawerVisible" title="业务详情" size="430px" class="business-drawer">
      <template v-if="detail">
        <div class="drawer-summary">
          <span>{{ detail.id }}</span>
          <h3>{{ detail.title }}</h3>
          <p>{{ detail.summary }}</p>
        </div>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="状态">{{ detail.status }}</el-descriptions-item>
          <el-descriptions-item label="患者">{{ detail.patient || '系统任务' }}</el-descriptions-item>
          <el-descriptions-item label="负责方">{{ detail.owner || detail.department || selectedRoleLabel }}</el-descriptions-item>
          <el-descriptions-item label="金额">{{ detail.amount ? `¥${detail.amount}` : '无' }}</el-descriptions-item>
          <el-descriptions-item label="更新时间">{{ detail.updatedAt }}</el-descriptions-item>
        </el-descriptions>
      </template>
    </el-drawer>
  </main>
</template>
