<script setup lang="ts">
import { RefreshRight, Warning } from '@element-plus/icons-vue'
import { useAiStore } from '../stores/ai'

const ai = useAiStore()
</script>

<template>
  <section class="work-card ai-panel">
    <div class="ai-panel-head">
      <div>
        <p class="eyebrow">SSE / Spring AI</p>
        <h2>AI流式响应</h2>
      </div>
      <el-tag :type="ai.degraded ? 'warning' : 'success'" effect="light">
        {{ ai.status }}
      </el-tag>
    </div>
    <div class="stream-terminal">
      <p v-for="fragment in ai.fragments" :key="fragment">
        <span>event:</span>{{ fragment }}
      </p>
    </div>
    <div class="ai-meta">
      <span>session {{ ai.streamSessionNo }}</span>
      <span>prompt {{ ai.promptVersion }}</span>
      <span>{{ ai.ragHit ? 'RAG hit' : 'RAG miss' }}</span>
    </div>
    <div class="button-row">
      <el-button :icon="RefreshRight" @click="ai.restartStream">重放流式片段</el-button>
      <el-button :icon="Warning" :type="ai.degraded ? 'warning' : 'default'" @click="ai.toggleDegraded">
        降级切换
      </el-button>
    </div>
  </section>
</template>
