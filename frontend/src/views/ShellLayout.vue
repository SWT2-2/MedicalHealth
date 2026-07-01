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
const isPatient = computed(() => auth.role === "PATIENT");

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
  <main v-if="isPatient" class="patient-shell">
    <div class="p-phone-frame">
      <div class="p-phone-screen">
        <div class="p-dynamic-island" aria-hidden="true"></div>
        <header class="p-phone-statusbar">
          <span class="p-status-title">{{ route.meta.title || "患者门户" }}</span>
          <div class="p-status-controls">
            <el-badge :value="notifications.unreadCount" :hidden="notifications.unreadCount === 0" :max="99">
              <el-button :icon="Bell" circle size="small" @click="openNotifications" />
            </el-badge>
            <el-button :icon="SwitchButton" circle size="small" type="danger" plain @click="logout" />
          </div>
        </header>
        <div class="p-phone-scroll">
          <div class="p-phone-content">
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
          </div>
        </div>
        <div class="p-home-indicator" aria-hidden="true"></div>
      </div>
    </div>
    <NotificationCenter v-model="notificationVisible" />
  </main>

  <el-container v-else class="app-shell">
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
          background-color="transparent"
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
.patient-shell {
  position: relative;
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  justify-content: center;
  align-items: center;
  padding: 20px 16px 32px;
  background:
    linear-gradient(rgba(20, 33, 39, 0.028) 1px, transparent 1px),
    linear-gradient(90deg, rgba(20, 33, 39, 0.028) 1px, transparent 1px),
    linear-gradient(135deg, #f8f8fa 0%, #f1f4f5 44%, #f7f7f8 100%);
  background-size: 42px 42px, 42px 42px, auto;
}

.p-phone-frame {
  position: relative;
  width: min(430px, calc(100vw - 32px), calc((100vh - 60px) * 0.47669));
  aspect-ratio: 77.6 / 163;
  height: auto;
  border: 12px solid #1d1d1f;
  border-radius: 46px;
  overflow: hidden;
  background: linear-gradient(180deg, #ffffff 0%, #fbfbfc 46%, #f5f5f7 100%);
  box-shadow: 0 30px 80px rgba(0, 0, 0, 0.15), 0 10px 24px rgba(0, 0, 0, 0.08);
}

.p-phone-screen {
  position: relative;
  height: 100%;
  display: flex;
  flex-direction: column;
}

.p-dynamic-island {
  position: absolute;
  top: 10px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 100;
  width: 96px;
  height: 28px;
  border-radius: 14px;
  background: #000000;
  pointer-events: none;
}

.p-phone-statusbar {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 18px 24px 14px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.96) 0%, rgba(255, 255, 255, 0.86) 100%);
  backdrop-filter: blur(16px);
  border-bottom: 1px solid rgba(0, 0, 0, 0.05);
}

.p-status-title {
  color: #1d1d1f;
  font-size: 17px;
  font-weight: 700;
  letter-spacing: -0.015em;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.p-status-controls {
  display: flex;
  align-items: center;
  gap: 10px;
  flex-shrink: 0;
}

.p-status-controls :deep(.el-button) {
  border-radius: 12px;
}

.p-phone-scroll {
  flex: 1 1 0;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  -ms-overflow-style: none;
  scrollbar-width: none;
}

.p-phone-scroll::-webkit-scrollbar {
  display: none;
}

.p-phone-content {
  min-height: 100%;
  padding: 18px 18px 44px;
}

.p-home-indicator {
  position: absolute;
  bottom: 8px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 100;
  width: 110px;
  height: 5px;
  border-radius: 100px;
  background: #1d1d1f;
  pointer-events: none;
}

.app-shell {
  min-height: 100vh;
  background:
    radial-gradient(circle at 16% 0%, rgba(47, 155, 124, 0.12), transparent 28%),
    linear-gradient(180deg, #f6fbfe 0%, #eef4f8 100%);
}

.sidebar {
  background:
    linear-gradient(180deg, rgba(13, 55, 76, 0.98) 0%, rgba(8, 38, 56, 0.98) 100%);
  color: #fff;
  transition: width 0.2s ease;
  box-shadow: 14px 0 34px rgba(13, 38, 56, 0.16);
}

.sidebar-brand {
  height: 68px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 18px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.10);
}

.logo-mark {
  display: inline-grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: 12px;
  background: linear-gradient(135deg, #36b190, #1f7aa8);
  color: #fff;
  font-weight: 800;
  box-shadow: 0 12px 24px rgba(28, 133, 139, 0.32);
}

.sidebar :deep(.el-menu) {
  border-right: none;
  padding: 10px 8px;
}

.sidebar :deep(.el-sub-menu__title),
.sidebar :deep(.el-menu-item) {
  height: 42px;
  margin: 3px 0;
  border-radius: 12px;
}

.sidebar :deep(.el-sub-menu__title:hover),
.sidebar :deep(.el-menu-item:hover) {
  background: rgba(255, 255, 255, 0.09);
}

.sidebar :deep(.el-menu-item.is-active) {
  background: linear-gradient(90deg, rgba(47, 155, 124, 0.95), rgba(31, 122, 168, 0.95));
  box-shadow: 0 10px 22px rgba(18, 82, 96, 0.32);
}

.topbar {
  height: 68px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  border-bottom: 1px solid rgba(217, 229, 238, 0.85);
  background: rgba(255, 255, 255, 0.82);
  backdrop-filter: blur(16px);
  box-shadow: 0 8px 22px rgba(28, 53, 77, 0.05);
}

.topbar-subtitle {
  margin-top: 3px;
  font-size: 12px;
}

.main-area {
  min-height: calc(100vh - 68px);
  padding: 20px;
  background:
    radial-gradient(circle at 92% 4%, rgba(47, 155, 124, 0.08), transparent 28%),
    linear-gradient(180deg, #f5f9fc 0%, #eef4f8 100%);
}

.route-alert {
  margin-bottom: 14px;
}

@media (max-width: 720px) {
  .app-shell {
    display: block;
  }

  .sidebar {
    display: none;
  }

  .topbar {
    min-height: 62px;
    height: auto;
    padding: 8px 10px;
    gap: 8px;
    flex-wrap: wrap;
  }

  .topbar > .toolbar {
    max-width: 100%;
  }

  .topbar-subtitle {
    max-width: 190px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
  }

  .main-area {
    min-height: calc(100vh - 62px);
    padding: 10px;
  }
}

@media (max-width: 720px) {
  .patient-shell {
    padding: 10px 8px 20px;
  }

  .p-phone-frame {
    width: min(430px, calc(100vw - 16px), calc((100vh - 40px) * 0.47669));
  }
}
</style>
