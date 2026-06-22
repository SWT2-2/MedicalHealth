<script setup lang="ts">
import { computed } from 'vue'
import { ChatDotRound, CreditCard, DocumentChecked, Tickets, VideoPlay } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'
import { useRegistrationQueueStore } from '../stores/registrationQueue'

const clinic = useClinicStore()
const registrationQueue = useRegistrationQueueStore()
const patientName = computed(() => clinic.patient.name || '就诊人')
const firstQueueNo = computed(() => clinic.queue[0]?.no || '-')
const examinationPayment = computed(() => clinic.orders.find((item) => item.type !== 'TREATMENT')?.payment || '-')
const hasTriage = computed(() => Boolean(clinic.triage.recordId || clinic.triage.department))

async function loadRecommendedSchedules() {
  await registrationQueue.loadSchedules({
    departmentId: clinic.triage.department ? undefined : undefined,
  })
}

async function createRegistration() {
  const row = await registrationQueue.createRegistration(clinic.patient.id)
  if (row) {
    clinic.registration.id = row.id
    clinic.registration.chargeBillId = row.chargeBillId || clinic.registration.chargeBillId
    clinic.registration.payment = row.paymentStatus || 'UNPAID'
    clinic.registration.department = row.departmentName || clinic.triage.department
    clinic.registration.doctor = row.doctorName || clinic.triage.recommendedDoctor
    clinic.registration.time = `${row.appointmentDate || ''} ${row.timeSlot || ''}`.trim()
  }
}
</script>

<template>
  <div class="patient-layout">
    <section class="phone-shell">
      <div class="phone-status">
        <span>09:30</span>
        <strong>智慧门诊</strong>
        <i />
      </div>
      <div class="phone-content">
        <p class="eyebrow">患者门户</p>
        <h2>{{ patientName }}，请补充本次就诊诉求</h2>
        <el-input v-model="clinic.chiefComplaint" :rows="5" type="textarea" resize="none" />
        <el-button
          type="primary"
          :icon="ChatDotRound"
          :loading="clinic.actionLoading.triage"
          :disabled="clinic.actionLoading.triage || !clinic.chiefComplaint.trim()"
          @click="clinic.runTriage"
        >
          提交智能分诊
        </el-button>

        <section v-if="hasTriage" class="mobile-result">
          <span>推荐科室</span>
          <strong>{{ clinic.triage.department }}</strong>
          <p>{{ clinic.triage.reason }}</p>
          <el-tag type="warning">紧急程度 {{ clinic.triage.urgency }}</el-tag>
        </section>
        <section v-else class="empty-inline">
          <strong>暂无分诊结果</strong>
          <span>提交主诉后将展示推荐科室和就诊建议。</span>
        </section>

        <section class="mobile-card">
          <span>已挂号</span>
          <strong>{{ clinic.registration.doctor || '暂无挂号记录' }}</strong>
          <p>{{ clinic.registration.time || '-' }} / {{ firstQueueNo }}</p>
        </section>
        <section class="mobile-card">
          <span>下一步</span>
          <strong>{{ clinic.registration.chargeBillId ? '完成缴费进入候诊' : '选择推荐排班' }}</strong>
          <p>{{ clinic.registration.chargeBillId || registrationQueue.selectedSchedule?.scheduleId || '-' }}</p>
        </section>
      </div>
    </section>

    <section class="page-grid patient-main">
      <section class="work-card span-7">
        <PanelHeader eyebrow="预问诊挂号" title="预问诊与挂号连续体验">
          <el-button
            :icon="VideoPlay"
            type="primary"
            :loading="clinic.actionLoading.triage"
            :disabled="clinic.actionLoading.triage || !clinic.chiefComplaint.trim()"
            @click="clinic.runTriage"
          >
            提交问诊结果
          </el-button>
        </PanelHeader>
        <div class="chat-timeline">
          <div v-if="clinic.chiefComplaint" class="chat-row patient">
            <span>患者</span>
            <p>{{ clinic.chiefComplaint }}</p>
          </div>
          <div v-else class="empty-panel compact">
            <strong>暂无主诉</strong>
            <span>患者提交后将形成预问诊记录。</span>
          </div>
          <div v-if="hasTriage" class="chat-row ai">
            <span>AI</span>
            <p>{{ clinic.triage.reason }}</p>
            <div class="tag-row">
              <el-tag v-for="hit in clinic.triage.ragHits" :key="hit" effect="plain">{{ hit }}</el-tag>
            </div>
          </div>
          <div v-else class="empty-panel compact">
            <strong>暂无分诊建议</strong>
            <span>分诊完成后会展示知识命中与推荐科室。</span>
          </div>
        </div>
      </section>

      <section class="work-card span-5">
        <PanelHeader eyebrow="线上挂号" title="推荐排班与挂号">
          <div class="button-row">
            <el-button
              :icon="Tickets"
              :loading="registrationQueue.loading"
              :disabled="registrationQueue.loading"
              @click="loadRecommendedSchedules"
            >
              查询排班
            </el-button>
            <el-button
              type="primary"
              :loading="registrationQueue.actionLoading.create"
              :disabled="registrationQueue.actionLoading.create || !registrationQueue.selectedSchedule"
              @click="createRegistration"
            >
              确认挂号
            </el-button>
          </div>
        </PanelHeader>
        <el-select v-model="registrationQueue.selectedScheduleId" class="full-select" placeholder="选择可挂号排班">
          <el-option
            v-for="item in registrationQueue.schedules"
            :key="item.scheduleId"
            :label="`${item.departmentName} / ${item.doctorName} / ${item.scheduleDate} ${item.timeSlot} / 余${item.remainingQuota}`"
            :value="item.scheduleId"
          />
        </el-select>
        <div v-if="registrationQueue.selectedSchedule" class="registration-confirm mt">
          <div><span>科室</span><strong>{{ registrationQueue.selectedSchedule.departmentName }}</strong></div>
          <div><span>医生</span><strong>{{ registrationQueue.selectedSchedule.doctorName }}</strong></div>
          <div><span>号源</span><strong>{{ registrationQueue.selectedSchedule.remainingQuota }}</strong></div>
          <div><span>挂号费</span><strong>{{ registrationQueue.selectedSchedule.registrationFee }} 元</strong></div>
        </div>
        <div v-else class="empty-panel compact mt">
          <strong>暂无排班</strong>
          <span>先提交分诊，再查询推荐科室可用排班。</span>
        </div>
      </section>

      <section class="work-card span-5">
        <PanelHeader eyebrow="费用状态" title="费用与状态">
          <el-button
            :icon="CreditCard"
            :loading="clinic.actionLoading.charge"
            :disabled="clinic.actionLoading.charge || !clinic.registration.chargeBillId"
            @click="clinic.confirmCharge"
          >
            模拟支付
          </el-button>
        </PanelHeader>
        <div class="status-stack">
          <div><span>挂号费</span><strong>{{ clinic.registration.payment }}</strong></div>
          <div><span>检查检验</span><strong>{{ examinationPayment }}</strong></div>
          <div><span>处方费用</span><strong>{{ clinic.bill.paid }} 元</strong></div>
          <div><span>发票</span><strong>{{ clinic.bill.invoiceNo || '-' }}</strong></div>
        </div>
      </section>

      <section class="work-card span-6">
        <PanelHeader eyebrow="处方取药" title="处方与取药" />
        <div class="medicine-list">
          <article v-for="item in clinic.prescription.items" :key="item.name">
            <strong>{{ item.name }}</strong>
            <span>{{ item.dose }} / {{ item.frequency }} / {{ item.days }}天</span>
          </article>
        </div>
        <div v-if="!clinic.prescription.items.length" class="empty-panel compact">
          <strong>暂无处方明细</strong>
          <span>医生确认处方并完成缴费后会显示取药信息。</span>
        </div>
        <el-alert :title="`药房状态：${clinic.pharmacy.status || '-'}，${clinic.pharmacy.prepareLine || '-'}`" type="success" :closable="false" />
      </section>

      <section class="work-card span-6">
        <PanelHeader eyebrow="电子病历" title="电子病历">
          <el-button
            :icon="DocumentChecked"
            :loading="clinic.actionLoading.archive"
            :disabled="clinic.actionLoading.archive || !clinic.visitCaseId"
            @click="clinic.archiveCase"
          >
            申请归档
          </el-button>
        </PanelHeader>
        <el-descriptions :column="1" border>
          <el-descriptions-item label="病历号">{{ clinic.archive.recordId }}</el-descriptions-item>
          <el-descriptions-item label="诊断">{{ clinic.diagnosis }}</el-descriptions-item>
          <el-descriptions-item label="归档状态">{{ clinic.archive.status }}</el-descriptions-item>
        </el-descriptions>
      </section>
    </section>
  </div>
</template>
