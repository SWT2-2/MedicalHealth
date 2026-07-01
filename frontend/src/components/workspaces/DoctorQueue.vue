<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { Bell, Check, Close, Document, MoreFilled, Phone, Refresh, Search, User } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";
import PatientSummary from "../common/PatientSummary.vue";

const props = defineProps<{ mode: string }>();
const workflow = useWorkflowStore();
const detailVisible = ref(false);
const queueEvidence = ref<string[]>([]);
const queueAction = ref("");
const filters = reactive({
  patientKeyword: "",
  status: ""
});

const queueStatusMap: Record<string, string> = {
  WAITING: "候诊中",
  CALLED: "已叫号",
  SKIPPED: "已跳过",
  IN_CONSULTATION: "接诊中",
  DONE: "已完成",
  FINISHED: "已完成",
  COMPLETED: "已完成",
  CANCELLED: "已取消"
};

const isVisitRecords = computed(() => props.mode === "doctor-visit-records");
const filteredVisits = computed(() => {
  const keyword = filters.patientKeyword.trim().toLowerCase();
  return workflow.visitOverviews.filter((item: any) => {
    const matchesKeyword = !keyword
      || String(item.patientId || "").includes(keyword)
      || String(item.visitNo || "").toLowerCase().includes(keyword)
      || String(item.patientName || "").toLowerCase().includes(keyword);
    const matchesStatus = !filters.status || item.status === filters.status;
    return matchesKeyword && matchesStatus;
  });
});

const currentVisit = computed(() => workflow.visitCase);
const currentRecords = computed(() => workflow.medicalRecords.filter((item: any) => {
  return !currentVisit.value || item.visitCaseId === currentVisit.value.id;
}));
const currentExamTasks = computed(() => workflow.examTasks.filter((task) => task.visitCaseId === currentVisit.value?.id));
const currentLabTasks = computed(() => workflow.labTasks.filter((task) => task.visitCaseId === currentVisit.value?.id));
const currentTreatmentTasks = computed(() => workflow.treatmentTasks.filter((task) => task.visitCaseId === currentVisit.value?.id));
const currentBills = computed(() => workflow.bills.filter((bill) => {
  return bill.patientId === currentVisit.value?.patientId || bill.businessId === currentVisit.value?.id;
}));
const currentQueueStatus = computed(() => {
  const currentRegistrationId = workflow.registration?.id || workflow.visitCase?.registrationId;
  const ticket = workflow.queueTicket
    || workflow.queue.find((item: any) => Number(item.registrationId) === Number(currentRegistrationId));
  return ticket?.status || workflow.registration?.status || workflow.visitCase?.status;
});

function metricValueClass(value: unknown) {
  const text = String(value ?? "-");
  return {
    "metric-value": true,
    "is-medium": text.length > 3 && text.length <= 8,
    "is-long": text.length > 8 && text.length <= 16,
    "is-dense": text.length > 16
  };
}

async function refreshAll() {
  if (isVisitRecords.value) {
    await workflow.loadDoctorVisitOverviews();
  } else {
    await workflow.refreshQueue();
  }
}

async function callAndAccept(registration?: any) {
  const key = registration ? `accept-registration-${registration.id}` : "call-accept-next";
  if (queueAction.value || workflow.busy) {
    ElMessage.warning("队列操作正在处理中，请勿重复提交");
    return;
  }
  queueAction.value = key;
  try {
    await ElMessageBox.confirm(
      registration
        ? `确认接诊挂号单 ${registration.registrationNo || registration.id}？接诊后将创建或绑定真实就诊记录。`
        : "确认叫号并接诊下一位患者？该操作会推进候诊队列并创建或绑定真实就诊记录。",
      "确认接诊",
      { type: "warning", confirmButtonText: "确认接诊", cancelButtonText: "取消" }
    );
    await workflow.callAndAccept(registration);
    await refreshAll();
    pushQueueEvidence(`接诊完成：registrationId=${registration?.id || workflow.registration?.id || "-"}`);
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "接诊失败";
    pushQueueEvidence(`接诊失败：${message}`);
    ElMessage.error(message);
  } finally {
    queueAction.value = "";
  }
}

function queueStatusText(status?: string) {
  return queueStatusMap[status || ""] || status || "-";
}

function pushQueueEvidence(message: string) {
  queueEvidence.value = [`${new Date().toLocaleTimeString()} ${message}`, ...queueEvidence.value].slice(0, 8);
}

function canAcceptRegistration(row: any) {
  return Boolean(row?.queueTicketId)
    && row?.paymentStatus === "PAID"
    && !["CANCELLED", "COMPLETED"].includes(String(row?.status || ""));
}

function queueStatusClass(status?: string) {
  const normalized = String(status || "").toUpperCase();
  if (["IN_CONSULTATION", "DONE", "FINISHED", "COMPLETED"].includes(normalized)) return "is-success";
  if (["CALLED", "WAITING"].includes(normalized)) return "is-waiting";
  if (["SKIPPED"].includes(normalized)) return "is-warning";
  if (["CANCELLED"].includes(normalized)) return "is-muted";
  return "is-info";
}

function queuePrimaryCommand(ticket: any) {
  const status = String(ticket?.status || "").toUpperCase();
  if (status === "WAITING") return "call";
  if (status === "CALLED") return "accept";
  if (status === "SKIPPED") return "recall";
  if (status === "IN_CONSULTATION") return "resume";
  return "";
}

function queuePrimaryLabel(ticket: any) {
  const command = queuePrimaryCommand(ticket);
  return ({
    call: "叫号",
    accept: "接诊",
    recall: "重叫",
    resume: "接续"
  } as Record<string, string>)[command] || "已完成";
}

function queuePrimaryLoading(ticket: any) {
  const command = queuePrimaryCommand(ticket);
  return command ? queueAction.value === `${command}-${ticket.id}` : false;
}

function isQueuePrimaryDisabled(ticket: any) {
  return Boolean(queueAction.value) || workflow.busy || !queuePrimaryCommand(ticket);
}

async function runQueueCommand(ticket: any, command: string) {
  if (command === "call") {
    await callTicket(ticket);
    return;
  }
  if (command === "skip") {
    await skipTicket(ticket);
    return;
  }
  if (command === "recall") {
    await recallTicket(ticket);
    return;
  }
  if (command === "accept") {
    await acceptTicket(ticket);
    return;
  }
  if (command === "resume") {
    await resumeTicket(ticket);
    return;
  }
  if (command === "complete") {
    await completeTicket(ticket);
  }
}

async function runQueueAction(
  ticket: any,
  action: () => Promise<unknown>,
  key: string,
  confirmTitle: string,
  confirmMessage: string,
  successMessage: string
) {
  if (queueAction.value || workflow.busy) {
    ElMessage.warning("队列操作正在处理中，请勿重复提交");
    return;
  }
  queueAction.value = key;
  try {
    await ElMessageBox.confirm(confirmMessage, confirmTitle, {
      type: "warning",
      confirmButtonText: "确认",
      cancelButtonText: "取消"
    });
    await action();
    pushQueueEvidence(`${successMessage}：ticketId=${ticket.id}，registrationId=${ticket.registrationId || "-"}`);
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : `${successMessage}失败`;
    pushQueueEvidence(`操作失败：ticketId=${ticket.id}，${message}`);
    ElMessage.error(message);
  } finally {
    queueAction.value = "";
  }
}

async function callTicket(ticket: any) {
  await runQueueAction(
    ticket,
    () => workflow.callQueueTicket(ticket),
    `call-${ticket.id}`,
    "确认叫号",
    `确认叫号 ${ticket.ticketNo || ticket.no || ticket.id}？`,
    "叫号完成"
  );
}

async function skipTicket(ticket: any) {
  await runQueueAction(
    ticket,
    () => workflow.skipQueueTicket(ticket),
    `skip-${ticket.id}`,
    "跳过候诊号",
    `确认跳过 ${ticket.ticketNo || ticket.no || ticket.id}？后续可重叫。`,
    "跳过完成"
  );
}

async function recallTicket(ticket: any) {
  await runQueueAction(
    ticket,
    () => workflow.recallQueueTicket(ticket),
    `recall-${ticket.id}`,
    "重叫候诊号",
    `确认重叫 ${ticket.ticketNo || ticket.no || ticket.id}？`,
    "重叫完成"
  );
}

async function acceptTicket(ticket: any) {
  await runQueueAction(
    ticket,
    () => workflow.acceptQueueTicket(ticket),
    `accept-${ticket.id}`,
    "确认接诊",
    `确认接诊 ${ticket.patientName || ticket.patient || ticket.ticketNo || ticket.id}？`,
    "接诊完成"
  );
}

async function resumeTicket(ticket: any) {
  if (!ticket.registrationId) {
    ElMessage.warning("该队列票缺少挂号单，无法接续诊疗");
    return;
  }
  queueAction.value = `resume-${ticket.id}`;
  try {
    await workflow.loadVisitCase(Number(ticket.registrationId));
    pushQueueEvidence(`已接续诊疗：ticketId=${ticket.id}，registrationId=${ticket.registrationId}`);
    ElMessage.success("已切换到该患者，可继续填写病历首页");
  } catch (error) {
    const message = error instanceof Error && error.message ? error.message : "接续诊疗失败";
    pushQueueEvidence(`接续诊疗失败：ticketId=${ticket.id}，${message}`);
    ElMessage.error(message);
  } finally {
    queueAction.value = "";
  }
}

async function completeTicket(ticket: any) {
  await runQueueAction(
    ticket,
    () => workflow.completeQueueTicket(ticket),
    `complete-${ticket.id}`,
    "完成就诊",
    `确认 ${ticket.ticketNo || ticket.no || ticket.id} 已完成本次就诊？`,
    "就诊完成"
  );
}

async function openVisit(overview: any) {
  await workflow.selectDoctorVisit(overview);
  detailVisible.value = true;
}

async function createRecordFromVisit(overview: any) {
  await workflow.selectDoctorVisit(overview);
  ElMessage.success("已切换到该患者，可继续填写病历首页");
}

onMounted(refreshAll);
watch(() => props.mode, refreshAll);
</script>

<template>
  <div class="page doctor-studio">
    <template v-if="!isVisitRecords">
      <section class="metrics doctor-telemetry">
        <div class="metric">
          <span class="muted">今日已看诊</span>
          <strong :class="metricValueClass(workflow.visitCase ? 1 : 0)" :title="String(workflow.visitCase ? 1 : 0)">{{ workflow.visitCase ? 1 : 0 }}</strong>
        </div>
        <div class="metric">
          <span class="muted">当前排队</span>
          <strong :class="metricValueClass(workflow.queue.length)" :title="String(workflow.queue.length)">{{ workflow.queue.length }}</strong>
        </div>
        <div class="metric">
          <span class="muted">当前挂号</span>
          <strong :class="metricValueClass(workflow.registration?.registrationNo || '-')" :title="String(workflow.registration?.registrationNo || '-')">{{ workflow.registration?.registrationNo || '-' }}</strong>
        </div>
        <div class="metric">
          <span class="muted">就诊单</span>
          <strong :class="metricValueClass(workflow.visitCase?.visitNo || '-')" :title="String(workflow.visitCase?.visitNo || '-')">{{ workflow.visitCase?.visitNo || '-' }}</strong>
        </div>
      </section>

      <section class="surface section command-panel">
        <div class="toolbar command-bar">
          <div class="command-copy">
            <span>Command Hub</span>
            <strong>候诊接诊指挥台</strong>
          </div>
          <el-input class="command-input" placeholder="请输入患者病历号" />
          <el-input class="command-input" v-model="workflow.patient.realName" placeholder="请输入患者姓名" />
          <el-button class="soft-action-button" :icon="Refresh" :loading="workflow.busy" :disabled="Boolean(queueAction)" @click="refreshAll">查询</el-button>
          <el-button class="master-call-button" :icon="Phone" type="primary" :loading="queueAction === 'call-accept-next' || workflow.busy" :disabled="Boolean(queueAction) || workflow.busy" @click="callAndAccept()">叫号并接诊</el-button>
        </div>
      </section>

      <section class="surface section medical-id-panel">
        <div class="wallet-head">
          <div>
            <span class="panel-eyebrow">Medical ID Wallet</span>
            <h2 class="section-title">患者信息</h2>
          </div>
          <span class="active-session"><i></i> Active Session</span>
        </div>
        <PatientSummary />
        <el-descriptions class="mt-12 clinical-descriptions" :column="4">
          <el-descriptions-item label="当前科室">{{ workflow.visitCase?.departmentName || workflow.registration?.departmentName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="接诊医生">{{ workflow.visitCase?.doctorName || workflow.registration?.doctorName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="预约日期">{{ workflow.visitCase?.appointmentDate || workflow.registration?.appointmentDate || '-' }}</el-descriptions-item>
          <el-descriptions-item label="就诊状态">{{ queueStatusText(currentQueueStatus) }}</el-descriptions-item>
        </el-descriptions>
      </section>

      <section class="surface section queue-panel">
        <div class="panel-head">
          <div>
            <span class="panel-eyebrow">Live Queue</span>
            <h2 class="section-title">候诊队列</h2>
          </div>
          <span class="queue-count">{{ workflow.queue.length }} 位候诊</span>
        </div>
        <el-table :data="workflow.queue" border stripe empty-text="暂无数据" class="full-width ticket-table">
          <el-table-column prop="ticketNo" label="排队号" width="150" class-name="telemetry-cell" show-overflow-tooltip />
          <el-table-column label="患者" width="150">
            <template #default="{ row }">
              <span class="patient-ticket-name">
                <i class="status-dot" :class="queueStatusClass(row.status)"></i>
                {{ row.patientName || '-' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column prop="patientId" label="患者ID" width="100" class-name="telemetry-cell" show-overflow-tooltip />
          <el-table-column prop="departmentName" label="科室" width="120" show-overflow-tooltip />
          <el-table-column prop="doctorName" label="医生" width="120" show-overflow-tooltip />
          <el-table-column prop="appointmentDate" label="日期" class-name="telemetry-cell" show-overflow-tooltip />
          <el-table-column prop="registrationId" label="挂号单" class-name="telemetry-cell" show-overflow-tooltip />
          <el-table-column label="状态" width="120">
            <template #default="{ row }">
              <span class="status-text">{{ queueStatusText(row.status) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="170" fixed="right" align="right">
            <template #default="{ row }">
              <div class="command-cell">
                <el-button
                  class="row-primary-command"
                  size="small"
                  :loading="queuePrimaryLoading(row)"
                  :disabled="isQueuePrimaryDisabled(row)"
                  @click="runQueueCommand(row, queuePrimaryCommand(row))"
                >
                  {{ queuePrimaryLabel(row) }}
                </el-button>
                <el-dropdown trigger="click" popper-class="clinical-command-popper" :hide-on-click="true">
                  <el-button class="more-command-button" :icon="MoreFilled" circle size="small" :disabled="Boolean(queueAction) || workflow.busy" />
                  <template #dropdown>
                    <el-dropdown-menu>
                      <el-dropdown-item :disabled="row.status !== 'WAITING'" @click="callTicket(row)">
                        <el-icon><Bell /></el-icon> 叫号
                      </el-dropdown-item>
                      <el-dropdown-item :disabled="row.status !== 'CALLED'" @click="acceptTicket(row)">
                        <el-icon><User /></el-icon> 接诊
                      </el-dropdown-item>
                      <el-dropdown-item :disabled="row.status !== 'CALLED'" @click="skipTicket(row)">
                        <el-icon><Close /></el-icon> 跳过
                      </el-dropdown-item>
                      <el-dropdown-item :disabled="row.status !== 'SKIPPED'" @click="recallTicket(row)">
                        <el-icon><Bell /></el-icon> 重叫
                      </el-dropdown-item>
                      <el-dropdown-item :disabled="row.status !== 'IN_CONSULTATION'" @click="resumeTicket(row)">
                        <el-icon><Document /></el-icon> 接续诊疗
                      </el-dropdown-item>
                      <el-dropdown-item :disabled="row.status !== 'IN_CONSULTATION'" @click="completeTicket(row)">
                        <el-icon><Check /></el-icon> 完成就诊
                      </el-dropdown-item>
                    </el-dropdown-menu>
                  </template>
                </el-dropdown>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </section>

      <section v-if="queueEvidence.length" class="surface section evidence-panel">
        <h2 class="section-title">队列异常处理证据</h2>
        <el-alert
          v-for="item in queueEvidence"
          :key="item"
          :title="item"
          type="info"
          :closable="false"
          class="evidence-alert"
        />
      </section>

      <section class="surface section queue-panel secondary-panel">
        <div class="panel-head">
          <div>
            <span class="panel-eyebrow">Registration Ledger</span>
            <h2 class="section-title">挂号患者列表</h2>
          </div>
          <span class="queue-count">{{ workflow.registrations.length }} 张挂号单</span>
        </div>
        <DataTable
          :rows="workflow.registrations"
          :columns="[
            { prop: 'id', label: '编号', width: 90 },
            { prop: 'registrationNo', label: '挂号单' },
            { prop: 'departmentName', label: '科室' },
            { prop: 'doctorName', label: '医生' },
            { prop: 'appointmentDate', label: '日期' },
            { prop: 'paymentStatus', label: '支付' },
            { prop: 'queueTicketId', label: '队列票' }
          ]"
        >
          <el-table-column label="操作" width="170" align="right">
            <template #default="{ row }">
              <div class="command-cell">
                <el-button class="row-primary-command" size="small" :icon="User" :loading="queueAction === `accept-registration-${row.id}`" :disabled="Boolean(queueAction) || workflow.busy || !canAcceptRegistration(row)" @click="callAndAccept(row)">接诊</el-button>
              </div>
            </template>
          </el-table-column>
        </DataTable>
      </section>
    </template>

    <template v-else>
      <section class="metrics doctor-telemetry">
        <div class="metric">
          <span class="muted">就诊记录</span>
          <strong :class="metricValueClass(workflow.visitOverviews.length)" :title="String(workflow.visitOverviews.length)">{{ workflow.visitOverviews.length }}</strong>
        </div>
        <div class="metric">
          <span class="muted">已写初诊</span>
          <strong :class="metricValueClass(workflow.visitOverviews.filter((item: any) => item.hasInitialConsultation).length)" :title="String(workflow.visitOverviews.filter((item: any) => item.hasInitialConsultation).length)">{{ workflow.visitOverviews.filter((item: any) => item.hasInitialConsultation).length }}</strong>
        </div>
        <div class="metric">
          <span class="muted">已下医嘱</span>
          <strong :class="metricValueClass(workflow.visitOverviews.filter((item: any) => item.orderCount > 0).length)" :title="String(workflow.visitOverviews.filter((item: any) => item.orderCount > 0).length)">{{ workflow.visitOverviews.filter((item: any) => item.orderCount > 0).length }}</strong>
        </div>
        <div class="metric">
          <span class="muted">当前选中</span>
          <strong :class="metricValueClass(workflow.visitCase?.visitNo || '-')" :title="String(workflow.visitCase?.visitNo || '-')">{{ workflow.visitCase?.visitNo || '-' }}</strong>
        </div>
      </section>

      <section class="surface section command-panel">
        <div class="toolbar command-bar">
          <div class="command-copy">
            <span>Case Archive</span>
            <strong>就诊病案检索</strong>
          </div>
          <el-input class="command-input wide" v-model="filters.patientKeyword" :prefix-icon="Search" placeholder="患者ID / 姓名 / 就诊单" clearable />
          <el-select class="command-select" v-model="filters.status" placeholder="就诊状态" clearable>
            <el-option label="候诊" value="WAITING" />
            <el-option label="医嘱已确认" value="ORDER_CONFIRMED" />
            <el-option label="已归档" value="ARCHIVED" />
          </el-select>
          <el-button class="soft-action-button" :icon="Refresh" :loading="workflow.busy" @click="refreshAll">刷新</el-button>
        </div>
      </section>

      <section class="surface section queue-panel">
        <div class="panel-head">
          <div>
            <span class="panel-eyebrow">Clinical Records</span>
            <h2 class="section-title">看诊记录</h2>
          </div>
          <span class="queue-count">{{ filteredVisits.length }} 条记录</span>
        </div>
        <DataTable
          :rows="filteredVisits"
          :columns="[
            { prop: 'visitNo', label: '就诊单' },
            { prop: 'patientId', label: '患者ID', width: 100 },
            { prop: 'departmentName', label: '科室' },
            { prop: 'appointmentDate', label: '日期' },
            { prop: 'status', label: '状态' },
            { prop: 'diagnosisCount', label: '诊断数', width: 90 },
            { prop: 'orderCount', label: '医嘱数', width: 90 }
          ]"
        >
          <el-table-column label="初诊" width="90">
            <template #default="{ row }">
              <el-tag :type="row.hasInitialConsultation ? 'success' : 'warning'">
                {{ row.hasInitialConsultation ? '已记录' : '待完善' }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="230" fixed="right">
            <template #default="{ row }">
              <el-button size="small" :icon="Document" type="primary" @click="openVisit(row)">查看病案</el-button>
              <el-button size="small" :icon="User" @click="createRecordFromVisit(row)">接续诊疗</el-button>
            </template>
          </el-table-column>
        </DataTable>
      </section>

      <el-drawer v-model="detailVisible" size="72%" title="就诊病案资料">
        <div class="page doctor-studio drawer-studio" v-if="currentVisit">
          <section class="surface section medical-id-panel">
            <h2 class="section-title">就诊信息</h2>
            <el-descriptions class="clinical-descriptions" :column="3">
              <el-descriptions-item label="就诊单">{{ currentVisit.visitNo }}</el-descriptions-item>
              <el-descriptions-item label="患者ID">{{ currentVisit.patientId }}</el-descriptions-item>
              <el-descriptions-item label="状态">{{ currentVisit.status }}</el-descriptions-item>
              <el-descriptions-item label="科室">{{ currentVisit.departmentName }}</el-descriptions-item>
              <el-descriptions-item label="医生">{{ currentVisit.doctorName }}</el-descriptions-item>
              <el-descriptions-item label="日期">{{ currentVisit.appointmentDate }}</el-descriptions-item>
            </el-descriptions>
          </section>

          <section class="surface section queue-panel">
            <h2 class="section-title">电子病历</h2>
            <DataTable
              :rows="currentRecords"
              :columns="[
                { prop: 'recordNo', label: '病历号' },
                { prop: 'patientName', label: '患者' },
                { prop: 'status', label: '状态' },
                { prop: 'chiefComplaint', label: '主诉' },
                { prop: 'diagnosis', label: '诊断' }
              ]"
            />
          </section>

          <section class="grid-2">
            <div class="surface section queue-panel">
              <h2 class="section-title">检查 / 检验回流</h2>
              <DataTable
                :rows="[...currentExamTasks, ...currentLabTasks]"
                :columns="[
                  { prop: 'taskType', label: '类型', width: 110 },
                  { prop: 'itemName', label: '项目' },
                  { prop: 'status', label: '状态' }
                ]"
              />
            </div>
            <div class="surface section queue-panel">
              <h2 class="section-title">处置与费用</h2>
              <DataTable
                :rows="currentTreatmentTasks"
                :columns="[
                  { prop: 'itemName', label: '处置项目' },
                  { prop: 'status', label: '状态' }
                ]"
              />
              <DataTable
                class="mt-12"
                :rows="currentBills"
                :columns="[
                  { prop: 'billNo', label: '费用单' },
                  { prop: 'businessType', label: '类型' },
                  { prop: 'status', label: '状态' },
                  { prop: 'totalAmount', label: '金额' }
                ]"
              />
            </div>
          </section>
        </div>
      </el-drawer>
    </template>
  </div>
</template>

<style scoped>
.doctor-studio {
  gap: 18px;
  color: #1d1d1f;
}

.doctor-studio .surface {
  border: 1px solid rgba(255, 255, 255, 1);
  border-radius: 20px;
  background: #ffffff;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.03);
  backdrop-filter: none;
}

.doctor-studio .section {
  padding: 24px;
}

.doctor-studio .section-title {
  margin: 0;
  color: #1d1d1f;
  font-size: 20px;
  font-weight: 700;
  letter-spacing: -0.02em;
}

.panel-eyebrow,
.command-copy span {
  display: block;
  margin-bottom: 5px;
  color: #86868b;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.doctor-telemetry {
  gap: 16px;
}

.doctor-telemetry .metric {
  position: relative;
  min-height: 118px;
  padding: 22px 62px 22px 24px;
  overflow: hidden;
  border: 1px solid rgba(255, 255, 255, 1);
  border-radius: 20px;
  background: #ffffff;
  box-shadow: 0 8px 32px rgba(0, 0, 0, 0.03);
}

.doctor-telemetry .metric::after {
  content: "";
  position: absolute;
  inset: auto 18px 22px auto;
  width: 38px;
  height: 38px;
  border-radius: 14px;
  background: linear-gradient(135deg, rgba(0, 122, 255, 0.09), rgba(52, 199, 89, 0.08));
  opacity: 0.82;
}

.doctor-telemetry .metric .muted {
  color: #86868b;
  font-size: 13px;
  font-weight: 600;
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.doctor-telemetry .metric strong {
  position: relative;
  z-index: 1;
  display: block;
  max-width: 100%;
  margin-top: 14px;
  overflow: hidden;
  color: #1d1d1f;
  font-size: clamp(24px, 2vw, 34px);
  font-variant-numeric: tabular-nums;
  font-weight: 700;
  letter-spacing: -0.035em;
  line-height: 1.04;
  text-overflow: clip;
  white-space: nowrap;
}

.doctor-telemetry .metric strong.is-medium {
  font-size: clamp(20px, 1.55vw, 26px);
}

.doctor-telemetry .metric strong.is-long {
  font-size: clamp(17px, 1.24vw, 21px);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-weight: 800;
  letter-spacing: -0.025em;
}

.doctor-telemetry .metric strong.is-dense {
  font-size: clamp(11px, 0.78vw, 14px);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-weight: 800;
  letter-spacing: -0.055em;
}

.command-panel {
  position: sticky;
  top: 0;
  z-index: 6;
}

.command-bar {
  display: grid;
  grid-template-columns: minmax(170px, 1fr) minmax(180px, 220px) minmax(180px, 220px) auto auto;
  gap: 12px;
  align-items: center;
}

.command-copy strong {
  display: block;
  color: #1d1d1f;
  font-size: 18px;
  font-weight: 700;
  letter-spacing: -0.02em;
  white-space: nowrap;
}

.command-input,
.command-select {
  width: 100%;
}

.command-input.wide {
  min-width: 260px;
}

.command-bar :deep(.el-input__wrapper),
.command-bar :deep(.el-select__wrapper) {
  min-height: 44px;
  border: none;
  border-radius: 12px;
  background: #f5f5f7;
  box-shadow: none;
  transition: background 0.2s ease, box-shadow 0.2s ease, transform 0.2s ease;
}

.command-bar :deep(.el-input__wrapper.is-focus),
.command-bar :deep(.el-select__wrapper.is-focused) {
  background: #ffffff;
  box-shadow: 0 0 0 2px #1d1d1f inset, 0 4px 12px rgba(0, 0, 0, 0.05);
}

.soft-action-button {
  height: 44px;
  border: none;
  border-radius: 999px;
  background: #f5f5f7;
  color: #1d1d1f;
  font-weight: 700;
  box-shadow: none;
}

.soft-action-button:hover {
  background: #ffffff;
  color: #007aff;
  box-shadow: 0 8px 20px rgba(0, 0, 0, 0.055);
}

.master-call-button {
  height: 46px;
  padding: 0 24px;
  border: none;
  border-radius: 999px;
  background: #1d1d1f;
  color: #ffffff;
  font-weight: 700;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.18), 0 12px 26px rgba(29, 29, 31, 0.16);
  transition: transform 0.18s ease, box-shadow 0.18s ease, background 0.18s ease;
}

.master-call-button:hover,
.master-call-button:focus {
  background: #007aff;
  color: #ffffff;
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.2), 0 14px 28px rgba(0, 122, 255, 0.22);
}

.master-call-button:active {
  transform: scale(0.98);
}

.wallet-head,
.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}

.medical-id-panel {
  background:
    radial-gradient(circle at top right, rgba(52, 199, 89, 0.12), transparent 32%),
    linear-gradient(135deg, rgba(248, 255, 252, 0.96) 0%, #ffffff 42%, rgba(246, 251, 255, 0.96) 100%);
}

.active-session,
.queue-count {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  flex: 0 0 auto;
  padding: 7px 12px;
  border-radius: 999px;
  background: rgba(245, 245, 247, 0.88);
  color: #6e6e73;
  font-size: 12px;
  font-weight: 700;
}

.active-session i {
  width: 8px;
  height: 8px;
  border-radius: 999px;
  background: #34c759;
  box-shadow: 0 0 0 rgba(52, 199, 89, 0.38);
  animation: clinicalPulse 1.8s ease-out infinite;
}

.medical-id-panel :deep(.patient-summary) {
  border: none;
  border-radius: 24px;
  background:
    linear-gradient(135deg, rgba(255, 255, 255, 0.74), rgba(245, 255, 250, 0.78)),
    radial-gradient(circle at 92% 12%, rgba(0, 122, 255, 0.09), transparent 28%);
  box-shadow: 0 12px 32px rgba(0, 0, 0, 0.04);
  backdrop-filter: blur(24px) saturate(180%);
}

.medical-id-panel :deep(.patient-summary h3) {
  color: #1d1d1f;
  font-size: 28px;
  font-weight: 800;
  letter-spacing: -0.04em;
}

.medical-id-panel :deep(.patient-summary p),
.medical-id-panel :deep(.patient-summary-grid span) {
  color: #86868b;
}

.medical-id-panel :deep(.patient-summary-grid div) {
  border: none;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.68);
}

.clinical-descriptions {
  overflow: hidden;
  border-radius: 16px;
}

.clinical-descriptions :deep(.el-descriptions__body) {
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.66);
}

.clinical-descriptions :deep(.el-descriptions__cell) {
  border: none !important;
  background: transparent !important;
}

.clinical-descriptions :deep(.el-descriptions__label) {
  color: #86868b;
  font-size: 12px;
  font-weight: 700;
}

.clinical-descriptions :deep(.el-descriptions__content) {
  color: #1d1d1f;
  font-weight: 700;
}

.queue-panel :deep(.el-table) {
  overflow: hidden;
  border: none;
  border-radius: 18px;
  background: transparent;
  --el-table-bg-color: transparent;
  --el-table-tr-bg-color: transparent;
  --el-table-header-bg-color: transparent;
  --el-table-border-color: transparent;
  --el-table-row-hover-bg-color: #f8f8fa;
}

.queue-panel :deep(.el-table__inner-wrapper::before),
.queue-panel :deep(.el-table__border-left-patch),
.queue-panel :deep(.el-table::before),
.queue-panel :deep(.el-table::after) {
  display: none;
}

.queue-panel :deep(.el-table__body),
.queue-panel :deep(.el-table__header),
.queue-panel :deep(.el-table__footer),
.queue-panel :deep(.el-table tr),
.queue-panel :deep(.el-table th.el-table__cell),
.queue-panel :deep(.el-table td.el-table__cell) {
  background: transparent;
}

.queue-panel :deep(.el-table th.el-table__cell) {
  border-right: none !important;
  border-bottom: 1px solid rgba(0, 0, 0, 0.035) !important;
  color: #86868b;
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0.04em;
  text-transform: uppercase;
}

.queue-panel :deep(.el-table td.el-table__cell) {
  border-right: none !important;
  border-bottom: 1px solid rgba(0, 0, 0, 0.03) !important;
  color: #1d1d1f;
  font-weight: 600;
}

.queue-panel :deep(.el-table__row) {
  transition: background-color 0.18s ease, box-shadow 0.18s ease;
}

.queue-panel :deep(.el-table__row:hover) {
  background: #f8f8fa;
  box-shadow: inset 0 0 0 1px rgba(0, 0, 0, 0.018);
}

.queue-panel :deep(.el-table td.el-table__cell.telemetry-cell),
.queue-panel :deep(.el-table td.el-table__cell.telemetry-cell .cell) {
  color: #86868b;
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}

.queue-panel :deep(.el-button) {
  border-radius: 999px;
  font-weight: 700;
}

.patient-ticket-name {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  color: #1d1d1f;
  font-weight: 700;
  white-space: nowrap;
}

.status-dot {
  width: 7px;
  height: 7px;
  border-radius: 999px;
  background: #8e8e93;
  flex: 0 0 auto;
}

.status-dot.is-success {
  background: #34c759;
  box-shadow: 0 0 0 4px rgba(52, 199, 89, 0.18);
  animation: clinicalPulse 1.8s ease-out infinite;
}

.status-dot.is-waiting {
  background: #ff9f0a;
  box-shadow: 0 0 0 3px rgba(255, 159, 10, 0.14);
}

.status-dot.is-warning {
  background: #ffcc00;
  box-shadow: 0 0 0 3px rgba(255, 204, 0, 0.18);
}

.status-dot.is-muted {
  background: #c7c7cc;
}

.status-dot.is-info {
  background: #007aff;
  box-shadow: 0 0 0 3px rgba(0, 122, 255, 0.12);
}

.status-text {
  color: #86868b;
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0.02em;
}

.command-cell {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  width: 100%;
}

.row-primary-command {
  min-width: 72px;
  height: 32px;
  padding: 0 15px;
  border: none;
  border-radius: 999px;
  background: #1d1d1f;
  color: #ffffff;
  font-weight: 800;
  box-shadow: 0 8px 18px rgba(29, 29, 31, 0.12), inset 0 1px 0 rgba(255, 255, 255, 0.16);
  transition: transform 0.16s ease, background 0.16s ease, box-shadow 0.16s ease;
}

.row-primary-command:hover,
.row-primary-command:focus {
  background: #007aff;
  color: #ffffff;
  box-shadow: 0 9px 20px rgba(0, 122, 255, 0.18), inset 0 1px 0 rgba(255, 255, 255, 0.2);
}

.row-primary-command:active {
  transform: scale(0.97);
}

.more-command-button {
  width: 32px;
  height: 32px;
  border: none;
  background: #f5f5f7;
  color: #6e6e73;
  box-shadow: none;
}

.more-command-button:hover,
.more-command-button:focus {
  background: #ffffff;
  color: #1d1d1f;
  box-shadow: 0 8px 18px rgba(0, 0, 0, 0.06);
}

.evidence-panel {
  background: rgba(255, 255, 255, 0.86);
}

.evidence-alert + .evidence-alert {
  margin-top: 8px;
}

.drawer-studio {
  padding: 6px;
}

.mt-12 {
  margin-top: 12px;
}

@keyframes clinicalPulse {
  0% {
    box-shadow: 0 0 0 0 rgba(52, 199, 89, 0.38);
  }
  70% {
    box-shadow: 0 0 0 8px rgba(52, 199, 89, 0);
  }
  100% {
    box-shadow: 0 0 0 0 rgba(52, 199, 89, 0);
  }
}

:global(.clinical-command-popper.el-popper) {
  overflow: hidden;
  border: 1px solid rgba(255, 255, 255, 0.78) !important;
  border-radius: 14px !important;
  background: rgba(255, 255, 255, 0.72) !important;
  box-shadow: 0 10px 40px rgba(0, 0, 0, 0.1) !important;
  backdrop-filter: blur(20px) saturate(180%);
}

:global(.clinical-command-popper .el-dropdown-menu) {
  padding: 6px;
  background: transparent;
}

:global(.clinical-command-popper .el-dropdown-menu__item) {
  gap: 8px;
  min-width: 132px;
  border-radius: 10px;
  color: #1d1d1f;
  font-weight: 700;
}

:global(.clinical-command-popper .el-dropdown-menu__item:not(.is-disabled):focus),
:global(.clinical-command-popper .el-dropdown-menu__item:not(.is-disabled):hover) {
  background: rgba(0, 122, 255, 0.09);
  color: #007aff;
}

:global(.clinical-command-popper .el-popper__arrow) {
  display: none;
}

@media (max-width: 1280px) {
  .command-bar {
    grid-template-columns: 1fr 1fr;
  }

  .command-copy,
  .master-call-button {
    grid-column: span 2;
  }
}

@media (max-width: 760px) {
  .doctor-studio .section {
    padding: 18px;
  }

  .command-bar,
  .doctor-telemetry {
    grid-template-columns: 1fr;
  }

  .command-copy,
  .master-call-button {
    grid-column: auto;
  }

  .wallet-head,
  .panel-head {
    align-items: flex-start;
    flex-direction: column;
  }
}
</style>
