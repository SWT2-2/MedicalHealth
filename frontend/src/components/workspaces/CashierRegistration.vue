<script setup lang="ts">
import { computed, onMounted, ref } from "vue";
import dayjs from "dayjs";
import { Refresh, Search, Tickets, Wallet } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { useWorkflowStore } from "../../stores/workflow";
import PatientSummary from "../common/PatientSummary.vue";

const workflow = useWorkflowStore();
const today = dayjs().format("YYYY-MM-DD");
const currentSlot = Number(dayjs().format("HH")) < 12 ? "MORNING" : "AFTERNOON";
const fee = computed(() => workflow.selectedSchedule?.registrationFee || 0);
const scheduleScope = ref<"recommended" | "all">("recommended");
const departmentFilter = ref<number | undefined>();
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
  if (!workflow.patient.realName.trim()) {
    ElMessage.warning("请先填写患者姓名");
    return;
  }
  if (!workflow.patient.idDocumentNo.trim() && !workflow.patient.phone.trim()) {
    ElMessage.warning("请至少填写身份证号或手机号，用于建立/匹配患者");
    return;
  }
  if (!workflow.selectedSchedule) {
    ElMessage.warning("请先读取并选择可用排班");
    return;
  }
  await ElMessageBox.confirm(
    `确认为 ${workflow.patient.realName} 挂 ${workflow.selectedSchedule.departmentName} / ${workflow.selectedSchedule.doctorName}，应收 ${fee.value.toFixed(2)} 元？`,
    "确认窗口挂号",
    { type: "warning", confirmButtonText: "确认挂号", cancelButtonText: "取消" }
  );
  await workflow.createRegistration(true);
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
  await workflow.payBill(undefined, false);
}

onMounted(async () => {
  if (!workflow.schedules.length) {
    scheduleScope.value = "all";
    await workflow.loadSchedules(false);
  }
});
</script>

<template>
  <div class="grid-2">
    <section class="surface section">
      <h2 class="section-title">基本信息</h2>
      <el-form label-width="96px">
        <el-form-item label="病历号">
          <el-input v-model="workflow.patient.recordNo" />
        </el-form-item>
        <el-form-item label="姓名">
          <el-input v-model="workflow.patient.realName" />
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

    <section class="surface section">
      <h2 class="section-title">挂号信息</h2>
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
      <div class="toolbar">
        <el-button :icon="Refresh" @click="clearPatient">清空</el-button>
        <el-button :icon="Search" :loading="workflow.busy" @click="loadSchedulesForCurrentScope">读取排班</el-button>
        <el-button :icon="Tickets" type="primary" :loading="workflow.busy" @click="createCashierRegistration">挂号</el-button>
        <el-button :icon="Wallet" type="success" :loading="workflow.busy" :disabled="!workflow.registration?.chargeBillId" @click="payRegistrationBill">缴挂号费</el-button>
      </div>
    </section>
  </div>

  <section class="surface section">
    <h2 class="section-title">当前患者</h2>
    <PatientSummary />
    <el-descriptions v-if="workflow.registration" :column="4" border class="registration-desc">
      <el-descriptions-item label="挂号单">{{ workflow.registration.registrationNo }}</el-descriptions-item>
      <el-descriptions-item label="科室">{{ workflow.registration.departmentName }}</el-descriptions-item>
      <el-descriptions-item label="医生">{{ workflow.registration.doctorName }}</el-descriptions-item>
      <el-descriptions-item label="支付">{{ workflow.registration.paymentStatus }}</el-descriptions-item>
    </el-descriptions>
  </section>
</template>

<style scoped>
.registration-desc {
  margin-top: 12px;
}
</style>
