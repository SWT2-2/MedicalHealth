<script setup lang="ts">
import { Check, EditPen, VideoPlay } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'

const clinic = useClinicStore()
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-5">
      <PanelHeader eyebrow="Treatment Task" title="门诊处置待办">
        <el-button
          :icon="VideoPlay"
          type="primary"
          :loading="clinic.actionLoading.startTreatment"
          :disabled="clinic.actionLoading.startTreatment || !clinic.treatmentTask.id"
          @click="clinic.startTreatment"
        >
          开始执行
        </el-button>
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
        <el-button
          :icon="Check"
          type="success"
          :loading="clinic.actionLoading.treatment"
          :disabled="clinic.actionLoading.treatment || !clinic.treatmentTask.id || !clinic.treatmentTask.record.trim()"
          @click="clinic.completeTreatment"
        >
          完成处置
        </el-button>
      </PanelHeader>
      <el-input v-model="clinic.treatmentTask.record" :rows="7" type="textarea" />
      <div class="button-row mt">
        <el-button :icon="EditPen" disabled>记录更正</el-button>
        <el-button disabled>退款取消</el-button>
        <el-button disabled>人工复核</el-button>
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
