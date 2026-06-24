<script setup lang="ts">
import { computed, onMounted } from "vue";
import dayjs from "dayjs";
import { Refresh, Search, Tickets, Wallet } from "@element-plus/icons-vue";
import { useWorkflowStore } from "../../stores/workflow";
import PatientSummary from "../common/PatientSummary.vue";

const workflow = useWorkflowStore();
const today = dayjs().format("YYYY-MM-DD");
const currentSlot = Number(dayjs().format("HH")) < 12 ? "MORNING" : "AFTERNOON";
const fee = computed(() => workflow.selectedSchedule?.registrationFee || 0);

onMounted(() => {
  if (!workflow.schedules.length) workflow.loadSchedules();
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
        <el-form-item label="排班医生">
          <el-select v-model="workflow.selectedSchedule" value-key="scheduleId" class="full-width">
            <el-option
              v-for="schedule in workflow.schedules"
              :key="schedule.scheduleId"
              :label="`${schedule.departmentName} / ${schedule.doctorName} / ${schedule.scheduleDate} / 剩余${schedule.remainingQuota}`"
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
        <el-button :icon="Refresh" @click="workflow.resetPatient()">清空</el-button>
        <el-button :icon="Search" @click="workflow.loadSchedules()">读取排班</el-button>
        <el-button :icon="Tickets" type="primary" :loading="workflow.busy" @click="workflow.createRegistration()">挂号</el-button>
        <el-button :icon="Wallet" type="success" :disabled="!workflow.registration?.chargeBillId" @click="workflow.payBill(undefined, true)">缴挂号费</el-button>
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
