<script setup lang="ts">
import type { FlowStep } from '../types'

defineProps<{ steps: FlowStep[] }>()
</script>

<template>
  <div class="flow-rail">
    <div v-for="(step, index) in steps" :key="step.key" :class="['flow-node', step.status]">
      <span class="node-index">{{ index + 1 }}</span>
      <strong>{{ step.label }}</strong>
      <small>{{ step.status === 'finish' ? '已完成' : step.status === 'warning' ? '需复核' : '进行中' }}</small>
    </div>
  </div>
</template>
