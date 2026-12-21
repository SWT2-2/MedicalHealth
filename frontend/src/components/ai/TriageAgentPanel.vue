<template>
  <section class="agent-panel triage-agent-panel">
    <div class="agent-head">
      <div>
        <div class="agent-title-row">
          <h3>AI 智能导诊助手</h3>
          <el-tag size="small" type="primary" effect="light">多轮问诊 · 智能推荐挂号</el-tag>
          <el-tag v-if="sessionId" size="small" type="info" effect="plain">会话 #{{ sessionId }}</el-tag>
        </div>
        <p class="agent-sub">
          智能收集您的症状与既往史，自动匹配对症科室与出诊排班，经您确认后一键完成预约挂号。
        </p>
      </div>
      <el-button size="small" plain :disabled="loading" @click="resetConversation">开启新问诊</el-button>
    </div>

    <div class="chat-history">
      <div v-if="!messages.length" class="chat-empty">
        请描述您目前最主要的不适症状、持续时间或既往病史（例如：“咳嗽咽痛两天，伴低热 37.8℃，无青霉素过敏”）。
      </div>
      <div v-for="(msg, idx) in messages" :key="idx" class="chat-bubble" :class="msg.role">
        <div class="bubble-meta">
          <strong>{{ msg.role === "user" ? "患者" : "AI 导诊助手" }}</strong>
          <span v-if="msg.stage" class="stage-chip">{{ stageLabel(msg.stage) }}</span>
        </div>
        <div v-if="msg.role === 'assistant'" class="bubble-text bubble-markdown" v-html="renderMarkdown(msg.text)"></div>
        <div v-else class="bubble-text">{{ msg.text }}</div>
      </div>
    </div>

    <div v-if="followUpQuestions.length" class="followup-row">
      <span class="followup-label">AI 建议补充：</span>
      <el-tag
        v-for="(q, idx) in followUpQuestions"
        :key="idx"
        size="small"
        effect="plain"
        class="followup-chip"
        @click="applyQuickQuestion(q)"
      >
        {{ q }}
      </el-tag>
    </div>

    <div class="chat-input-box">
      <el-input
        v-model="inputMessage"
        type="textarea"
        :rows="2"
        maxlength="2000"
        show-word-limit
        placeholder="输入您的症状、持续时间、过敏史或回复 AI 的追问..."
        @keydown.ctrl.enter.prevent="sendChat()"
      />
      <div class="chat-input-actions">
        <el-input
          v-model="medicalHistory"
          size="small"
          clearable
          placeholder="可选：补充过敏史 / 既往病史"
          style="max-width: 280px"
        />
        <el-button type="primary" :loading="loading" :disabled="!inputMessage.trim()" @click="sendChat()">
          发送问诊
        </el-button>
      </div>
    </div>

    <div v-if="extractedEntries.length" class="info-strip">
      <strong>已提取关键信息：</strong>
      <el-tag v-for="entry in extractedEntries" :key="entry.label" size="small" effect="plain">
        {{ entry.label }}：{{ entry.value }}
      </el-tag>
    </div>

    <div v-if="recommendedDepartments.length" class="section-block">
      <div class="section-label">AI 推荐科室</div>
      <div class="dept-list">
        <el-tag
          v-for="dept in recommendedDepartments"
          :key="dept.departmentId || dept.name"
          type="success"
          effect="light"
          size="default"
        >
          {{ dept.departmentName || dept.name }}
          <span v-if="dept.reason"> · {{ dept.reason }}</span>
        </el-tag>
      </div>
    </div>

    <div v-if="availableSchedules.length" class="section-block">
      <div class="section-label">出诊医生与可挂号排班（点击选择，由 AI 生成待确认挂号动作）</div>
      <div class="schedule-grid">
        <div
          v-for="s in availableSchedules"
          :key="s.scheduleId || s.id"
          class="schedule-card"
          :class="{ active: selectedScheduleId === (s.scheduleId || s.id) }"
          @click="chooseSchedule(s)"
        >
          <div class="schedule-top">
            <strong>{{ s.doctorName || "出诊医生" }}</strong>
            <el-tag size="small" type="info">{{ s.departmentName || "推荐科室" }}</el-tag>
          </div>
          <div class="schedule-meta">
            <span>{{ s.scheduleDate || "-" }} {{ formatSlot(s.timeSlot) }}</span>
            <span>余号 {{ s.remainingQuota ?? "-" }}</span>
          </div>
          <div class="schedule-bottom">
            <span class="fee">挂号费 ¥{{ Number(s.registrationFee ?? 0).toFixed(2) }}</span>
            <el-button size="small" type="primary" link :loading="loading && selectedScheduleId === (s.scheduleId || s.id)">
              选择此号源 →
            </el-button>
          </div>
        </div>
      </div>
    </div>

    <div v-if="pendingAction" class="confirm-banner">
      <div class="confirm-info">
        <div class="confirm-title">待确认挂号信息</div>
        <p class="confirm-desc">{{ pendingAction.payloadSummary }}</p>
      </div>
      <el-button type="success" :loading="confirming" @click="confirmRegistration">
        确认并提交挂号
      </el-button>
    </div>

    <el-alert
      v-if="registrationResult"
      type="success"
      show-icon
      :closable="false"
      class="result-alert"
      :title="`预约挂号成功！挂号单号：${registrationResult.registrationNo || '-'}，状态：${registrationResult.status === 'PAID' ? '已缴费' : '待缴费'}，挂号费 ¥${Number(registrationResult.registrationFee ?? 0).toFixed(2)}`"
      description="挂号后请前往“缴费”或“挂号”标签完成支付，支付完成后系统将自动签发候诊队列号。"
    />

    <AiToolTracePanel
      :tool-calls="lastToolCalls"
      :mode="lastMode"
      :record-id="lastRecordId"
      :default-expanded="lastToolCalls.length > 0"
    />
  </section>
</template>

<script setup lang="ts">
import { computed, ref } from "vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { aiAgentApi } from "../../api/services";
import type { AiAgentResponse, AiPendingActionView, ToolCallTrace } from "../../types";
import AiToolTracePanel from "../common/AiToolTracePanel.vue";

const props = defineProps<{
  token?: string;
}>();

const emit = defineEmits<{
  (e: "registered", payload: Record<string, any>): void;
}>();

interface ChatItem {
  role: "user" | "assistant";
  text: string;
  stage?: string;
}

const loading = ref(false);
const confirming = ref(false);
const sessionId = ref<number | null>(null);
const inputMessage = ref("");
const medicalHistory = ref("");
const selectedScheduleId = ref<number | null>(null);
const messages = ref<ChatItem[]>([]);
const lastResponse = ref<AiAgentResponse | null>(null);
const pendingAction = ref<AiPendingActionView | null>(null);
const lastToolCalls = ref<ToolCallTrace[]>([]);
const lastMode = ref("SPRING_AI");
const lastRecordId = ref<number | null>(null);
const registrationResult = ref<Record<string, any> | null>(null);

const structured = computed<Record<string, any>>(() => lastResponse.value?.structuredData || {});

const followUpQuestions = computed<string[]>(() => {
  const list = structured.value.followUpQuestions;
  return Array.isArray(list) ? list.filter((x) => typeof x === "string" && x.trim()) : [];
});

const recommendedDepartments = computed<any[]>(() => {
  const list = structured.value.recommendedDepartments;
  if (Array.isArray(list) && list.length) return list;
  if (structured.value.recommendedDepartmentName) {
    return [{ departmentId: structured.value.recommendedDepartmentId, departmentName: structured.value.recommendedDepartmentName }];
  }
  return [];
});

const availableSchedules = computed<any[]>(() => {
  const list = structured.value.availableSchedules;
  return Array.isArray(list) ? list : [];
});

const extractedEntries = computed(() => {
  const info = structured.value.extractedInfo || {};
  const map: Array<{ label: string; value: string }> = [];
  if (info.chiefComplaint) map.push({ label: "主诉", value: String(info.chiefComplaint) });
  if (info.duration) map.push({ label: "持续时间", value: String(info.duration) });
  if (info.severity) map.push({ label: "严重程度", value: String(info.severity) });
  if (info.urgencyLevel) map.push({ label: "紧急度", value: String(info.urgencyLevel) });
  if (Array.isArray(info.accompanyingSymptoms) && info.accompanyingSymptoms.length) {
    map.push({ label: "伴随症状", value: info.accompanyingSymptoms.join("、") });
  }
  return map;
});

function renderMarkdown(raw: string) {
  const escaped = String(raw || "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;");
  const lines = escaped.split(/\r?\n/);
  const html: string[] = [];
  let inList = false;
  for (const line of lines) {
    const trimmed = line.trim();
    const formatted = trimmed.replace(/\*\*(.+?)\*\*/g, "<strong>$1</strong>");
    if (/^([-*•]|\d+\.)\s+/.test(trimmed)) {
      if (!inList) {
        html.push("<ul>");
        inList = true;
      }
      html.push(`<li>${formatted.replace(/^([-*•]|\d+\.)\s+/, "")}</li>`);
    } else {
      if (inList) {
        html.push("</ul>");
        inList = false;
      }
      if (trimmed) html.push(`<p>${formatted}</p>`);
    }
  }
  if (inList) html.push("</ul>");
  return html.join("");
}

function stageLabel(stage: string) {
  const labels: Record<string, string> = {
    COLLECTING: "信息采集中",
    RECOMMENDED: "已推荐科室与排班",
    CONFIRMING: "待确认挂号",
    REGISTERED: "已完成挂号"
  };
  return labels[stage] || stage;
}

function formatSlot(slot?: string) {
  if (slot === "MORNING") return "上午";
  if (slot === "AFTERNOON") return "下午";
  if (slot === "EVENING") return "夜间";
  return slot || "";
}

function applyQuickQuestion(q: string) {
  inputMessage.value = inputMessage.value ? `${inputMessage.value}；${q}` : q;
}

function resetConversation() {
  sessionId.value = null;
  inputMessage.value = "";
  medicalHistory.value = "";
  selectedScheduleId.value = null;
  messages.value = [];
  lastResponse.value = null;
  pendingAction.value = null;
  lastToolCalls.value = [];
  lastRecordId.value = null;
  registrationResult.value = null;
}

async function sendChat(overrideScheduleId?: number) {
  const text = inputMessage.value.trim() || (overrideScheduleId ? `我选择排班 #${overrideScheduleId} 进行挂号` : "");
  if (!text) return;
  loading.value = true;
  registrationResult.value = null;
  try {
    messages.value.push({ role: "user", text });
    const res = await aiAgentApi.triageChat(
      {
        sessionId: sessionId.value,
        message: text,
        medicalHistory: medicalHistory.value.trim() || undefined,
        selectedScheduleId: overrideScheduleId ?? selectedScheduleId.value ?? undefined
      },
      props.token
    );
    inputMessage.value = "";
    lastResponse.value = res;
    lastToolCalls.value = res.toolCalls || [];
    lastMode.value = res.mode || "SPRING_AI";
    lastRecordId.value = res.recordId ?? null;
    if (res.structuredData?.preConsultationSessionId) {
      sessionId.value = Number(res.structuredData.preConsultationSessionId);
    }
    pendingAction.value = res.pendingAction || null;
    messages.value.push({
      role: "assistant",
      text: res.reply || "已为您完成分诊分析与出诊排班查询。",
      stage: res.stage
    });
  } catch (error: any) {
    ElMessage.error(error?.message || "AI 导诊请求失败");
  } finally {
    loading.value = false;
  }
}

async function chooseSchedule(schedule: any) {
  const id = Number(schedule.scheduleId || schedule.id);
  if (!id) return;
  selectedScheduleId.value = id;
  await sendChat(id);
}

async function confirmRegistration() {
  if (!pendingAction.value) return;
  try {
    await ElMessageBox.confirm(
      `确认执行以下 AI Tool Calling 挂号操作？\n${pendingAction.value.payloadSummary}`,
      "确认 AI 挂号",
      { type: "warning", confirmButtonText: "确认挂号", cancelButtonText: "取消" }
    );
  } catch {
    return;
  }
  confirming.value = true;
  try {
    const res = await aiAgentApi.triageConfirm(
      {
        pendingActionId: pendingAction.value.pendingActionId,
        confirmationToken: pendingAction.value.confirmationToken
      },
      props.token
    );
    lastResponse.value = res;
    lastToolCalls.value = res.toolCalls || [];
    lastMode.value = res.mode || "SPRING_AI";
    lastRecordId.value = res.recordId ?? null;
    pendingAction.value = null;
    registrationResult.value = res.structuredData?.registration || res.structuredData || {};
    messages.value.push({
      role: "assistant",
      text: res.reply || "已为您创建挂号单。",
      stage: res.stage
    });
    ElMessage.success("预约挂号成功");
    emit("registered", registrationResult.value || {});
  } catch (error: any) {
    ElMessage.error(error?.message || "AI 挂号确认失败");
  } finally {
    confirming.value = false;
  }
}
</script>

<style scoped>
.bubble-markdown {
  white-space: normal !important;
  line-height: 1.6;
}
.bubble-markdown :deep(p) {
  margin: 0 0 6px;
}
.bubble-markdown :deep(p:last-child) {
  margin-bottom: 0;
}
.bubble-markdown :deep(ul) {
  margin: 4px 0 6px;
  padding-left: 18px;
}
.bubble-markdown :deep(li) {
  margin: 2px 0;
}
.agent-panel {
  border: 1px solid #d9e6f5;
  border-radius: 14px;
  padding: 16px;
  background: #ffffff;
  margin-bottom: 16px;
}

.agent-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 12px;
}

.agent-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.agent-title-row h3 {
  margin: 0;
  font-size: 16px;
  color: #162b40;
}

.agent-sub {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: #5b7083;
}

.chat-history {
  max-height: 260px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding: 12px;
  border-radius: 10px;
  background: #f6f9fc;
  border: 1px solid #e6eef7;
  margin-bottom: 10px;
}

.chat-empty {
  color: #6b7c93;
  font-size: 13px;
  line-height: 1.6;
}

.chat-bubble {
  padding: 10px 12px;
  border-radius: 10px;
  font-size: 13px;
  line-height: 1.6;
}

.chat-bubble.user {
  align-self: flex-end;
  max-width: 85%;
  background: #e6f2ff;
  color: #102a43;
}

.chat-bubble.assistant {
  align-self: flex-start;
  max-width: 92%;
  background: #ffffff;
  border: 1px solid #e1ebf5;
  color: #1f2937;
}

.bubble-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 4px;
  font-size: 12px;
  color: #486581;
}

.stage-chip {
  padding: 1px 6px;
  border-radius: 999px;
  background: #edf5ff;
  color: #1d4ed8;
  font-size: 11px;
}

.bubble-text {
  white-space: pre-wrap;
}

.followup-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 10px;
  font-size: 12px;
}

.followup-label {
  color: #5b7083;
}

.followup-chip {
  cursor: pointer;
}

.chat-input-box {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.chat-input-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.info-strip {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 12px;
  font-size: 12.5px;
  color: #334e68;
}

.section-block {
  margin-top: 14px;
}

.section-label {
  font-size: 12.5px;
  font-weight: 600;
  color: #334e68;
  margin-bottom: 8px;
}

.dept-list {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.schedule-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(230px, 1fr));
  gap: 10px;
}

.schedule-card {
  padding: 12px;
  border-radius: 10px;
  border: 1px solid #d9e6f5;
  background: #fbfdff;
  cursor: pointer;
  transition: border-color 0.15s, box-shadow 0.15s;
}

.schedule-card:hover,
.schedule-card.active {
  border-color: #2563eb;
  box-shadow: 0 0 0 2px rgba(37, 99, 235, 0.12);
}

.schedule-top,
.schedule-meta,
.schedule-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.schedule-meta {
  margin-top: 6px;
  font-size: 12px;
  color: #5b7083;
}

.schedule-bottom {
  margin-top: 8px;
}

.fee {
  font-weight: 600;
  color: #0f766e;
  font-size: 13px;
}

.confirm-banner {
  margin-top: 14px;
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid #86efac;
  background: #f0fdf4;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.confirm-title {
  font-weight: 600;
  font-size: 13.5px;
  color: #166534;
}

.confirm-desc {
  margin: 4px 0 0;
  font-size: 12.5px;
  color: #15803d;
}

.result-alert {
  margin-top: 12px;
}
</style>
