<script setup lang="ts">
import { Connection, Finished } from '@element-plus/icons-vue'
import AiStreamPanel from '../components/AiStreamPanel.vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useNotificationStore } from '../stores/notifications'

const notifications = useNotificationStore()
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-7">
      <PanelHeader eyebrow="WebSocket" title="实时通知中心">
        <div class="button-row">
          <el-button :icon="Connection" @click="notifications.simulateReconnect">模拟重连</el-button>
          <el-button :icon="Finished" type="primary" @click="notifications.markAllRead">全部已读</el-button>
        </div>
      </PanelHeader>
      <div class="ws-state">
        <span :class="['connection-light', { off: !notifications.connected }]" />
        <strong>{{ notifications.connected ? '已连接 /ws/notifications' : '重连中' }}</strong>
        <small>cursor {{ notifications.cursor }} / lastEventId {{ notifications.lastEventId }}</small>
      </div>
      <div class="notification-list">
        <article v-for="item in notifications.items" :key="item.id" :class="[item.severity, { unread: item.unread }]">
          <div>
            <span>{{ item.type }}</span>
            <strong>{{ item.title }}</strong>
            <p>{{ item.content }}</p>
          </div>
          <time>{{ item.time }}</time>
        </article>
      </div>
    </section>

    <AiStreamPanel class="span-5" />

    <section class="work-card span-12">
      <PanelHeader eyebrow="Recovery Strategy" title="断线补偿与前端状态策略" />
      <div class="recovery-grid">
        <article><strong>WebSocket断线</strong><span>使用 `/api/notifications/pull` 按 cursor 补拉，通知只刷新后端读模型。</span></article>
        <article><strong>SSE缺片段</strong><span>先读取 fragments，再用 read-token 重连 `/events`。</span></article>
        <article><strong>权限变更</strong><span>`/ws/session-control` 提醒刷新权限，不落普通通知表。</span></article>
        <article><strong>AI降级</strong><span>页面保留人工确认入口，流程不因模型不可用而卡死。</span></article>
      </div>
    </section>
  </div>
</template>
