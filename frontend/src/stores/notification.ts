import { defineStore } from "pinia";
import { notificationApi } from "../api/services";
import type { NotificationItem } from "../types";

interface NotificationState {
  items: NotificationItem[];
  unreadCount: number;
  loading: boolean;
  error?: string;
  cursor: number;
  hasMore: boolean;
  connected: boolean;
  ws?: WebSocket;
  reconnectTimer?: number;
  heartbeatTimer?: number;
  reconnectAttempts: number;
  token?: string;
}

function sortByCursorDesc(items: NotificationItem[]) {
  return [...items].sort((left, right) => Number(right.cursor || 0) - Number(left.cursor || 0));
}

function mergeItems(existing: NotificationItem[], incoming: NotificationItem[]) {
  const map = new Map<number, NotificationItem>();
  existing.forEach((item) => map.set(item.notificationId, item));
  incoming.forEach((item) => map.set(item.notificationId, item));
  return sortByCursorDesc(Array.from(map.values()));
}

function countUnread(items: NotificationItem[]) {
  return items.filter((item) => item.status === "UNREAD").length;
}

function readError(error: unknown) {
  if (error instanceof Error) return error.message;
  return "通知加载失败";
}

export const useNotificationStore = defineStore("notification", {
  state: (): NotificationState => ({
    items: [],
    unreadCount: 0,
    loading: false,
    error: undefined,
    cursor: 0,
    hasMore: false,
    connected: false,
    ws: undefined,
    reconnectTimer: undefined,
    heartbeatTimer: undefined,
    reconnectAttempts: 0,
    token: undefined
  }),
  actions: {
    reset() {
      this.disconnect();
      this.items = [];
      this.unreadCount = 0;
      this.loading = false;
      this.error = undefined;
      this.cursor = 0;
      this.hasMore = false;
      this.reconnectAttempts = 0;
      this.token = undefined;
    },
    async loadLatest(size = 20, token?: string) {
      this.loading = true;
      this.error = undefined;
      try {
        const items = await notificationApi.list({ size }, token);
        this.items = mergeItems(this.items, items);
        this.cursor = this.items.reduce((max, item) => Math.max(max, Number(item.cursor || item.notificationId || 0)), this.cursor);
        this.unreadCount = countUnread(this.items);
        this.hasMore = items.length >= size;
        return this.items;
      } catch (error) {
        this.error = readError(error);
        throw error;
      } finally {
        this.loading = false;
      }
    },
    async pullAfterCursor(size = 50, token?: string) {
      this.loading = true;
      this.error = undefined;
      try {
        const response = await notificationApi.pull({ afterCursor: this.cursor, size }, token);
        this.items = mergeItems(this.items, response.notifications);
        this.cursor = response.nextCursor ?? this.cursor;
        this.hasMore = response.hasMore;
        this.unreadCount = countUnread(this.items);
        return response.notifications;
      } catch (error) {
        this.error = readError(error);
        throw error;
      } finally {
        this.loading = false;
      }
    },
    async markRead(notificationId: number, token?: string) {
      const updated = await notificationApi.markRead([notificationId], token);
      this.items = mergeItems(this.items, updated);
      this.unreadCount = countUnread(this.items);
      return updated;
    },
    async markAllRead(token?: string) {
      const ids = this.items
        .filter((item) => item.status === "UNREAD")
        .map((item) => item.notificationId);
      if (!ids.length) return [];
      const updated = await notificationApi.markRead(ids, token);
      this.items = mergeItems(this.items, updated);
      this.unreadCount = countUnread(this.items);
      return updated;
    },
    connectWebSocket(token?: string) {
      if (!token) return;
      this.token = token;
      if (this.ws && (this.ws.readyState === WebSocket.CONNECTING || this.ws.readyState === WebSocket.OPEN)) return;
      this.connected = false;
      const protocol = window.location.protocol === "https:" ? "wss:" : "ws:";
      const url = `${protocol}//${window.location.host}/ws/notifications?access_token=${encodeURIComponent(token)}`;
      const socket = new WebSocket(url);
      this.ws = socket;
      socket.onopen = () => {
        this.connected = true;
        this.error = undefined;
        this.reconnectAttempts = 0;
        this.pullAfterCursor(50, this.token).catch(() => undefined);
        this.heartbeatTimer = window.setInterval(() => {
          if (this.ws?.readyState === WebSocket.OPEN) this.ws.send("PING");
        }, 30000);
      };
      socket.onmessage = (event) => {
        try {
          const payload = JSON.parse(event.data);
          if (payload.type === "PONG") return;
          const item = payload.notification as NotificationItem | undefined;
          if (!item?.notificationId) return;
          this.items = mergeItems(this.items, [item]);
          this.cursor = Math.max(this.cursor, Number(item.cursor || item.notificationId || 0));
          this.unreadCount = countUnread(this.items);
        } catch {
          this.error = "通知消息解析失败";
        }
      };
      socket.onerror = () => {
        this.error = "通知 WebSocket 连接异常，已保留 REST 补拉";
      };
      socket.onclose = () => {
        if (this.ws === socket) {
          this.ws = undefined;
          this.connected = false;
        }
        if (this.heartbeatTimer) {
          window.clearInterval(this.heartbeatTimer);
          this.heartbeatTimer = undefined;
        }
        if (!this.token) return;
        const delay = Math.min(30000, 1000 * 2 ** this.reconnectAttempts);
        this.reconnectAttempts += 1;
        this.reconnectTimer = window.setTimeout(() => this.connectWebSocket(this.token), delay);
      };
    },
    disconnect() {
      this.token = undefined;
      if (this.reconnectTimer) {
        window.clearTimeout(this.reconnectTimer);
        this.reconnectTimer = undefined;
      }
      if (this.heartbeatTimer) {
        window.clearInterval(this.heartbeatTimer);
        this.heartbeatTimer = undefined;
      }
      if (this.ws) {
        this.ws.close();
        this.ws = undefined;
      }
      this.connected = false;
    }
  }
});
