<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import dayjs from "dayjs";
import { Refresh, Search, Tickets, Wallet } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { patientApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import PatientSummary from "../common/PatientSummary.vue";

const workflow = useWorkflowStore();
const today = dayjs().format("YYYY-MM-DD");
const currentSlot = Number(dayjs().format("HH")) < 12 ? "MORNING" : "AFTERNOON";
const fee = computed(() => workflow.selectedSchedule?.registrationFee || 0);
const scheduleScope = ref<"recommended" | "all">("recommended");
const departmentFilter = ref<number | undefined>();
const patientKeyword = ref("");
const patientMatches = ref<any[]>([]);
const patientSearchLoading = ref(false);
const recommendedDoctorIds = computed(() => new Set(
  (workflow.triage?.recommendedDoctors || [])
    .map((item: any) => Number(item.doctorProfileId))
    .filter(Boolean)
));
const departmentOptions = computed(() => {
  const map = new Map<number, string>();
  workflow.schedules.forEach((schedule) => map.set(schedule.departmentId, schedule.departmentName));
  return Array.from(map.entries()).map(([id, name]) => ({ id, name }));
});
const filteredSchedules = computed(() => workflow.schedules.filter((schedule) => {
  if (departmentFilter.value && schedule.departmentId !== departmentFilter.value) return false;
  return true;
}));

async function loadRecommendedSchedules() {
  scheduleScope.value = "recommended";
  departmentFilter.value = undefined;
  if (!workflow.triage) {
    ElMessage.warning("当前未关联患者端 AI 分诊结果，已改为显示全部号源");
    scheduleScope.value = "all";
    await workflow.loadSchedules(false);
    return;
  }
  await workflow.loadSchedules(true);
}

async function loadAllSchedules() {
  scheduleScope.value = "all";
  departmentFilter.value = undefined;
  await workflow.loadSchedules(false);
}

async function clearPatient() {
  workflow.resetPatient();
  patientKeyword.value = "";
  patientMatches.value = [];
  ElMessage.info("已清空当前窗口患者信息");
}

async function loadSchedulesForCurrentScope() {
  if (scheduleScope.value === "recommended") {
    await loadRecommendedSchedules();
  } else {
    await loadAllSchedules();
  }
}

async function createCashierRegistration() {
  try {
    if (!workflow.patient.realName.trim()) {
      ElMessage.warning("请先填写患者姓名");
      return;
    }
    if (!workflow.patient.phone.trim()) {
      ElMessage.warning("请填写患者手机号，用于建立或匹配患者档案");
      return;
    }
    if (!workflow.patient.idDocumentNo.trim()) {
      ElMessage.warning("请填写居民身份证号，用于窗口建档");
      return;
    }
    if (!workflow.selectedSchedule) {
      ElMessage.warning("请先读取并选择可用排班");
      return;
    }
    await ensureWindowPatientProfile();
    await ElMessageBox.confirm(
      `确认为 ${workflow.patient.realName} 挂 ${workflow.selectedSchedule.departmentName} / ${workflow.selectedSchedule.doctorName}，应收 ${fee.value.toFixed(2)} 元？`,
      "确认窗口挂号",
      { type: "warning", confirmButtonText: "确认挂号", cancelButtonText: "取消" }
    );
    await workflow.createRegistration(true);
  } catch (error) {
    if (error === "cancel") return;
    const message = error instanceof Error && error.message ? error.message : "窗口挂号失败";
    ElMessage.error(message);
  }
}

async function payRegistrationBill() {
  if (!workflow.registration?.chargeBillId) {
    ElMessage.warning("当前挂号未返回收费单，缴挂号费未就绪，请先完成挂号或到收费页查询");
    return;
  }
  await ElMessageBox.confirm(
    `确认收取挂号费 ${fee.value.toFixed(2)} 元？`,
    "确认缴挂号费",
    { type: "warning", confirmButtonText: "确认收费", cancelButtonText: "取消" }
  );
  const payment = await workflow.payBill(undefined, false);
  if (payment && workflow.registration) {
    workflow.registration = {
      ...workflow.registration,
      paymentStatus: "PAID"
    };
  }
}

function paymentStatusText(status?: string) {
  const map: Record<string, string> = {
    UNPAID: "待收费",
    PAID: "已收费",
    REFUNDING: "退费中",
    REFUNDED: "已退费",
    CANCELLED: "已取消"
  };
  return map[status || ""] || status || "-";
}

function patientLabel(profile: any) {
  return `${profile.realName || "未命名患者"} · ${profile.patientNo || "未生成病历号"} · ${profile.phone || "未留手机号"}`;
}

function selectPatient(profile: any) {
  workflow.applyPatientProfile(profile);
  patientKeyword.value = profile.realName || profile.phone || profile.patientNo || "";
  patientMatches.value = [];
  ElMessage.success(`已选中 ${patientLabel(profile)}`);
}

async function searchPatient() {
  const keyword = patientKeyword.value.trim();
  if (keyword.length < 2) {
    ElMessage.warning("请输入姓名、手机号或病历号，至少 2 个字符");
    return;
  }
  patientSearchLoading.value = true;
  try {
    patientMatches.value = await patientApi.search(keyword);
    if (!patientMatches.value.length) {
      ElMessage.info("未找到匹配患者，可填写资料后直接窗口建档挂号");
    }
  } finally {
    patientSearchLoading.value = false;
  }
}

async function ensureWindowPatientProfile() {
  if (workflow.patient.patientId) return;
  const profile = await patientApi.createWindowProfile(workflow.patient);
  workflow.applyPatientProfile(profile);
  ElMessage.success(`已确认患者档案：${patientLabel(profile)}`);
}

onMounted(async () => {
  if (!workflow.schedules.length) {
    scheduleScope.value = "all";
    await workflow.loadSchedules(false);
  }
});
</script>

<template>
  <div class="cashier-registration-page">
    <div class="grid-2 registration-grid">
      <section class="surface section registration-card patient-card">
        <div class="registration-section-head">
          <div>
            <span class="section-kicker">患者建档</span>
            <h2 class="section-title">基本信息</h2>
          </div>
        </div>
      <div class="patient-lookup">
        <el-input
          v-model="patientKeyword"
          clearable
          placeholder="输入姓名、手机号或病历号查找已建档患者"
          @keyup.enter="searchPatient"
        />
        <el-button :icon="Search" :loading="patientSearchLoading" @click="searchPatient">查找患者</el-button>
      </div>
      <div v-if="patientMatches.length" class="patient-match-list">
        <button
          v-for="profile in patientMatches"
          :key="profile.patientId"
          class="patient-match-item"
          type="button"
          @click="selectPatient(profile)"
        >
          <strong>{{ profile.realName }}</strong>
          <span>{{ profile.patientNo }} · {{ profile.phone }}</span>
        </button>
      </div>
      <el-form label-width="96px">
        <el-form-item label="病历号">
          <el-input v-model="workflow.patient.recordNo" />
        </el-form-item>
        <el-form-item label="姓名">
          <el-input v-model="workflow.patient.realName" />
        </el-form-item>
        <el-form-item label="手机号">
          <el-input v-model="workflow.patient.phone" />
        </el-form-item>
        <el-form-item label="性别">
          <el-radio-group v-model="workflow.patient.gender">
            <el-radio-button value="MALE">男</el-radio-button>
            <el-radio-button value="FEMALE">女</el-radio-button>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="出生日期">
          <el-date-picker v-model="workflow.patient.birthDate" value-format="YYYY-MM-DD" type="date" class="full-width" />
        </el-form-item>
        <el-form-item label="身份证号">
          <el-input v-model="workflow.patient.idDocumentNo" />
        </el-form-item>
        <el-form-item label="家庭住址">
          <el-input v-model="workflow.patient.address" />
        </el-form-item>
      </el-form>
    </section>

      <section class="surface section registration-card order-card">
        <div class="registration-section-head">
          <div>
            <span class="section-kicker">柜台挂号</span>
            <h2 class="section-title">挂号信息</h2>
          </div>
          <span class="fee-pill">应收 {{ fee.toFixed(2) }} 元</span>
        </div>
      <el-form label-width="96px">
        <el-form-item label="AI推荐">
          <el-tag v-if="workflow.triage?.departmentName" type="success">
            {{ workflow.triage.departmentName }}
          </el-tag>
          <el-tag v-else type="info">待分诊</el-tag>
        </el-form-item>
        <el-form-item label="看诊日期">
          <el-input :model-value="today" disabled />
        </el-form-item>
        <el-form-item label="午别">
          <el-input :model-value="currentSlot === 'MORNING' ? '上午' : '下午'" disabled />
        </el-form-item>
        <el-form-item label="挂号级别">
          <el-select model-value="普通号" class="full-width">
            <el-option label="普通号" value="普通号" />
          </el-select>
        </el-form-item>
        <el-form-item label="号源范围">
          <el-segmented
            v-model="scheduleScope"
            :options="[
              { label: '推荐号源', value: 'recommended' },
              { label: '全部号源', value: 'all' }
            ]"
            @change="scheduleScope === 'recommended' ? loadRecommendedSchedules() : loadAllSchedules()"
          />
        </el-form-item>
        <el-form-item v-if="scheduleScope === 'all'" label="挂号科室">
          <el-select v-model="departmentFilter" clearable class="full-width" placeholder="全部科室">
            <el-option v-for="department in departmentOptions" :key="department.id" :label="department.name" :value="department.id" />
          </el-select>
        </el-form-item>
        <el-form-item label="排班医生">
          <el-select v-model="workflow.selectedSchedule" value-key="scheduleId" class="full-width">
            <el-option
              v-for="schedule in filteredSchedules"
              :key="schedule.scheduleId"
              :label="`${schedule.departmentName} / ${schedule.doctorName} / ${schedule.scheduleDate} / 剩余${schedule.remainingQuota}${recommendedDoctorIds.has(schedule.doctorProfileId) ? ' / 推荐' : ''}`"
              :value="schedule"
            />
          </el-select>
        </el-form-item>
        <el-form-item label="应收金额">
          <el-input :model-value="fee.toFixed(2)" disabled>
            <template #append>元</template>
          </el-input>
        </el-form-item>
      </el-form>
        <div class="toolbar registration-actions">
        <el-button :icon="Refresh" @click="clearPatient">清空</el-button>
        <el-button :icon="Search" :loading="workflow.busy" @click="loadSchedulesForCurrentScope">读取排班</el-button>
        <el-button :icon="Tickets" type="primary" :loading="workflow.busy" @click="createCashierRegistration">挂号</el-button>
        <el-button :icon="Wallet" type="success" :loading="workflow.busy" :disabled="!workflow.registration?.chargeBillId" @click="payRegistrationBill">缴挂号费</el-button>
      </div>
    </section>
  </div>

    <section class="surface section registration-card current-patient-section">
      <div class="registration-section-head">
        <div>
          <span class="section-kicker">档案核对</span>
          <h2 class="section-title">当前患者</h2>
        </div>
      </div>
    <PatientSummary />
    <el-descriptions v-if="workflow.registration" :column="4" border class="registration-desc">
      <el-descriptions-item label="挂号单">{{ workflow.registration.registrationNo }}</el-descriptions-item>
      <el-descriptions-item label="科室">{{ workflow.registration.departmentName }}</el-descriptions-item>
      <el-descriptions-item label="医生">{{ workflow.registration.doctorName }}</el-descriptions-item>
      <el-descriptions-item label="支付">{{ paymentStatusText(workflow.registration.paymentStatus) }}</el-descriptions-item>
    </el-descriptions>
  </section>
  </div>
</template>

<style scoped>
.cashier-registration-page {
  display: grid;
  gap: 14px;
}

.registration-grid {
  align-items: start;
  grid-template-columns: minmax(360px, 0.95fr) minmax(420px, 1.05fr);
}

.registration-card {
  border-color: rgba(255, 255, 255, 0.94);
  border-radius: 24px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(250, 252, 253, 0.94));
  box-shadow: 0 14px 36px rgba(29, 49, 68, 0.055);
}

.patient-card {
  background:
    radial-gradient(circle at 0% 0%, rgba(10, 132, 255, 0.055), transparent 34%),
    linear-gradient(180deg, rgba(255, 255, 255, 0.98), rgba(250, 252, 253, 0.95));
}

.order-card {
  background:
    radial-gradient(circle at 100% 0%, rgba(52, 199, 89, 0.07), transparent 34%),
    linear-gradient(180deg, rgba(255, 255, 255, 0.98), rgba(250, 252, 253, 0.95));
}

.registration-section-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 14px;
  margin-bottom: 18px;
}

.registration-section-head .section-title {
  margin-bottom: 0;
}

.section-kicker {
  display: block;
  margin-bottom: 6px;
  color: #168267;
  font-size: 12px;
  font-weight: 850;
}

.fee-pill {
  flex: 0 0 auto;
  border: 1px solid rgba(52, 199, 89, 0.22);
  border-radius: 999px;
  background: rgba(52, 199, 89, 0.11);
  color: #248a3d;
  font-size: 13px;
  font-weight: 850;
  padding: 8px 12px;
}

.patient-lookup {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  gap: 10px;
  margin-bottom: 14px;
  padding: 12px;
  border: 1px solid rgba(206, 220, 230, 0.68);
  border-radius: 16px;
  background: rgba(247, 251, 253, 0.72);
}

.patient-lookup :deep(.el-button) {
  min-height: 42px;
  border-radius: 12px;
  font-weight: 800;
}

.patient-match-list {
  display: grid;
  gap: 8px;
  margin: -2px 0 14px;
}

.patient-match-item {
  appearance: none;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: 100%;
  min-height: 48px;
  padding: 10px 12px;
  border: 1px solid rgba(10, 132, 255, 0.16);
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.82);
  color: #1f2937;
  cursor: pointer;
  text-align: left;
  transition: border-color 0.16s ease, box-shadow 0.16s ease, transform 0.16s ease;
}

.patient-match-item:hover {
  border-color: rgba(10, 132, 255, 0.32);
  box-shadow: 0 10px 22px rgba(29, 49, 68, 0.055);
  transform: translateY(-1px);
}

.patient-match-item strong {
  font-size: 14px;
  font-weight: 850;
}

.patient-match-item span {
  color: #72808d;
  font-size: 12px;
}

.cashier-registration-page :deep(.el-form-item) {
  margin-bottom: 15px;
}

.cashier-registration-page :deep(.el-form-item__label) {
  color: #5f6f7a;
  font-weight: 750;
}

.cashier-registration-page :deep(.el-input__wrapper),
.cashier-registration-page :deep(.el-select__wrapper) {
  min-height: 42px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.82);
  box-shadow: 0 0 0 1px rgba(196, 211, 223, 0.78) inset;
}

.cashier-registration-page :deep(.el-input__wrapper:hover),
.cashier-registration-page :deep(.el-select__wrapper:hover) {
  box-shadow: 0 0 0 1px rgba(10, 132, 255, 0.22) inset;
}

.registration-actions {
  justify-content: flex-end;
  margin-top: 4px;
  padding-top: 16px;
  border-top: 1px solid rgba(15, 23, 42, 0.055);
}

.registration-actions :deep(.el-button) {
  margin-left: 0;
  min-width: 98px;
  min-height: 40px;
  border-radius: 12px;
  font-weight: 800;
}

.registration-desc {
  margin-top: 12px;
}

@media (max-width: 1180px) {
  .registration-grid {
    grid-template-columns: 1fr;
  }
}
</style>
