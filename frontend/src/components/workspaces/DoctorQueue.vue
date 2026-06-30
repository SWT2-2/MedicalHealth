<script setup lang="ts">
import { computed, onMounted, reactive, ref, watch } from "vue";
import { Bell, Check, Close, Document, Phone, Refresh, Search, User } from "@element-plus/icons-vue";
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
  <div class="page">
    <template v-if="!isVisitRecords">
      <section class="metrics">
        <div class="metric">
          <span class="muted">今日已看诊</span>
          <strong>{{ workflow.visitCase ? 1 : 0 }}</strong>
        </div>
        <div class="metric">
          <span class="muted">当前排队</span>
          <strong>{{ workflow.queue.length }}</strong>
        </div>
        <div class="metric">
          <span class="muted">当前挂号</span>
          <strong>{{ workflow.registration?.registrationNo || '-' }}</strong>
        </div>
        <div class="metric">
          <span class="muted">就诊单</span>
          <strong>{{ workflow.visitCase?.visitNo || '-' }}</strong>
        </div>
      </section>

      <section class="surface section">
        <div class="toolbar">
          <el-input placeholder="请输入患者病历号" style="max-width: 220px" />
          <el-input v-model="workflow.patient.realName" placeholder="请输入患者姓名" style="max-width: 220px" />
          <el-button :icon="Refresh" :loading="workflow.busy" :disabled="Boolean(queueAction)" @click="refreshAll">查询</el-button>
          <el-button :icon="Phone" type="primary" :loading="queueAction === 'call-accept-next' || workflow.busy" :disabled="Boolean(queueAction) || workflow.busy" @click="callAndAccept()">叫号并接诊</el-button>
        </div>
      </section>

      <section class="surface section">
        <h2 class="section-title">患者信息</h2>
        <PatientSummary />
        <el-descriptions class="mt-12" :column="4" border>
          <el-descriptions-item label="当前科室">{{ workflow.visitCase?.departmentName || workflow.registration?.departmentName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="接诊医生">{{ workflow.visitCase?.doctorName || workflow.registration?.doctorName || '-' }}</el-descriptions-item>
          <el-descriptions-item label="预约日期">{{ workflow.visitCase?.appointmentDate || workflow.registration?.appointmentDate || '-' }}</el-descriptions-item>
          <el-descriptions-item label="就诊状态">{{ queueStatusText(currentQueueStatus) }}</el-descriptions-item>
        </el-descriptions>
      </section>

      <section class="surface section">
        <h2 class="section-title">候诊队列</h2>
        <DataTable
          :rows="workflow.queue"
          :columns="[
            { prop: 'ticketNo', label: '排队号', width: 150 },
            { prop: 'patientName', label: '患者', width: 130 },
            { prop: 'patientId', label: '患者ID', width: 100 },
            { prop: 'departmentName', label: '科室', width: 120 },
            { prop: 'doctorName', label: '医生', width: 120 },
            { prop: 'appointmentDate', label: '日期' },
            { prop: 'registrationId', label: '挂号单' }
          ]"
        >
          <el-table-column label="状态" width="120">
            <template #default="{ row }">
              <el-tag :type="row.status === 'SKIPPED' ? 'warning' : row.status === 'IN_CONSULTATION' ? 'success' : 'info'">
                {{ queueStatusText(row.status) }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="异常/终态操作" width="390" fixed="right">
            <template #default="{ row }">
              <el-button size="small" :icon="Bell" :loading="queueAction === `call-${row.id}`" :disabled="Boolean(queueAction) || workflow.busy || row.status !== 'WAITING'" @click="callTicket(row)">叫号</el-button>
              <el-button size="small" :icon="Close" type="warning" :loading="queueAction === `skip-${row.id}`" :disabled="Boolean(queueAction) || workflow.busy || row.status !== 'CALLED'" @click="skipTicket(row)">跳过</el-button>
              <el-button size="small" :icon="Bell" :loading="queueAction === `recall-${row.id}`" :disabled="Boolean(queueAction) || workflow.busy || row.status !== 'SKIPPED'" @click="recallTicket(row)">重叫</el-button>
              <el-button size="small" :icon="User" type="primary" :loading="queueAction === `accept-${row.id}`" :disabled="Boolean(queueAction) || workflow.busy || row.status !== 'CALLED'" @click="acceptTicket(row)">接诊</el-button>
              <el-button size="small" :icon="Document" :loading="queueAction === `resume-${row.id}`" :disabled="Boolean(queueAction) || workflow.busy || row.status !== 'IN_CONSULTATION'" @click="resumeTicket(row)">接续</el-button>
              <el-button size="small" :icon="Check" type="success" :loading="queueAction === `complete-${row.id}`" :disabled="Boolean(queueAction) || workflow.busy || row.status !== 'IN_CONSULTATION'" @click="completeTicket(row)">完成</el-button>
            </template>
          </el-table-column>
        </DataTable>
      </section>

      <section v-if="queueEvidence.length" class="surface section">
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

      <section class="surface section">
        <h2 class="section-title">挂号患者列表</h2>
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
          <el-table-column label="操作" width="170">
            <template #default="{ row }">
              <el-button size="small" :icon="User" type="primary" :loading="queueAction === `accept-registration-${row.id}`" :disabled="Boolean(queueAction) || workflow.busy || !canAcceptRegistration(row)" @click="callAndAccept(row)">接诊</el-button>
            </template>
          </el-table-column>
        </DataTable>
      </section>
    </template>

    <template v-else>
      <section class="metrics">
        <div class="metric">
          <span class="muted">就诊记录</span>
          <strong>{{ workflow.visitOverviews.length }}</strong>
        </div>
        <div class="metric">
          <span class="muted">已写初诊</span>
          <strong>{{ workflow.visitOverviews.filter((item: any) => item.hasInitialConsultation).length }}</strong>
        </div>
        <div class="metric">
          <span class="muted">已下医嘱</span>
          <strong>{{ workflow.visitOverviews.filter((item: any) => item.orderCount > 0).length }}</strong>
        </div>
        <div class="metric">
          <span class="muted">当前选中</span>
          <strong>{{ workflow.visitCase?.visitNo || '-' }}</strong>
        </div>
      </section>

      <section class="surface section">
        <div class="toolbar">
          <el-input v-model="filters.patientKeyword" :prefix-icon="Search" placeholder="患者ID / 姓名 / 就诊单" style="max-width: 260px" clearable />
          <el-select v-model="filters.status" placeholder="就诊状态" style="max-width: 180px" clearable>
            <el-option label="候诊" value="WAITING" />
            <el-option label="医嘱已确认" value="ORDER_CONFIRMED" />
            <el-option label="已归档" value="ARCHIVED" />
          </el-select>
          <el-button :icon="Refresh" :loading="workflow.busy" @click="refreshAll">刷新</el-button>
        </div>
      </section>

      <section class="surface section">
        <h2 class="section-title">看诊记录</h2>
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
        <div class="page" v-if="currentVisit">
          <section class="surface section">
            <h2 class="section-title">就诊信息</h2>
            <el-descriptions :column="3" border>
              <el-descriptions-item label="就诊单">{{ currentVisit.visitNo }}</el-descriptions-item>
              <el-descriptions-item label="患者ID">{{ currentVisit.patientId }}</el-descriptions-item>
              <el-descriptions-item label="状态">{{ currentVisit.status }}</el-descriptions-item>
              <el-descriptions-item label="科室">{{ currentVisit.departmentName }}</el-descriptions-item>
              <el-descriptions-item label="医生">{{ currentVisit.doctorName }}</el-descriptions-item>
              <el-descriptions-item label="日期">{{ currentVisit.appointmentDate }}</el-descriptions-item>
            </el-descriptions>
          </section>

          <section class="surface section">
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
            <div class="surface section">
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
            <div class="surface section">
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
.evidence-alert + .evidence-alert {
  margin-top: 8px;
}
</style>

<style scoped>
.mt-12 {
  margin-top: 12px;
}
</style>
