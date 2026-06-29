<script setup lang="ts">
import { computed, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { Bell, Fold, SwitchButton } from "@element-plus/icons-vue";
import NotificationCenter from "../components/common/NotificationCenter.vue";
import { visibleMenus } from "../config/menu";
import { useAuthStore } from "../stores/auth";
import { useNotificationStore } from "../stores/notification";
import { useWorkflowStore } from "../stores/workflow";

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();
const notifications = useNotificationStore();
const workflow = useWorkflowStore();
const collapsed = ref(false);
const notificationVisible = ref(false);
const lastRouteNotice = ref("");

const menus = computed(() => visibleMenus(auth.role, auth.permissions));
const activeNotificationToken = computed(() => workflow.patientToken || auth.token);
const grouped = computed(() => {
  const map = new Map<string, typeof menus.value>();
  menus.value.forEach((item) => {
    const list = map.get(item.group) || [];
    list.push(item);
    map.set(item.group, list);
  });
  return Array.from(map.entries());
});

function logout() {
  auth.logout();
  workflow.resetPatient();
  notifications.reset();
  router.push("/login");
}

function openNotifications() {
  notificationVisible.value = true;
}

function showRouteNotice() {
  const reason = String(route.query.reason || "");
  const denied = String(route.query.denied || "");
  const key = `${reason}:${denied}`;
  if (!reason || key === lastRouteNotice.value) return;
  lastRouteNotice.value = key;
  if (reason === "forbidden") {
    ElMessage.warning("权限不足，已返回当前角色首页");
  }
}

onMounted(() => {
  notifications.loadLatest(20, activeNotificationToken.value).catch(() => undefined);
  notifications.connectWebSocket(activeNotificationToken.value);
});

watch(() => [route.query.reason, route.query.denied], showRouteNotice, { immediate: true });
watch(activeNotificationToken, (token) => {
  notifications.disconnect();
  notifications.connectWebSocket(token);
});
</script>

<template>
  <el-container class="app-shell">
    <el-aside :width="collapsed ? '72px' : '238px'" class="sidebar">
      <div class="sidebar-brand">
        <span class="logo-mark">HIS</span>
        <strong v-if="!collapsed">东软云医院</strong>
      </div>
      <el-scrollbar>
        <el-menu
          :default-active="String(route.name || '')"
          :collapse="collapsed"
          router
          background-color="#10364a"
          text-color="#dbeaf1"
          active-text-color="#ffffff"
        >
          <el-sub-menu v-for="[group, items] in grouped" :key="group" :index="group">
            <template #title>
              <el-icon><component :is="items[0].icon" /></el-icon>
              <span>{{ group }}</span>
            </template>
            <el-menu-item v-for="item in items" :key="item.key" :index="item.key" :route="item.path">
              <el-icon><component :is="item.icon" /></el-icon>
              <template #title>{{ item.title }}</template>
            </el-menu-item>
          </el-sub-menu>
        </el-menu>
      </el-scrollbar>
    </el-aside>

    <el-container>
      <el-header class="topbar">
        <div class="toolbar">
          <el-button :icon="Fold" circle @click="collapsed = !collapsed" />
          <div>
            <strong>{{ route.meta.title || "工作台" }}</strong>
            <div class="muted topbar-subtitle">{{ auth.roleLabel }} · 网关 {{ auth.apiBaseUrl }}</div>
          </div>
        </div>
        <div class="toolbar">
          <el-tag v-if="auth.role === 'PATIENT'" type="success" effect="light">患者 {{ workflow.patient.realName }}</el-tag>
          <el-badge :value="notifications.unreadCount" :hidden="notifications.unreadCount === 0" :max="99">
            <el-button :icon="Bell" @click="openNotifications">通知</el-button>
          </el-badge>
          <el-button :icon="SwitchButton" type="danger" plain @click="logout">退出</el-button>
        </div>
      </el-header>
      <el-main class="main-area">
        <el-alert
          v-if="route.query.reason === 'forbidden'"
          class="route-alert"
          type="warning"
          :closable="false"
          show-icon
          title="权限不足，已返回当前角色首页"
          description="当前账号角色不能访问刚才的页面，请切换到有权限的账号后再操作。"
        />
        <RouterView />
      </el-main>
    </el-container>
    <NotificationCenter v-model="notificationVisible" />
  </el-container>
</template>

<style scoped>
.app-shell {
  min-height: 100vh;
}

.sidebar {
  background: #10364a;
  color: #fff;
  transition: width 0.2s ease;
}

.sidebar-brand {
  height: 64px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 16px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.12);
}

.logo-mark {
  display: inline-grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: 8px;
  background: #2f9b7c;
  color: #fff;
  font-weight: 800;
}

.sidebar :deep(.el-menu) {
  border-right: none;
}

.topbar {
  height: 64px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid var(--line);
  background: #fff;
}

.topbar-subtitle {
  margin-top: 3px;
  font-size: 12px;
}

.main-area {
  min-height: calc(100vh - 64px);
  padding: 18px;
  background: #eef3f8;
}

.route-alert {
  margin-bottom: 14px;
}
</style>
