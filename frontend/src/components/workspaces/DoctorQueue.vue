<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import dayjs from "dayjs";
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
  recordKeyword: "",
  patientKeyword: "",
  queryDate: dayjs().format("YYYY-MM-DD"),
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
const visitStatusMap: Record<string, string> = {
  WAITING: "候诊中",
  ORDER_CONFIRMED: "医嘱已确认",
  ARCHIVED: "已归档",
  IN_CONSULTATION: "接诊中",
  COMPLETED: "已完成",
  FINISHED: "已完成"
};

const isVisitRecords = computed(() => props.mode === "doctor-visit-records");
const activeQueue = computed(() => workflow.queue.filter((item: any) => {
  const status = String(item.status || "").toUpperCase();
  return ["WAITING", "CALLED", "SKIPPED", "IN_CONSULTATION"].includes(status);
}));
const filteredQueue = computed(() => {
  const recordKeyword = filters.recordKeyword.trim().toLowerCase();
  const patientKeyword = filters.patientKeyword.trim().toLowerCase();
  return activeQueue.value.filter((item: any) => {
    const recordTargets = [
      item.recordNo,
      item.patientNo,
      item.patientId,
      item.registrationNo,
      item.registrationId,
      item.ticketNo,
      item.no
    ].map((value) => String(value || "").toLowerCase());
    const patientTargets = [
      item.patientName,
      item.patient,
      item.patientId,
      item.registrationNo,
      item.ticketNo,
      item.no
    ].map((value) => String(value || "").toLowerCase());
    const matchesRecord = !recordKeyword || recordTargets.some((value) => value.includes(recordKeyword));
    const matchesPatient = !patientKeyword || patientTargets.some((value) => value.includes(patientKeyword));
    return matchesRecord && matchesPatient;
  });
});
const queueStats = computed(() => {
  const stats = {
    waiting: 0,
    called: 0,
    inConsultation: 0,
    finished: 0
  };
  workflow.queue.forEach((item: any) => {
    const status = String(item.status || "").toUpperCase();
    if (status === "WAITING") stats.waiting += 1;
    if (status === "CALLED" || status === "SKIPPED") stats.called += 1;
    if (status === "IN_CONSULTATION") stats.inConsultation += 1;
    if (["DONE", "FINISHED", "COMPLETED"].includes(status)) stats.finished += 1;
  });
  return stats;
});
const isViewingToday = computed(() => filters.queryDate === dayjs().format("YYYY-MM-DD"));
const completedVisitMetric = computed(() => queueStats.value.finished);
const currentRegistrationMetric = computed(() => {
  const value = registrationDisplayNo(workflow.registration?.registrationNo || currentDoctorTicket.value?.registrationNo, currentDoctorTicket.value?.registrationId);
  return value ? shortBusinessNo(value) : "-";
});
const currentVisitMetric = computed(() => workflow.visitCase?.visitNo ? "已建立" : "-");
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
const currentDoctorTicket = computed(() => workflow.queue.find((item: any) => {
  const currentRegistrationId = workflow.visitCase?.registrationId || workflow.registration?.id || workflow.queueTicket?.registrationId;
  return currentRegistrationId && Number(item.registrationId || 0) === Number(currentRegistrationId);
}) || workflow.queue.find((item: any) => {
  const currentTicketId = workflow.queueTicket?.id;
  return currentTicketId && Number(item.id || 0) === Number(currentTicketId);
}) || workflow.queue.find((item: any) => {
  const status = String(item.status || "").toUpperCase();
  return status === "IN_CONSULTATION";
}) || (String(workflow.queueTicket?.status || "").toUpperCase() === "IN_CONSULTATION" ? workflow.queueTicket : undefined));
const currentDoctorPatient = computed(() => {
  if (workflow.visitCase?.patientId) {
    return {
      patientId: workflow.visitCase.patientId,
      realName: workflow.visitCase.patientName || workflow.patient.realName,
      recordNo: `P${workflow.visitCase.patientId}`,
      phone: workflow.patient.patientId === workflow.visitCase.patientId ? workflow.patient.phone : "",
      gender: workflow.patient.patientId === workflow.visitCase.patientId ? workflow.patient.gender : undefined,
      birthDate: workflow.patient.patientId === workflow.visitCase.patientId ? workflow.patient.birthDate : "",
      age: workflow.patient.patientId === workflow.visitCase.patientId ? workflow.patient.age : undefined
    };
  }
  const activeTicket = currentDoctorTicket.value;
  if (!activeTicket?.patientId) return null;
  return {
    patientId: Number(activeTicket.patientId),
    realName: activeTicket.patientName || activeTicket.patient || "",
    recordNo: `P${activeTicket.patientId}`,
    phone: workflow.patient.patientId === Number(activeTicket.patientId) ? workflow.patient.phone : "",
    gender: workflow.patient.patientId === Number(activeTicket.patientId) ? workflow.patient.gender : undefined,
    birthDate: workflow.patient.patientId === Number(activeTicket.patientId) ? workflow.patient.birthDate : "",
    age: workflow.patient.patientId === Number(activeTicket.patientId) ? workflow.patient.age : undefined
  };
});
const currentQueueStatus = computed(() => {
  const currentRegistrationId = workflow.registration?.id || workflow.visitCase?.registrationId;
  const ticket = workflow.queueTicket
    || workflow.queue.find((item: any) => Number(item.registrationId) === Number(currentRegistrationId))
    || currentDoctorTicket.value;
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

function shortBusinessNo(value: unknown) {
  const text = String(value || "").trim();
  if (!text) return "-";
  if (text.length <= 12) return text;
  return `${text.slice(0, 4)}…${text.slice(-4)}`;
}

function registrationDisplayNo(registrationNo?: unknown, registrationId?: unknown) {
  const no = String(registrationNo || "").trim();
  if (no) return no;
  const id = String(registrationId || "").trim();
  return id ? `REG-${id}` : "-";
}

function hasActiveQueue(tickets: any[]) {
  return tickets.some((item: any) => {
    const status = String(item.status || "").toUpperCase();
    return ["IN_CONSULTATION", "CALLED", "WAITING", "SKIPPED"].includes(status);
  });
}

async function restoreNearbyActiveQueue(requestedDate: string) {
  const base = dayjs(requestedDate || dayjs().format("YYYY-MM-DD"));
  const offsets = [
    ...Array.from({ length: 14 }, (_, index) => -(index + 1)),
    ...Array.from({ length: 14 }, (_, index) => index + 1)
  ];
  for (const offset of offsets) {
    const candidateDate = base.add(offset, "day").format("YYYY-MM-DD");
    await workflow.refreshQueue({ appointmentDate: candidateDate });
    if (hasActiveQueue(workflow.queue)) {
      filters.queryDate = candidateDate;
      await workflow.restoreActiveDoctorVisit({ appointmentDate: candidateDate });
      return candidateDate;
    }
  }
  await workflow.refreshQueue({ appointmentDate: requestedDate });
  return "";
}

async function refreshAll(allowDateFallback = false) {
  if (isVisitRecords.value) {
    await workflow.loadDoctorVisitOverviews();
  } else {
    const requestedDate = filters.queryDate || dayjs().format("YYYY-MM-DD");
    await workflow.restoreActiveDoctorVisit({ appointmentDate: requestedDate });
    if (allowDateFallback && !workflow.queue.length) {
      const fallbackDate = await restoreNearbyActiveQueue(requestedDate);
      if (fallbackDate) {
        ElMessage.info(`今天暂无候诊数据，已切换到未完成接诊日期 ${fallbackDate}`);
      }
    }
  }
}

async function queryQueue() {
  await refreshAll();
  if (!workflow.queue.length) {
    ElMessage.info(`当前登录医生在 ${filters.queryDate || dayjs().format("YYYY-MM-DD")} 暂无候诊患者`);
    return;
  }
  if (!filteredQueue.value.length) {
    ElMessage.info("已刷新队列，但未找到匹配患者");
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

function visitStatusText(status?: string) {
  return visitStatusMap[status || ""] || status || "-";
}

function pushQueueEvidence(message: string) {
  queueEvidence.value = [`${new Date().toLocaleTimeString()} ${message}`, ...queueEvidence.value].slice(0, 8);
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

onMounted(() => refreshAll(true));
watch(() => props.mode, () => refreshAll(true));
</script>

<template>
  <div class="page doctor-studio">
    <template v-if="!isVisitRecords">
      <section class="metrics doctor-telemetry">
        <div class="metric">
          <span class="muted">{{ isViewingToday ? '今日已看诊' : '所选日期已看诊' }}</span>
          <strong :class="metricValueClass(completedVisitMetric)" :title="String(completedVisitMetric)">{{ completedVisitMetric }}</strong>
        </div>
        <div class="metric">
          <span class="muted">待处理队列</span>
          <strong :class="metricValueClass(activeQueue.length)" :title="String(activeQueue.length)">{{ activeQueue.length }}</strong>
        </div>
        <div class="metric">
          <span class="muted">当前挂号</span>
          <strong :class="metricValueClass(currentRegistrationMetric)" :title="String(workflow.registration?.registrationNo || currentDoctorTicket?.registrationNo || '-')">{{ currentRegistrationMetric }}</strong>
        </div>
        <div class="metric">
          <span class="muted">就诊单</span>
          <strong :class="metricValueClass(currentVisitMetric)" :title="String(workflow.visitCase?.visitNo || '-')">{{ currentVisitMetric }}</strong>
        </div>
      </section>

      <section class="surface section command-panel">
        <div class="toolbar command-bar">
          <div class="command-copy">
            <span>候诊操作</span>
            <strong>候诊接诊指挥台</strong>
          </div>
          <el-input
            v-model="filters.recordKeyword"
            class="command-input"
            clearable
            placeholder="请输入患者病历号"
            @keyup.enter="queryQueue"
          />
          <el-input
            v-model="filters.patientKeyword"
            class="command-input"
            clearable
            placeholder="请输入患者姓名"
            @keyup.enter="queryQueue"
          />
          <el-date-picker
            v-model="filters.queryDate"
            class="command-input"
            clearable
            value-format="YYYY-MM-DD"
            type="date"
            placeholder="请选择日期"
            @change="queryQueue"
          />
          <el-button class="soft-action-button" :icon="Refresh" :loading="workflow.busy" :disabled="Boolean(queueAction)" @click="queryQueue">查询</el-button>
          <el-button class="master-call-button" :icon="Phone" type="primary" :loading="queueAction === 'call-accept-next' || workflow.busy" :disabled="Boolean(queueAction) || workflow.busy" @click="callAndAccept()">叫号并接诊</el-button>
        </div>
      </section>

      <section class="surface section medical-id-panel">
        <div class="wallet-head">
          <div>
            <span class="panel-eyebrow">当前患者</span>
            <h2 class="section-title">患者信息</h2>
          </div>
          <span class="active-session" :class="{ 'is-empty': !currentDoctorPatient }"><i></i> {{ currentDoctorPatient ? '接诊会话中' : '等待接诊' }}</span>
        </div>
        <PatientSummary
          :patient="currentDoctorPatient"
          :fallback-to-workflow="false"
          empty-title="未选择患者"
          empty-meta="请先从候诊队列叫号或接诊患者"
        />
        <div v-if="currentDoctorTicket" class="current-patient-actions">
          <el-button
            class="soft-action-button"
            :icon="Document"
            :loading="queueAction === `resume-${currentDoctorTicket.id}`"
            :disabled="Boolean(queueAction) || workflow.busy"
            @click="resumeTicket(currentDoctorTicket)"
          >
            接续诊疗
          </el-button>
          <el-button
            class="row-primary-command"
            :icon="Check"
            :loading="queueAction === `complete-${currentDoctorTicket.id}`"
            :disabled="Boolean(queueAction) || workflow.busy"
            @click="completeTicket(currentDoctorTicket)"
          >
            完成就诊
          </el-button>
        </div>
        <el-descriptions class="mt-12 clinical-descriptions" :column="4">
          <el-descriptions-item label="当前科室">{{ workflow.visitCase?.departmentName || workflow.registration?.departmentName || currentDoctorTicket?.departmentName || currentDoctorTicket?.department || '-' }}</el-descriptions-item>
          <el-descriptions-item label="接诊医生">{{ workflow.visitCase?.doctorName || workflow.registration?.doctorName || currentDoctorTicket?.doctorName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="预约日期">{{ workflow.visitCase?.appointmentDate || workflow.registration?.appointmentDate || currentDoctorTicket?.appointmentDate || '-' }}</el-descriptions-item>
          <el-descriptions-item label="就诊状态">{{ queueStatusText(currentQueueStatus) }}</el-descriptions-item>
        </el-descriptions>
      </section>

      <section class="surface section queue-panel">
        <div class="panel-head">
          <div>
            <span class="panel-eyebrow">实时队列</span>
            <h2 class="section-title">候诊队列</h2>
          </div>
          <span class="queue-count">{{ filteredQueue.length }} / {{ activeQueue.length }} 位待处理 · {{ filters.queryDate }}</span>
        </div>
        <el-table :data="filteredQueue" border stripe empty-text="暂无数据" class="full-width ticket-table">
          <el-table-column prop="ticketNo" label="排队号" width="150" class-name="telemetry-cell" show-overflow-tooltip />
          <el-table-column label="患者" width="150">
            <template #default="{ row }">
              <span class="patient-ticket-name">
                <i class="status-dot" :class="queueStatusClass(row.status)"></i>
                {{ row.patientName || '-' }}
              </span>
            </template>
          </el-table-column>
          <el-table-column prop="departmentName" label="科室" width="120" show-overflow-tooltip />
          <el-table-column label="挂号单" class-name="telemetry-cell" show-overflow-tooltip>
            <template #default="{ row }">
              {{ registrationDisplayNo(row.registrationNo, row.registrationId) }}
            </template>
          </el-table-column>
          <el-table-column label="状态" width="120">
            <template #default="{ row }">
              <span class="status-text">{{ queueStatusText(row.status) }}</span>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="188" fixed="right" align="right">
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

      <section class="surface section queue-brief-panel">
        <div class="panel-head">
          <div>
            <span class="panel-eyebrow">队列说明</span>
            <h2 class="section-title">{{ isViewingToday ? '今日候诊挂号' : '所选日期候诊挂号' }}</h2>
          </div>
          <span class="queue-count">{{ workflow.queue.length }} 张已进入候诊的挂号单</span>
        </div>
        <div class="queue-brief-grid">
          <div class="queue-brief-item">
            <span>待叫号</span>
            <strong>{{ queueStats.waiting }}</strong>
          </div>
          <div class="queue-brief-item">
            <span>已叫号/待处理</span>
            <strong>{{ queueStats.called }}</strong>
          </div>
          <div class="queue-brief-item">
            <span>接诊中</span>
            <strong>{{ queueStats.inConsultation }}</strong>
          </div>
          <div class="queue-brief-item">
            <span>已完成</span>
            <strong>{{ queueStats.finished }}</strong>
          </div>
        </div>
        <p class="queue-brief-note">
          这里统计的是已缴费并进入候诊流程的挂号单。未缴费、已取消或未进入队列的挂号记录不在医生接诊队列中展示。
        </p>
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
            <span>病案检索</span>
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
            <span class="panel-eyebrow">就诊记录</span>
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
            { prop: 'diagnosisCount', label: '诊断数', width: 90 },
            { prop: 'orderCount', label: '医嘱数', width: 90 }
          ]"
        >
          <el-table-column label="状态" width="120">
            <template #default="{ row }">
              {{ visitStatusText(row.status) }}
            </template>
          </el-table-column>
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
              <el-descriptions-item label="状态">{{ visitStatusText(currentVisit.status) }}</el-descriptions-item>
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
  letter-spacing: 0;
}

.panel-eyebrow,
.command-copy span {
  display: block;
  margin-bottom: 5px;
  color: #86868b;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0;
}

.doctor-telemetry {
  gap: 16px;
}

.doctor-telemetry .metric {
  position: relative;
  min-width: 0;
  min-height: 118px;
  padding: 22px 54px 22px 24px;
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
  letter-spacing: 0;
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
  letter-spacing: 0;
  line-height: 1.04;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.doctor-telemetry .metric strong.is-medium {
  font-size: clamp(20px, 1.55vw, 26px);
}

.doctor-telemetry .metric strong.is-long {
  font-size: clamp(17px, 1.24vw, 21px);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-weight: 800;
  letter-spacing: 0;
}

.doctor-telemetry .metric strong.is-dense {
  font-size: clamp(11px, 0.78vw, 14px);
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-weight: 800;
  letter-spacing: 0;
}

.command-panel {
  position: sticky;
  top: 0;
  z-index: 6;
}

.command-bar {
  display: grid;
  grid-template-columns: minmax(176px, 1fr) minmax(164px, 210px) minmax(164px, 210px) minmax(160px, 198px) 96px 158px;
  gap: 12px;
  align-items: center;
}

.command-copy strong {
  display: block;
  color: #1d1d1f;
  font-size: 18px;
  font-weight: 700;
  letter-spacing: 0;
  white-space: nowrap;
}

.command-input,
.command-select {
  align-self: center;
  height: 44px;
  min-width: 0;
  width: 100%;
}

.command-bar :deep(.el-date-editor.el-input),
.command-bar :deep(.el-date-editor.el-input__wrapper),
.command-bar :deep(.el-button) {
  align-self: center;
  height: 44px;
  line-height: 44px;
  width: 100%;
}

.command-bar :deep(.el-button + .el-button) {
  margin-left: 0;
}

.command-input.wide {
  min-width: 260px;
}

.command-bar :deep(.el-input__wrapper),
.command-bar :deep(.el-select__wrapper) {
  align-items: center;
  height: 44px;
  min-height: 44px;
  border: none;
  border-radius: 12px;
  background: #f5f5f7;
  box-shadow: none;
  transition: background 0.2s ease, box-shadow 0.2s ease, transform 0.2s ease;
}

.command-bar :deep(.el-input__inner) {
  height: 100%;
  line-height: 44px;
}

.command-bar :deep(.el-input__prefix),
.command-bar :deep(.el-input__suffix) {
  align-items: center;
}

.command-bar :deep(.el-input__wrapper.is-focus),
.command-bar :deep(.el-select__wrapper.is-focused) {
  background: #ffffff;
  box-shadow: 0 0 0 1px rgba(29, 29, 31, 0.54) inset, 0 4px 12px rgba(0, 0, 0, 0.05);
}

.soft-action-button {
  min-width: 92px;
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
  min-width: 150px;
  height: 44px;
  padding: 0 18px;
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

.active-session.is-empty i {
  background: #c7c7cc;
  animation: none;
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
  letter-spacing: 0;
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

.current-patient-actions {
  display: flex;
  flex-wrap: wrap;
  justify-content: flex-end;
  gap: 10px;
  margin-top: 16px;
  padding-bottom: 2px;
}

.current-patient-actions .soft-action-button,
.current-patient-actions .row-primary-command {
  min-width: 116px;
  height: 38px;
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
  letter-spacing: 0;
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
  max-width: 100%;
  color: #1d1d1f;
  font-weight: 700;
  overflow: hidden;
  text-overflow: ellipsis;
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
  letter-spacing: 0;
}

.command-cell {
  display: inline-flex;
  align-items: center;
  justify-content: flex-end;
  gap: 8px;
  min-width: 0;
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

.queue-brief-panel {
  background:
    linear-gradient(135deg, rgba(248, 252, 255, 0.96), #ffffff 42%, rgba(249, 255, 251, 0.96));
}

.queue-brief-grid {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 12px;
}

.queue-brief-item {
  min-height: 96px;
  padding: 16px;
  border-radius: 16px;
  background: rgba(245, 245, 247, 0.86);
}

.queue-brief-item span {
  display: block;
  color: #6e6e73;
  font-size: 13px;
  font-weight: 700;
}

.queue-brief-item strong {
  display: block;
  margin-top: 12px;
  color: #1d1d1f;
  font-size: 30px;
  font-variant-numeric: tabular-nums;
  font-weight: 800;
  line-height: 1;
}

.queue-brief-note {
  margin: 14px 0 0;
  color: #6e6e73;
  font-size: 13px;
  line-height: 1.7;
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
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }

  .command-copy,
  .master-call-button {
    grid-column: span 2;
  }

  .soft-action-button {
    min-width: 0;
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

  .current-patient-actions {
    align-items: stretch;
    flex-direction: column;
  }

  .queue-brief-grid {
    grid-template-columns: 1fr 1fr;
  }
}
</style>
