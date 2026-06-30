<script setup lang="ts">
import { computed } from "vue";
import { Calendar, User, Van } from "@element-plus/icons-vue";
import { useWorkflowStore } from "../../stores/workflow";

const workflow = useWorkflowStore();

const genderText = computed(() => workflow.patient.gender === 'MALE' ? '男' : workflow.patient.gender === 'FEMALE' ? '女' : '未知');
</script>

<template>
  <div class="patient-summary surface">
    <div class="patient-summary-head">
      <div>
        <span class="eyebrow">当前患者</span>
        <h3>{{ workflow.patient.realName || '未选择患者' }}</h3>
        <p>{{ workflow.patient.recordNo || '未生成病历号' }} · {{ workflow.patient.patientId ? `患者ID ${workflow.patient.patientId}` : '未建档' }}</p>
      </div>
      <div class="patient-badge">{{ workflow.patient.age || '-' }} 岁</div>
    </div>

    <div class="patient-summary-grid">
      <div><User /><span>性别</span><strong>{{ genderText }}</strong></div>
      <div><Calendar /><span>出生日期</span><strong>{{ workflow.patient.birthDate || '-' }}</strong></div>
      <div><Van /><span>手机号</span><strong>{{ workflow.patient.phone || '-' }}</strong></div>
    </div>
  </div>
</template>

<style scoped>
.patient-summary {
  display: grid;
  gap: 14px;
  padding: 16px;
  background:
    linear-gradient(135deg, rgba(255, 255, 255, 0.94), rgba(240, 249, 250, 0.92));
}

.patient-summary-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.eyebrow {
  display: inline-block;
  margin-bottom: 6px;
  color: var(--mint);
  font-size: 12px;
  font-weight: 800;
}

.patient-summary h3 {
  margin: 0;
  color: var(--ink);
  font-size: 20px;
  letter-spacing: 0;
}

.patient-summary p {
  margin: 6px 0 0;
  color: var(--muted);
  font-size: 13px;
}

.patient-badge {
  flex: 0 0 auto;
  min-width: 62px;
  padding: 9px 10px;
  border-radius: 999px;
  background: #e7f5f3;
  color: #1b6d62;
  font-weight: 800;
  text-align: center;
}

.patient-summary-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.patient-summary-grid div {
  display: grid;
  grid-template-columns: 18px minmax(0, 1fr);
  gap: 4px 8px;
  align-items: center;
  padding: 12px;
  border: 1px solid rgba(217, 229, 238, 0.9);
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.72);
}

.patient-summary-grid svg {
  grid-row: span 2;
  width: 18px;
  height: 18px;
  color: var(--brand);
}

.patient-summary-grid span {
  color: var(--muted);
  font-size: 12px;
}

.patient-summary-grid strong {
  min-width: 0;
  overflow: hidden;
  color: var(--ink);
  font-size: 13px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

@media (max-width: 900px) {
  .patient-summary-grid {
    grid-template-columns: 1fr;
  }
}
</style>
