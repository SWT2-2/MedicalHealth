<template>
  <div v-if="toolCalls && toolCalls.length > 0" class="tool-trace-panel">
    <div class="trace-header" @click="expanded = !expanded">
      <div class="trace-title">
        <span class="trace-dot" :class="allSucceeded ? 'ok' : 'warn'" />
        <strong>Tool Calling 执行轨迹（{{ toolCalls.length }} 次调用）</strong>
        <el-tag size="small" :type="mode === 'DEGRADED' ? 'warning' : 'success'" effect="plain">
          {{ mode === "DIRECT_TOOL" ? "后端直接执行" : mode === "DEGRADED" ? "离线确定性工具模式" : "Spring AI Tool Calling" }}
        </el-tag>
        <el-tag v-if="recordId" size="small" type="info" effect="plain">
          审计记录 #{{ recordId }}
        </el-tag>
      </div>
      <el-button link type="primary" size="small">
        {{ expanded ? "收起详情" : "展开查看" }}
      </el-button>
    </div>

    <div v-if="expanded" class="trace-list">
      <div v-for="(item, idx) in toolCalls" :key="`${item.toolName}-${idx}`" class="trace-item">
        <div class="trace-item-head">
          <div class="trace-name">
            <span class="trace-index">{{ idx + 1 }}</span>
            <code>{{ item.toolName }}</code>
          </div>
          <div class="trace-meta">
            <el-tag size="small" :type="item.success ? 'success' : 'danger'">
              {{ item.success ? "成功" : "失败" }}
            </el-tag>
            <span class="trace-duration">{{ item.durationMs }} ms</span>
          </div>
        </div>
        <div class="trace-kv">
          <span class="trace-label">入参（脱敏）：</span>
          <code class="trace-code">{{ item.argumentsSummary || "{}" }}</code>
        </div>
        <div class="trace-kv">
          <span class="trace-label">返回摘要：</span>
          <code class="trace-code">{{ item.resultSummary || "-" }}</code>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import type { ToolCallTrace } from "../../types";

const props = withDefaults(
  defineProps<{
    toolCalls: ToolCallTrace[];
    mode?: string;
    recordId?: number | null;
    defaultExpanded?: boolean;
  }>(),
  {
    toolCalls: () => [],
    mode: "SPRING_AI",
    recordId: null,
    defaultExpanded: false
  }
);

const expanded = ref(props.defaultExpanded);
const allSucceeded = computed(() => props.toolCalls.every((item) => item.success));
</script>

<style scoped>
.tool-trace-panel {
  margin-top: 12px;
  border: 1px solid #dbe5f0;
  border-radius: 10px;
  background: #f8fbff;
  overflow: hidden;
}

.trace-header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 14px;
  cursor: pointer;
  user-select: none;
  background: linear-gradient(90deg, #f1f6fd 0%, #f8fbff 100%);
}

.trace-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 13px;
  color: #1f3349;
}

.trace-dot {
  width: 8px;
  height: 8px;
  border-radius: 999px;
}

.trace-dot.ok {
  background: #16a34a;
}

.trace-dot.warn {
  background: #d97706;
}

.trace-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
  padding: 10px 14px 14px;
  border-top: 1px solid #e4edf7;
}

.trace-item {
  padding: 10px 12px;
  border-radius: 8px;
  background: #ffffff;
  border: 1px solid #e6eef8;
  font-size: 12px;
}

.trace-item-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}

.trace-name {
  display: flex;
  align-items: center;
  gap: 6px;
}

.trace-index {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 18px;
  height: 18px;
  border-radius: 999px;
  background: #e0edff;
  color: #1d4ed8;
  font-weight: 600;
  font-size: 11px;
}

.trace-meta {
  display: flex;
  align-items: center;
  gap: 8px;
}

.trace-duration {
  color: #64748b;
  font-variant-numeric: tabular-nums;
}

.trace-kv {
  display: flex;
  align-items: flex-start;
  gap: 6px;
  margin-top: 4px;
  line-height: 1.5;
}

.trace-label {
  color: #64748b;
  white-space: nowrap;
}

.trace-code {
  font-family: ui-monospace, SFMono-Regular, Menlo, Monaco, Consolas, monospace;
  font-size: 11.5px;
  color: #243b53;
  word-break: break-all;
  white-space: pre-wrap;
}
</style>
