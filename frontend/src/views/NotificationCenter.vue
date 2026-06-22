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
      <PanelHeader eyebrow="实时通道" title="实时通知中心">
        <div class="button-row">
          <el-button
            :icon="Connection"
            :loading="notifications.actionLoading.connection"
            :disabled="notifications.actionLoading.connection"
            @click="notifications.reconnectChannel"
          >
            重新连接
          </el-button>
          <el-button
            :icon="Finished"
            type="primary"
            :loading="notifications.actionLoading.markRead"
            :disabled="notifications.actionLoading.markRead || notifications.unreadCount === 0"
            @click="notifications.markAllRead"
          >
            全部已读
          </el-button>
        </div>
      </PanelHeader>
      <div class="ws-state">
        <span :class="['connection-light', { off: !notifications.connected }]" />
        <strong>{{ notifications.connected ? '已连接 /ws/notifications' : notifications.reconnecting ? '重连中' : '未连接' }}</strong>
        <small>cursor {{ notifications.cursorText }} / lastEventId {{ notifications.lastEventId || '-' }}</small>
      </div>
      <el-alert v-if="notifications.error" class="mt" :title="notifications.error" type="error" :closable="false" />
      <div v-loading="notifications.loading" class="notification-list">
        <article v-for="item in notifications.items" :key="item.id" :class="[item.severity, { unread: item.unread }]">
          <div>
            <span>{{ item.type }}</span>
            <strong>{{ item.title }}</strong>
            <p>{{ item.content }}</p>
          </div>
          <time>{{ item.time }}</time>
        </article>
      </div>
      <div v-if="!notifications.items.length && !notifications.loading" class="empty-panel compact mt">
        <strong>暂无通知</strong>
        <span>业务事件到达后会通过实时通道或补拉接口进入列表。</span>
      </div>
      <div class="button-row mt">
        <el-button
          :loading="notifications.actionLoading.pull"
          :disabled="notifications.actionLoading.pull"
          @click="notifications.pullNotifications"
        >
          补拉通知
        </el-button>
      </div>
    </section>

    <AiStreamPanel class="span-5" />

    <section class="work-card span-12">
      <PanelHeader eyebrow="链路状态" title="通知链路状态" />
      <div class="recovery-grid">
        <article><strong>连接</strong><span>{{ notifications.connected ? '在线' : '离线' }}</span></article>
        <article><strong>游标</strong><span>{{ notifications.cursorText }}</span></article>
        <article><strong>未读</strong><span>{{ notifications.unreadCount }}</span></article>
        <article><strong>流式会话</strong><span>{{ notifications.error || '状态正常' }}</span></article>
      </div>
    </section>
  </div>
</template>
