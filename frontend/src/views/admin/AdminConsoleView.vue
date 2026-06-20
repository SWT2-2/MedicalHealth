<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { Connection, Files, Key, OfficeBuilding, Operation, Refresh, Tickets } from '@element-plus/icons-vue'
import NotificationCenter from '@/components/NotificationCenter.vue'
import { useAuthStore } from '@/stores/auth'
import { useAdminStore } from '@/stores/admin'

const auth = useAuthStore()
const admin = useAdminStore()
const router = useRouter()

const flowSteps = computed(() => [
  { label: '主数据', value: admin.departmentId ? `departmentId ${admin.departmentId}` : '待维护', icon: OfficeBuilding },
  { label: '权限', value: `${admin.permissions.length} scopes`, icon: Key },
  { label: '知识库', value: admin.knowledgeDocumentId ? `documentId ${admin.knowledgeDocumentId}` : '待导入', icon: Files },
  { label: 'AI 排班', value: admin.scheduleDraftId ? `draftId ${admin.scheduleDraftId}` : '待生成', icon: Tickets },
  { label: '运维事件', value: `${admin.opsTargets.length} targets`, icon: Connection },
])

async function logout() {
  await auth.logout()
  await router.push('/login')
}
</script>

<template>
  <main class="role-page admin-page">
    <header class="role-topbar">
      <div class="role-title">
        <span class="role-icon"><el-icon><Operation /></el-icon></span>
        <div>
          <h1>管理端</h1>
          <p>基础资料、知识库/RAG、AI 排班、权限和运维事件聚合</p>
        </div>
      </div>
      <div class="topbar-actions">
        <NotificationCenter />
        <el-button :icon="Refresh" @click="admin.runOpsSummary()">刷新运维</el-button>
        <el-button @click="router.push('/workspace')">工作台</el-button>
        <el-button @click="logout">退出</el-button>
      </div>
    </header>

    <section class="journey-strip" aria-label="管理业务流程">
      <div v-for="step in flowSteps" :key="step.label" class="journey-step">
        <el-icon><component :is="step.icon" /></el-icon>
        <span>{{ step.label }}</span>
        <strong>{{ step.value }}</strong>
      </div>
    </section>

    <section class="role-layout">
      <div class="role-column">
        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Catalog</span>
              <h2>科室、员工、医生和目录资料</h2>
            </div>
            <el-button
              data-testid="admin-catalog-flow"
              type="primary"
              :loading="admin.loading"
              @click="admin.runCatalogManagement()"
            >
              维护主数据
            </el-button>
          </div>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="departmentId"><span data-testid="admin-department-id">{{ admin.departmentId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="staffId"><span data-testid="admin-staff-id">{{ admin.staffId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="doctorProfileId"><span data-testid="admin-doctor-profile-id">{{ admin.doctorProfileId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="staffStatus">{{ admin.staff?.status || '-' }}</el-descriptions-item>
            <el-descriptions-item label="medicines">{{ admin.catalogCounts.medicines }}</el-descriptions-item>
            <el-descriptions-item label="templates">{{ admin.catalogCounts.templates }}</el-descriptions-item>
          </el-descriptions>
        </section>

        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Knowledge / RAG</span>
              <h2>知识库导入、Embedding、向量索引与 RAG</h2>
            </div>
            <el-button
              data-testid="admin-knowledge-flow"
              type="success"
              :loading="admin.loading"
              @click="admin.runKnowledgeRag()"
            >
              导入并查询
            </el-button>
          </div>
          <el-descriptions :column="2" border>
            <el-descriptions-item label="documentId"><span data-testid="admin-knowledge-document-id">{{ admin.knowledgeDocumentId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="embeddingJobNo"><span data-testid="admin-embedding-job-no">{{ admin.embeddingJobNo || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="indexVersion"><span data-testid="admin-index-version">{{ admin.indexVersion || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="ragHit"><span data-testid="admin-rag-hit">{{ admin.ragHit ?? '-' }}</span></el-descriptions-item>
          </el-descriptions>
        </section>
      </div>

      <aside class="role-column">
        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Schedule AI</span>
              <h2>AI 排班建议、冲突检查与应用</h2>
            </div>
            <el-button
              data-testid="admin-schedule-flow"
              type="warning"
              :loading="admin.loading"
              @click="admin.runScheduleAi()"
            >
              生成排班
            </el-button>
          </div>
          <dl class="id-list">
            <div><dt>draftId</dt><dd data-testid="admin-schedule-draft-id">{{ admin.scheduleDraftId || '-' }}</dd></div>
            <div><dt>status</dt><dd data-testid="admin-schedule-status">{{ admin.scheduleSuggestion?.status || '-' }}</dd></div>
            <div><dt>conflictCount</dt><dd>{{ admin.scheduleConflict?.conflictCount ?? '-' }}</dd></div>
            <div><dt>aiRecordId</dt><dd>{{ admin.scheduleSuggestion?.aiRecordId || '-' }}</dd></div>
          </dl>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Permissions / Ops</span>
              <h2>权限和运维事件聚合</h2>
            </div>
            <el-button
              data-testid="admin-ops-flow"
              type="info"
              :loading="admin.loading"
              @click="admin.runOpsSummary()"
            >
              聚合事件
            </el-button>
          </div>
          <div class="status-list">
            <div><span>permissionCount</span><strong data-testid="admin-permission-count">{{ admin.permissions.length }}</strong></div>
            <div><span>targetCount</span><strong data-testid="admin-ops-target-count">{{ admin.opsTargets.length }}</strong></div>
            <div><span>outbox</span><strong>{{ admin.opsOutbox?.stream || '-' }}</strong></div>
            <div><span>inbox</span><strong>{{ admin.opsInbox?.stream || '-' }}</strong></div>
            <div><span>deadLetters</span><strong>{{ admin.opsDeadLetters?.stream || '-' }}</strong></div>
          </div>
        </section>
      </aside>
    </section>
  </main>
</template>
