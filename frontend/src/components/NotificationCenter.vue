<script setup lang="ts">
import { computed, onMounted } from 'vue'
import { Bell, Refresh, Check } from '@element-plus/icons-vue'
import { useNotificationStore } from '@/stores/notifications'

const store = useNotificationStore()
const unreadIds = computed(() => store.items.filter((item) => !item.read).map((item) => item.id))

onMounted(() => {
  store.connect()
  void store.pull()
})
</script>

<template>
  <el-popover placement="bottom-end" trigger="click" width="420" popper-class="notification-popover">
    <template #reference>
      <el-badge :value="store.unreadCount" :hidden="store.unreadCount === 0">
        <el-button data-testid="notification-open" :icon="Bell" circle aria-label="通知中心" class="ghost-icon-button" />
      </el-badge>
    </template>
    <div class="popover-head">
      <div>
        <strong>通知中心</strong>
        <span data-testid="notification-connection" :class="['connection', store.connected ? 'online' : 'offline']">
          {{ store.connected ? 'WebSocket 已连接' : store.reconnecting ? '重连中' : '离线' }}
        </span>
      </div>
      <div class="icon-actions">
        <el-button data-testid="notification-pull" :icon="Refresh" circle size="small" aria-label="补拉通知" @click="store.pull()" />
        <el-button data-testid="notification-mark-read" :icon="Check" circle size="small" aria-label="全部已读" @click="store.markRead(unreadIds)" />
      </div>
    </div>
    <el-scrollbar height="320px">
      <div v-for="item in store.items" :key="item.id" data-testid="notification-row" class="notice-row" :class="{ unread: !item.read }">
        <span class="notice-dot"></span>
        <div>
          <div class="notice-title">{{ item.title }}</div>
          <div class="notice-content">{{ item.content }}</div>
          <div class="notice-meta">{{ item.topic }} · {{ item.createdAt }}</div>
        </div>
      </div>
      <el-empty v-if="store.items.length === 0" description="暂无通知" :image-size="92" />
    </el-scrollbar>
  </el-popover>
</template>
