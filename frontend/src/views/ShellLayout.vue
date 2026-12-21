<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage, ElMessageBox } from "element-plus";
import { Bell, Fold, Hide, Search, SwitchButton, User, ArrowLeft, View } from "@element-plus/icons-vue";
import { CircleCheck, Document, FirstAidKit, Tickets, Wallet, ChatDotRound } from "@element-plus/icons-vue";
import NotificationCenter from "../components/common/NotificationCenter.vue";
import { visibleMenus } from "../config/menu";
import { useAuthStore } from "../stores/auth";
import { useNotificationStore } from "../stores/notification";
import { useWorkflowStore } from "../stores/workflow";
import { authApi } from "../api/services";
import { demoResidentIdCard, isValidResidentIdCard, normalizeResidentIdCard } from "../utils/idCard";
import { maskSensitiveValue } from "../utils/privacy";

const route = useRoute();
const router = useRouter();
const auth = useAuthStore();
const notifications = useNotificationStore();
const workflow = useWorkflowStore();
const collapsed = ref(false);
const mobileDrawerVisible = ref(false);
const menuSearch = ref("");
const showProfilePlain = ref(false);
const notificationVisible = ref(false);
const lastRouteNotice = ref("");
const isPatient = computed(() => auth.role === "PATIENT");
const profileVisible = ref(false);
const profileSaving = ref(false);
const MOBILE_PHONE_PATTERN = /^1[3-9]\d{9}$/;

const menus = computed(() => visibleMenus(auth.role, auth.permissions));
const activeNotificationToken = computed(() => workflow.patientToken || auth.token);
const grouped = computed(() => {
  const kw = menuSearch.value.trim().toLowerCase();
  const filtered = kw
    ? menus.value.filter((item) => item.title.toLowerCase().includes(kw) || item.group.toLowerCase().includes(kw))
    : menus.value;
  const map = new Map<string, typeof menus.value>();
  filtered.forEach((item) => {
    const list = map.get(item.group) || [];
    list.push(item);
    map.set(item.group, list);
  });
  return Array.from(map.entries());
});

function toggleSidebar() {
  if (typeof window !== "undefined" && window.innerWidth <= 720) {
    mobileDrawerVisible.value = !mobileDrawerVisible.value;
    return;
  }
  collapsed.value = !collapsed.value;
}

async function logout() {
  // Server-side revocation: bump tokenVersion so the 12h access token cannot be replayed.
  try {
    await authApi.logout();
  } catch {
    // Token may already be expired/invalid; local cleanup still runs.
  }
  auth.logout();
  workflow.resetPatient();
  notifications.reset();
  router.push("/login");
}

function openNotifications() {
  if (isPatient.value) {
    notificationVisible.value = false;
    router.push({
      path: "/app/patient-portal",
      query: {
        ...route.query,
        patientTab: "record",
        patientSection: "notifications",
        notificationAt: String(Date.now())
      }
    });
    return;
  }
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

onBeforeUnmount(() => {
  notifications.disconnect();
});

const profileForm = reactive({
  realName: workflow.patient.realName,
  phone: workflow.patient.phone,
  gender: workflow.patient.gender,
  birthDate: workflow.patient.birthDate,
  idDocumentType: workflow.patient.idDocumentType,
  idDocumentNo: workflow.patient.idDocumentNo,
  address: workflow.patient.address
});
const profilePhoneError = computed(() => {
  const phone = profileForm.phone.trim();
  return phone && !MOBILE_PHONE_PATTERN.test(phone) ? "请输入有效的患者手机号" : "";
});
const profileIdCardError = computed(() => {
  if (profileForm.idDocumentType !== "ID_CARD") return "";
  const idDocumentNo = normalizeResidentIdCard(profileForm.idDocumentNo || "");
  return idDocumentNo && !isValidResidentIdCard(idDocumentNo) ? "请输入有效的居民身份证号" : "";
});

const patientTimeline = computed(() => [
  { label: "AI 问诊", done: Boolean(workflow.triage), icon: ChatDotRound },
  { label: "线上挂号", done: Boolean(workflow.registration || workflow.registrations.length), icon: Tickets },
  { label: "缴费", done: workflow.bills.length > 0 && workflow.bills.filter((b) => b.status === "UNPAID").length === 0, icon: Wallet },
  { label: "诊疗结果", done: Boolean(workflow.prescriptions.length || workflow.dispenseOrders.length || workflow.examTasks.length || workflow.labTasks.length || workflow.treatmentTasks.length), icon: FirstAidKit },
  { label: "病历归档", done: workflow.medicalRecords.some((item) => String(item.status).toUpperCase() === "ARCHIVED"), icon: Document }
]);

function syncProfileForm() {
  const phone = workflow.patient.phone || profileForm.phone || "13800000000";
  const idDocumentNo = normalizeResidentIdCard(workflow.patient.idDocumentNo || "");
  Object.assign(profileForm, {
    realName: workflow.patient.realName,
    phone,
    gender: workflow.patient.gender,
    birthDate: workflow.patient.birthDate,
    idDocumentType: workflow.patient.idDocumentType,
    idDocumentNo: isValidResidentIdCard(idDocumentNo) ? idDocumentNo : demoResidentIdCard(phone),
    address: workflow.patient.address
  });
}

function openProfile() {
  syncProfileForm();
  profileVisible.value = true;
}

async function saveProfile() {
  if (profileSaving.value || workflow.busy) return;
  if (profilePhoneError.value) {
    ElMessage.error("请输入有效的患者手机号");
    return;
  }
  if (profileIdCardError.value) {
    ElMessage.error(profileIdCardError.value);
    return;
  }
  profileSaving.value = true;
  try {
    await ElMessageBox.confirm("确认保存个人资料变更？保存后将同步患者档案。", "确认保存资料", {
      type: "warning",
      confirmButtonText: "确认保存",
      cancelButtonText: "取消"
    });
    await workflow.updatePatientProfile({
      ...profileForm,
      idDocumentNo: normalizeResidentIdCard(profileForm.idDocumentNo || "")
    });
    syncProfileForm();
    ElMessage.success("个人资料已保存");
  } catch (error: any) {
    if (error === "cancel") return;
    ElMessage.error(error?.message || "保存失败");
  } finally {
    profileSaving.value = false;
  }
}
</script>

<template>
  <main v-if="isPatient" class="patient-shell">
    <div class="p-phone-frame">
      <div class="p-phone-screen">
        <div class="p-dynamic-island" aria-hidden="true"></div>
        <header class="p-phone-native-header">
          <div class="p-phone-title-row">
            <span class="p-phone-eyebrow">智能门诊</span>
            <h1>{{ route.meta.title || "患者门户" }}</h1>
          </div>
          <div class="p-status-controls" aria-label="患者端快捷操作">
            <el-button :icon="User" circle size="small" @click="openProfile" />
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

        <transition name="profile-slide">
          <div v-if="profileVisible" class="p-profile-screen">
            <header class="p-profile-navbar">
              <el-button :icon="ArrowLeft" circle size="small" @click="profileVisible = false" />
              <span class="p-profile-navbar-title">个人中心</span>
              <span class="p-profile-navbar-spacer"></span>
            </header>
            <div class="p-profile-scroll">
              <div class="p-profile-body">
                <div class="p-profile-hero">
                  <div class="p-profile-avatar">{{ (workflow.patient.realName || "患").charAt(0) }}</div>
                  <div class="p-profile-hero-text">
                    <h2>{{ workflow.patient.realName || "患者端" }}</h2>
                    <p class="muted">东软云医院 · 患者档案</p>
                  </div>
                </div>

                <div class="p-profile-info-card">
                  <div class="p-profile-info-item">
                    <span class="muted">病历号</span>
                    <strong>{{ workflow.patient.recordNo || workflow.patient.patientId || "未建档" }}</strong>
                  </div>
                  <div class="p-profile-info-item">
                    <span class="muted">手机号</span>
                    <strong>{{ showProfilePlain ? (workflow.patient.phone || "-") : maskSensitiveValue(workflow.patient.phone, "phone") }}</strong>
                  </div>
                  <div class="p-profile-info-item">
                    <span class="muted">隐私显示</span>
                    <el-button size="small" text :icon="showProfilePlain ? Hide : View" @click="showProfilePlain = !showProfilePlain">
                      {{ showProfilePlain ? "隐藏明文" : "查看明文" }}
                    </el-button>
                  </div>
                </div>

                <div class="p-profile-section-head">
                  <h3>个人档案</h3>
                  <span class="p-profile-section-sub">维护个人档案信息，保存后同步至诊疗系统</span>
                </div>
                <div class="p-profile-form-card">
                  <el-form label-position="top">
                    <el-form-item label="姓名">
                      <el-input v-model="profileForm.realName" placeholder="患者真实姓名" />
                    </el-form-item>
                    <el-form-item label="手机号" :error="profilePhoneError">
                      <el-input v-model="profileForm.phone" placeholder="用于登录与通知" />
                    </el-form-item>
                    <div class="p-profile-field-stack">
                      <el-form-item label="性别">
                        <el-radio-group v-model="profileForm.gender" class="p-profile-gender-control">
                          <el-radio-button value="MALE">男</el-radio-button>
                          <el-radio-button value="FEMALE">女</el-radio-button>
                        </el-radio-group>
                      </el-form-item>
                      <el-form-item label="出生日期" class="p-profile-date-field">
                        <el-date-picker v-model="profileForm.birthDate" value-format="YYYY-MM-DD" type="date" class="full-width" />
                      </el-form-item>
                    </div>
                    <el-form-item label="证件类型">
                      <el-select v-model="profileForm.idDocumentType" class="full-width" popper-class="clinselect-popper">
                        <el-option label="居民身份证" value="ID_CARD" />
                        <el-option label="护照（暂不开放）" value="PASSPORT" disabled />
                        <el-option label="其他证件（暂不开放）" value="OTHER" disabled />
                      </el-select>
                    </el-form-item>
                    <el-form-item label="身份证号" :error="profileIdCardError">
                      <el-input v-model="profileForm.idDocumentNo" placeholder="18位身份证号" />
                    </el-form-item>
                    <el-form-item label="地址">
                      <el-input v-model="profileForm.address" placeholder="可选" />
                    </el-form-item>
                    <el-button type="primary" :loading="profileSaving" :disabled="profileSaving || workflow.busy" @click="saveProfile">保存资料</el-button>
                  </el-form>
                </div>

                <div class="p-profile-section-head">
                  <h3>就诊闭环状态</h3>
                  <span class="p-profile-section-sub">从问诊到归档的完整流程追踪</span>
                </div>
                <div class="p-profile-timeline">
                  <div v-for="item in patientTimeline" :key="item.label" :class="{ done: item.done }">
                    <el-icon><component :is="item.done ? CircleCheck : item.icon" /></el-icon>
                    <span>{{ item.label }}</span>
                  </div>
                </div>
              </div>
            </div>
          </div>
        </transition>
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
      <div v-if="!collapsed && menus.length > 15" class="sidebar-search">
        <el-input v-model="menuSearch" size="small" clearable placeholder="搜索功能菜单..." :prefix-icon="Search" />
      </div>
      <el-scrollbar>
        <el-menu
          :default-active="String(route.name || '')"
          :collapse="collapsed"
          :unique-opened="menus.length > 15"
          router
          background-color="transparent"
          text-color="#6e6e73"
          active-text-color="#1d1d1f"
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
          <el-button :icon="Fold" circle @click="toggleSidebar" />
          <div>
            <strong>{{ route.meta.title || "工作台" }}</strong>
            <div class="muted topbar-subtitle">当前岗位：{{ auth.roleLabel }}</div>
          </div>
        </div>
        <div class="toolbar">
          <el-tag v-if="auth.role === 'PATIENT'" type="success" effect="light">患者 {{ workflow.patient.realName }}</el-tag>
          <el-badge class="notification-badge" :value="notifications.unreadCount" :hidden="notifications.unreadCount === 0" :max="99">
            <el-button class="notification-trigger" @click="openNotifications">
              <el-icon><Bell /></el-icon>
              <span>通知中心</span>
            </el-button>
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
    <el-drawer v-model="mobileDrawerVisible" title="功能导航" direction="ltr" size="min(280px, 82vw)">
      <el-menu
        :default-active="String(route.name || '')"
        router
        @select="mobileDrawerVisible = false"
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
    </el-drawer>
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

.p-phone-screen::after {
  content: "";
  position: absolute;
  bottom: 6px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 100;
  width: 104px;
  height: 4px;
  border-radius: 100px;
  background: rgba(29, 29, 31, 0.24);
  pointer-events: none;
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

.p-phone-native-header {
  flex: 0 0 auto;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 10px;
  padding: max(env(safe-area-inset-top), 54px) 20px 14px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.98) 0%, rgba(255, 255, 255, 0.72) 100%);
  backdrop-filter: blur(22px) saturate(170%);
}

.p-phone-title-row {
  flex: 1 1 auto;
  min-width: 0;
}

.p-phone-eyebrow {
  display: block;
  margin-bottom: 4px;
  color: #5f6f74;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

.p-phone-title-row h1 {
  margin: 0;
  color: #1d1d1f;
  font-size: 31px;
  font-weight: 700;
  letter-spacing: -0.02em;
  line-height: 1.05;
  white-space: nowrap;
  overflow: visible;
  text-overflow: clip;
}

.p-status-controls {
  padding: 5px;
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
  border: 1px solid rgba(255, 255, 255, 0.78);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.64);
  backdrop-filter: blur(20px) saturate(180%);
  box-shadow: 0 12px 28px rgba(0, 0, 0, 0.07);
}

.p-status-controls :deep(.el-button) {
  width: 30px;
  height: 30px;
  margin: 0;
  border: none;
  border-radius: 999px;
  background: rgba(242, 242, 247, 0.9);
  color: #1d1d1f;
  box-shadow: none;
}

.p-status-controls :deep(.el-button:hover) {
  background: #ffffff;
  transform: translateY(-1px);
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
  padding: 8px 18px 92px;
}

.sidebar-search {
  padding: 10px 12px 2px;
}

.app-shell {
  min-height: 100vh;
  padding: 18px;
  gap: 18px;
  background:
    radial-gradient(circle at 18% 0%, rgba(0, 122, 255, 0.055), transparent 30%),
    radial-gradient(circle at 88% 10%, rgba(52, 199, 89, 0.06), transparent 28%),
    linear-gradient(180deg, #f5f5f7 0%, #f5f5f7 100%);
}

.sidebar {
  overflow: hidden;
  border: 1px solid rgba(255, 255, 255, 0.78);
  border-right: 1px solid rgba(0, 0, 0, 0.05);
  border-radius: 24px;
  background: rgba(255, 255, 255, 0.6);
  color: #1d1d1f;
  backdrop-filter: blur(40px) saturate(200%);
  transition: width 0.2s ease;
  box-shadow: 0 18px 52px rgba(0, 0, 0, 0.055);
}

.sidebar-brand {
  height: 68px;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 18px;
  border-bottom: 1px solid rgba(0, 0, 0, 0.045);
  color: #1d1d1f;
}

.logo-mark {
  display: inline-grid;
  place-items: center;
  width: 40px;
  height: 40px;
  border-radius: 14px;
  background: #ffffff;
  color: #007aff;
  font-weight: 800;
  box-shadow: 0 8px 22px rgba(0, 122, 255, 0.12), inset 0 0 0 1px rgba(0, 122, 255, 0.08);
}

.sidebar :deep(.el-menu) {
  border-right: none;
  padding: 10px 8px;
}

.sidebar :deep(.el-sub-menu__title),
.sidebar :deep(.el-menu-item) {
  height: 42px;
  margin: 4px 0;
  border-radius: 14px;
  color: #6e6e73;
  font-weight: 600;
}

.sidebar :deep(.el-sub-menu__title:hover),
.sidebar :deep(.el-menu-item:hover) {
  background: rgba(255, 255, 255, 0.7);
  color: #1d1d1f;
}

.sidebar :deep(.el-menu-item.is-active) {
  background: #ffffff;
  color: #1d1d1f;
  box-shadow: 0 8px 24px rgba(0, 0, 0, 0.055), 0 1px 2px rgba(0, 0, 0, 0.025);
}

.topbar {
  height: 68px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-left: 18px;
  padding: 0 20px;
  border: 1px solid rgba(255, 255, 255, 0.86);
  border-radius: 24px;
  background: rgba(255, 255, 255, 0.72);
  backdrop-filter: blur(28px) saturate(180%);
  box-shadow: 0 12px 34px rgba(0, 0, 0, 0.045);
}

.topbar-subtitle {
  margin-top: 3px;
  font-size: 12px;
}

.notification-badge {
  display: inline-flex;
}

.notification-trigger {
  position: relative;
  min-height: 40px;
  padding: 0 16px;
  border: none;
  border-radius: 999px;
  background:
    linear-gradient(180deg, rgba(255, 255, 255, 0.86), rgba(245, 245, 247, 0.92));
  color: #1d1d1f;
  font-weight: 800;
  box-shadow: 0 10px 24px rgba(15, 23, 42, 0.055), 0 0 0 1px rgba(15, 23, 42, 0.045) inset;
}

.notification-trigger:hover,
.notification-trigger:focus {
  background: #ffffff;
  color: #007aff;
  transform: translateY(-1px);
  box-shadow: 0 14px 28px rgba(15, 23, 42, 0.08), 0 0 0 1px rgba(0, 122, 255, 0.12) inset;
}

.notification-trigger :deep(.el-icon) {
  margin-right: 6px;
}

.notification-trigger i {
  position: absolute;
  top: 9px;
  right: 10px;
  width: 6px;
  height: 6px;
  border-radius: 999px;
  background: #007aff;
  box-shadow: 0 0 0 4px rgba(0, 122, 255, 0.1);
}

.notification-badge :deep(.el-badge__content) {
  border: 2px solid rgba(255, 255, 255, 0.96);
  box-shadow: 0 6px 14px rgba(255, 59, 48, 0.18);
  font-weight: 850;
}

.main-area {
  min-height: calc(100vh - 68px);
  padding: 18px 0 0 18px;
  background: transparent;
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

@media (max-width: 768px) {
  .patient-shell {
    padding: 0;
    justify-content: flex-start;
    background: #f5f5f7;
  }

  .p-phone-frame {
    width: 100%;
    max-width: 100%;
    min-height: 100vh;
    height: auto;
    aspect-ratio: auto;
    border: none;
    border-radius: 0;
    box-shadow: none;
    overflow: visible;
  }

  .p-phone-screen {
    min-height: 100vh;
    height: auto;
  }

  .p-phone-scroll {
    flex: 1 1 auto;
    overflow: visible;
  }

  .p-dynamic-island,
  .p-phone-screen::after {
    display: none;
  }

  .p-phone-native-header {
    padding: 14px 16px 10px;
  }

  .p-phone-content {
    padding: 8px 14px 28px;
  }
}
</style>

<style scoped>
.p-profile-screen {
  position: absolute;
  inset: 0;
  z-index: 50;
  display: flex;
  flex-direction: column;
  background: linear-gradient(180deg, #ffffff 0%, #fbfbfc 46%, #f5f5f7 100%);
}

.p-profile-navbar {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 14px 16px 12px;
  background: linear-gradient(180deg, rgba(255, 255, 255, 0.96) 0%, rgba(255, 255, 255, 0.86) 100%);
  backdrop-filter: blur(16px);
  border-bottom: 1px solid rgba(0, 0, 0, 0.05);
}

.p-profile-navbar-title {
  color: #1d1d1f;
  font-size: 16px;
  font-weight: 700;
  letter-spacing: -0.015em;
}

.p-profile-navbar-spacer {
  width: 32px;
  flex-shrink: 0;
}

.p-profile-navbar :deep(.el-button) {
  border-radius: 12px;
  color: #0f766e;
}

.p-profile-scroll {
  flex: 1 1 0;
  min-height: 0;
  overflow-y: auto;
  overflow-x: hidden;
  -ms-overflow-style: none;
  scrollbar-width: none;
}

.p-profile-scroll::-webkit-scrollbar {
  display: none;
}

.p-profile-body {
  min-height: 100%;
  padding: 18px 18px 44px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

/* ===== Profile Hero ===== */
.p-profile-hero {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 4px 4px 8px;
}

.p-profile-avatar {
  flex-shrink: 0;
  width: 52px;
  height: 52px;
  border-radius: 16px;
  background: linear-gradient(160deg, #0f766e 0%, #0c5750 100%);
  color: #fff;
  font-size: 24px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 10px 24px rgba(15, 118, 110, 0.2);
}

.p-profile-hero-text h2 {
  margin: 0;
  font-size: 24px;
  font-weight: 700;
  letter-spacing: -0.025em;
  line-height: 1.12;
  color: #1d1d1f;
}

.p-profile-hero-text .muted {
  margin: 4px 0 0;
  color: #0f766e;
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 0.08em;
  text-transform: uppercase;
}

/* ===== Profile Info Card ===== */
.p-profile-info-card {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 10px;
}

.p-profile-info-item {
  position: relative;
  padding: 14px 16px 13px;
  border: none;
  border-radius: 18px;
  background: linear-gradient(160deg, #ffffff 0%, #f5f5f7 100%);
  box-shadow: 0 1px 0 rgba(255, 255, 255, 0.9) inset, 0 6px 18px rgba(0, 0, 0, 0.035);
  overflow: hidden;
}

.p-profile-info-item::before {
  content: "";
  position: absolute;
  top: 0;
  left: 0;
  width: 3px;
  height: 100%;
  background: linear-gradient(180deg, #0f766e, rgba(15, 118, 110, 0.15));
}

.p-profile-info-item .muted {
  display: block;
  color: #86868b;
  font-size: 11px;
  font-weight: 600;
  letter-spacing: 0.04em;
}

.p-profile-info-item strong {
  display: block;
  margin-top: 8px;
  color: #1d1d1f;
  font-size: 13px;
  font-weight: 700;
  letter-spacing: -0.01em;
  line-height: 1.2;
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

/* ===== Section Head ===== */
.p-profile-section-head {
  display: flex;
  flex-direction: column;
  gap: 3px;
  margin-top: 6px;
}

.p-profile-section-head h3 {
  margin: 2px 0 0;
  font-size: 17px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: #1d1d1f;
}

.p-profile-section-sub {
  color: #a8a8ae;
  font-size: 12px;
  font-weight: 500;
  line-height: 1.4;
}

/* ===== Profile Form Card ===== */
.p-profile-form-card {
  padding: 18px;
  border-radius: 20px;
  background: linear-gradient(165deg, #ffffff 0%, #f7fbfa 100%);
  border: 1px solid rgba(15, 118, 110, 0.06);
  box-shadow: 0 8px 24px rgba(15, 118, 110, 0.04), 0 1px 0 rgba(255, 255, 255, 0.9) inset;
}

.p-profile-form-card :deep(.el-form-item) {
  margin-bottom: 14px;
}

.p-profile-form-card :deep(.el-form-item__label) {
  font-size: 12px;
  font-weight: 600;
  color: #6f6f76;
  margin-bottom: 7px;
  padding: 0;
  letter-spacing: 0.01em;
}

.p-profile-form-card :deep(.el-input__wrapper),
.p-profile-form-card :deep(.el-select__wrapper),
.p-profile-form-card :deep(.el-date-editor.el-input__wrapper) {
  border-radius: 14px;
  background: #f2f2f7;
  box-shadow: inset 0 0 0 0.5px rgba(0, 0, 0, 0.04) !important;
  transition: box-shadow 180ms ease;
}

.p-profile-form-card :deep(.el-form-item:focus-within .el-input__wrapper),
.p-profile-form-card :deep(.el-form-item:focus-within .el-select__wrapper) {
  box-shadow: 0 0 0 2px #1d1d1f inset, 0 4px 12px rgba(0, 0, 0, 0.04) !important;
}

.p-profile-form-card :deep(.el-date-editor.el-input),
.p-profile-form-card :deep(.el-date-editor.el-input__inner),
.p-profile-date-field :deep(.el-date-editor) {
  width: 100%;
  min-width: 0;
  max-width: 100%;
}

.p-profile-form-card :deep(.el-date-editor .el-input__wrapper),
.p-profile-date-field :deep(.el-input__wrapper) {
  width: 100%;
  flex: 1 1 auto;
  min-width: 0;
  padding-left: 12px;
  padding-right: 10px;
}

.p-profile-form-card :deep(.el-date-editor .el-input__inner),
.p-profile-date-field :deep(.el-input__inner) {
  width: 100% !important;
  min-width: 0;
  font-size: 15px;
  letter-spacing: 0;
  text-overflow: clip;
}

.p-profile-form-card :deep(.el-input__inner),
.p-profile-form-card :deep(.el-select__selected-item) {
  font-size: 15px;
}

.p-profile-form-card :deep(.el-input__inner::placeholder) {
  color: #c4c4ca;
}

.p-profile-form-card :deep(.el-radio-group),
.p-profile-gender-control {
  width: 100%;
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 4px;
  padding: 3px;
  border-radius: 14px;
  background: #e3e3e8;
}

.p-profile-form-card :deep(.el-radio-button) {
  width: 100%;
  min-width: 0;
}

.p-profile-form-card :deep(.el-radio-button__inner) {
  width: 100%;
  min-width: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  border-radius: 11px;
  font-weight: 600;
  padding-left: 0;
  padding-right: 0;
  text-align: center;
}

.p-profile-form-card :deep(.el-radio-button__original-radio:checked + .el-radio-button__inner) {
  background: #0f766e;
  color: #ffffff;
  border-color: #0f766e;
  box-shadow: 0 3px 10px rgba(15, 118, 110, 0.24);
}

.p-profile-form-card :deep(.el-button--primary) {
  width: 100%;
  border-radius: 16px;
  font-weight: 600;
  height: 46px;
  background: #1d1d1f;
  border-color: #1d1d1f;
  box-shadow: 0 10px 24px rgba(29, 29, 31, 0.18);
}

.p-profile-form-card :deep(.el-button--primary:hover) {
  background: #0f1112;
}

.p-profile-field-stack {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 0;
}

.p-profile-field-stack :deep(.el-form-item) {
  min-width: 0;
}

/* ===== Profile Timeline ===== */
.p-profile-timeline {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 7px;
}

.p-profile-timeline div {
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 5px;
  min-height: 52px;
  padding: 8px 4px;
  border: none;
  border-radius: 14px;
  background: #f5f5f7;
  color: #a8a8ae;
  font-size: 10px;
  font-weight: 600;
  line-height: 1.2;
  text-align: center;
  transition: all 200ms cubic-bezier(0.25, 0.8, 0.25, 1);
}

.p-profile-timeline div :deep(.el-icon) {
  font-size: 16px;
}

.p-profile-timeline div.done {
  background: linear-gradient(160deg, #eefaf5 0%, #e0f4ec 100%);
  color: #0f766e;
  font-weight: 700;
  box-shadow: 0 4px 14px rgba(15, 118, 110, 0.12);
}

/* ===== Transition ===== */
.profile-slide-enter-active,
.profile-slide-leave-active {
  transition: transform 350ms cubic-bezier(0.25, 0.8, 0.25, 1), opacity 200ms ease;
}

.profile-slide-enter-from,
.profile-slide-leave-to {
  transform: translateX(100%);
  opacity: 0.5;
}
</style>
