<template>
  <div class="demo-shell">
    <header class="demo-header">
      <div class="demo-brand">
        <div class="brand-mark">
          <span class="brand-dot"></span>
        </div>
        <div>
          <div class="brand-title">东软云医院 · 院内 3D 智能导航与数字孪生</div>
          <div class="brand-sub">智慧门诊楼 B1–8F 实时空间导引与负载均衡演示</div>
        </div>
      </div>

      <div class="demo-switch">
        <div v-if="!isCompanionView" class="seg-tabs">
          <button
            type="button"
            class="seg-btn"
            :class="{ active: activeView === 'PATIENT' }"
            @click="switchView('PATIENT')"
          >
            患者手机端 · 3D 导航
          </button>
          <button
            type="button"
            class="seg-btn"
            :class="{ active: activeView === 'ADMIN' }"
            @click="switchView('ADMIN')"
          >
            管理员端 · X-Ray 数字孪生
          </button>
        </div>

        <button type="button" class="login-link" @click="$router.push('/login')">
          进入完整云医院 →
        </button>
      </div>
    </header>

    <main v-if="isCompanionView" class="demo-patient-stage">
      <div class="demo-phone-frame">
        <div class="demo-phone-screen companion-screen">
          <div class="demo-dynamic-island" aria-hidden="true"></div>
          <div class="companion-body">
            <div class="comp-badge">
              <span class="comp-dot"></span>
              <span>家属陪诊实时同步视角 · 只读</span>
            </div>
            <h2 class="comp-title">东软云医院 · 智慧门诊楼</h2>
            <p class="comp-code">同步码：<strong>{{ companionDisplay.code }}</strong> · 更新于 {{ companionDisplay.updatedAt }}</p>

            <div class="comp-card">
              <div class="comp-row">
                <span>当前就诊阶段</span>
                <strong>{{ companionDisplay.stageBadge }}</strong>
              </div>
              <div class="comp-row">
                <span>患者当前楼层</span>
                <strong class="accent">{{ floorLabel(companionDisplay.currentFloor) }}</strong>
              </div>
              <div class="comp-row">
                <span>下一站目的地</span>
                <strong>{{ companionDisplay.nextStopLabel }}</strong>
              </div>
              <div class="comp-row">
                <span>预计剩余总耗时</span>
                <strong>约 {{ companionDisplay.etaMinutes }} 分钟</strong>
              </div>
              <div class="comp-row">
                <span>当前导航偏好</span>
                <strong>{{ companionDisplay.modeLabel }}</strong>
              </div>
            </div>

            <div class="comp-tip">
              实时通过院内低功耗信标与报到码锚点同步，家属无需进入诊区即可掌握患者动向。
            </div>

            <button type="button" class="comp-back-btn" @click="switchView('PATIENT')">
              切回患者 3D 导航视图
            </button>
          </div>
        </div>
      </div>
    </main>

    <main v-else-if="activeView === 'PATIENT'" class="demo-patient-stage">
      <div class="demo-phone-frame">
        <div class="demo-phone-screen">
          <div class="demo-dynamic-island" aria-hidden="true"></div>
          <div class="demo-phone-body">
            <SmartNavigationPanel :demo-fallback="true" />
          </div>
        </div>
      </div>
    </main>

    <main v-else class="demo-main">
      <AdminHospitalTwinDashboard broadcast-scope="demo" />
    </main>

    <DataSourceModal v-model="sourceModalOpen" />
  </div>
</template>

<script setup lang="ts">
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { useRoute, useRouter } from "vue-router";
import DataSourceModal from "../components/navigation/DataSourceModal.vue";
import { floorLabel } from "../components/navigation/pumchModel";
import {
  getOrCreateSyncCode,
  readCompanionSnapshot,
  type CompanionSnapshot
} from "../components/navigation/companionSnapshot";

// Heavy 3D panels are lazily loaded so the demo shell paints immediately.
const SmartNavigationPanel = defineAsyncComponent(
  () => import("../components/navigation/SmartNavigationPanel.vue")
);
const AdminHospitalTwinDashboard = defineAsyncComponent(
  () => import("../components/workspaces/AdminHospitalTwinDashboard.vue")
);

const route = useRoute();
const router = useRouter();
const isCompanionView = computed(() => route.query.companion === "1");
const activeView = ref<"PATIENT" | "ADMIN">(route.query.tab === "admin" ? "ADMIN" : "PATIENT");
const sourceModalOpen = ref(false);

function switchView(view: "PATIENT" | "ADMIN") {
  activeView.value = view;
  router.replace({ query: view === "ADMIN" ? { tab: "admin" } : {} });
}

watch(
  () => route.query.tab,
  (tab) => {
    activeView.value = tab === "admin" ? "ADMIN" : "PATIENT";
  }
);

// ---------------------------------------------------------------------------
// Family companion read-only view (?companion=1&code=PUMCH-XXXX).
// Explicit code reads that snapshot; without a code we fall back to the demo
// scope sync code so the anonymous demo never surfaces a real patient's code.
// ---------------------------------------------------------------------------
const companionCode = computed(() => {
  const raw = route.query.code;
  const value = Array.isArray(raw) ? raw[0] : raw;
  return typeof value === "string" && value.trim() ? value.trim() : "";
});
const resolvedCode = computed(() => companionCode.value || getOrCreateSyncCode("demo"));
const companionSnapshot = ref<CompanionSnapshot | null>(null);

function refreshCompanion() {
  companionSnapshot.value = readCompanionSnapshot(resolvedCode.value);
}

const companionDisplay = computed<CompanionSnapshot>(
  () =>
    companionSnapshot.value ?? {
      code: resolvedCode.value,
      // Never fall back to the simulation store: its snapshot may belong to the
      // real logged-in patient (live scope). Waiting for the scoped sync code
      // keeps the anonymous companion view fully isolated.
      stageBadge: "等待患者端同步…",
      currentFloor: 1,
      nextStopLabel: "尚未收到该同步码的行程",
      etaMinutes: 0,
      modeLabel: "只读陪诊",
      updatedAt: "—"
    }
);

let companionChannel: BroadcastChannel | null = null;

function onCompanionSyncMessage(ev: MessageEvent) {
  const data = ev.data as { type?: unknown; snapshot?: CompanionSnapshot; codes?: unknown } | null;
  if (!data || typeof data !== "object") return;
  if (data.type === "COMPANION_CLEAR") {
    if (Array.isArray(data.codes) && data.codes.includes(resolvedCode.value)) {
      companionSnapshot.value = null;
    }
    return;
  }
  if (data.type !== "COMPANION_SYNC") return;
  const snapshot = data.snapshot;
  if (!snapshot || typeof snapshot.code !== "string") return;
  if (snapshot.code !== resolvedCode.value) return;
  companionSnapshot.value = snapshot;
}

watch(
  [isCompanionView, resolvedCode],
  () => {
    if (isCompanionView.value) refreshCompanion();
  },
  { immediate: true }
);

onMounted(() => {
  try {
    if (typeof BroadcastChannel !== "undefined") {
      companionChannel = new BroadcastChannel("medicalhealth-twin-sync");
      companionChannel.onmessage = onCompanionSyncMessage;
    }
  } catch {
    companionChannel = null;
  }
});

onBeforeUnmount(() => {
  try {
    companionChannel?.close();
  } catch {
    // ignore close failures
  }
  companionChannel = null;
});
</script>

<style scoped>
.demo-shell {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background:
    linear-gradient(rgba(20, 33, 39, 0.028) 1px, transparent 1px),
    linear-gradient(90deg, rgba(20, 33, 39, 0.028) 1px, transparent 1px),
    linear-gradient(135deg, #f6fbfe 0%, #eef4f8 48%, #f7faf8 100%);
  background-size: 42px 42px, 42px 42px, auto;
  transition: background 0.25s ease;
}

.demo-shell.dark {
  background: radial-gradient(circle at 20% 0%, #0d1f3a 0%, #040914 70%);
}

.demo-header {
  position: sticky;
  top: 0;
  z-index: 30;
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding: 11px 24px;
  background: rgba(255, 255, 255, 0.9);
  backdrop-filter: blur(16px);
  border-bottom: 1px solid #d9e5ee;
  color: #203243;
}

.demo-header.dark {
  background: rgba(7, 16, 32, 0.9);
  border-bottom-color: rgba(56, 189, 248, 0.22);
  color: #f8fafc;
}

.demo-brand {
  display: flex;
  align-items: center;
  gap: 11px;
}

.brand-mark {
  width: 32px;
  height: 32px;
  border-radius: 10px;
  background: linear-gradient(135deg, #1f7aa8, #2f9b7c);
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 4px 12px rgba(31, 122, 168, 0.28);
}

.brand-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  background: #ffffff;
}

.brand-title {
  font-size: 15px;
  font-weight: 700;
}

.brand-sub {
  font-size: 11.5px;
  color: #6e7f8d;
  margin-top: 2px;
}

.demo-header.dark .brand-sub {
  color: #94a3b8;
}

.demo-switch {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 10px;
}

.seg-tabs {
  display: flex;
  padding: 3px;
  border-radius: 11px;
  background: #e9f2f7;
  border: 1px solid #d5e4ee;
}

.seg-tabs.dark {
  background: rgba(15, 23, 42, 0.88);
  border-color: rgba(148, 163, 184, 0.24);
}

.seg-btn {
  border: none;
  background: transparent;
  color: #516272;
  font-size: 12.5px;
  font-weight: 600;
  padding: 7px 14px;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.18s ease;
}

.seg-tabs.dark .seg-btn {
  color: #94a3b8;
}

.seg-btn.active {
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  color: #ffffff;
  box-shadow: 0 3px 10px rgba(31, 122, 168, 0.28);
}

.source-btn,
.login-link {
  border: 1px solid #cbd9e6;
  background: rgba(255, 255, 255, 0.92);
  color: #203243;
  font-size: 12px;
  font-weight: 600;
  padding: 7px 12px;
  border-radius: 9px;
  cursor: pointer;
}

.demo-header.dark .source-btn,
.demo-header.dark .login-link {
  background: rgba(15, 23, 42, 0.8);
  border-color: rgba(148, 163, 184, 0.3);
  color: #e2e8f0;
}

/* Patient Phone Simulation Stage (matches ShellLayout.vue .p-phone-frame) */
.demo-patient-stage {
  flex: 1 1 auto;
  display: flex;
  justify-content: center;
  align-items: center;
  padding: 20px 16px 28px;
}

.demo-phone-frame {
  position: relative;
  width: min(420px, calc(100vw - 32px), calc((100vh - 104px) * 0.49));
  aspect-ratio: 77.6 / 163;
  border: 12px solid #1d1d1f;
  border-radius: 46px;
  overflow: hidden;
  background: #dceaf7;
  box-shadow: 0 30px 80px rgba(19, 43, 64, 0.16), 0 10px 24px rgba(19, 43, 64, 0.08);
}

.demo-phone-screen {
  position: relative;
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
}

.demo-dynamic-island {
  position: absolute;
  top: 10px;
  left: 50%;
  transform: translateX(-50%);
  z-index: 40;
  width: 96px;
  height: 26px;
  border-radius: 14px;
  background: #000000;
  pointer-events: none;
}

.demo-phone-body {
  flex: 1 1 auto;
  min-height: 0;
  padding-top: 38px;
  display: flex;
  flex-direction: column;
}

.demo-main {
  max-width: 1580px;
  width: 100%;
  margin: 0 auto;
  padding: 18px 20px 36px;
}

/* Family Companion Live Sync View (?companion=1) */
.companion-screen {
  background: linear-gradient(180deg, #f0f8fc 0%, #e7f4f0 100%);
}

.companion-body {
  display: flex;
  flex-direction: column;
  flex: 1 1 auto;
  min-height: 0;
  padding: 46px 16px 20px;
  gap: 12px;
  overflow-y: auto;
}

.comp-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  align-self: flex-start;
  padding: 4px 10px;
  border-radius: 999px;
  background: rgba(47, 155, 124, 0.15);
  color: #1f7a5f;
  font-size: 11.5px;
  font-weight: 700;
}

.comp-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #2f9b7c;
  box-shadow: 0 0 0 3px rgba(47, 155, 124, 0.25);
}

.comp-title {
  margin: 0;
  font-size: 19px;
  font-weight: 800;
  color: #16324a;
}

.comp-code {
  font-size: 12px;
  color: #516272;
}

.comp-code strong {
  color: #0e4f6d;
  letter-spacing: 0.6px;
}

.comp-card {
  background: rgba(255, 255, 255, 0.94);
  border: 1px solid #d5e4ee;
  border-radius: 16px;
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
  box-shadow: 0 8px 24px rgba(19, 43, 64, 0.08);
}

.comp-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  font-size: 12.5px;
  padding-bottom: 8px;
  border-bottom: 1px dashed #e2ecf2;
}

.comp-row:last-child {
  padding-bottom: 0;
  border-bottom: none;
}

.comp-row span {
  color: #64748b;
}

.comp-row strong {
  color: #16324a;
  text-align: right;
}

.comp-tip {
  margin: 0;
  padding: 10px 12px;
  border-radius: 12px;
  background: rgba(31, 122, 168, 0.08);
  color: #20425c;
  font-size: 12px;
  line-height: 1.5;
}

.comp-back-btn {
  margin-top: auto;
  border: none;
  border-radius: 12px;
  padding: 11px 14px;
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  color: #ffffff;
  font-size: 13px;
  font-weight: 700;
  cursor: pointer;
}
@media (max-width: 768px) {
  .demo-patient-stage {
    padding: 0;
  }
  .demo-phone-frame {
    width: 100% !important;
    max-width: 100% !important;
    height: auto !important;
    min-height: calc(100vh - 64px);
    aspect-ratio: auto !important;
    border: none !important;
    border-radius: 0 !important;
    box-shadow: none !important;
  }
  .demo-dynamic-island {
    display: none !important;
  }
}
</style>
