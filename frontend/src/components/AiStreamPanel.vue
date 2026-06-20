<script setup lang="ts">
import { ref } from 'vue'
import { MagicStick, VideoPause, Refresh } from '@element-plus/icons-vue'
import { useAiStream } from '@/composables/useAiStream'

const props = defineProps<{
  scene: string
  placeholder: string
}>()

const prompt = ref('')
const { streaming, content, error, start, stop } = useAiStream()
</script>

<template>
  <section class="ai-panel">
    <div class="panel-head">
      <div>
        <span class="section-kicker">AI Copilot</span>
        <h3>流式辅助生成</h3>
        <p>{{ props.scene }}</p>
      </div>
      <div class="button-row">
        <el-button
          data-testid="ai-stream-generate"
          :icon="MagicStick"
          type="primary"
          :loading="streaming"
          @click="start(props.scene, prompt)"
        >
          生成
        </el-button>
        <el-button :icon="VideoPause" :disabled="!streaming" @click="stop">停止</el-button>
        <el-button :icon="Refresh" @click="prompt = ''">清空</el-button>
      </div>
    </div>
    <div class="ai-grid">
      <div class="prompt-panel">
        <label>上下文输入</label>
        <el-input
          v-model="prompt"
          data-testid="ai-stream-prompt"
          type="textarea"
          :rows="7"
          :placeholder="props.placeholder"
        />
      </div>
      <div class="stream-panel">
        <div class="stream-head">
          <span>生成结果</span>
          <el-tag data-testid="ai-stream-status" :type="streaming ? 'success' : 'info'" effect="light">
            {{ streaming ? 'STREAMING' : 'READY' }}
          </el-tag>
        </div>
        <pre data-testid="ai-stream-output" class="stream-output">{{ content || '等待生成 AI 分段结果，最终结果会按后端 finalResultUrl 写回业务草稿或建议记录。' }}</pre>
      </div>
    </div>
    <el-alert v-if="error" type="warning" :closable="false" :title="error" />
  </section>
</template>
