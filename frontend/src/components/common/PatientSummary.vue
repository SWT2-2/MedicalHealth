<script setup lang="ts">
import { useWorkflowStore } from "../../stores/workflow";

const workflow = useWorkflowStore();
</script>

<template>
  <div class="patient-strip">
    <span><strong>姓名：</strong>{{ workflow.patient.realName }}</span>
    <span><strong>病历号：</strong>{{ workflow.patient.recordNo }}</span>
    <span><strong>性别：</strong>{{ workflow.patient.gender === 'MALE' ? '男' : '女' }}</span>
    <span><strong>年龄：</strong>{{ workflow.patient.age }}</span>
    <span><strong>患者ID：</strong>{{ workflow.patient.patientId || '未建档' }}</span>
  </div>
</template>
