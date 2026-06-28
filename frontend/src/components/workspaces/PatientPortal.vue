<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import {
  Bell,
  Calendar,
  ChatDotRound,
  CircleCheck,
  Document,
  FirstAidKit,
  Refresh,
  Tickets,
  Wallet
} from "@element-plus/icons-vue";
import { useAuthStore } from "../../stores/auth";
import { useNotificationStore } from "../../stores/notification";
import { useWorkflowStore } from "../../stores/workflow";
import type { ChargeBill, ScheduleItem } from "../../types";

const auth = useAuthStore();
const notifications = useNotificationStore();
const workflow = useWorkflowStore();
const activeTab = ref("triage");
const streamText = computed(() => workflow.patientStreamText);
const refreshing = ref(false);

const profileForm = reactive({
  realName: workflow.patient.realName,
  phone: workflow.patient.phone,
  gender: workflow.patient.gender,
  birthDate: workflow.patient.birthDate,
  idDocumentType: workflow.patient.idDocumentType,
  idDocumentNo: workflow.patient.idDocumentNo,
  address: workflow.patient.address
});

const triageForm = reactive({
  chiefComplaint: "咳嗽、咽痛两天，低热",
  symptomDescription: "受凉后出现咽痛、鼻塞、干咳，体温 37.8℃，无胸闷气促。",
  medicalHistory: "既往体健，无药物过敏史。",
  visitPurpose: "希望完成 AI 预问诊并预约合适医生。"
});

const unpaidBills = computed(() => workflow.bills.filter((bill) => bill.status === "UNPAID"));
const paidBills = computed(() => workflow.bills.filter((bill) => bill.status === "PAID"));
const recommendedDoctors = computed(() => workflow.triage?.recommendedDoctors || []);
const hasTriage = computed(() => Boolean(workflow.triage?.sessionId || workflow.triage?.departmentName || workflow.triage?.department || workflow.triage?.reason || workflow.triage?.summary));
const recommendedDoctorsText = computed(() => recommendedDoctors.value
  .map((doctor: any) => doctor.doctorName || doctor.name || doctor.title || "")
  .filter(Boolean)
  .join("、") || "暂无指定医生");
const triageStatusText = computed(() => formatAiStatus(workflow.triage?.aiStatus || workflow.triage?.status, hasTriage.value));
const registrationPaymentText = computed(() => {
  if (!workflow.registration && !workflow.registrations.length) return "未挂号";
  return formatPaymentStatus((workflow.registration || workflow.registrations[0])?.paymentStatus);
});
const hasCareTasks = computed(() => Boolean(
  workflow.prescriptions.length
  || workflow.dispenseOrders.length
  || workflow.examTasks.length
  || workflow.labTasks.length
  || workflow.treatmentTasks.length
));

const selectedScheduleText = computed(() => {
  const schedule = workflow.selectedSchedule;
  if (!schedule) return "未选择排班";
  return `${schedule.departmentName} · ${schedule.doctorName} · ${schedule.scheduleDate} ${formatTimeSlot(schedule.timeSlot)}`;
});

const currentRegistration = computed(() => workflow.registration || workflow.registrations[0]);
const currentQueueTicketId = computed(() => currentRegistration.value?.queueTicketId);
const currentQueueTicket = computed(() => workflow.queue.find((item) => Number(item.id) === currentQueueTicketId.value));

const nextStepTitle = computed(() => {
  if (!workflow.registration && !workflow.registrations.length) return "选择推荐排班";
  if (unpaidBills.value.length) return "完成缴费";
  return currentQueueTicketId.value ? "查看候诊状态" : "等待系统生成候诊号";
});

const nextStepDescription = computed(() => {
  const ticket = currentQueueTicket.value?.ticketNo || currentQueueTicket.value?.no || currentQueueTicketId.value;
  if (!workflow.registration && !workflow.registrations.length) return "提交分诊后查询推荐科室排班并挂号。";
  if (unpaidBills.value.length) return "缴费后系统会尝试生成候诊队列。";
  if (ticket) return `当前候诊票 ${ticket}，请留意叫号。`;
  return "缴费已完成，请等待候诊队列刷新。";
});

const patientTimeline = computed(() => [
  { label: "AI 问诊", done: Boolean(workflow.triage), icon: ChatDotRound },
  { label: "线上挂号", done: Boolean(workflow.registration || workflow.registrations.length), icon: Tickets },
  { label: "缴费", done: workflow.bills.length > 0 && unpaidBills.value.length === 0, icon: Wallet },
  { label: "诊疗结果", done: hasCareTasks.value, icon: FirstAidKit },
  { label: "病历归档", done: Boolean(workflow.medicalRecords.length || workflow.record || workflow.visitOverviews.length), icon: Document }
]);

function syncProfileForm() {
  Object.assign(profileForm, {
    realName: workflow.patient.realName,
    phone: workflow.patient.phone,
    gender: workflow.patient.gender,
    birthDate: workflow.patient.birthDate,
    idDocumentType: workflow.patient.idDocumentType,
    idDocumentNo: workflow.patient.idDocumentNo,
    address: workflow.patient.address
  });
}

function amount(bill: ChargeBill) {
  return Number(bill.totalAmount ?? bill.amount ?? 0).toFixed(2);
}

function billTitle(bill: ChargeBill) {
  const map: Record<string, string> = {
    REGISTRATION: "挂号费",
    MEDICAL_ORDER: "检查/检验/处置费",
    EXAMINATION: "检查费",
    LAB_TEST: "检验费",
    PRESCRIPTION: "处方费",
    TREATMENT: "处置费"
  };
  return map[bill.businessType] || bill.businessType || "费用";
}

function formatTimeSlot(slot?: string) {
  const map: Record<string, string> = {
    MORNING: "上午",
    AFTERNOON: "下午",
    EVENING: "夜诊"
  };
  return map[slot || ""] || slot || "";
}

function formatRagStatus(status?: string) {
  const map: Record<string, string> = {
    RAG_HIT: "已命中知识库",
    RAG_MISSED: "未命中知识库",
    RAG_UNAVAILABLE: "知识库暂不可用"
  };
  return map[status || ""] || status || "";
}

function formatPaymentStatus(status?: string) {
  const map: Record<string, string> = {
    UNPAID: "待支付",
    PAID: "已支付",
    SETTLED: "已结算",
    CANCELLED: "已取消",
    REFUNDING: "退款中",
    REFUNDED: "已退款"
  };
  return map[status || ""] || status || "待支付";
}

function formatOrderStatus(status?: string) {
  const map: Record<string, string> = {
    CREATED: "已创建",
    DRAFT: "待确认",
    PENDING: "待处理",
    WAITING: "候诊中",
    CALLED: "已叫号",
    SKIPPED: "已跳过",
    WAITING_PAYMENT: "待支付",
    UNPAID: "待支付",
    PAID: "已支付",
    ACCEPTED: "已接收",
    READY: "待执行",
    PREPARED: "已备药",
    IN_PROGRESS: "进行中",
    EXECUTING: "执行中",
    EXECUTED: "已执行",
    COMPLETED: "已完成",
    FINISHED: "已完成",
    REPORTED: "报告已出",
    FINAL_RESULT: "结果已回流",
    FINAL_RESULT_CONFIRMED: "结果已确认",
    CANCELLED: "已取消",
    CONFIRMED: "已确认",
    ORDER_CONFIRMED: "医嘱已确认",
    IN_CONSULTATION: "接诊中",
    TRIAGE_COMPLETED: "分诊已完成",
    DEGRADED_COMPLETED: "降级分诊已完成",
    BOUND_REGISTRATION: "已关联挂号",
    BOUND_VISIT: "已关联就诊",
    CLOSED: "已关闭",
    DISPENSE_PENDING: "待发药",
    PENDING_DISPENSE: "待发药",
    DISPENSED: "已发药",
    RETURNED: "已退药",
    ARCHIVED: "已归档",
    SAVED: "已保存"
  };
  return map[status || ""] || status || "";
}

function registrationStatusText(item: any) {
  if (item.compensationStatus === "PENDING") {
    return item.compensationAction === "CANCEL_UNPAID_CHARGE_BILL" ? "取消处理中" : "补偿处理中";
  }
  return formatOrderStatus(item.status) || item.status;
}

function formatUrgency(status?: string) {
  const map: Record<string, string> = {
    LOW: "低",
    MEDIUM: "中",
    HIGH: "高"
  };
  return map[status || ""] || status || "待评估";
}

function formatAiStatus(status: string | undefined, ready: boolean) {
  if (!ready) return "待提交";
  const map: Record<string, string> = {
    AI_COMPLETED: "AI 已完成",
    COMPLETED: "AI 已完成",
    SUCCEEDED: "AI 已完成",
    NOT_CALLED: "待调用",
    RUNNING: "生成中",
    TRIAGE_READY: "待分诊",
    TRIAGE_RUNNING: "分诊中",
    TRIAGE_COMPLETED: "AI 已完成",
    BOUND_REGISTRATION: "已关联挂号",
    BOUND_VISIT: "已关联就诊",
    DEGRADED: "降级生成",
    DEGRADED_COMPLETED: "降级生成",
    FALLBACK: "降级生成",
    DISABLED: "AI 未启用",
    FAILED: "AI 调用失败"
  };
  return map[status || ""] || "已生成";
}

function selectSchedule(schedule: ScheduleItem) {
  workflow.selectedSchedule = schedule;
  ElMessage.success("已选择可挂号排班");
}

async function refreshAll() {
  refreshing.value = true;
  try {
    if (auth.role === "PATIENT" && auth.token && !workflow.patientToken) {
      workflow.syncPatientSession(auth.token);
    }
    await Promise.allSettled([
      workflow.refreshPatientDashboard(),
      notifications.loadLatest(20, workflow.patientToken || (auth.role === "PATIENT" ? auth.token : undefined))
    ]);
    syncProfileForm();
  } finally {
    refreshing.value = false;
  }
}

async function updateProfile() {
  await workflow.updatePatientProfile(profileForm);
  syncProfileForm();
}

async function runTriage() {
  await workflow.triageConsult({ ...triageForm });
  await workflow.loadSchedules();
  activeTab.value = "register";
}

async function loadSchedules() {
  await workflow.loadSchedules();
  activeTab.value = "register";
}

async function createRegistration() {
  await workflow.createRegistration();
  await workflow.refreshPatientDashboard();
  activeTab.value = "queue";
}

async function payBill(bill: ChargeBill) {
  await ElMessageBox.confirm(`确认支付 ${billTitle(bill)} ￥${amount(bill)}？`, "确认支付", { type: "warning" });
  await workflow.payBill(bill, true);
  await workflow.refreshPatientDashboard();
}

async function runStream() {
  await workflow.runPatientStreamDemo();
}

async function cancelStream() {
  await workflow.cancelPatientStreamDemo();
}

async function cancelRegistration(item: any) {
  if (item.paymentStatus === "PAID") {
    ElMessage.warning("已支付挂号需到收费员端发起退号退费");
    return;
  }
  await ElMessageBox.confirm(
    `确认取消 ${item.departmentName} ${item.appointmentDate} 的挂号？`,
    "取消挂号",
    { type: "warning", confirmButtonText: "确认取消", cancelButtonText: "返回" }
  );
  await workflow.cancelPatientRegistration(item);
  await workflow.refreshPatientDashboard();
}

onMounted(refreshAll);
</script>

<template>
  <section class="patient-portal">
    <div class="phone-shell surface">
      <header class="phone-header">
        <div>
          <p class="muted">东软云医院</p>
          <h2>{{ workflow.patient.realName || "患者端" }}</h2>
        </div>
        <el-button :icon="Refresh" circle :loading="refreshing" @click="refreshAll" />
      </header>

      <div class="patient-card">
        <div>
          <span class="muted">病历号</span>
          <strong>{{ workflow.patient.recordNo || workflow.patient.patientId || "未建档" }}</strong>
        </div>
        <div>
          <span class="muted">手机号</span>
          <strong>{{ workflow.patient.phone }}</strong>
        </div>
      </div>

      <div class="timeline">
        <div v-for="item in patientTimeline" :key="item.label" :class="{ done: item.done }">
          <el-icon><component :is="item.done ? CircleCheck : item.icon" /></el-icon>
          <span>{{ item.label }}</span>
        </div>
      </div>

      <el-tabs v-model="activeTab" stretch class="patient-tabs">
        <el-tab-pane label="问诊" name="triage">
          <div class="tab-body">
            <h3>AI 预问诊与智能分诊</h3>
            <el-form label-position="top">
              <el-form-item label="主诉">
                <el-input v-model="triageForm.chiefComplaint" />
              </el-form-item>
              <el-form-item label="症状描述">
                <el-input v-model="triageForm.symptomDescription" type="textarea" :rows="3" />
              </el-form-item>
              <el-form-item label="既往史">
                <el-input v-model="triageForm.medicalHistory" />
              </el-form-item>
              <el-form-item label="就诊诉求">
                <el-input v-model="triageForm.visitPurpose" />
              </el-form-item>
              <div class="action-row">
                <el-button type="primary" :loading="workflow.busy" @click="runTriage">开始分诊</el-button>
                <el-button :loading="workflow.busy" @click="runStream">流式说明</el-button>
                <el-button :loading="workflow.busy" @click="cancelStream">取消流式</el-button>
              </div>
            </el-form>

            <div v-if="workflow.triage" class="result-card">
              <div class="result-head">
                <strong>{{ workflow.triage.departmentName || workflow.triage.department || "推荐科室" }}</strong>
                <el-tag type="warning">紧急程度 {{ formatUrgency(workflow.triage.urgency) }}</el-tag>
                <el-tag effect="plain">{{ triageStatusText }}</el-tag>
              </div>
              <p>{{ workflow.triage.reason || workflow.triage.summary || "AI 已完成分诊建议。" }}</p>
              <p v-if="workflow.triage.ragHitSummary" class="muted">知识库：{{ formatRagStatus(workflow.triage.ragHitSummary) }}</p>
              <p class="muted">推荐医生：{{ recommendedDoctorsText }}</p>
              <div class="doctor-list">
                <button v-for="doctor in recommendedDoctors" :key="doctor.doctorProfileId" type="button" @click="loadSchedules">
                  {{ doctor.doctorName }} · {{ doctor.title || "医生" }}
                </button>
              </div>
            </div>
            <pre v-if="streamText" class="stream-box">{{ streamText }}</pre>
          </div>
        </el-tab-pane>

        <el-tab-pane label="挂号" name="register">
          <div class="tab-body">
            <h3>推荐挂号</h3>
            <div class="selected-line">
              <el-icon><Calendar /></el-icon>
              <span>{{ selectedScheduleText }}</span>
            </div>
            <div class="action-row">
              <el-button :loading="workflow.busy" @click="loadSchedules">刷新排班</el-button>
              <el-button type="primary" :disabled="!workflow.selectedSchedule" :loading="workflow.busy" @click="createRegistration">
                确认线上挂号
              </el-button>
            </div>
            <div class="schedule-list">
              <button
                v-for="schedule in workflow.schedules"
                :key="schedule.scheduleId"
                type="button"
                :class="{ active: workflow.selectedSchedule?.scheduleId === schedule.scheduleId }"
                @click="selectSchedule(schedule)"
              >
                <strong>{{ schedule.departmentName }} · {{ schedule.doctorName }}</strong>
                <span>{{ schedule.scheduleDate }} {{ formatTimeSlot(schedule.timeSlot) }} · 余号 {{ schedule.remainingQuota }}</span>
                <span v-if="schedule.recommendationReason" class="muted">{{ schedule.recommendationReason }}</span>
              </button>
            </div>
          </div>
        </el-tab-pane>

        <el-tab-pane label="候诊" name="queue">
          <div class="tab-body">
            <h3>我的挂号与候诊</h3>
            <template v-if="workflow.registrations.length">
              <div class="record-list">
                <article v-for="item in workflow.registrations" :key="item.id">
                  <strong>{{ item.departmentName }} · {{ item.doctorName }}</strong>
                  <span>{{ item.appointmentDate }} {{ formatTimeSlot(item.timeSlot) }}</span>
                  <div class="record-tags">
                    <el-tag>{{ registrationStatusText(item) }}</el-tag>
                    <el-tag :type="item.paymentStatus === 'PAID' ? 'success' : 'warning'">{{ formatPaymentStatus(item.paymentStatus) }}</el-tag>
                    <el-tag v-if="item.compensationStatus === 'PENDING'" type="warning">需刷新确认</el-tag>
                    <el-tag v-if="item.queueTicketId" type="success">候诊票 #{{ item.queueTicketId }}</el-tag>
                    <el-button
                      v-if="item.paymentStatus !== 'PAID' && item.status !== 'CANCELLED' && item.compensationStatus !== 'PENDING'"
                      size="small"
                      type="danger"
                      plain
                      @click="cancelRegistration(item)"
                    >
                      取消挂号
                    </el-button>
                    <el-button
                      v-else-if="item.paymentStatus === 'PAID' && item.status !== 'CANCELLED'"
                      size="small"
                      type="warning"
                      plain
                      @click="cancelRegistration(item)"
                    >
                      退号退费
                    </el-button>
                  </div>
                </article>
              </div>
              <div class="selected-line">
                <el-icon><Tickets /></el-icon>
                <span>{{ nextStepTitle }}：{{ nextStepDescription }}</span>
              </div>
            </template>
            <el-empty v-else description="暂无挂号记录" />
          </div>
        </el-tab-pane>

        <el-tab-pane label="缴费" name="billing">
          <div class="tab-body">
            <h3>缴费与发票状态</h3>
            <div class="metric-row">
              <div><span class="muted">待缴费</span><strong>{{ unpaidBills.length }}</strong></div>
              <div><span class="muted">已支付</span><strong>{{ paidBills.length }}</strong></div>
            </div>
            <div class="selected-line">
              <el-icon><Wallet /></el-icon>
              <span>挂号费：{{ registrationPaymentText }}</span>
            </div>
            <div v-if="workflow.bills.length" class="record-list">
              <article v-for="bill in workflow.bills" :key="bill.id">
                <strong>{{ billTitle(bill) }} · ￥{{ amount(bill) }}</strong>
                <span>{{ bill.billNo || `费用单 ${bill.id}` }}</span>
                <div class="record-tags">
                  <el-tag :type="bill.status === 'PAID' ? 'success' : 'warning'">{{ formatPaymentStatus(bill.status) }}</el-tag>
                  <el-button v-if="bill.status === 'UNPAID'" size="small" type="primary" @click="payBill(bill)">确认支付</el-button>
                </div>
              </article>
            </div>
            <el-empty v-else description="暂无费用记录" />
          </div>
        </el-tab-pane>

        <el-tab-pane label="诊疗" name="medicine">
          <div class="tab-body">
            <h3>处方、检查检验、取药和处置状态</h3>
            <div class="record-list">
              <article v-for="item in workflow.examTasks" :key="`exam-${item.id}`">
                <strong>检查任务 #{{ item.id }}</strong>
                <span>{{ item.itemName }}</span>
                <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
              </article>
              <article v-for="item in workflow.labTasks" :key="`lab-${item.id}`">
                <strong>检验任务 #{{ item.id }}</strong>
                <span>{{ item.itemName }}</span>
                <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
              </article>
              <article v-for="item in workflow.treatmentTasks" :key="`treatment-${item.id}`">
                <strong>处置任务 #{{ item.id }}</strong>
                <span>{{ item.itemName }}</span>
                <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
              </article>
              <article v-for="item in workflow.prescriptions" :key="`rx-${item.id}`">
                <strong>处方 #{{ item.id }}</strong>
                <span>金额 ￥{{ Number(item.totalAmount || 0).toFixed(2) }}</span>
                <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
              </article>
              <article v-for="item in workflow.dispenseOrders" :key="`drug-${item.id}`">
                <strong>发药单 #{{ item.id }}</strong>
                <span>关联处方 #{{ item.prescriptionId }}</span>
                <el-tag :type="item.status === 'DISPENSED' ? 'success' : 'warning'">{{ formatOrderStatus(item.status) || item.status }}</el-tag>
              </article>
            </div>
            <el-empty v-if="!hasCareTasks" description="暂无处方、检查检验、处置或取药记录" />
          </div>
        </el-tab-pane>

        <el-tab-pane label="病历" name="record">
          <div class="tab-body">
            <h3>电子病历与通知</h3>
            <div v-if="workflow.medicalRecords.length" class="record-list">
              <article v-for="item in workflow.medicalRecords" :key="item.id">
                <strong>{{ item.recordNo || `病历 #${item.id}` }}</strong>
                <span>{{ item.patientName || workflow.patient.realName }}</span>
                <el-tag type="success">{{ formatOrderStatus(item.status) || "已保存" }}</el-tag>
              </article>
            </div>
            <el-empty v-else description="暂无电子病历" />
            <div v-if="workflow.visitOverviews.length" class="record-list">
              <article v-for="item in workflow.visitOverviews" :key="`visit-${item.visitCaseId}`">
                <strong>{{ item.visitNo || `就诊记录 #${item.visitCaseId}` }}</strong>
                <span>{{ item.departmentName }} · {{ item.doctorName }}</span>
                <el-tag>{{ formatOrderStatus(item.status) || item.status }}</el-tag>
              </article>
            </div>
            <div class="notification-head">
              <el-icon><Bell /></el-icon>
              <strong>实时通知</strong>
            </div>
            <div v-if="notifications.items.length" class="record-list">
              <article v-for="item in notifications.items" :key="item.notificationId">
                <strong>{{ item.title || "通知" }}</strong>
                <span>{{ item.content || item.status }}</span>
                <el-tag size="small" :type="item.status === 'UNREAD' ? 'warning' : 'info'">
                  {{ item.status === "UNREAD" ? "未读" : "已读" }}
                </el-tag>
              </article>
            </div>
            <el-empty v-else description="暂无通知" />
          </div>
        </el-tab-pane>
      </el-tabs>
    </div>

    <aside class="patient-side">
      <section class="surface section">
        <h3 class="section-title">个人中心</h3>
        <el-form label-position="top">
          <el-form-item label="姓名">
            <el-input v-model="profileForm.realName" />
          </el-form-item>
          <el-form-item label="手机号">
            <el-input v-model="profileForm.phone" />
          </el-form-item>
          <div class="grid-2">
            <el-form-item label="性别">
              <el-radio-group v-model="profileForm.gender">
                <el-radio-button value="MALE">男</el-radio-button>
                <el-radio-button value="FEMALE">女</el-radio-button>
              </el-radio-group>
            </el-form-item>
            <el-form-item label="出生日期">
              <el-date-picker v-model="profileForm.birthDate" value-format="YYYY-MM-DD" type="date" class="full-width" />
            </el-form-item>
          </div>
          <el-form-item label="证件类型">
            <el-select v-model="profileForm.idDocumentType" class="full-width">
              <el-option label="居民身份证" value="ID_CARD" />
              <el-option label="护照（暂不开放）" value="PASSPORT" disabled />
              <el-option label="其他证件（暂不开放）" value="OTHER" disabled />
            </el-select>
          </el-form-item>
          <el-form-item label="身份证号">
            <el-input v-model="profileForm.idDocumentNo" />
          </el-form-item>
          <el-form-item label="地址">
            <el-input v-model="profileForm.address" />
          </el-form-item>
          <el-button type="primary" :loading="workflow.busy" @click="updateProfile">保存资料</el-button>
        </el-form>
      </section>

      <section class="surface section">
        <h3 class="section-title">就诊闭环状态</h3>
        <div class="coverage-list">
          <span v-for="item in patientTimeline" :key="item.label" :class="{ done: item.done }">
            <el-icon><component :is="item.done ? CircleCheck : item.icon" /></el-icon>
            {{ item.label }}
          </span>
        </div>
      </section>
    </aside>
  </section>
</template>

<style scoped>
.patient-portal {
  display: grid;
  grid-template-columns: minmax(360px, 480px) minmax(0, 1fr);
  gap: 18px;
  align-items: start;
}

.phone-shell {
  overflow: hidden;
  max-width: 480px;
  min-height: 760px;
  background: #f7fbfd;
}

.phone-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 18px;
  background: #174a63;
  color: #fff;
}

.phone-header p,
.phone-header h2 {
  margin: 0;
}

.phone-header .muted {
  color: rgba(255, 255, 255, 0.72);
}

.patient-card {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
  margin: 14px;
}

.patient-card > div,
.metric-row > div {
  padding: 12px;
  border: 1px solid #d9e6ee;
  border-radius: 8px;
  background: #fff;
}

.patient-card strong,
.metric-row strong {
  display: block;
  margin-top: 6px;
  color: var(--ink);
  font-size: 18px;
}

.timeline {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 6px;
  padding: 0 14px 12px;
}

.timeline div,
.coverage-list span {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  min-height: 34px;
  border: 1px solid #dbe4ee;
  border-radius: 8px;
  background: #fff;
  color: var(--muted);
  font-size: 12px;
}

.timeline .done,
.coverage-list .done {
  border-color: #a8dac6;
  background: #eefaf5;
  color: #1d765d;
  font-weight: 700;
}

.patient-tabs {
  padding: 0 12px 16px;
}

.tab-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
  padding: 4px 2px 12px;
}

.tab-body h3 {
  margin: 4px 0 0;
  font-size: 17px;
}

.action-row,
.record-tags,
.result-head,
.selected-line,
.notification-head {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.result-card,
.stream-box {
  padding: 12px;
  border: 1px solid #dbe4ee;
  border-radius: 8px;
  background: #fff;
}

.result-card p {
  margin: 8px 0 0;
  line-height: 1.7;
}

.doctor-list,
.schedule-list,
.record-list,
.coverage-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.doctor-list button,
.schedule-list button {
  display: flex;
  flex-direction: column;
  gap: 4px;
  width: 100%;
  padding: 10px 12px;
  border: 1px solid #dbe4ee;
  border-radius: 8px;
  background: #fff;
  color: var(--ink);
  text-align: left;
  cursor: pointer;
}

.schedule-list button.active {
  border-color: var(--brand);
  background: #e7f5fa;
}

.record-list article {
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding: 12px;
  border: 1px solid #dbe4ee;
  border-radius: 8px;
  background: #fff;
}

.stream-box {
  overflow: auto;
  max-height: 180px;
  margin: 0;
  white-space: pre-wrap;
  color: #264557;
}

.metric-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.patient-side {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

@media (max-width: 1000px) {
  .patient-portal {
    grid-template-columns: 1fr;
  }

  .phone-shell {
    max-width: none;
  }
}

@media (max-width: 520px) {
  .timeline {
    grid-template-columns: 1fr;
  }

  .patient-card,
  .metric-row {
    grid-template-columns: 1fr;
  }
}
</style>
