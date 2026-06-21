<script setup lang="ts">
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import {
  Bell,
  Calendar,
  CreditCard,
  Document,
  FirstAidKit,
  MagicStick,
  Refresh,
  Tickets,
  User,
} from '@element-plus/icons-vue'
import NotificationCenter from '@/components/NotificationCenter.vue'
import AiStreamPanel from '@/components/AiStreamPanel.vue'
import type { ChargeBill } from '@/api/types'
import { useAuthStore } from '@/stores/auth'
import { useClinicalStore } from '@/stores/clinical'
import { chargeBillStatusLabel, isChargeBillPaid, isChargeBillPayable } from './chargeBillStatus'

const auth = useAuthStore()
const clinical = useClinicalStore()
const router = useRouter()

const flowSteps = computed(() => [
  { label: '注册登录', value: clinical.patientId ? '完成' : '待处理', icon: User },
  { label: 'AI 预问诊', value: clinical.preConsultationSessionId ? `sessionId ${clinical.preConsultationSessionId}` : '待处理', icon: MagicStick },
  { label: '挂号缴费', value: clinical.registrationBillId ? `billId ${clinical.registrationBillId}` : '待处理', icon: CreditCard },
  { label: '候诊队列', value: clinical.queueTicketId ? `queueTicketId ${clinical.queueTicketId}` : '待处理', icon: Tickets },
  { label: '处方病历', value: clinical.medicalRecordId ? `recordId ${clinical.medicalRecordId}` : '待医生完成', icon: Document },
])

const selectedManualDoctor = computed(() => clinical.manualDoctors.find((doctor) => {
  const doctorProfileId = doctor.doctorProfileId ?? doctor.doctorId
  return String(doctorProfileId) === String(clinical.manualDoctorProfileId)
}))
const selectedDoctor = computed(() => clinical.selectedRecommendedDoctor ?? clinical.triage?.recommendedDoctors?.[0] ?? selectedManualDoctor.value)
const latestRegistration = computed(() => clinical.registration ?? clinical.registrations[0])

async function payChargeBill(row: ChargeBill) {
  await clinical.payPatientChargeBill(row.id)
}

async function logout() {
  await auth.logout()
  await router.push('/login')
}
</script>

<template>
  <main class="role-page patient-page">
    <header class="role-topbar">
      <div class="role-title">
        <span class="role-icon"><el-icon><FirstAidKit /></el-icon></span>
        <div>
          <h1>患者端</h1>
          <p>注册登录、AI 预问诊、分诊、挂号、缴费、候诊、处方与病历查看</p>
        </div>
      </div>
      <div class="topbar-actions">
        <NotificationCenter />
        <el-button :icon="Refresh" @click="clinical.refreshPatientFollowUp()">刷新随访</el-button>
        <el-button @click="router.push('/doctor')">医生端</el-button>
        <el-button @click="router.push('/workspace')">工作台</el-button>
        <el-button @click="logout">退出</el-button>
      </div>
    </header>

    <section class="journey-strip" aria-label="患者业务流程">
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
              <span class="section-kicker">Patient Intake</span>
              <h2>建档、登录与 AI 预问诊</h2>
            </div>
            <el-button
              data-testid="patient-intake"
              type="primary"
              :loading="clinical.loading"
              @click="clinical.runPatientIntake()"
            >
              执行预问诊
            </el-button>
          </div>

          <el-form label-position="top" class="inline-form">
            <el-row :gutter="12">
              <el-col :span="12">
                <el-form-item label="姓名">
                  <el-input v-model="clinical.patientForm.realName" data-testid="patient-real-name" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="手机号">
                  <el-input v-model="clinical.patientForm.phone" data-testid="patient-phone" />
                </el-form-item>
              </el-col>
            </el-row>
            <el-form-item label="主诉">
              <el-input v-model="clinical.complaintForm.chiefComplaint" data-testid="patient-chief-complaint" />
            </el-form-item>
            <el-form-item label="症状描述">
              <el-input
                v-model="clinical.complaintForm.symptomDescription"
                data-testid="patient-symptom-description"
                type="textarea"
                :rows="3"
              />
            </el-form-item>
            <el-row :gutter="12">
              <el-col :span="12">
                <el-form-item label="既往史">
                  <el-input v-model="clinical.complaintForm.medicalHistory" data-testid="patient-medical-history" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="就诊诉求">
                  <el-input v-model="clinical.complaintForm.visitPurpose" data-testid="patient-visit-purpose" />
                </el-form-item>
              </el-col>
            </el-row>
            <el-form-item label="补充对话">
              <el-input v-model="clinical.followUpMessage" data-testid="patient-follow-up-message" />
            </el-form-item>
          </el-form>

          <el-alert
            v-if="clinical.intakeError"
            class="mb-12"
            type="warning"
            :closable="false"
            title="AI 分诊暂不可用，可继续手动选择科室或医生"
            :description="clinical.intakeError"
          />

          <el-descriptions :column="2" border>
            <el-descriptions-item label="patientId"><span data-testid="patient-id">{{ clinical.patientId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="姓名">{{ clinical.patientName }}</el-descriptions-item>
            <el-descriptions-item label="sessionId"><span data-testid="session-id">{{ clinical.preConsultationSessionId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="aiRecordId"><span data-testid="triage-ai-record">{{ clinical.triage?.aiRecordId || '-' }}</span></el-descriptions-item>
            <el-descriptions-item label="推荐科室">{{ clinical.triage?.departmentName || '-' }}</el-descriptions-item>
            <el-descriptions-item label="推荐医生">{{ selectedDoctor?.doctorName || '-' }}</el-descriptions-item>
          </el-descriptions>

          <div class="clinical-note">
            <strong>{{ clinical.triage?.summary || '等待 AI 预问诊输出' }}</strong>
            <span>{{ clinical.triage?.reason || '提交症状后展示分诊建议、RAG 命中摘要和医生推荐。' }}</span>
          </div>

          <el-table
            :data="clinical.triage?.recommendedDoctors || []"
            empty-text="等待 AI 推荐可挂号医生"
            class="mt-8"
          >
            <el-table-column prop="doctorName" label="推荐医生" min-width="120" />
            <el-table-column prop="title" label="职称" width="100" />
            <el-table-column prop="specialty" label="专长" min-width="140" show-overflow-tooltip />
            <el-table-column prop="registrationFee" label="挂号费" width="90" />
            <el-table-column label="操作" width="188">
              <template #default="{ row }">
                <el-button
                  size="small"
                  :type="String(selectedDoctor?.doctorProfileId) === String(row.doctorProfileId) ? 'primary' : 'default'"
                  :disabled="row.canRegister === false"
                  @click="clinical.selectRecommendedDoctor(row)"
                >
                  {{ String(selectedDoctor?.doctorProfileId) === String(row.doctorProfileId) ? '已选择' : '选择挂号' }}
                </el-button>
                <el-button size="small" text type="primary" @click="clinical.viewDoctorDetail(row)">详情</el-button>
              </template>
            </el-table-column>
          </el-table>

          <div class="panel-subhead">
            <strong>手动选择科室或医生</strong>
            <el-button size="small" :loading="clinical.loading" @click="clinical.loadManualDoctors()">
              查询医生
            </el-button>
          </div>
          <el-row :gutter="12">
            <el-col :span="12">
              <el-input v-model="clinical.manualDepartmentId" placeholder="departmentId" data-testid="patient-manual-department" />
            </el-col>
            <el-col :span="12">
              <el-button class="wide-action" @click="clinical.loadManualSchedules()">查询排班</el-button>
            </el-col>
          </el-row>
          <el-table
            :data="clinical.manualDoctors"
            empty-text="AI 失败或需要人工选择时查询医生"
            class="mt-8"
          >
            <el-table-column prop="doctorName" label="医生" min-width="110" />
            <el-table-column prop="departmentName" label="科室" min-width="110" />
            <el-table-column prop="title" label="职称" width="96" />
            <el-table-column prop="specialty" label="专长" min-width="130" show-overflow-tooltip />
            <el-table-column prop="registrationFee" label="挂号费" width="88" />
            <el-table-column label="操作" width="168">
              <template #default="{ row }">
                <el-button
                  size="small"
                  :type="String(clinical.manualDoctorProfileId) === String(row.doctorProfileId || row.doctorId) ? 'primary' : 'default'"
                  :disabled="row.canRegister === false"
                  @click="clinical.selectManualDoctor(row)"
                >
                  {{ String(clinical.manualDoctorProfileId) === String(row.doctorProfileId || row.doctorId) ? '已选择' : '选择' }}
                </el-button>
                <el-button size="small" text type="primary" @click="clinical.viewDoctorDetail(row)">详情</el-button>
              </template>
            </el-table-column>
          </el-table>
        </section>

        <AiStreamPanel
          scenario="PRE_CONSULTATION_CHAT"
          title="预问诊流式对话"
          business-type="PRE_CONSULTATION"
          :business-id="clinical.preConsultationSessionId || 'draft'"
          :placeholder="`${clinical.complaintForm.chiefComplaint}\n${clinical.complaintForm.symptomDescription}`"
        />

        <section class="workflow-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Registration</span>
              <h2>挂号、支付与候诊</h2>
            </div>
            <el-button
              data-testid="patient-register-pay"
              type="success"
              :disabled="!clinical.preConsultationSessionId && !clinical.manualDoctorProfileId"
              :loading="clinical.loading"
              @click="clinical.runRegistrationPayment()"
            >
              {{ selectedManualDoctor ? '按手动医生挂号' : '按推荐医生挂号' }}
            </el-button>
          </div>

          <el-tabs>
            <el-tab-pane label="本次挂号">
              <el-table :data="latestRegistration ? [latestRegistration] : []" empty-text="等待挂号数据">
                <el-table-column prop="id" label="registrationId" width="136" />
                <el-table-column prop="chargeBillId" label="chargeBillId" width="132" />
                <el-table-column prop="queueTicketId" label="queueTicketId" width="132" />
                <el-table-column prop="departmentName" label="科室" min-width="120" />
                <el-table-column prop="doctorName" label="医生" width="110" />
                <el-table-column prop="paymentStatus" label="支付状态" width="110" />
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="我的挂号记录">
              <el-table :data="clinical.registrations" empty-text="暂无挂号记录">
                <el-table-column prop="id" label="registrationId" width="136" />
                <el-table-column prop="appointmentDate" label="日期" width="118" />
                <el-table-column prop="departmentName" label="科室" min-width="120" />
                <el-table-column prop="doctorName" label="医生" width="110" />
                <el-table-column prop="status" label="候诊状态" width="110" />
                <el-table-column prop="paymentStatus" label="支付" width="90" />
                <el-table-column label="操作" width="96">
                  <template #default="{ row }">
                    <el-button
                      text
                      type="danger"
                      :disabled="row.status === 'CANCELLED'"
                      @click="() => { clinical.registration = row; clinical.cancelCurrentRegistration() }"
                    >
                      取消
                    </el-button>
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>
          </el-tabs>
        </section>
      </div>

      <aside class="role-column">
        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Queue</span>
              <h2>候诊状态</h2>
            </div>
            <el-tag type="warning" effect="light" data-testid="patient-queue-status">
              {{ clinical.queueTicket?.status || latestRegistration?.status || '未入队' }}
            </el-tag>
          </div>
          <dl class="id-list">
            <div><dt>registrationId</dt><dd data-testid="patient-registration-id">{{ clinical.registrationId || '-' }}</dd></div>
            <div><dt>chargeBillId</dt><dd>{{ clinical.registrationBillId || '-' }}</dd></div>
            <div><dt>queueTicketId</dt><dd data-testid="patient-queue-ticket-id">{{ clinical.queueTicketId || '-' }}</dd></div>
            <div><dt>visitCaseId</dt><dd>{{ clinical.visitCaseId || '待接诊' }}</dd></div>
          </dl>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Follow Up</span>
              <h2>费用、处方、取药与电子病历</h2>
            </div>
            <el-button :icon="Bell" @click="clinical.refreshPatientFollowUp()">同步</el-button>
          </div>
          <div class="status-list">
            <div><span>处方数</span><strong data-testid="patient-prescription-id">{{ clinical.patientPrescriptions.length || (clinical.prescriptionId ? 1 : 0) }}</strong></div>
            <div><span>费用单</span><strong>{{ clinical.patientChargeBills.length }}</strong></div>
            <div><span>处置数</span><strong>{{ clinical.patientTreatmentRecords.length }}</strong></div>
            <div><span>发药数</span><strong>{{ clinical.patientDispenseRecords.length }}</strong></div>
            <div><span>病历数</span><strong data-testid="patient-medical-record-id">{{ clinical.patientMedicalRecords.length || (clinical.medicalRecordId ? 1 : 0) }}</strong></div>
          </div>
          <el-tabs class="mt-8">
            <el-tab-pane label="费用">
              <el-table :data="clinical.patientChargeBills" empty-text="暂无费用记录">
                <el-table-column prop="id" label="chargeBillId" width="120" />
                <el-table-column prop="businessType" label="业务" width="120" />
                <el-table-column prop="totalAmount" label="应收" width="90" />
                <el-table-column prop="paidAmount" label="实收" width="90" />
                <el-table-column label="状态" width="100">
                  <template #default="{ row }">
                    <el-tag :type="isChargeBillPaid(row) ? 'success' : isChargeBillPayable(row) ? 'warning' : 'info'" effect="light">
                      {{ chargeBillStatusLabel(row) }}
                    </el-tag>
                  </template>
                </el-table-column>
                <el-table-column prop="paidAt" label="支付时间" min-width="150" show-overflow-tooltip />
                <el-table-column label="操作" width="112">
                  <template #default="{ row }">
                    <el-button
                      v-if="isChargeBillPayable(row)"
                      text
                      type="primary"
                      :loading="clinical.loading"
                      @click="payChargeBill(row)"
                    >
                      模拟支付
                    </el-button>
                    <span v-else>-</span>
                  </template>
                </el-table-column>
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="处方">
              <el-table :data="clinical.patientPrescriptions" empty-text="暂无处方">
                <el-table-column prop="id" label="prescriptionId" width="120" />
                <el-table-column prop="diagnosisSummary" label="诊断" min-width="130" />
                <el-table-column prop="status" label="状态" width="100" />
                <el-table-column prop="chargeBillId" label="收费单" width="110" />
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="处置">
              <el-table :data="clinical.patientTreatmentRecords" empty-text="暂无处置记录">
                <el-table-column prop="id" label="taskId" width="110" />
                <el-table-column prop="itemName" label="项目" min-width="130" />
                <el-table-column prop="status" label="状态" width="110" />
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="取药">
              <el-table :data="clinical.patientDispenseRecords" empty-text="暂无取药记录">
                <el-table-column prop="id" label="dispenseId" width="118" />
                <el-table-column prop="prescriptionId" label="处方" width="110" />
                <el-table-column prop="status" label="发药" width="100" />
                <el-table-column prop="returnStatus" label="退药" width="100" />
              </el-table>
            </el-tab-pane>
            <el-tab-pane label="病历">
              <el-table :data="clinical.patientMedicalRecords" empty-text="暂无电子病历">
                <el-table-column prop="recordId" label="recordId" width="118" />
                <el-table-column prop="diagnosis" label="诊断" min-width="130" />
                <el-table-column prop="archiveStatus" label="归档" width="100" />
                <el-table-column label="操作" width="96">
                  <template #default="{ row }">
                    <el-button text type="primary" @click="clinical.viewPatientMedicalRecord(row)">查看</el-button>
                  </template>
                </el-table-column>
              </el-table>
              <el-descriptions
                v-if="clinical.selectedPatientMedicalRecord"
                class="mt-8"
                :column="1"
                border
                size="small"
              >
                <el-descriptions-item label="主诉">
                  {{ clinical.selectedPatientMedicalRecord.chiefComplaint || '-' }}
                </el-descriptions-item>
                <el-descriptions-item label="现病史">
                  {{ clinical.selectedPatientMedicalRecord.presentIllness || '-' }}
                </el-descriptions-item>
                <el-descriptions-item label="既往史">
                  {{ clinical.selectedPatientMedicalRecord.pastHistory || '-' }}
                </el-descriptions-item>
                <el-descriptions-item label="体格检查">
                  {{ clinical.selectedPatientMedicalRecord.physicalExam || '-' }}
                </el-descriptions-item>
                <el-descriptions-item label="辅助检查">
                  {{ clinical.selectedPatientMedicalRecord.auxiliaryExamSummary || '-' }}
                </el-descriptions-item>
                <el-descriptions-item label="处置摘要">
                  {{ clinical.selectedPatientMedicalRecord.treatmentSummary || '-' }}
                </el-descriptions-item>
                <el-descriptions-item label="诊断">
                  {{ clinical.selectedPatientMedicalRecord.diagnosis || '-' }}
                </el-descriptions-item>
                <el-descriptions-item label="治疗意见">
                  {{ clinical.selectedPatientMedicalRecord.treatmentAdvice || '-' }}
                </el-descriptions-item>
              </el-descriptions>
            </el-tab-pane>
          </el-tabs>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Quality Feedback</span>
              <h2>诊疗质量反馈</h2>
            </div>
            <el-button
              data-testid="patient-quality-feedback-submit"
              type="primary"
              :loading="clinical.loading"
              @click="clinical.submitQualityFeedback()"
            >
              提交反馈
            </el-button>
          </div>
          <el-form label-position="top" class="review-form">
            <el-form-item label="总体满意度">
              <el-rate
                v-model="clinical.qualityFeedbackForm.rating"
                data-testid="patient-quality-rating"
                show-score
              />
            </el-form-item>
            <el-row :gutter="12">
              <el-col :span="12">
                <el-form-item label="服务沟通">
                  <el-rate v-model="clinical.qualityFeedbackForm.serviceRating" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="诊疗说明">
                  <el-rate v-model="clinical.qualityFeedbackForm.diagnosisRating" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="用药指导">
                  <el-rate v-model="clinical.qualityFeedbackForm.medicationRating" />
                </el-form-item>
              </el-col>
              <el-col :span="12">
                <el-form-item label="候诊体验">
                  <el-rate v-model="clinical.qualityFeedbackForm.waitingRating" />
                </el-form-item>
              </el-col>
            </el-row>
            <el-form-item label="反馈类型">
              <el-segmented
                v-model="clinical.qualityFeedbackForm.category"
                :options="[
                  { label: '表扬', value: 'PRAISE' },
                  { label: '建议', value: 'SUGGESTION' },
                  { label: '投诉', value: 'COMPLAINT' },
                ]"
              />
            </el-form-item>
            <el-form-item label="反馈内容">
              <el-input
                v-model="clinical.qualityFeedbackForm.content"
                data-testid="patient-quality-feedback-content"
                type="textarea"
                :rows="4"
              />
            </el-form-item>
            <el-checkbox v-model="clinical.qualityFeedbackForm.contactAllowed">
              允许工作人员就本次反馈回访
            </el-checkbox>
          </el-form>
          <el-alert
            v-if="clinical.latestQualityFeedback"
            class="mt-8"
            type="success"
            :closable="false"
            title="反馈已提交"
            :description="`${clinical.latestQualityFeedback.feedbackNo} / ${clinical.latestQualityFeedback.status}`"
          />
          <el-table :data="clinical.qualityFeedbacks" empty-text="暂无诊疗质量反馈" class="mt-8">
            <el-table-column prop="feedbackNo" label="反馈编号" width="132" />
            <el-table-column prop="rating" label="评分" width="72" />
            <el-table-column prop="category" label="类型" width="104" />
            <el-table-column prop="status" label="状态" width="104" />
            <el-table-column prop="content" label="内容" min-width="180" show-overflow-tooltip />
          </el-table>
        </section>

        <section class="workflow-panel compact-panel">
          <div class="panel-head">
            <div>
              <span class="section-kicker">Schedule</span>
              <h2>医生详情与可用排班</h2>
            </div>
            <el-icon><Calendar /></el-icon>
          </div>
          <el-descriptions
            v-if="clinical.selectedDoctorDetail"
            class="mb-12"
            :column="1"
            border
            size="small"
          >
            <el-descriptions-item label="医生">
              {{ clinical.selectedDoctorDetail.doctorName || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="科室">
              {{ clinical.selectedDoctorDetail.departmentName || clinical.selectedDoctorDetail.departmentId || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="职称">
              {{ clinical.selectedDoctorDetail.title || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="专长">
              {{ clinical.selectedDoctorDetail.specialty || '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="挂号费">
              {{ clinical.selectedDoctorDetail.registrationFee ?? '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="接诊量">
              {{ clinical.selectedDoctorDetail.consultationCapacity ?? '-' }}
            </el-descriptions-item>
            <el-descriptions-item label="可挂号">
              {{ clinical.selectedDoctorDetail.canRegister === false ? '否' : '是' }}
            </el-descriptions-item>
            <el-descriptions-item label="状态">
              {{ clinical.selectedDoctorDetail.status || '-' }}
            </el-descriptions-item>
          </el-descriptions>
          <div class="status-list">
            <div v-for="schedule in clinical.schedules" :key="String(schedule.scheduleId)">
              <span>{{ schedule.scheduleDate || schedule.appointmentDate || '-' }} / {{ schedule.departmentName }} / {{ schedule.timeSlot }}</span>
              <strong>余号 {{ schedule.remainingQuota ?? '-' }} / 费用 {{ schedule.registrationFee ?? '-' }}</strong>
            </div>
            <div v-if="!clinical.schedules.length">
              <span>等待选择医生或查看详情</span>
              <strong>-</strong>
            </div>
          </div>
        </section>
      </aside>
    </section>
  </main>
</template>
