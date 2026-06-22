<script setup lang="ts">
import { RefreshRight, Warning } from '@element-plus/icons-vue'
import { useAiStore } from '../stores/ai'

const ai = useAiStore()
</script>

<template>
  <section class="work-card ai-panel">
    <div class="ai-panel-head">
      <div>
        <p class="eyebrow">AI流式服务</p>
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
      <div v-if="!ai.fragments.length" class="terminal-empty">waiting for stream fragments</div>
    </div>
    <div class="ai-meta">
      <span>会话 {{ ai.streamSessionNo || '-' }}</span>
      <span>prompt {{ ai.promptVersion }}</span>
      <span>{{ ai.ragHit ? '知识命中' : '等待知识检索' }}</span>
    </div>
    <div class="button-row">
      <el-button
        :icon="RefreshRight"
        :loading="ai.actionLoading.stream"
        :disabled="ai.actionLoading.stream || !ai.streamSessionNo"
        @click="ai.syncStream"
      >
        同步流式结果
      </el-button>
      <el-button
        :icon="Warning"
        :type="ai.degraded ? 'warning' : 'default'"
        :loading="ai.actionLoading.readToken"
        :disabled="ai.actionLoading.readToken || !ai.streamSessionNo"
        @click="ai.renewReadToken"
      >
        续期读取令牌
      </el-button>
    </div>
  </section>
</template>
