<script setup lang="ts">
import { computed, onMounted, watch } from 'vue'
import { useRouter } from 'vue-router'
import {
  Checked,
  DataAnalysis,
  DocumentChecked,
  Files,
  Histogram,
  MagicStick,
  Picture,
  Refresh,
  Select,
} from '@element-plus/icons-vue'
import NotificationCenter from '@/components/NotificationCenter.vue'
import { useAuthStore } from '@/stores/auth'
import { useMedicalTechStore } from '@/stores/medicalTech'

const auth = useAuthStore()
const medicalTech = useMedicalTechStore()
const router = useRouter()

const roleCopy = computed(() => {
  if (auth.activeRole === 'EXAM_DOCTOR') {
    return {
      title: '检查医生端',
      subtitle: '已缴费影像/医技检查任务、影像 AI 分析、检查初报复核与最终检查结果',
      taskTitle: '检查任务列表',
      executionTitle: '接收、执行与完成检查',
      aiTitle: 'AI 初步检查报告与复核',
      finalTitle: '最终检查结果录入',
      finalPlaceholder: '录入最终检查结果',
      reportPlaceholder: '录入或修改 AI 初步检查报告内容',
      commentPlaceholder: '录入检查医生复核意见',
      showImage: true,
      segmentedDisabled: true,
    }
  }
  if (auth.activeRole === 'LAB_DOCTOR') {
    return {
      title: '检验医生端',
      subtitle: '已缴费取样化验任务、样本采集、AI 初步检验报告复核与最终检验结果',
      taskTitle: '检验任务列表',
      executionTitle: '接收、采样、化验与完成',
      aiTitle: 'AI 初步检验报告与复核',
      finalTitle: '最终检验结果录入',
      finalPlaceholder: '录入最终检验结果',
      reportPlaceholder: '录入或修改 AI 初步检验报告内容',
      commentPlaceholder: '录入检验医生复核意见',
      showImage: false,
      segmentedDisabled: true,
    }
  }
  return {
    title: '医技端',
    subtitle: '检查检验任务、采样执行、AI 初报、影像分析、复核与最终结果',
    taskTitle: '检查/检验任务列表',
    executionTitle: '接收、采样、开始与完成',
    aiTitle: 'AI 初步报告与复核',
    finalTitle: '最终结果录入',
    finalPlaceholder: '录入最终检查/检验结果',
    reportPlaceholder: '录入或修改 AI 初步报告内容',
    commentPlaceholder: '录入检查/检验医生复核意见',
    showImage: medicalTech.isExamination,
    segmentedDisabled: false,
  }
})

const flowSteps = computed(() => {
  const steps = [
    { label: '任务接收', value: medicalTech.taskId ? `taskId ${medicalTech.taskId}` : '待加载', icon: Select },
    { label: medicalTech.taskType === 'LAB_TEST' ? '采样化验' : '检查执行', value: medicalTech.taskStatus, icon: Histogram },
    { label: 'AI 初报', value: medicalTech.aiReportId ? `reportId ${medicalTech.aiReportId}` : '待生成', icon: MagicStick },
  ]
  if (roleCopy.value.showImage) {
    steps.push({ label: '影像分析', value: medicalTech.imageAnalysisId ? `analysisId ${medicalTech.imageAnalysisId}` : '待生成', icon: Picture })
  }
  steps.push({ label: '最终报告', value: medicalTech.finalResultId ? `finalResultId ${medicalTech.finalResultId}` : '待确认', icon: Files })
  return steps
})

onMounted(() => {
  if (!medicalTech.tasks.length) {
    void medicalTech.loadForRole(auth.activeRole)
  }
})

watch(() => auth.activeRole, (role) => {
  void medicalTech.loadForRole(role)
})

async function logout() {
  await auth.logout()
  await router.push('/login')
}
</script>

<template>
  <main class="role-page medical-tech-page">
    <header class="role-topbar">
      <div class="role-title">
        <span class="role-icon"><el-icon><DataAnalysis /></el-icon></span>
        <div>
          <h1>{{ roleCopy.title }}</h1>
          <p>{{ roleCopy.subtitle }}</p>
        </div>
      </div>
      <div class="topbar-actions">
        <NotificationCenter />
        <el-button :icon="Refresh" @click="medicalTech.load(medicalTech.taskType)">刷新任务</el-button>
        <el-button @click="router.push('/workspace')">工作台</el-button>
        <el-button @click="logout">退出</el-button>
      </div>
    </header>

    <section class="journey-strip" aria-label="医技业务流程">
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
              <span class="section-kicker">Task Board</span>
              <h2>{{ roleCopy.taskTitle }}</h2>
            </div>
            <el-segmented
              v-model="medicalTech.taskType"
              :disabled="roleCopy.segmentedDisabled"
              :options="[{ label: '检查', value: 'EXAMINATION' }, { label: '检验', value: 'LAB_TEST' }]"
              @change="(value: string | number) => medicalTech.load(value as 'EXAMINATION' | 'LAB_TEST')"
            />
          </div>

          <el-table :data="medicalTech.tasks" v-loading="medicalTech.loading" @row-click="(row) => { medicalTech.selectedTask = row }">
            <el-table-column prop="id" label="taskId" width="110" />
            <el-table-column prop="taskNo" label="任务号" min-width="156" />
            <el-table-column prop="taskType" label="类型" width="116" />
            <el-table-column prop="itemName" label="项目" min-width="130" />
            <el-table-column prop="chargeBillId" label="chargeBillId" width="128" />
            <el-table-column prop="status" label="状态" width="156" />
          </el-table>
        </section>

        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Execution</span>
              <h2>{{ roleCopy.executionTitle }}</h2>
            </div>
            <el-button
              data-testid="medical-tech-lifecycle"
              type="primary"
              :loading="medicalTech.loading"
              @click="medicalTech.runTaskLifecycle()"
            >
              执行任务
            </el-button>
          </div>

          <el-descriptions :column="2" border>
            <el-descriptions-item label="taskId"><span data-testid="medical-tech-task-id">{{ medicalTech.taskId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="status"><span data-testid="medical-tech-task-status">{{ medicalTech.taskStatus }}</span></el-descriptions-item>
            <el-descriptions-item label="visitCaseId">{{ medicalTech.selectedTask?.visitCaseId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="medicalOrderId">{{ medicalTech.selectedTask?.medicalOrderId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="patientId">{{ medicalTech.selectedTask?.patientId || '-' }}</el-descriptions-item>
            <el-descriptions-item label="paymentRecordId">{{ medicalTech.selectedTask?.paymentRecordId || '-' }}</el-descriptions-item>
          </el-descriptions>
        </section>
      </div>

      <aside class="role-column">
        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">AI Report</span>
              <h2>{{ roleCopy.aiTitle }}</h2>
            </div>
            <el-button
              data-testid="medical-tech-ai-review"
              type="success"
              :disabled="!medicalTech.taskId"
              :loading="medicalTech.loading"
              @click="medicalTech.runAiReview()"
            >
              生成并复核
            </el-button>
          </div>
          <dl class="id-list">
            <div><dt>reportId</dt><dd data-testid="medical-tech-ai-report-id">{{ medicalTech.aiReportId || '-' }}</dd></div>
            <div><dt>aiRecordId</dt><dd data-testid="medical-tech-ai-record-id">{{ medicalTech.aiReport?.aiRecordId || '-' }}</dd></div>
            <div><dt>reportStatus</dt><dd>{{ medicalTech.aiReportStatus }}</dd></div>
            <div><dt>reviewComment</dt><dd>{{ medicalTech.aiReport?.reviewComment || '-' }}</dd></div>
          </dl>
          <el-form label-position="top" class="review-form">
            <el-form-item label="复核后初报内容">
              <el-input
                v-model="medicalTech.aiReportDraft"
                type="textarea"
                :autosize="{ minRows: 3, maxRows: 6 }"
                :placeholder="roleCopy.reportPlaceholder"
              />
            </el-form-item>
            <el-form-item label="复核意见">
              <el-input v-model="medicalTech.aiReportReviewComment" :placeholder="roleCopy.commentPlaceholder" />
            </el-form-item>
          </el-form>
        </section>

        <section v-if="roleCopy.showImage" class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Image AI</span>
              <h2>影像 AI 分析</h2>
            </div>
            <el-icon><Picture /></el-icon>
          </div>
          <div class="status-list">
            <div><span>analysisId</span><strong data-testid="medical-tech-image-analysis-id">{{ medicalTech.imageAnalysisId || '-' }}</strong></div>
            <div><span>imageAiRecordId</span><strong>{{ medicalTech.imageAnalysis?.aiRecordId || '-' }}</strong></div>
            <div><span>riskLevel</span><strong>{{ medicalTech.imageAnalysis?.riskLevel || '-' }}</strong></div>
            <div><span>reviewStatus</span><strong data-testid="medical-tech-image-status">{{ medicalTech.imageReviewStatus }}</strong></div>
          </div>
          <div class="clinical-note">
            <strong>{{ medicalTech.imageAnalysis?.findingText || '等待影像 AI 分析' }}</strong>
            <span>{{ medicalTech.imageAnalysis?.overlayJson || '影像叠加框、checksum 和复核状态会在这里展示。' }}</span>
          </div>
          <div class="image-ai-preview" aria-label="影像 AI 示例图">
            <div
              v-for="(box, index) in medicalTech.imageOverlayBoxes"
              :key="index"
              class="image-ai-box"
              :style="{ left: box.left, top: box.top, width: box.width, height: box.height }"
            />
            <div class="image-ai-crosshair" />
          </div>
          <el-form label-position="top" class="review-form">
            <el-form-item label="影像复核结论">
              <el-input
                v-model="medicalTech.imageFindingDraft"
                type="textarea"
                :autosize="{ minRows: 3, maxRows: 5 }"
                placeholder="录入影像 AI 复核后的结论"
              />
            </el-form-item>
            <el-form-item label="影像叠加框 JSON">
              <el-input
                v-model="medicalTech.imageOverlayDraft"
                type="textarea"
                :autosize="{ minRows: 2, maxRows: 4 }"
                placeholder="录入复核后的 overlay JSON"
              />
            </el-form-item>
            <el-form-item label="影像复核意见">
              <el-input v-model="medicalTech.imageReviewComment" placeholder="录入影像 AI 复核意见" />
            </el-form-item>
          </el-form>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Final Result</span>
              <h2>{{ roleCopy.finalTitle }}</h2>
            </div>
            <el-button
              data-testid="medical-tech-final-result"
              type="warning"
              :disabled="!medicalTech.taskId"
              :loading="medicalTech.loading"
              @click="medicalTech.runFinalResult()"
            >
              确认终报
            </el-button>
          </div>
          <div class="status-list">
            <div><span>finalResultId</span><strong data-testid="medical-tech-final-result-id">{{ medicalTech.finalResultId || '-' }}</strong></div>
            <div><span>conclusion</span><strong>{{ medicalTech.finalResult?.conclusion || '-' }}</strong></div>
            <div><span>taskStatus</span><strong data-testid="medical-tech-final-status">{{ medicalTech.taskStatus }}</strong></div>
            <div><span>confirmedAt</span><strong>{{ medicalTech.finalResult?.confirmedAt || '-' }}</strong></div>
          </div>
          <el-form label-position="top" class="review-form">
            <el-form-item label="终报内容">
              <el-input
                v-model="medicalTech.finalResultDraft"
                type="textarea"
                :autosize="{ minRows: 4, maxRows: 7 }"
                :placeholder="roleCopy.finalPlaceholder"
              />
            </el-form-item>
            <el-form-item label="终报结论">
              <el-input v-model="medicalTech.finalConclusionDraft" placeholder="录入终报结论" />
            </el-form-item>
          </el-form>
        </section>
      </aside>
    </section>
  </main>
</template>
