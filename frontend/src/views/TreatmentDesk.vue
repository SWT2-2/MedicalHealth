<script setup lang="ts">
import { Check, EditPen, VideoPlay } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { useRouter } from 'vue-router'
import PanelHeader from '../components/PanelHeader.vue'
import { useAuthStore } from '../stores/auth'
import { useClinicStore } from '../stores/clinic'
import { useMedicalExecutionStore } from '../stores/medicalExecution'

const router = useRouter()
const auth = useAuthStore()
const clinic = useClinicStore()
const execution = useMedicalExecutionStore()

const correctionAllowedStatuses = ['COMPLETED']
const manualReviewAllowedStatuses = ['IN_PROGRESS', 'COMPLETED']

function openRefundDesk() {
  if (auth.hasPermission('billing:cashier')) {
    router.push('/cashier')
    return
  }
  ElMessage.warning('退费取消由收费岗处理，请切换到收费员身份')
}
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-5">
      <PanelHeader eyebrow="Treatment Task" title="门诊处置待办">
        <div class="button-row">
          <el-button :loading="execution.loading" :disabled="execution.loading" @click="execution.loadTreatmentTasks">刷新</el-button>
          <el-button
            :loading="execution.actionLoading['treatment-accept']"
            :disabled="execution.actionLoading['treatment-accept'] || !clinic.treatmentTask.id"
            @click="execution.runTreatmentStep('accept', clinic.treatmentTask.id)"
          >
            接收
          </el-button>
          <el-button
            :icon="VideoPlay"
            type="primary"
            :loading="clinic.actionLoading.startTreatment || execution.actionLoading['treatment-start']"
            :disabled="(clinic.actionLoading.startTreatment || execution.actionLoading['treatment-start']) || !clinic.treatmentTask.id"
            @click="execution.runTreatmentStep('start', clinic.treatmentTask.id)"
          >
            开始执行
          </el-button>
        </div>
      </PanelHeader>
      <div v-if="clinic.treatmentTask.id" class="task-card active">
        <span>{{ clinic.treatmentTask.id }}</span>
        <strong>{{ clinic.orders.find((item) => item.type === 'TREATMENT')?.name || '门诊处置任务' }}</strong>
        <p>{{ clinic.treatmentTask.status || '-' }}</p>
      </div>
      <div v-else class="empty-panel compact">
        <strong>暂无处置任务</strong>
        <span>医嘱确认并完成缴费后，处置任务会进入待办列表。</span>
      </div>
      <div class="status-stack">
        <div><span>支付状态</span><strong>{{ clinic.orders.find((item) => item.type === 'TREATMENT')?.payment || '-' }}</strong></div>
        <div><span>执行记录</span><strong>{{ clinic.treatmentTask.record ? '已填写' : '待填写' }}</strong></div>
        <div><span>人工闭合</span><strong>{{ clinic.treatmentTask.manualReview || '-' }}</strong></div>
      </div>
    </section>

    <section class="work-card span-7">
      <PanelHeader eyebrow="Execution Record" title="处置执行记录">
        <div class="button-row">
          <el-button
            :icon="EditPen"
            :loading="execution.actionLoading.executionRecord"
            :disabled="execution.actionLoading.executionRecord || !clinic.treatmentTask.id"
            @click="execution.addExecutionRecord(clinic.treatmentTask.id, clinic.treatmentTask.record)"
          >
            保存记录
          </el-button>
          <el-button
            :icon="Check"
            type="success"
            :loading="clinic.actionLoading.treatment || execution.actionLoading.completeTreatment"
            :disabled="(clinic.actionLoading.treatment || execution.actionLoading.completeTreatment) || !clinic.treatmentTask.id || !clinic.treatmentTask.record.trim()"
            @click="execution.completeTreatment(clinic.treatmentTask.id, clinic.treatmentTask.record)"
          >
            完成处置
          </el-button>
        </div>
      </PanelHeader>
      <el-input v-model="clinic.treatmentTask.record" :rows="7" type="textarea" />
      <div class="button-row mt">
        <el-button
          :icon="EditPen"
          :loading="execution.actionLoading.correctExecutionRecord"
          :disabled="execution.actionLoading.correctExecutionRecord || !clinic.treatmentTask.id || !clinic.treatmentTask.record.trim() || !correctionAllowedStatuses.includes(clinic.treatmentTask.status)"
          @click="execution.correctExecutionRecord(clinic.treatmentTask.id, clinic.treatmentTask.record)"
        >
          记录更正
        </el-button>
        <el-button @click="openRefundDesk">退款取消</el-button>
        <el-button
          :loading="execution.actionLoading.manualReview"
          :disabled="execution.actionLoading.manualReview || !clinic.treatmentTask.id || !manualReviewAllowedStatuses.includes(clinic.treatmentTask.status)"
          @click="execution.resolveManualReview(clinic.treatmentTask.id)"
        >
          人工复核
        </el-button>
      </div>
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="Audit Trail" title="处置状态流转" />
      <el-steps :active="clinic.treatmentTask.status === 'COMPLETED' ? 4 : 3" finish-status="success" align-center>
        <el-step title="医嘱确认" description="outpatient-service" />
        <el-step title="费用结清" description="billing-service" />
        <el-step title="创建任务" description="treatment-service" />
        <el-step title="执行完成" description="TreatmentCompletedEvent" />
      </el-steps>
    </section>
  </div>
</template>
