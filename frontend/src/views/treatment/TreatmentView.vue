<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import {
  Checked,
  DocumentChecked,
  EditPen,
  Finished,
  Memo,
  Operation,
  Refresh,
  Select,
  Tools,
} from '@element-plus/icons-vue'
import NotificationCenter from '@/components/NotificationCenter.vue'
import { useAuthStore } from '@/stores/auth'
import { useTreatmentStore } from '@/stores/treatment'
import type { TreatmentTask } from '@/api/types'

const auth = useAuthStore()
const treatment = useTreatmentStore()
const router = useRouter()

const flowSteps = computed(() => [
  { label: '任务接收', value: treatment.selectedTaskId ? `taskId ${treatment.selectedTaskId}` : '待加载', icon: Select },
  { label: '开始执行', value: treatment.selectedTaskStatus, icon: Operation },
  { label: '执行记录', value: treatment.selectedRecordId ? `recordId ${treatment.selectedRecordId}` : '待记录', icon: Memo },
  { label: '完成处置', value: treatment.selectedTask?.completedAt || treatment.taskStatus, icon: Checked },
  { label: '人工闭合', value: treatment.manualReviewId ? `reviewId ${treatment.manualReviewId}` : '按需处理', icon: Finished },
])

onMounted(() => {
  if (!treatment.tasks.length) {
    void treatment.load()
  }
})

async function selectTask(task: TreatmentTask) {
  await treatment.selectTask(task)
}

async function logout() {
  await auth.logout()
  await router.push('/login')
}
</script>

<template>
  <main class="role-page treatment-page">
    <header class="role-topbar">
      <div class="role-title">
        <span class="role-icon"><el-icon><Operation /></el-icon></span>
        <div>
          <h1>处置端</h1>
          <p>门诊处置任务接收、执行记录、完成确认、记录更正与人工闭合</p>
        </div>
      </div>
      <div class="topbar-actions">
        <NotificationCenter />
        <el-button :icon="Refresh" @click="treatment.load()">刷新任务</el-button>
        <el-button @click="router.push('/workspace')">工作台</el-button>
        <el-button @click="logout">退出</el-button>
      </div>
    </header>

    <section class="journey-strip" aria-label="处置业务流程">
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
              <span class="section-kicker">Treatment Tasks</span>
              <h2>待执行处置任务</h2>
            </div>
            <el-button
              data-testid="treatment-lifecycle"
              type="primary"
              :loading="treatment.loading"
              :disabled="!treatment.selectedTaskId"
              @click="treatment.runTaskLifecycle()"
            >
              接收并开始
            </el-button>
          </div>

          <el-table :data="treatment.tasks" v-loading="treatment.loading" @row-click="selectTask">
            <el-table-column prop="id" label="taskId" width="110" />
            <el-table-column prop="taskNo" label="任务号" min-width="156" />
            <el-table-column prop="itemName" label="处置项目" min-width="150" />
            <el-table-column prop="chargeBillId" label="chargeBillId" width="128" />
            <el-table-column prop="status" label="状态" width="150" />
          </el-table>
        </section>

        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Execution</span>
              <h2>处置执行与材料记录</h2>
            </div>
            <div class="button-row">
              <el-button
                data-testid="treatment-record"
                :icon="DocumentChecked"
                type="success"
                :loading="treatment.loading"
                :disabled="!treatment.selectedTaskId"
                @click="treatment.createExecutionRecordFromDraft()"
              >
                保存记录
              </el-button>
              <el-button
                data-testid="treatment-complete"
                :icon="Checked"
                type="warning"
                :loading="treatment.loading"
                :disabled="!treatment.selectedTaskId"
                @click="treatment.completeFromDraft()"
              >
                完成处置
              </el-button>
            </div>
          </div>

          <el-descriptions :column="2" border>
            <el-descriptions-item label="taskId"><span data-testid="treatment-task-id">{{ treatment.selectedTaskId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="status"><span data-testid="treatment-task-status">{{ treatment.selectedTaskStatus }}</span></el-descriptions-item>
            <el-descriptions-item label="visitCaseId">{{ treatment.selectedTask?.visitCaseId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="patientId">{{ treatment.selectedTask?.patientId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="medicalOrderId">{{ treatment.selectedTask?.medicalOrderId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="paymentRecordId">{{ treatment.selectedTask?.paymentRecordId || '-' }}</el-descriptions-item>
          </el-descriptions>

          <el-form label-position="top" class="review-form">
            <el-form-item label="执行记录">
              <el-input
                v-model="treatment.executionContent"
                type="textarea"
                :autosize="{ minRows: 4, maxRows: 7 }"
                placeholder="录入处置过程、患者反应和执行结果"
              />
            </el-form-item>
            <el-form-item label="材料使用">
              <el-input
                v-model="treatment.materialsUsed"
                type="textarea"
                :autosize="{ minRows: 2, maxRows: 4 }"
                placeholder="录入耗材、批号、数量"
              />
            </el-form-item>
            <el-form-item label="完成摘要">
              <el-input v-model="treatment.completionSummary" placeholder="录入完成确认摘要" />
            </el-form-item>
          </el-form>
        </section>
      </div>

      <aside class="role-column">
        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Records</span>
              <h2>执行记录列表</h2>
            </div>
            <el-icon><Memo /></el-icon>
          </div>
          <el-table :data="treatment.executionRecords" empty-text="暂无执行记录" @row-click="(row) => { treatment.selectedRecord = row }">
            <el-table-column prop="id" label="recordId" width="106" />
            <el-table-column prop="recordStatus" label="状态" width="130" />
            <el-table-column prop="executionContent" label="内容" min-width="190" show-overflow-tooltip />
          </el-table>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Correction</span>
              <h2>执行记录更正</h2>
            </div>
            <el-button
              data-testid="treatment-correct"
              :icon="EditPen"
              type="primary"
              :loading="treatment.loading"
              :disabled="!treatment.selectedRecordId"
              @click="treatment.correctSelectedRecord()"
            >
              提交更正
            </el-button>
          </div>
          <el-form label-position="top" class="review-form">
            <el-form-item label="更正后内容">
              <el-input
                v-model="treatment.correctionContent"
                type="textarea"
                :autosize="{ minRows: 3, maxRows: 5 }"
                placeholder="录入更正后的处置执行记录"
              />
            </el-form-item>
            <el-form-item label="更正后材料">
              <el-input v-model="treatment.correctionMaterials" placeholder="录入更正后的材料使用" />
            </el-form-item>
            <el-form-item label="更正原因">
              <el-input v-model="treatment.correctionReason" placeholder="录入更正原因" />
            </el-form-item>
          </el-form>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Manual Review</span>
              <h2>人工闭合处理</h2>
            </div>
            <el-button
              data-testid="treatment-manual-review"
              :icon="Tools"
              type="warning"
              :loading="treatment.loading"
              :disabled="!treatment.selectedTaskId"
              @click="treatment.resolveManualReviewFromDraft()"
            >
              闭合
            </el-button>
          </div>
          <div class="status-list">
            <div><span>reviewId</span><strong data-testid="treatment-review-id">{{ treatment.manualReviewId || '-' }}</strong></div>
            <div><span>status</span><strong>{{ treatment.manualReviewStatus || '-' }}</strong></div>
            <div><span>allowArchive</span><strong>{{ treatment.manualAllowArchive ? 'YES' : 'NO' }}</strong></div>
          </div>
          <el-form label-position="top" class="review-form">
            <el-form-item label="处理结论">
              <el-input v-model="treatment.manualResolution" placeholder="录入人工处理结论" />
            </el-form-item>
            <el-form-item label="处理原因">
              <el-input
                v-model="treatment.manualReason"
                type="textarea"
                :autosize="{ minRows: 2, maxRows: 4 }"
                placeholder="录入人工闭合原因"
              />
            </el-form-item>
            <el-form-item label="财务引用">
              <el-input v-model="treatment.manualFinancialReference" placeholder="录入收费、退款或人工闭合引用" />
            </el-form-item>
            <el-checkbox v-model="treatment.manualAllowArchive">允许归档</el-checkbox>
          </el-form>
        </section>
      </aside>
    </section>
  </main>
</template>
