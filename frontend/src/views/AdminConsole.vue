<script setup lang="ts">
import { computed, reactive } from 'vue'
import { Connection, DataBoard, MagicStick, Refresh } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useAiStore } from '../stores/ai'
import { useAdminOpsStore } from '../stores/adminOps'
import { useOpsStore } from '../stores/ops'

const ai = useAiStore()
const adminOps = useAdminOpsStore()
const ops = useOpsStore()

const staffAccountForm = reactive({
  staffNo: `STAFF${Date.now().toString().slice(-5)}`,
  name: '',
  staffRole: 'DOCTOR',
  departmentId: '',
  title: '',
  phone: '',
  accountUsername: '',
  accountPassword: '',
  roles: ['DOCTOR'],
  defaultRole: 'DOCTOR',
  tenant: 'default',
})

const roleOptions = computed(() => {
  const fallback = ['DOCTOR', 'EXAM_DOCTOR', 'LAB_DOCTOR', 'TREATMENT', 'PHARMACY', 'CASHIER', 'ADMIN']
  const roles = adminOps.authRoles.map((item) => String(item.roleCode || '')).filter(Boolean)
  return roles.length ? roles : fallback
})

function syncDefaultRole() {
  if (!staffAccountForm.roles.includes(staffAccountForm.defaultRole)) {
    staffAccountForm.defaultRole = staffAccountForm.roles[0] || 'DOCTOR'
  }
}

async function submitStaffAccount() {
  await adminOps.createStaffAccount({ ...staffAccountForm })
  staffAccountForm.staffNo = `STAFF${Date.now().toString().slice(-5)}`
  staffAccountForm.name = ''
  staffAccountForm.phone = ''
  staffAccountForm.accountUsername = ''
  staffAccountForm.accountPassword = ''
}
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-6">
      <PanelHeader eyebrow="模板治理" title="Prompt模板与版本">
        <el-button
          :icon="MagicStick"
          type="primary"
          :loading="ai.actionLoading.publishTemplate"
          :disabled="ai.actionLoading.publishTemplate || !ai.promptTemplates.some((item) => item.latestVersion)"
          @click="ai.publishLatestPromptTemplate()"
        >
          发布模板
        </el-button>
      </PanelHeader>
      <el-table v-loading="ai.loading" :data="ai.promptTemplates" size="small" class="clean-table">
        <el-table-column prop="scenario" label="场景" />
        <el-table-column prop="activeVersion" label="当前版本" width="110" />
        <el-table-column prop="status" label="状态" width="130">
          <template #default="{ row }"><el-tag :type="row.active ? 'success' : 'info'">{{ row.status }}</el-tag></template>
        </el-table-column>
      </el-table>
      <div v-if="!ai.promptTemplates.length && !ai.loading" class="empty-panel compact mt">
        <strong>暂无模板数据</strong>
        <span>Prompt 模板由 AI 服务返回。</span>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="知识检索" title="医学知识库与RAG">
        <div class="button-row">
          <el-button
            :loading="adminOps.actionLoading.knowledge"
            :disabled="adminOps.actionLoading.knowledge"
            @click="adminOps.importKnowledge"
          >
            导入知识
          </el-button>
          <el-button
            :loading="adminOps.actionLoading.embedding"
            :disabled="adminOps.actionLoading.embedding || !adminOps.selectedDocumentId"
            @click="adminOps.createEmbeddingJob()"
          >
            向量任务
          </el-button>
          <el-button
            :icon="DataBoard"
            :loading="adminOps.actionLoading.rag"
            :disabled="adminOps.actionLoading.rag"
            @click="adminOps.runRagQuery"
          >
            执行检索
          </el-button>
        </div>
      </PanelHeader>
      <div class="rag-board">
        <article v-for="record in ai.records" :key="record.id">
          <span>{{ record.scene }}</span>
          <strong>{{ record.id }}</strong>
          <small>{{ record.ragHit ? 'RAG命中' : '未命中' }} · {{ record.status }} · {{ record.promptVersion || '-' }}</small>
        </article>
      </div>
      <div v-if="!ai.records.length" class="empty-panel compact">
        <strong>暂无 AI 调用记录</strong>
        <span>业务调用 AI 场景后会展示审计记录。</span>
      </div>
      <div v-if="adminOps.ragHits.length" class="rag-hit-strip mt">
        <article v-for="hit in adminOps.ragHits.slice(0, 3)" :key="String(hit.chunkId || hit.id || hit.title)">
          <strong>{{ hit.title || hit.sourceKey || 'RAG 命中片段' }}</strong>
          <span>{{ hit.score || hit.similarity || '-' }}</span>
        </article>
      </div>
    </section>

    <section class="work-card span-7">
      <PanelHeader eyebrow="目标服务" title="运维聚合目标">
        <el-button
          :icon="Refresh"
          type="primary"
          :loading="ops.actionLoading.refresh"
          :disabled="ops.actionLoading.refresh"
          @click="ops.refresh"
        >
          刷新
        </el-button>
      </PanelHeader>
      <el-table v-loading="ops.loading" :data="ops.serviceRows" size="small" class="clean-table">
        <el-table-column prop="serviceName" label="服务" />
        <el-table-column prop="message" label="消息" />
        <el-table-column prop="status" label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="row.status === 'OK' ? 'success' : row.status === 'DEGRADED' ? 'warning' : 'info'">{{ row.status }}</el-tag>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="!ops.serviceRows.length && !ops.loading" class="empty-panel compact mt">
        <strong>暂无目标服务</strong>
        <span>运维服务返回目标清单后显示聚合结果。</span>
      </div>
    </section>

    <section class="work-card span-5">
      <PanelHeader eyebrow="Ops" title="Outbox / Inbox 运维">
        <el-button
          :icon="Connection"
          :loading="ops.actionLoading.events"
          :disabled="ops.actionLoading.events"
          @click="ops.refreshEventStreams"
        >
          事件操作
        </el-button>
      </PanelHeader>
      <div class="status-stack">
        <div><span>outbox_event</span><strong>{{ ops.outbox.degraded ? 'DEGRADED' : ops.outbox.services.length ? 'OK' : '-' }}</strong></div>
        <div><span>inbox_event</span><strong>{{ ops.inbox.degraded ? 'DEGRADED' : ops.inbox.services.length ? 'OK' : '-' }}</strong></div>
        <div><span>dead_letters</span><strong>{{ ops.deadLetters.degraded ? 'DEGRADED' : ops.deadLetters.services.length ? 'OK' : '-' }}</strong></div>
      </div>
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="基础资料" title="平台基础资料入口">
        <div class="button-row">
          <el-button
            :loading="adminOps.actionLoading.department"
            :disabled="adminOps.actionLoading.department"
            @click="adminOps.createDepartment"
          >
            新增科室
          </el-button>
          <el-button
            :loading="adminOps.actionLoading.medicine"
            :disabled="adminOps.actionLoading.medicine"
            @click="adminOps.createMedicine"
          >
            新增药品
          </el-button>
          <el-button
            :loading="adminOps.actionLoading['medicalItem-LAB_TEST']"
            :disabled="adminOps.actionLoading['medicalItem-LAB_TEST']"
            @click="adminOps.createMedicalItem('LAB_TEST')"
          >
            新增检验
          </el-button>
          <el-button
            :loading="adminOps.actionLoading['medicalItem-TREATMENT']"
            :disabled="adminOps.actionLoading['medicalItem-TREATMENT']"
            @click="adminOps.createMedicalItem('TREATMENT')"
          >
            新增处置
          </el-button>
        </div>
      </PanelHeader>
      <div class="master-grid">
        <article><span>科室</span><strong>{{ adminOps.departments.length || 'Catalog' }}</strong><p>由基础资料服务维护科室与医生排班。</p></article>
        <article><span>药品</span><strong>{{ adminOps.medicines.length || 'Pharmacy' }}</strong><p>库存、规格和启停状态由药房服务返回。</p></article>
        <article><span>检查检验处置</span><strong>{{ adminOps.medicalItems.length || 'Medical Tech' }}</strong><p>项目价格与执行科室以服务端配置为准。</p></article>
        <article><span>权限点</span><strong>Auth</strong><p>菜单和操作权限来自登录会话与后端权限版本。</p></article>
      </div>
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="Auth" title="院内账号与权限">
        <el-button
          type="primary"
          :loading="adminOps.actionLoading.staffAccount"
          :disabled="adminOps.actionLoading.staffAccount"
          @click="submitStaffAccount"
        >
          创建院内账号
        </el-button>
      </PanelHeader>
      <div class="account-admin-grid">
        <el-form class="account-form" label-position="top" @submit.prevent>
          <div class="mini-form-grid">
            <el-form-item label="员工编号">
              <el-input v-model="staffAccountForm.staffNo" />
            </el-form-item>
            <el-form-item label="姓名">
              <el-input v-model="staffAccountForm.name" />
            </el-form-item>
            <el-form-item label="岗位">
              <el-select v-model="staffAccountForm.staffRole" class="full-select">
                <el-option label="门诊医生" value="DOCTOR" />
                <el-option label="检查检验医生" value="MEDICAL_TECHNICIAN" />
                <el-option label="处置执行人员" value="TREATMENT_OPERATOR" />
                <el-option label="药房人员" value="PHARMACIST" />
                <el-option label="收费员" value="CASHIER" />
                <el-option label="管理员" value="ADMIN" />
              </el-select>
            </el-form-item>
            <el-form-item label="科室">
              <el-select v-model="staffAccountForm.departmentId" class="full-select">
                <el-option
                  v-for="item in adminOps.departments"
                  :key="String(item.id || item.departmentId)"
                  :label="String(item.name || item.departmentName || item.code)"
                  :value="String(item.id || item.departmentId)"
                />
              </el-select>
            </el-form-item>
            <el-form-item label="账号">
              <el-input v-model="staffAccountForm.accountUsername" />
            </el-form-item>
            <el-form-item label="初始密码">
              <el-input v-model="staffAccountForm.accountPassword" type="password" show-password />
            </el-form-item>
          </div>
          <div class="mini-form-grid">
            <el-form-item label="角色">
              <el-select v-model="staffAccountForm.roles" multiple class="full-select" @change="syncDefaultRole">
                <el-option v-for="role in roleOptions" :key="role" :label="role" :value="role" />
              </el-select>
            </el-form-item>
            <el-form-item label="默认角色">
              <el-select v-model="staffAccountForm.defaultRole" class="full-select">
                <el-option v-for="role in staffAccountForm.roles" :key="role" :label="role" :value="role" />
              </el-select>
            </el-form-item>
          </div>
        </el-form>
        <div class="permission-summary">
          <article><span>院内账号</span><strong>{{ adminOps.staffMembers.length }}</strong><p>员工档案与认证账号绑定状态。</p></article>
          <article><span>角色</span><strong>{{ adminOps.authRoles.length }}</strong><p>来自认证服务的角色定义。</p></article>
          <article><span>权限点</span><strong>{{ adminOps.authPermissions.length }}</strong><p>菜单和操作权限由认证服务维护。</p></article>
        </div>
      </div>
      <el-table :data="adminOps.staffMembers.slice(0, 8)" size="small" class="clean-table mt">
        <el-table-column prop="staffNo" label="员工编号" width="120" />
        <el-table-column prop="name" label="姓名" width="120" />
        <el-table-column prop="staffRole" label="岗位" />
        <el-table-column prop="authAccountId" label="账号ID" width="120" />
        <el-table-column prop="accountBindingStatus" label="绑定状态" width="140" />
      </el-table>
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="AI Schedule" title="AI 医生排班建议">
        <div class="button-row">
          <el-button
            :icon="MagicStick"
            type="primary"
            :loading="adminOps.actionLoading.schedule"
            :disabled="adminOps.actionLoading.schedule"
            @click="adminOps.createScheduleSuggestion"
          >
            生成排班
          </el-button>
          <el-button
            :loading="adminOps.actionLoading.scheduleConflict"
            :disabled="adminOps.actionLoading.scheduleConflict || !adminOps.selectedDraftId"
            @click="adminOps.checkScheduleConflict()"
          >
            冲突检查
          </el-button>
          <el-button
            type="success"
            :loading="adminOps.actionLoading.scheduleApply"
            :disabled="adminOps.actionLoading.scheduleApply || !adminOps.selectedDraftId"
            @click="adminOps.applyScheduleSuggestion()"
          >
            审核应用
          </el-button>
        </div>
      </PanelHeader>
      <div class="schedule-ai-grid">
        <article><span>草稿</span><strong>{{ adminOps.selectedDraftId || '-' }}</strong><p>AI 根据科室、号源和排班约束生成可编辑草稿。</p></article>
        <article><span>知识库</span><strong>{{ adminOps.knowledgeDocuments.length }}</strong><p>排班和分诊均可记录 RAG 依据。</p></article>
        <article><span>模板</span><strong>{{ ai.promptTemplates.length }}</strong><p>Prompt 版本、启停和回滚由 AI 服务治理。</p></article>
      </div>
    </section>
  </div>
</template>
