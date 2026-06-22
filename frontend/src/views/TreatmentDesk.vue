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
        <el-button :icon="VideoPlay" type="primary" @click="clinic.treatmentTask.status = 'IN_PROGRESS'">开始执行</el-button>
      </PanelHeader>
      <div class="task-card active">
        <span>{{ clinic.treatmentTask.id }}</span>
        <strong>雾化吸入</strong>
        <p>{{ clinic.treatmentTask.status }}</p>
      </div>
      <div class="status-stack">
        <div><span>支付状态</span><strong>PAID</strong></div>
        <div><span>执行人员</span><strong>护士站 A03</strong></div>
        <div><span>人工闭合</span><strong>{{ clinic.treatmentTask.manualReview }}</strong></div>
      </div>
    </section>

    <section class="work-card span-7">
      <PanelHeader eyebrow="Execution Record" title="处置执行记录">
        <el-button :icon="Check" type="success" @click="clinic.completeTreatment">完成处置</el-button>
      </PanelHeader>
      <el-input v-model="clinic.treatmentTask.record" :rows="7" type="textarea" />
      <div class="button-row mt">
        <el-button :icon="EditPen">记录更正</el-button>
        <el-button>退款取消提示</el-button>
        <el-button>人工复核闭合</el-button>
      </div>
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="Audit Trail" title="处置状态流转" />
      <el-steps :active="clinic.treatmentTask.status === 'COMPLETED' ? 4 : 3" finish-status="success" align-center>
        <el-step title="医嘱确认" description="outpatient-service" />
        <el-step title="模拟支付" description="billing-service" />
        <el-step title="创建任务" description="treatment-service" />
        <el-step title="执行完成" description="TreatmentCompletedEvent" />
      </el-steps>
    </section>
  </div>
</template>
