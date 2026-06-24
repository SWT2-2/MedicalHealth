<script setup lang="ts">
import { ref } from "vue";
import { MagicStick, Refresh, Search } from "@element-plus/icons-vue";
import { aiApi } from "../../api/services";
import { useWorkflowStore } from "../../stores/workflow";
import DataTable from "../common/DataTable.vue";

const workflow = useWorkflowStore();
const ragResult = ref<any>();
const streamText = ref("");

async function rag() {
  ragResult.value = await aiApi.rag({ scenario: "TRIAGE", keyword: "咳嗽 咽痛 低热", topK: 3 });
}

async function streamDemo() {
  const final = await workflow.runStreamDemo();
  streamText.value = final.finalText || "";
}
</script>

<template>
  <div class="page">
    <section class="surface section">
      <div class="toolbar">
        <h2 class="section-title">AI 知识库与 Prompt 工程</h2>
        <el-button :icon="Refresh" @click="workflow.loadAiResources()">刷新</el-button>
        <el-button :icon="Search" type="primary" @click="rag">RAG 检索</el-button>
        <el-button :icon="MagicStick" type="success" @click="streamDemo">流式响应演示</el-button>
      </div>
    </section>
    <section class="grid-3">
      <div class="surface section">
        <h2 class="section-title">Prompt 模板</h2>
        <DataTable :rows="workflow.promptTemplates" :columns="[{ prop: 'id', label: '编号', width: 80 }, { prop: 'scenario', label: '场景' }, { prop: 'status', label: '状态' }]" />
      </div>
      <div class="surface section">
        <h2 class="section-title">AI 调用记录</h2>
        <DataTable :rows="workflow.aiRecords" :columns="[{ prop: 'id', label: '编号', width: 80 }, { prop: 'scenario', label: '场景' }, { prop: 'status', label: '状态' }]" />
      </div>
      <div class="surface section">
        <h2 class="section-title">知识库</h2>
        <DataTable :rows="workflow.knowledgeDocs" :columns="[{ prop: 'id', label: '编号', width: 80 }, { prop: 'title', label: '标题' }, { prop: 'scenario', label: '场景' }]" />
      </div>
    </section>
    <section class="grid-2">
      <div class="surface section">
        <h2 class="section-title">RAG 命中</h2>
        <pre class="json-box">{{ JSON.stringify(ragResult, null, 2) }}</pre>
      </div>
      <div class="surface section">
        <h2 class="section-title">流式最终文本</h2>
        <el-input v-model="streamText" type="textarea" :rows="8" />
      </div>
    </section>
  </div>
</template>

<style scoped>
.json-box {
  min-height: 190px;
  max-height: 320px;
  overflow: auto;
  padding: 12px;
  border-radius: 8px;
  background: #0e2635;
  color: #e8f6fb;
}
</style>
