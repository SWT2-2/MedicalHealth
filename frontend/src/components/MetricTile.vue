<script setup lang="ts">
import type { Component } from 'vue'

defineProps<{
  label: string
  value: string | number
  trend?: string
  tone?: 'green' | 'amber' | 'red' | 'blue'
  icon?: Component
}>()
</script>

<template>
  <section :class="['metric-tile', tone || 'green']">
    <div class="metric-icon" v-if="icon">
      <el-icon><component :is="icon" /></el-icon>
    </div>
    <div>
      <span>{{ label }}</span>
      <strong>{{ value }}</strong>
      <small v-if="trend">{{ trend }}</small>
    </div>
  </section>
</template>
