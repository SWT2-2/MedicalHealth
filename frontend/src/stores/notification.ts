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
    ws: undefined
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
    },
    async loadLatest(size = 20, token?: string) {
      this.loading = true;
      this.error = undefined;
      try {
        const items = await notificationApi.list({ size }, token);
        this.items = sortByCursorDesc(items);
        this.cursor = items.reduce((max, item) => Math.max(max, Number(item.cursor || item.notificationId || 0)), this.cursor);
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
    connectWebSocket() {
      this.connected = false;
    },
    disconnect() {
      if (this.ws) {
        this.ws.close();
        this.ws = undefined;
      }
      this.connected = false;
    }
  }
});
