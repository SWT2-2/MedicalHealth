<script setup lang="ts">
import { computed } from "vue";
import { Bell, CircleCheck, Refresh } from "@element-plus/icons-vue";
import { useAuthStore } from "../../stores/auth";
import { useNotificationStore } from "../../stores/notification";
import { useWorkflowStore } from "../../stores/workflow";
import type { NotificationItem } from "../../types";

defineProps<{ modelValue: boolean }>();

const emit = defineEmits<{
  (event: "update:modelValue", value: boolean): void
}>();

const notifications = useNotificationStore();
const auth = useAuthStore();
const workflow = useWorkflowStore();
const unreadOnly = computed(() => notifications.items.filter((item) => item.status === "UNREAD"));
const activeToken = computed(() => workflow.patientToken || auth.token);

function severityType(severity?: string) {
  const value = (severity || "").toUpperCase();
  if (value === "SUCCESS") return "success";
  if (value === "WARNING") return "warning";
  if (value === "ERROR" || value === "CRITICAL") return "danger";
  return "info";
}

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

function businessLabel(type?: string) {
  const map: Record<string, string> = {
    QUEUE: "候诊",
    BILLING: "缴费",
    PHARMACY: "取药",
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

function itemKey(item: NotificationItem) {
  return item.notificationId || item.cursor;
}
</script>

<template>
  <el-drawer
    :model-value="modelValue"
    title="通知中心"
    size="420px"
    class="notification-drawer"
    @update:model-value="emit('update:modelValue', $event)"
    @opened="notifications.loadLatest(20, activeToken)"
  >
    <template #header>
      <div class="notification-header">
        <div>
          <strong>通知中心</strong>
          <span>{{ notifications.unreadCount }} 条未读</span>
        </div>
        <div class="notification-actions">
          <el-tag size="small" :type="notifications.connected ? 'success' : 'warning'" effect="plain">
            {{ notifications.connected ? '实时已连接' : '重连/补拉中' }}
          </el-tag>
          <el-button :icon="Refresh" circle :loading="notifications.loading" @click="notifications.loadLatest(20, activeToken)" />
          <el-button :icon="CircleCheck" :disabled="!unreadOnly.length" @click="notifications.markAllRead(activeToken)">全部已读</el-button>
        </div>
      </div>
    </template>

    <el-alert v-if="notifications.error" class="notification-error" type="error" :title="notifications.error" show-icon />

    <div v-loading="notifications.loading" class="notification-list">
      <el-empty v-if="!notifications.items.length && !notifications.loading" description="暂无通知" />
      <article
        v-for="item in notifications.items"
        v-else
        :key="itemKey(item)"
        class="notification-item"
        :class="{ unread: item.status === 'UNREAD' }"
      >
        <div class="notification-icon">
          <el-icon><Bell /></el-icon>
        </div>
        <div class="notification-body">
          <div class="notification-title">
            <strong>{{ item.title || "通知" }}</strong>
            <el-tag :type="severityType(item.severity)" size="small">{{ severityLabel(item.severity) }}</el-tag>
          </div>
          <p>{{ item.content || "暂无内容" }}</p>
          <div class="notification-meta">
            <span>{{ businessLabel(item.businessType) }}</span>
            <span>{{ item.status === "UNREAD" ? "未读" : "已读" }}</span>
            <span>{{ formatTime(item.createdAt) }}</span>
          </div>
          <el-button
            v-if="item.status === 'UNREAD'"
            text
            type="primary"
            size="small"
            @click="notifications.markRead(item.notificationId, activeToken)"
          >
            标记已读
          </el-button>
        </div>
      </article>
      <el-button v-if="notifications.hasMore" class="load-more" text @click="notifications.pullAfterCursor(50, activeToken)">补拉更多</el-button>
    </div>
  </el-drawer>
</template>

<style scoped>
.notification-header {
  width: 100%;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.notification-header strong {
  display: block;
  font-size: 16px;
}

.notification-header span {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.notification-actions {
  display: flex;
  align-items: center;
  gap: 8px;
}

.notification-error {
  margin-bottom: 12px;
}

.notification-list {
  min-height: 240px;
}

.notification-item {
  display: grid;
  grid-template-columns: 34px 1fr;
  gap: 10px;
  padding: 14px 0;
  border-bottom: 1px solid var(--el-border-color-lighter);
}

.notification-item.unread .notification-title strong::after {
  content: "";
  display: inline-block;
  width: 7px;
  height: 7px;
  margin-left: 7px;
  border-radius: 999px;
  background: var(--el-color-primary);
  vertical-align: middle;
}

.notification-icon {
  width: 34px;
  height: 34px;
  display: grid;
  place-items: center;
  border-radius: 8px;
  background: var(--el-fill-color-light);
  color: var(--el-color-primary);
}

.notification-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.notification-title strong {
  min-width: 0;
  line-height: 1.4;
}

.notification-body p {
  margin: 8px 0;
  color: var(--el-text-color-regular);
  line-height: 1.55;
  word-break: break-word;
}

.notification-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.load-more {
  width: 100%;
  margin-top: 12px;
}
</style>
