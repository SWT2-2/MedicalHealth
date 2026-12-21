<script setup lang="ts">
import { computed, watch } from "vue";
import { Bell, CircleCheck, Close, Refresh, WarningFilled } from "@element-plus/icons-vue";
import { useAuthStore } from "../../stores/auth";
import { useNotificationStore } from "../../stores/notification";
import { useWorkflowStore } from "../../stores/workflow";
import type { NotificationItem } from "../../types";

const props = defineProps<{ modelValue: boolean }>();

const emit = defineEmits<{
  (event: "update:modelValue", value: boolean): void
}>();

const notifications = useNotificationStore();
const auth = useAuthStore();
const workflow = useWorkflowStore();
const unreadOnly = computed(() => notifications.items.filter((item) => item.status === "UNREAD"));
const activeToken = computed(() => workflow.patientToken || auth.token);
const latestItems = computed(() => notifications.items.slice(0, 8));
const readCount = computed(() => Math.max(notifications.items.length - unreadOnly.value.length, 0));

function severityLabel(severity?: string) {
  const map: Record<string, string> = {
    INFO: "普通",
    SUCCESS: "成功",
    WARNING: "警告",
    ERROR: "异常",
    CRITICAL: "高危"
  };
  return map[(severity || "").toUpperCase()] || severity || "普通";
}

function severityClass(severity?: string) {
  const value = (severity || "").toUpperCase();
  if (value === "SUCCESS") return "is-success";
  if (value === "WARNING") return "is-warning";
  if (value === "ERROR" || value === "CRITICAL") return "is-danger";
  return "is-info";
}

function businessLabel(type?: string) {
  const map: Record<string, string> = {
    QUEUE: "候诊",
    BILLING: "缴费",
    PHARMACY: "取药",
    PRESCRIPTION: "处方",
    TREATMENT: "处置",
    DISPENSE: "发药",
    LAB_TEST: "检验",
    EXAMINATION: "检查",
    MEDICAL_RECORD: "病历",
    MEDICAL_TECH: "检查检验",
    AI_HIGH_RISK: "高风险 AI",
    SYSTEM: "系统",
    GENERAL: "通知"
  };
  return map[(type || "").toUpperCase()] || type || "普通通知";
}

function formatTime(value?: string) {
  if (!value) return "";
  return value.replace("T", " ").slice(0, 16);
}

function statusLabel(status?: string) {
  return String(status || "").toUpperCase() === "UNREAD" ? "未读" : "已读";
}

function displayContent(item: NotificationItem) {
  const raw = item.content || "暂无通知详情";
  const normalized = raw
    .replace(/模拟支付/g, "支付")
    .replace(/\bPRESCRIPTION\b/g, "处方")
    .replace(/\bTREATMENT\b/g, "处置")
    .replace(/\bDISPENSE\b/g, "发药")
    .replace(/\bLAB_TEST\b/g, "检验")
    .replace(/\bEXAMINATION\b/g, "检查")
    .replace(/\bDONE\b/g, "完成")
    .replace(/\bRX[0-9a-fA-F-]{10,}\b/g, "处方")
    .replace(/\bVIS[0-9a-fA-F-]{10,}\b/g, "就诊记录")
    .replace(/处方\s+处方/g, "处方")
    .replace(/处置\s+处置/g, "处置")
    .replace(/检验\s+检验/g, "检验")
    .replace(/检查\s+检查/g, "检查")
    .replace(/\s+/g, " ")
    .trim();
  if (/队列号\s*\d+\s*状态变更为\s*完成/.test(normalized)) return "候诊队列状态已更新为完成。";
  return normalized;
}

function itemKey(item: NotificationItem) {
  return item.notificationId || item.cursor;
}

function close() {
  emit("update:modelValue", false);
}

watch(() => props.modelValue, (visible) => {
  if (visible) {
    notifications.loadLatest(20, activeToken.value).catch(() => undefined);
  }
});
</script>

<template>
  <Teleport to="body">
    <transition name="notification-fade">
      <div
        v-if="modelValue"
        class="notification-overlay"
        @click.self="close"
      >
        <section
          class="notification-panel"
          role="dialog"
          aria-modal="true"
          aria-label="通知中心"
        >
          <header class="notification-hero">
            <div class="hero-copy">
              <span class="hero-kicker">实时通知</span>
              <h2>通知中心</h2>
              <p>{{ notifications.unreadCount ? `${notifications.unreadCount} 条未读需要处理` : "当前没有未读通知" }}</p>
            </div>
            <div class="hero-actions">
              <span :class="['connection-pill', { connected: notifications.connected }]">
                {{ notifications.connected ? "实时连接中" : "正在补拉" }}
              </span>
              <el-button class="icon-action" :icon="Refresh" circle :loading="notifications.loading" @click="notifications.loadLatest(20, activeToken)" />
              <el-button class="icon-action" :icon="Close" circle @click="close" />
            </div>
          </header>

          <div class="notification-stats">
            <div>
              <span>未读</span>
              <strong>{{ notifications.unreadCount }}</strong>
            </div>
            <div>
              <span>已读</span>
              <strong>{{ readCount }}</strong>
            </div>
            <div>
              <span>总量</span>
              <strong>{{ notifications.items.length }}</strong>
            </div>
          </div>

          <div class="notification-toolbar">
            <div class="toolbar-note">
              <el-icon><Bell /></el-icon>
              <span>最新消息</span>
            </div>
            <el-button
              class="mark-all-button"
              :icon="CircleCheck"
              :disabled="!unreadOnly.length"
              @click="notifications.markAllRead(activeToken)"
            >
              全部已读
            </el-button>
          </div>

          <div v-if="notifications.error" class="notification-error">
            <el-icon><WarningFilled /></el-icon>
            <span>{{ notifications.error }}</span>
          </div>

          <div v-loading="notifications.loading" class="notification-list">
            <el-empty v-if="!notifications.items.length && !notifications.loading" description="暂无通知" />
            <article
              v-for="item in latestItems"
              v-else
              :key="itemKey(item)"
              class="notification-item"
              :class="{ unread: item.status === 'UNREAD' }"
            >
              <div :class="['notification-icon', severityClass(item.severity)]">
                <el-icon><Bell /></el-icon>
              </div>
              <div class="notification-body">
                <div class="notification-title">
                  <strong>{{ item.title || "通知" }}</strong>
                  <span :class="['severity-pill', severityClass(item.severity)]">{{ severityLabel(item.severity) }}</span>
                </div>
                <p>{{ displayContent(item) }}</p>
                <div class="notification-meta">
                  <span>{{ businessLabel(item.businessType) }}</span>
                  <span>{{ statusLabel(item.status) }}</span>
                  <span>{{ formatTime(item.createdAt) }}</span>
                </div>
                <button
                  v-if="item.status === 'UNREAD'"
                  type="button"
                  class="read-link"
                  @click="notifications.markRead(item.notificationId, activeToken)"
                >
                  标记已读
                </button>
              </div>
            </article>
            <el-button v-if="notifications.hasMore" class="load-more" text @click="notifications.pullAfterCursor(50, activeToken)">查看更多通知</el-button>
          </div>
        </section>
      </div>
    </transition>
  </Teleport>
</template>

<style scoped>
.notification-overlay {
  position: fixed;
  inset: 0;
  z-index: 2400;
  display: flex;
  justify-content: flex-end;
  padding: 86px 28px 28px;
  background:
    radial-gradient(circle at 78% 8%, rgba(0, 122, 255, 0.14), transparent 28%),
    rgba(19, 22, 26, 0.34);
  backdrop-filter: blur(18px) saturate(130%);
}

.notification-panel {
  display: flex;
  flex-direction: column;
  width: min(520px, calc(100vw - 56px));
  max-height: min(760px, calc(100vh - 114px));
  overflow: hidden;
  border: 1px solid rgba(255, 255, 255, 0.78);
  border-radius: 28px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.96), rgba(248, 250, 252, 0.94)),
    #ffffff;
  box-shadow: 0 30px 90px rgba(15, 23, 42, 0.22), 0 1px 0 rgba(255, 255, 255, 0.96) inset;
}

.notification-hero {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding: 24px 24px 18px;
  background:
    radial-gradient(circle at 88% 10%, rgba(52, 199, 89, 0.11), transparent 32%),
    linear-gradient(135deg, rgba(10, 132, 255, 0.1), rgba(255, 255, 255, 0));
}

.hero-kicker {
  color: #0a84ff;
  display: block;
  font-size: 12px;
  font-weight: 850;
  letter-spacing: 0.08em;
  margin-bottom: 5px;
}

.hero-copy h2 {
  color: #1d1d1f;
  font-size: 24px;
  font-weight: 850;
  letter-spacing: 0;
  line-height: 1.1;
  margin: 0;
}

.hero-copy p {
  color: #6e6e73;
  font-size: 13px;
  font-weight: 700;
  line-height: 1.5;
  margin: 8px 0 0;
}

.hero-actions {
  align-items: center;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  justify-content: flex-end;
}

.connection-pill {
  align-items: center;
  border-radius: 999px;
  background: rgba(255, 149, 0, 0.12);
  color: #a15c00;
  display: inline-flex;
  font-size: 12px;
  font-weight: 800;
  line-height: 1;
  padding: 8px 10px;
  white-space: nowrap;
}

.connection-pill.connected {
  background: rgba(52, 199, 89, 0.13);
  color: #248a3d;
}

.icon-action {
  border: none;
  background: rgba(255, 255, 255, 0.78);
  color: #1d1d1f;
  box-shadow: 0 8px 22px rgba(15, 23, 42, 0.06);
}

.notification-stats {
  display: grid;
  gap: 10px;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  padding: 0 24px 18px;
}

.notification-stats > div {
  border: 1px solid rgba(15, 23, 42, 0.055);
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.76);
  padding: 12px 14px;
}

.notification-stats span {
  color: #86868b;
  display: block;
  font-size: 12px;
  font-weight: 800;
  margin-bottom: 5px;
}

.notification-stats strong {
  color: #1d1d1f;
  font-size: 18px;
  font-weight: 850;
}

.notification-toolbar {
  align-items: center;
  border-top: 1px solid rgba(15, 23, 42, 0.045);
  display: flex;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 24px;
}

.toolbar-note {
  align-items: center;
  color: #1d1d1f;
  display: inline-flex;
  gap: 8px;
  font-size: 13px;
  font-weight: 850;
}

.toolbar-note .el-icon {
  color: #0a84ff;
}

.mark-all-button {
  border: none;
  border-radius: 999px;
  background: #1d1d1f;
  color: #ffffff;
  font-weight: 800;
}

.mark-all-button.is-disabled {
  background: rgba(142, 142, 147, 0.16);
  color: #8e8e93;
}

.notification-error {
  align-items: center;
  border-radius: 14px;
  background: rgba(255, 59, 48, 0.09);
  color: #b42318;
  display: flex;
  gap: 8px;
  font-size: 13px;
  font-weight: 700;
  margin: 0 24px 12px;
  padding: 12px 14px;
}

.notification-list {
  flex: 1 1 auto;
  min-height: 160px;
  overflow-y: auto;
  padding: 0 18px 18px 24px;
  scrollbar-width: thin;
}

.notification-item {
  display: grid;
  grid-template-columns: 42px minmax(0, 1fr);
  gap: 12px;
  margin-bottom: 12px;
  padding: 14px;
  border: 1px solid rgba(15, 23, 42, 0.055);
  border-radius: 18px;
  background: rgba(255, 255, 255, 0.82);
  box-shadow: 0 10px 24px rgba(15, 23, 42, 0.035);
}

.notification-item.unread {
  border-color: rgba(10, 132, 255, 0.18);
  background:
    linear-gradient(135deg, rgba(10, 132, 255, 0.08), rgba(255, 255, 255, 0.92)),
    #ffffff;
}

.notification-icon {
  align-items: center;
  border-radius: 14px;
  display: inline-flex;
  height: 42px;
  justify-content: center;
  width: 42px;
}

.notification-icon.is-info {
  background: rgba(10, 132, 255, 0.1);
  color: #0a66c2;
}

.notification-icon.is-success {
  background: rgba(52, 199, 89, 0.13);
  color: #248a3d;
}

.notification-icon.is-warning {
  background: rgba(255, 149, 0, 0.13);
  color: #a15c00;
}

.notification-icon.is-danger {
  background: rgba(255, 59, 48, 0.1);
  color: #b42318;
}

.notification-title {
  align-items: flex-start;
  display: flex;
  gap: 10px;
  justify-content: space-between;
}

.notification-title strong {
  color: #1d1d1f;
  font-size: 15px;
  font-weight: 850;
  line-height: 1.35;
  min-width: 0;
}

.severity-pill {
  border-radius: 999px;
  flex: 0 0 auto;
  font-size: 11px;
  font-weight: 850;
  line-height: 1;
  padding: 6px 8px;
}

.severity-pill.is-info {
  background: rgba(142, 142, 147, 0.12);
  color: #6e6e73;
}

.severity-pill.is-success {
  background: rgba(52, 199, 89, 0.13);
  color: #248a3d;
}

.severity-pill.is-warning {
  background: rgba(255, 149, 0, 0.13);
  color: #a15c00;
}

.severity-pill.is-danger {
  background: rgba(255, 59, 48, 0.1);
  color: #b42318;
}

.notification-body p {
  color: #4c4c50;
  font-size: 14px;
  font-weight: 650;
  line-height: 1.6;
  margin: 8px 0 10px;
  word-break: break-word;
}

.notification-meta {
  color: #86868b;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  font-size: 12px;
  font-weight: 700;
}

.notification-meta span {
  align-items: center;
  display: inline-flex;
}

.notification-meta span + span::before {
  content: "";
  display: inline-block;
  width: 3px;
  height: 3px;
  margin-right: 8px;
  border-radius: 50%;
  background: #c7c7cc;
}

.read-link {
  appearance: none;
  border: none;
  background: transparent;
  color: #0a66c2;
  cursor: pointer;
  font-size: 12px;
  font-weight: 850;
  margin-top: 10px;
  padding: 0;
}

.read-link:hover {
  color: #007aff;
}

.load-more {
  width: 100%;
  margin-top: 4px;
}

.notification-fade-enter-active,
.notification-fade-leave-active {
  transition: opacity 0.22s ease;
}

.notification-fade-enter-active .notification-panel,
.notification-fade-leave-active .notification-panel {
  transition: transform 0.24s ease, opacity 0.24s ease;
}

.notification-fade-enter-from,
.notification-fade-leave-to {
  opacity: 0;
}

.notification-fade-enter-from .notification-panel,
.notification-fade-leave-to .notification-panel {
  opacity: 0;
  transform: translateY(-10px) scale(0.98);
}

@media (max-width: 720px) {
  .notification-overlay {
    align-items: flex-end;
    padding: 18px;
  }

  .notification-panel {
    width: 100%;
    max-height: calc(100vh - 36px);
    border-radius: 24px;
  }

  .notification-hero {
    flex-direction: column;
  }

  .hero-actions {
    justify-content: flex-start;
  }

  .notification-stats {
    grid-template-columns: 1fr;
  }
}
</style>
