<template>
  <section class="mobile-nav-root">
    <!-- Top Floating Bar inside Phone Screen -->
    <header class="mn-header">
      <button v-if="closable" type="button" class="mn-back-btn" aria-label="返回患者门户" @click="emit('close')">
        <el-icon><ArrowLeft /></el-icon>
      </button>
      <div class="mn-stage-pill">
        <span class="stage-dot"></span>
        <span>{{ focusNodeId ? `直达：${focusLabel || NAV_NODE_MAP[focusNodeId]?.shortName || "目标诊室"}` : journey.stageBadge }}</span>
        <button
          v-if="focusNodeId"
          type="button"
          class="mn-clear-focus"
          @click="emit('clear-focus')"
        >
          全流程
        </button>
      </div>
      <div class="mn-header-right">
        <button
          type="button"
          class="mn-elder-btn"
          :class="{ active: companionCardOpen }"
          @click="companionCardOpen = !companionCardOpen"
        >
          陪诊
        </button>
        <button
          type="button"
          class="mn-elder-btn"
          :class="{ active: elderlyMode }"
          @click="elderlyMode = !elderlyMode"
        >
          {{ elderlyMode ? "大字·语音" : "无障碍" }}
        </button>
      </div>
    </header>

    <!-- Family Companion Share Card Popover -->
    <transition name="toast-fade">
      <div v-if="companionCardOpen" class="companion-popover">
        <div class="cp-head">
          <strong>家属陪诊实时同步</strong>
          <button type="button" class="cp-close" @click="companionCardOpen = false">×</button>
        </div>
        <p class="cp-desc">
          家属无需进入诊区，打开下方同步视图即可实时查看您的当前楼层、下一站与预计耗时。
        </p>
        <div class="cp-code-row">
          <span>同步码 <strong>{{ syncCode }}</strong></span>
          <div class="cp-btns">
            <button type="button" class="cp-btn" @click="copyCompanionLink">复制链接</button>
            <button type="button" class="cp-btn primary" @click="openCompanionPreview">预览视角</button>
          </div>
        </div>
      </div>
    </transition>

    <!-- Anti-Missed-Call Protection Banner -->
    <transition name="toast-fade">
      <div v-if="nearCallAlert && !companionCardOpen" class="near-call-banner">
        <div class="nc-text">
          <strong>防过号提醒</strong>
          <span>
            <template v-if="nearCallAlert.queueCount > 0">
              {{ nearCallAlert.label }} 前方仅剩 {{ nearCallAlert.queueCount }} 人
            </template>
            <template v-else>{{ nearCallAlert.label }} 即将叫号，请尽快折返</template>
          </span>
        </div>
        <button type="button" class="nc-btn" @click="prioritizeNearCall">
          折返候诊(保顺位)
        </button>
      </div>
    </transition>

    <!-- Gentle Patient-Friendly Replan Toast (triggered silently by Admin or dynamic congestion) -->
    <transition name="toast-fade">
      <div v-if="replanToast" class="mn-toast">
        <span>{{ replanToast }}</span>
      </div>
    </transition>

    <!-- Full-Bleed 3D Daylight Indoor Navigation Viewport -->
    <div class="mn-viewport">
      <Hospital3DViewer
        compact
        :queue-map="simStore.queueMap"
        :route-node-ids="activeLegNodeIds"
        :scheduled-tasks="plan.tasks"
        :sim-progress="simProgress"
        :auto-walk="simRunning"
        :congested-shaft="getEffectiveCongestedShaft()"
        :active-node-id="nextTarget?.navTargetNodeId || nextTarget?.nodeId || null"
        :elderly-accessible="elderlyMode"
        :anchor-snap-seq="anchorSnapSeq"
        :anchor-node-id="anchorNodeId"
        @select-node="handleSelectNode"
        @manual-walk="simRunning = false"
        @near-target="handleNearTarget"
      />
    </div>

    <!-- Bottom Collapsible Single Card (Apple / Amap Mobile Style) -->
    <div class="mn-sheet" :class="{ expanded: sheetExpanded, 'elder-text': elderlyMode }">
      <button
        type="button"
        class="sheet-handle-area"
        aria-label="展开或收起行程单"
        @click="sheetExpanded = !sheetExpanded"
      >
        <span class="sheet-handle"></span>
      </button>

      <!-- 4-Step Full Clinical Journey Progress -->
      <div class="journey-strip">
        <div
          v-for="st in journey.stages"
          :key="st.key"
          class="j-step"
          :class="st.status"
        >
          <span class="j-dot">{{ st.status === "done" ? "✓" : "" }}</span>
          <span class="j-label">{{ st.label }}</span>
        </div>
      </div>

      <!-- AI Dual Mode Switcher: Busy vs Tired -->
      <div class="mode-switch">
        <button
          type="button"
          class="ms-btn"
          :class="{ active: mode === 'SHORTEST_TIME' }"
          @click="mode = 'SHORTEST_TIME'"
        >
          <strong>我很忙</strong>
          <small>少排队 · 省时间</small>
        </button>
        <button
          type="button"
          class="ms-btn"
          :class="{ active: mode === 'SHORTEST_DISTANCE' }"
          @click="mode = 'SHORTEST_DISTANCE'"
        >
          <strong>我很累</strong>
          <small>少走路 · 少跨层</small>
        </button>
      </div>

      <!-- Temporarily closed target rooms: never generate a fake exit task -->
      <div v-if="planState === 'blocked_closed'" class="next-stop-box blocked">
        <div class="ns-main">
          <strong>相关诊室临时停诊维护中</strong>
          <div class="ns-meta">导航已暂停生成前往路线，恢复开放后会自动接回原就诊顺序</div>
        </div>
      </div>

      <!-- Next Stop Summary -->
      <div v-else-if="nextTarget" class="next-stop-box">
        <div class="ns-main">
          <div class="ns-title-row">
            <span class="ns-floor">{{ floorLabel(nextTarget.node.floor) }}</span>
            <strong>{{ nextTargetLabel }}</strong>
            <span v-if="nextTarget.isExitTask" class="ns-rule-tag exit">离院指引</span>
            <span v-else-if="activeDetourNodeId === nextTarget.nodeId" class="ns-rule-tag detour">顺路绕行</span>
            <span v-else-if="nextTarget.clinicalTag" class="ns-rule-tag">{{ nextTarget.clinicalTag }}</span>
          </div>
          <div v-if="!nextTarget.isExitTask" class="ns-meta">
            <span>第 {{ currentStepNumber }}/{{ totalTaskCount }} 站</span>
            <span class="ns-dot">·</span>
            <span>步行约 {{ Math.max(1, Math.round(nextTarget.travelMinutesFromPrev)) }} 分钟（{{ nextTarget.travelDistanceFromPrev }}m）</span>
            <span class="ns-dot">·</span>
            <span v-if="activeDetourNodeId === nextTarget.nodeId">完成后自动接回原流程</span>
            <span v-else :class="{ 'wait-high': nextTarget.congestion === 'HIGH' }">
              排队约 {{ nextTarget.waitMinutes }} 分钟
            </span>
          </div>
          <div v-else class="ns-meta">
            <span>全部就诊与取药已完成</span>
            <span class="ns-dot">·</span>
            <span>步行约 {{ Math.max(1, Math.round(nextTarget.travelMinutesFromPrev)) }} 分钟（{{ nextTarget.travelDistanceFromPrev }}m）</span>
            <span class="ns-dot">·</span>
            <span>1F 东门出口离院</span>
          </div>
        </div>
        <button
          v-if="!nextTarget.isExitTask && activeDetourNodeId === nextTarget.nodeId"
          type="button"
          class="ns-portal-link"
          @click="activeDetourNodeId = null"
        >
          取消绕行
        </button>
        <button
          v-else-if="!nextTarget.isExitTask && nextSeed?.portalTab && closable"
          type="button"
          class="ns-portal-link"
          @click="jumpToPortalTab(nextSeed.portalTab)"
        >
          {{ nextSeed.portalActionLabel || "去办理" }} →
        </button>
      </div>

      <div v-else class="next-stop-box done">
        <div class="ns-main">
          <strong>本次就诊与取药已全部完成（{{ totalTaskCount }}/{{ totalTaskCount }} 站）</strong>
          <div class="ns-meta">您已到达 1F 东门出口，请沿出口或乘电梯前往地下车库离院</div>
        </div>
        <button
          v-if="demoFallback"
          type="button"
          class="ns-portal-link"
          @click="resetJourneyProgress"
        >
          重新演示
        </button>
        <div v-else class="done-actions">
          <button type="button" class="ns-portal-link" @click="emit('close')">关闭导航</button>
          <button type="button" class="ns-portal-link primary" @click="jumpToPortalTab('triage')">
            返回患者门户
          </button>
        </div>
      </div>

      <!-- Unpaid Bill Gentle Shortcut (from real workflow) -->
      <div v-if="journey.unpaidCount > 0 && closable" class="unpaid-strip" @click="jumpToPortalTab('billing')">
        <span>您有 {{ journey.unpaidCount }} 笔待缴费，手机支付免排队</span>
        <strong>去缴费 →</strong>
      </div>

      <!-- Quick Amenity Detour Strip ("顺路找") -->
      <div v-if="amenityDrawerOpen" class="amenity-bar">
        <button type="button" class="am-chip" @click="triggerAmenityDetour('RESTROOM', '卫生间')">卫生间</button>
        <button type="button" class="am-chip" @click="triggerAmenityDetour('WATER', '饮水处')">饮水处</button>
        <button type="button" class="am-chip" @click="triggerAmenityDetour('PRINTER', '取报告机')">取报告机</button>
        <button type="button" class="am-chip" @click="triggerAmenityDetour('WHEELCHAIR', '轮椅借用')">轮椅借用</button>
      </div>

      <!-- Primary Action Row -->
      <div class="sheet-actions">
        <button type="button" class="act-btn primary" @click="toggleWalk">
          {{ simRunning ? "切回摇杆" : "自动走" }}
        </button>
        <button
          v-if="nextTarget?.isExitTask"
          type="button"
          class="act-btn success"
          @click="finishExitNavigation"
        >
          已到达出口，结束导航
        </button>
        <button
          v-else-if="nextTarget"
          type="button"
          class="act-btn success"
          @click="completeCurrentStop"
        >
          扫码报到
        </button>
        <button
          type="button"
          class="act-btn subtle"
          :class="{ active: amenityDrawerOpen }"
          @click="amenityDrawerOpen = !amenityDrawerOpen"
        >
          顺路找
        </button>
        <button
          type="button"
          class="act-btn subtle"
          @click="sheetExpanded = !sheetExpanded"
        >
          {{ sheetExpanded ? "收起" : `清单(${totalTaskCount})` }}
        </button>
      </div>

      <!-- Expanded Full-Process Schedule List -->
      <div v-if="sheetExpanded" class="sheet-list">
        <div class="list-head">
          <span>AI 推荐就诊与检查顺序</span>
          <span class="list-total">预计总计 {{ Math.round(plan.totalMinutes) }} 分钟 · {{ plan.totalDistance }} 米</span>
        </div>

        <div
          v-for="item in completedTasks"
          :key="`done-${item.nodeId}`"
          class="stop-row done"
        >
          <span class="stop-idx">✓</span>
          <div class="stop-info">
            <strong>{{ item.customLabel || NAV_NODE_MAP[item.nodeId]?.shortName }}</strong>
            <small>{{ floorLabel(NAV_NODE_MAP[item.nodeId]?.floor || 1) }} · 已完成</small>
          </div>
        </div>

        <div
          v-for="(task, idx) in plan.tasks"
          :key="task.nodeId"
          class="stop-row"
          :class="{ current: idx === 0 }"
        >
          <span class="stop-idx">{{ idx + 1 }}</span>
          <div class="stop-info">
            <div class="stop-top">
              <strong>
                {{ seedLabelFor(task.nodeId) || task.node.shortName }}
                <span v-if="task.isExitTask" class="stop-clinical-tag exit">离院指引</span>
                <span v-if="task.clinicalTag" class="stop-clinical-tag">{{ task.clinicalTag }}</span>
              </strong>
              <span
                v-if="!task.isExitTask"
                class="stop-wait"
                :class="`w-${task.congestion.toLowerCase()}`"
              >
                等 {{ task.waitMinutes }} 分钟
              </span>
            </div>
            <small>
              {{ floorLabel(task.node.floor) }}
              <template v-if="task.node.roomNo"> · {{ task.node.roomNo }}室</template>
              <template v-if="task.node.prepNote"> · {{ task.node.prepNote }}</template>
            </small>
          </div>
        </div>
      </div>
    </div>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref, watch } from "vue";
import { ArrowLeft } from "@element-plus/icons-vue";
import { useWorkflowStore } from "../../stores/workflow";
import Hospital3DViewer from "./Hospital3DViewer.vue";
import { floorLabel, NAV_NODE_MAP, type AmenityKind, type NavNode } from "./pumchModel";
import { computeNavigationPlan, type PlanState } from "./navigationPlan";
import {
  buildPatientJourney,
  journeySignature,
  resolveActiveVisitCaseId,
  type JourneyTaskSeed
} from "./patientJourney";
import { findNearestAmenity, type NavMode } from "./pathfinding";
import {
  getEffectiveCongestedShaft,
  hospitalSimStore,
  setActiveBroadcastScope,
  startHospitalSimulation,
  stopHospitalSimulation
} from "./hospitalSimStore";
import { useHospitalNavigation } from "./useHospitalNavigation";
import {
  getOrCreateSyncCode,
  updateNavLiveSnapshot,
  writeCompanionSnapshot,
  type CompanionScope,
  type CompanionSnapshot
} from "./companionSnapshot";

const props = withDefaults(
  defineProps<{
    recommendedDeptName?: string;
    closable?: boolean;
    demoFallback?: boolean;
    focusNodeId?: string | null;
    focusLabel?: string | null;
  }>(),
  {
    recommendedDeptName: "",
    closable: false,
    demoFallback: true,
    focusNodeId: null,
    focusLabel: null
  }
);

const emit = defineEmits<{
  (e: "close"): void;
  (e: "clear-focus"): void;
  (e: "navigate-tab", tab: "triage" | "register" | "queue" | "billing" | "medicine" | "record"): void;
}>();

const workflow = useWorkflowStore();
const simStore = hospitalSimStore;
const { navState, markNodeCompleted, setCurrentNode, resetNavProgress } = useHospitalNavigation();

const mode = ref<NavMode>("SHORTEST_TIME");
const elderlyMode = ref(false);
const sheetExpanded = ref(false);
const amenityDrawerOpen = ref(false);
const companionCardOpen = ref(false);
const activeDetourNodeId = ref<string | null>(null);
const urgentCallNodeId = ref<string | null>(null);
const anchorSnapSeq = ref(0);
const anchorNodeId = ref<string | null>(null);
const simRunning = ref(false);
const simProgress = ref(0.04);
const replanToast = ref("");

// ---------------------------------------------------------------------------
// Demo isolation: a standalone /nav-demo patient session never reads or writes
// the shared `navState` overlay state used by the real logged-in portal.
// ---------------------------------------------------------------------------
const demoNodeId = ref("f1_entrance");
const demoCompletedIds = ref<string[]>([]);
const demoCompletedSet = computed(() => new Set(demoCompletedIds.value));

const currentStartNodeId = computed(() =>
  props.demoFallback ? demoNodeId.value : navState.currentNodeId
);
const localCompletedSet = computed(() =>
  props.demoFallback ? demoCompletedSet.value : new Set(navState.completedNodeIds)
);

function setStartNode(nodeId: string) {
  if (!NAV_NODE_MAP[nodeId]) return;
  if (props.demoFallback) demoNodeId.value = nodeId;
  else setCurrentNode(nodeId);
}

function completeNode(nodeId: string, navTargetNodeId?: string) {
  if (props.demoFallback) {
    if (!demoCompletedIds.value.includes(nodeId)) {
      demoCompletedIds.value = [...demoCompletedIds.value, nodeId];
    }
    const target =
      navTargetNodeId && NAV_NODE_MAP[navTargetNodeId]
        ? navTargetNodeId
        : NAV_NODE_MAP[nodeId]
          ? nodeId
          : null;
    if (target) demoNodeId.value = target;
    return;
  }
  markNodeCompleted(nodeId, navTargetNodeId);
}

const activeVisitCaseId = computed(() =>
  resolveActiveVisitCaseId(
    workflow.registration,
    workflow.registrations,
    workflow.visitCase,
    workflow.visitOverviews
  )
);

const journey = computed(() =>
  buildPatientJourney(
    {
      triageDepartment:
        props.recommendedDeptName ||
        workflow.triage?.recommendedDepartmentName ||
        workflow.triage?.departmentName ||
        workflow.triage?.department ||
        workflow.triage?.recommendedDepartment,
      registration: workflow.registration,
      registrations: workflow.registrations,
      bills: workflow.bills,
      examTasks: workflow.examTasks,
      labTasks: workflow.labTasks,
      treatmentTasks: workflow.treatmentTasks,
      prescriptions: workflow.prescriptions,
      dispenseOrders: workflow.dispenseOrders,
      hasArchivedRecord: workflow.medicalRecords.some(
        (m) => String(m.status).toUpperCase() === "ARCHIVED"
      ),
      visitCaseId: activeVisitCaseId.value,
      visitOverviews: workflow.visitOverviews
    },
    localCompletedSet.value,
    props.demoFallback
  )
);

// Hysteresis: keep the previously adopted exam ordering while the candidate
// exam set is unchanged, so 180ms simulation ticks cannot cause reorder churn.
let stableExamOrder: string[] = [];
const examOrderEpoch = ref(0);
const adminSyncSeq = ref(0);

function invalidateOrder() {
  stableExamOrder = [];
  examOrderEpoch.value += 1;
}

const navPlan = computed(() => {
  // Explicit reactive dependencies for user/admin-triggered replanning.
  void examOrderEpoch.value;
  void adminSyncSeq.value;
  const result = computeNavigationPlan({
    journey: journey.value,
    focusNodeId: props.focusNodeId,
    detourNodeId: activeDetourNodeId.value,
    urgentNodeId: urgentCallNodeId.value,
    closedNodeIds: [...simStore.closedRoomIds],
    currentStartNodeId: currentStartNodeId.value,
    mode: mode.value,
    elderlyAccessible: elderlyMode.value,
    queueMap: simStore.queueMap,
    congestedShaft: getEffectiveCongestedShaft(),
    globalLoadBalance: simStore.globalLoadBalance,
    stableExamOrder
  });
  stableExamOrder = result.examOrder;
  return result;
});

const planState = computed<PlanState>(() => navPlan.value.planState);
const plan = computed(() => navPlan.value.plan);
const nextTarget = computed(() => navPlan.value.nextTarget);
const activeLegPath = computed(() => navPlan.value.activeLegPath);
const activeLegNodeIds = computed(() => navPlan.value.activeLegNodeIds);
const completedTasks = computed(() => navPlan.value.completedTasks);
const clinicalTaskCount = computed(() => navPlan.value.clinicalTaskCount);
const totalTaskCount = computed(() => navPlan.value.totalTaskCount);
const currentStepNumber = computed(() => navPlan.value.currentStepNumber);
const nearCallAlert = computed(() => navPlan.value.nearCallAlert);

let toastTimer: ReturnType<typeof setTimeout> | null = null;
let walkRafId = 0;
let lastWalkTs = 0;

function showReplanToast(msg: string) {
  replanToast.value = msg;
  if (toastTimer) clearTimeout(toastTimer);
  toastTimer = setTimeout(() => {
    replanToast.value = "";
  }, 4200);
}

function resetJourneyProgress() {
  activeDetourNodeId.value = null;
  urgentCallNodeId.value = null;
  if (props.demoFallback) {
    demoNodeId.value = "f1_entrance";
    demoCompletedIds.value = [];
  } else {
    resetNavProgress();
  }
  invalidateOrder();
  anchorNodeId.value = "f1_entrance";
  anchorSnapSeq.value += 1;
  simProgress.value = 0.02;
  simRunning.value = false;
  showReplanToast("已重置全流程就诊导航，回到 1F 东门主入口");
}

const seedById = computed(() => {
  const m = new Map<string, JourneyTaskSeed>();
  for (const s of journey.value.allOrderedSeeds) {
    if (!m.has(s.nodeId)) m.set(s.nodeId, s);
    if (s.navTargetNodeId && !m.has(s.navTargetNodeId)) m.set(s.navTargetNodeId, s);
  }
  return m;
});

const nextSeed = computed(() => {
  const target = nextTarget.value;
  if (!target) return null;
  return (
    seedById.value.get(target.nodeId) ||
    seedById.value.get(target.navTargetNodeId || target.nodeId) ||
    null
  );
});

function seedLabelFor(nodeId: string): string {
  return seedById.value.get(nodeId)?.customLabel || "";
}

const nextTargetLabel = computed(() => {
  const target = nextTarget.value;
  if (!target) return "";
  if (target.isExitTask) return "1F 东门离院出口";
  const raw =
    props.focusNodeId && target.nodeId === props.focusNodeId && props.focusLabel
      ? props.focusLabel
      : seedLabelFor(target.nodeId) || target.node.shortName;
  const fl = floorLabel(target.node.floor);
  return raw.startsWith(`${fl} `) ? raw.slice(fl.length + 1) : raw;
});

function toggleWalk() {
  if (!simRunning.value && simProgress.value >= 0.98) {
    simProgress.value = 0.02;
  }
  simRunning.value = !simRunning.value;
}

function prioritizeNearCall() {
  const alert = nearCallAlert.value;
  if (!alert) return;
  urgentCallNodeId.value = alert.nodeId;
  invalidateOrder();
  showReplanToast(`已切回「${alert.label}」候诊，原检查顺位已为您自动保留`);
}

function triggerAmenityDetour(kind: AmenityKind, label: string) {
  const res = findNearestAmenity(
    currentStartNodeId.value,
    kind,
    elderlyMode.value,
    simStore.queueMap,
    getEffectiveCongestedShaft()
  );
  amenityDrawerOpen.value = false;
  if (!res) return;
  activeDetourNodeId.value = res.node.id;
  invalidateOrder();
  showReplanToast(
    `已插入最近${label}（${floorLabel(res.node.floor)} · 约${res.path.totalDistance}m），到达后自动回原路线`
  );
}

// ---------------------------------------------------------------------------
// Family companion sync (demo scope only writes local snapshots; live scope
// feeds the shared navLiveSnapshot consumed by PatientPortal's broadcast).
// ---------------------------------------------------------------------------
const companionScope: CompanionScope = props.demoFallback ? "demo" : "live";
const syncCode = getOrCreateSyncCode(companionScope);
let demoSyncTimer: ReturnType<typeof setTimeout> | null = null;
let pendingDemoSnapshot: CompanionSnapshot | null = null;
let lastDemoSnapshotKey = "";

const companionSignature = computed(() => {
  const target = nextTarget.value;
  const curNode = NAV_NODE_MAP[currentStartNodeId.value];
  let nextStopText = "1F 东门出口 · 就诊已完成";
  if (target) {
    const fl = floorLabel(target.node.floor);
    const rawLabel = nextTargetLabel.value.trim();
    nextStopText = rawLabel.startsWith(fl) ? rawLabel : `${fl} ${rawLabel}`;
  }
  return JSON.stringify({
    stage: journey.value.stageBadge,
    floor: curNode?.floor ?? 1,
    next: nextStopText,
    eta: Math.max(1, Math.round(plan.value.totalMinutes)),
    mode: mode.value
  });
});

function buildCompanionSnapshot(): CompanionSnapshot {
  const target = nextTarget.value;
  const curNode = NAV_NODE_MAP[currentStartNodeId.value];
  let nextStopText = "1F 东门出口 · 就诊已完成";
  if (target) {
    const fl = floorLabel(target.node.floor);
    const rawLabel = nextTargetLabel.value.trim();
    nextStopText = rawLabel.startsWith(fl) ? rawLabel : `${fl} ${rawLabel}`;
  }
  return {
    code: syncCode,
    stageBadge: journey.value.stageBadge,
    currentFloor: curNode?.floor ?? 1,
    nextStopLabel: nextStopText,
    etaMinutes: Math.max(1, Math.round(plan.value.totalMinutes)),
    modeLabel: mode.value === "SHORTEST_TIME" ? "我很忙 · 少排队" : "我很累 · 少走路",
    updatedAt: new Date().toLocaleTimeString("zh-CN", { hour12: false }),
    scope: "demo"
  };
}

function flushDemoSnapshot() {
  if (!props.demoFallback || !pendingDemoSnapshot) return;
  const payload = pendingDemoSnapshot;
  pendingDemoSnapshot = null;
  const key = JSON.stringify({ ...payload, updatedAt: "" });
  if (key === lastDemoSnapshotKey) return;
  lastDemoSnapshotKey = key;
  // Demo scope is isolated from the real logged-in patient's live sync code.
  writeCompanionSnapshot(payload, "medicalhealth-twin-sync");
}

function scheduleDemoSnapshot() {
  if (!props.demoFallback) return;
  const payload = buildCompanionSnapshot();
  const key = JSON.stringify({ ...payload, updatedAt: "" });
  if (key === lastDemoSnapshotKey) return;
  pendingDemoSnapshot = payload;
  if (demoSyncTimer) return;
  // Value-compared + >=1000ms debounce so companion readers get calm updates.
  demoSyncTimer = setTimeout(() => {
    demoSyncTimer = null;
    flushDemoSnapshot();
  }, 1000);
}

watch(
  companionSignature,
  () => {
    if (props.demoFallback) {
      scheduleDemoSnapshot();
      return;
    }
    const target = nextTarget.value;
    const curNode = NAV_NODE_MAP[currentStartNodeId.value];
    let nextStopText = "1F 东门出口 · 就诊已完成";
    if (target) {
      const fl = floorLabel(target.node.floor);
      const rawLabel = nextTargetLabel.value.trim();
      nextStopText = rawLabel.startsWith(fl) ? rawLabel : `${fl} ${rawLabel}`;
    }
    updateNavLiveSnapshot({
      stageBadge: journey.value.stageBadge,
      currentFloor: curNode?.floor ?? 1,
      nextStopLabel: nextStopText,
      etaMinutes: Math.max(1, Math.round(plan.value.totalMinutes)),
      modeLabel: mode.value === "SHORTEST_TIME" ? "我很忙 · 少排队" : "我很累 · 少走路",
      journeySignature: journeySignature(journey.value)
    });
  },
  { immediate: true }
);

function companionLink(): string {
  return `${window.location.origin}/nav-demo?companion=1&code=${encodeURIComponent(syncCode)}`;
}

async function copyCompanionLink() {
  const url = companionLink();
  try {
    const clipboard = typeof navigator !== "undefined" ? navigator.clipboard : undefined;
    if (clipboard?.writeText) {
      await clipboard.writeText(url);
      showReplanToast("已复制家属陪诊实时同步链接");
      return;
    }
  } catch {
    // Clipboard may be denied or unavailable outside HTTPS; fall through.
  }
  try {
    const textarea = document.createElement("textarea");
    textarea.value = url;
    textarea.setAttribute("readonly", "true");
    textarea.style.position = "fixed";
    textarea.style.opacity = "0";
    document.body.appendChild(textarea);
    textarea.select();
    const copied = document.execCommand?.("copy");
    document.body.removeChild(textarea);
    showReplanToast(copied ? "已复制家属陪诊实时同步链接" : `请手动复制：${url}`);
  } catch {
    showReplanToast(`请手动复制：${url}`);
  }
}

function openCompanionPreview() {
  window.open(companionLink(), "_blank", "noopener,noreferrer");
}

function finishExitNavigation() {
  if (!nextTarget.value?.isExitTask) return;
  // Exit completion is a pure position update: no completedNodeIds write and
  // no check-in toast, exactly like walking out of the building.
  setStartNode("f1_entrance");
  anchorNodeId.value = "f1_entrance";
  anchorSnapSeq.value += 1;
  simProgress.value = 1;
  simRunning.value = false;
  if (props.closable) emit("close");
}

function completeCurrentStop() {
  const target = nextTarget.value;
  if (!target || target.isExitTask) return;
  const doneId = target.nodeId;
  const navTargetId = target.navTargetNodeId || target.nodeId;
  const doneName = target.node.shortName;

  anchorNodeId.value = navTargetId;
  anchorSnapSeq.value += 1;

  if (activeDetourNodeId.value === doneId || activeDetourNodeId.value === navTargetId) {
    activeDetourNodeId.value = null;
    setStartNode(doneId);
    simProgress.value = 0.02;
    simRunning.value = false;
    invalidateOrder();
    showReplanToast("已到达便民点并完成定位校准（漂移 0.0m），自动接回原就诊路线");
    return;
  }
  if (urgentCallNodeId.value === doneId || urgentCallNodeId.value === navTargetId) {
    urgentCallNodeId.value = null;
  }
  if (props.focusNodeId && (doneId === props.focusNodeId || navTargetId === props.focusNodeId)) {
    emit("clear-focus");
  }
  // Never persist logical placeholder ids such as "dept_unmapped" as the
  // patient's physical position; markNodeCompleted handles the nav target.
  completeNode(doneId, navTargetId);
  invalidateOrder();
  simProgress.value = 0.02;
  simRunning.value = false;
  showReplanToast(`已通过「${doneName}」报到码完成零误差位置校准（漂移 0.0m）`);
}

// Reset active leg walk progress cleanly whenever destination switches.
watch(
  () => nextTarget.value?.navTargetNodeId || nextTarget.value?.nodeId,
  (newId, oldId) => {
    if (oldId && newId !== oldId) {
      simProgress.value = 0.02;
      simRunning.value = false;
    }
  }
);

function jumpToPortalTab(tab: "triage" | "register" | "queue" | "billing" | "medicine" | "record") {
  emit("navigate-tab", tab);
  emit("close");
}

function handleSelectNode(node: NavNode) {
  showReplanToast(`${floorLabel(node.floor)} · ${node.shortName}`);
}

function handleNearTarget(nodeId: string) {
  const node = NAV_NODE_MAP[nodeId];
  if (node) {
    showReplanToast(`已到达 ${floorLabel(node.floor)} ${node.shortName}，可点击「扫码报到」`);
  }
}

// React silently to Admin-triggered congestion / closures / emergency corridor.
watch(
  () => simStore.lastAdminNotice.seq,
  (seq) => {
    if (seq > 0 && simStore.lastAdminNotice.message) {
      showReplanToast(simStore.lastAdminNotice.message);
    }
  }
);

// Cross-tab admin commands are strictly scoped: the anonymous /nav-demo admin
// console broadcasts with scope "demo", the logged-in portal uses "live".
const expectedSyncScope: CompanionScope = props.demoFallback ? "demo" : "live";
let adminSyncChannel: BroadcastChannel | null = null;

function onAdminSyncMessage(ev: MessageEvent) {
  const data = ev.data as { type?: unknown; scope?: unknown } | null;
  if (!data || typeof data !== "object" || data.type !== "ADMIN_SYNC") return;
  if (data.scope !== expectedSyncScope) return;
  urgentCallNodeId.value = null;
  adminSyncSeq.value += 1;
  invalidateOrder();
}

watch(mode, (m) => {
  invalidateOrder();
  showReplanToast(
    m === "SHORTEST_TIME"
      ? "已切换「我很忙」模式：为您优先避开排队长的科室"
      : "已切换「我很累」模式：为您减少步行距离与跨楼层次数"
  );
});

function stepAutoWalk(now: number) {
  walkRafId = 0;
  if (!simRunning.value) return;
  const dt = Math.min(0.05, Math.max(0, (now - lastWalkTs) / 1000));
  lastWalkTs = now;
  if (nextTarget.value) {
    // Realistic calm hospital walking pace (~1.55 m/s normal, ~1.15 m/s accessible)
    const legDist = Math.max(12, activeLegPath.value.totalDistance || 24);
    const speedMps = elderlyMode.value ? 1.15 : 1.55;
    const nextP = simProgress.value + (speedMps * dt) / legDist;
    if (nextP >= 0.99) {
      simProgress.value = 0.99;
      simRunning.value = false;
      showReplanToast(`已自动步行至「${nextTargetLabel.value}」门口，可点击「扫码报到」`);
      return;
    }
    simProgress.value = nextP;
  }
  if (simRunning.value) walkRafId = requestAnimationFrame(stepAutoWalk);
}

function startWalkLoop() {
  if (walkRafId) return;
  lastWalkTs = performance.now();
  walkRafId = requestAnimationFrame(stepAutoWalk);
}

function stopWalkLoop() {
  if (walkRafId) cancelAnimationFrame(walkRafId);
  walkRafId = 0;
}

watch(simRunning, (running) => {
  if (running) startWalkLoop();
  else stopWalkLoop();
});

onMounted(() => {
  setActiveBroadcastScope(expectedSyncScope);
  startHospitalSimulation();
  try {
    if (typeof BroadcastChannel !== "undefined") {
      adminSyncChannel = new BroadcastChannel("medicalhealth-twin-sync");
      adminSyncChannel.onmessage = onAdminSyncMessage;
    }
  } catch {
    adminSyncChannel = null;
  }
  // The auto-walk rAF loop only runs while auto-walk is actually engaged.
  if (simRunning.value) startWalkLoop();
});

onBeforeUnmount(() => {
  stopHospitalSimulation();
  stopWalkLoop();
  if (toastTimer) clearTimeout(toastTimer);
  if (demoSyncTimer) {
    clearTimeout(demoSyncTimer);
    demoSyncTimer = null;
    flushDemoSnapshot();
  }
  try {
    adminSyncChannel?.close();
  } catch {
    // ignore close failures
  }
  adminSyncChannel = null;
  if (props.demoFallback) setActiveBroadcastScope("live");
});
</script>

<style scoped>
.mobile-nav-root {
  position: relative;
  width: 100%;
  height: 100%;
  min-height: 620px;
  display: flex;
  flex-direction: column;
  background: #dceaf7;
  overflow: hidden;
  font-family: Inter, "PingFang SC", "Microsoft YaHei", sans-serif;
}

/* Floating Header */
.mn-header {
  position: absolute;
  top: 12px;
  left: 12px;
  right: 12px;
  z-index: 20;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  pointer-events: none;
}

.mn-back-btn,
.mn-elder-btn {
  pointer-events: auto;
  border: 1px solid rgba(255, 255, 255, 0.85);
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(12px);
  color: #203243;
  box-shadow: 0 6px 18px rgba(19, 43, 64, 0.12);
  cursor: pointer;
  transition: all 0.18s ease;
}

.mn-back-btn {
  width: 34px;
  height: 34px;
  border-radius: 999px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 16px;
}

.mn-stage-pill {
  pointer-events: auto;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(12px);
  border: 1px solid rgba(31, 122, 168, 0.22);
  box-shadow: 0 6px 18px rgba(19, 43, 64, 0.1);
  color: #0e4f6d;
  font-size: 12px;
  font-weight: 700;
}

.mn-clear-focus {
  margin-left: 4px;
  border: none;
  background: #e0f2fe;
  color: #0e4f6d;
  font-size: 10.5px;
  font-weight: 700;
  padding: 2px 7px;
  border-radius: 999px;
  cursor: pointer;
}

.stage-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #2f9b7c;
  box-shadow: 0 0 0 3px rgba(47, 155, 124, 0.22);
}

.mn-elder-btn {
  padding: 6px 10px;
  border-radius: 999px;
  font-size: 11.5px;
  font-weight: 600;
}

.mn-elder-btn.active {
  background: #1f7aa8;
  color: #ffffff;
  border-color: #1f7aa8;
}

/* Replan Toast */
.mn-toast {
  position: absolute;
  top: 170px;
  left: 16px;
  right: 16px;
  z-index: 25;
  padding: 8px 12px;
  border-radius: 12px;
  background: rgba(14, 79, 109, 0.92);
  color: #ffffff;
  font-size: 12px;
  font-weight: 600;
  text-align: center;
  box-shadow: 0 8px 20px rgba(14, 79, 109, 0.28);
}

.toast-fade-enter-active,
.toast-fade-leave-active {
  transition: opacity 0.25s ease, transform 0.25s ease;
}

.toast-fade-enter-from,
.toast-fade-leave-to {
  opacity: 0;
  transform: translateY(-6px);
}

/* Full-bleed 3D Map */
.mn-viewport {
  flex: 1 1 auto;
  min-height: 0;
  width: 100%;
}

/* Bottom Collapsible Single Card */
.mn-sheet {
  position: relative;
  z-index: 18;
  flex: 0 0 auto;
  margin-top: -18px;
  padding: 6px 14px 16px;
  border-radius: 22px 22px 0 0;
  background: rgba(255, 255, 255, 0.97);
  backdrop-filter: blur(18px);
  border-top: 1px solid rgba(217, 229, 238, 0.95);
  box-shadow: 0 -10px 30px rgba(19, 43, 64, 0.12);
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-height: 74%;
  transition: max-height 0.25s ease;
}

.mn-sheet.elder-text {
  font-size: 15px;
}

.sheet-handle-area {
  border: none;
  background: transparent;
  padding: 4px 0 2px;
  display: flex;
  justify-content: center;
  cursor: pointer;
}

.sheet-handle {
  width: 38px;
  height: 4px;
  border-radius: 999px;
  background: #cbd5e1;
}

/* 4-step journey progress */
.journey-strip {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 6px;
}

.j-step {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding: 5px 4px;
  border-radius: 9px;
  background: #f1f5f9;
  color: #64748b;
  font-size: 11px;
  font-weight: 600;
}

.j-step.done {
  background: rgba(47, 155, 124, 0.12);
  color: #1f7a5f;
}

.j-step.active {
  background: rgba(31, 122, 168, 0.14);
  color: #0e4f6d;
  font-weight: 700;
}

.j-step.skipped {
  background: #f4f7fa;
  color: #9aa9b6;
  border: 1px dashed #dbe4ec;
  font-weight: 500;
}

.j-step.skipped .j-dot {
  background: #dbe4ec;
  color: transparent;
}

.j-dot {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: #cbd5e1;
  color: #ffffff;
  font-size: 10px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.j-step.done .j-dot {
  background: #2f9b7c;
}

.j-step.active .j-dot {
  background: #1f7aa8;
}

/* Busy / Tired Mode Pill Switch */
.mode-switch {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.ms-btn {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 1px;
  padding: 7px 8px;
  border-radius: 12px;
  border: 1px solid #d9e5ee;
  background: #f6fbfe;
  color: #334155;
  cursor: pointer;
  transition: all 0.18s ease;
}

.ms-btn strong {
  font-size: 13px;
}

.ms-btn small {
  font-size: 10.5px;
  color: #6e7f8d;
}

.ms-btn.active {
  border-color: #1f7aa8;
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  color: #ffffff;
  box-shadow: 0 6px 14px rgba(31, 122, 168, 0.25);
}

.ms-btn.active small {
  color: rgba(255, 255, 255, 0.85);
}

/* Next Stop Box */
.next-stop-box {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 12px;
  border-radius: 12px;
  background: linear-gradient(135deg, #f3f9fc 0%, #eef7f4 100%);
  border: 1px solid #d9e5ee;
}

.next-stop-box.blocked {
  background: #fff7ed;
  border-color: #fed7aa;
}

.next-stop-box.blocked strong {
  color: #92400e;
}

.done-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex: 0 0 auto;
}

.ns-portal-link.primary {
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  color: #ffffff;
}

.ns-main {
  min-width: 0;
}

.ns-title-row {
  display: flex;
  align-items: center;
  gap: 6px;
  color: #203243;
  font-size: 13.5px;
}

.ns-title-row strong {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.ns-floor {
  flex: 0 0 auto;
  padding: 2px 6px;
  border-radius: 6px;
  background: #1f7aa8;
  color: #ffffff;
  font-size: 11px;
  font-weight: 700;
}

.ns-meta {
  margin-top: 3px;
  font-size: 11.5px;
  color: #64748b;
}

.ns-dot {
  margin: 0 4px;
}

.wait-high {
  color: #b94045;
  font-weight: 700;
}

.ns-portal-link {
  flex: 0 0 auto;
  border: none;
  background: #ffffff;
  color: #1f7aa8;
  border: 1px solid rgba(31, 122, 168, 0.3);
  border-radius: 9px;
  padding: 6px 9px;
  font-size: 11.5px;
  font-weight: 700;
  cursor: pointer;
}

/* Unpaid shortcut */
.unpaid-strip {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 7px 11px;
  border-radius: 10px;
  background: #fffbeb;
  border: 1px solid #fde68a;
  color: #92400e;
  font-size: 11.5px;
  cursor: pointer;
}

/* Primary Buttons */
.sheet-actions {
  display: grid;
  grid-template-columns: 1fr 1fr auto auto;
  gap: 6px;
}

.act-btn {
  border: none;
  border-radius: 11px;
  padding: 9px 8px;
  font-size: 12px;
  font-weight: 700;
  white-space: nowrap;
  cursor: pointer;
  transition: transform 0.14s ease, opacity 0.14s ease;
}

.act-btn:active {
  transform: scale(0.98);
}

.act-btn.primary {
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  color: #ffffff;
}

.act-btn.success {
  background: linear-gradient(135deg, #2f9b7c, #1f7a5f);
  color: #ffffff;
}

.act-btn.subtle {
  background: #eef4f8;
  color: #203243;
}

/* Expanded Timeline List */
.sheet-list {
  overflow-y: auto;
  max-height: 210px;
  display: flex;
  flex-direction: column;
  gap: 7px;
  padding-top: 4px;
  border-top: 1px solid #e2ecf2;
}

.list-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 11.5px;
  font-weight: 700;
  color: #203243;
}

.list-total {
  color: #1f7aa8;
  font-weight: 600;
}

.stop-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
  padding: 8px 10px;
  border-radius: 10px;
  background: #f8fbfd;
  border: 1px solid #e2ecf2;
}

.stop-row.current {
  background: #eef7fb;
  border-color: rgba(31, 122, 168, 0.45);
}

.stop-row.done {
  opacity: 0.68;
}

.stop-idx {
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: #1f7aa8;
  color: #ffffff;
  font-size: 11px;
  font-weight: 700;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  margin-top: 1px;
}

.stop-row.done .stop-idx {
  background: #2f9b7c;
}

.stop-info {
  flex: 1;
  min-width: 0;
}

.stop-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.stop-info strong {
  font-size: 12.5px;
  color: #203243;
}

.stop-info small {
  display: block;
  margin-top: 2px;
  font-size: 11px;
  color: #64748b;
  line-height: 1.4;
}

.stop-wait {
  font-size: 11px;
  font-weight: 700;
  padding: 2px 6px;
  border-radius: 999px;
  flex-shrink: 0;
}

.stop-wait.w-low {
  background: rgba(47, 155, 124, 0.14);
  color: #1f7a5f;
}

.stop-wait.w-medium {
  background: rgba(183, 119, 22, 0.14);
  color: #92400e;
}

.stop-wait.w-high {
  background: rgba(185, 64, 69, 0.14);
  color: #b94045;
}

.mn-header-right {
  display: flex;
  align-items: center;
  gap: 6px;
}

/* Family Companion Popover */
.companion-popover {
  position: absolute;
  top: 52px;
  right: 12px;
  left: 12px;
  z-index: 36;
  padding: 12px 14px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.98);
  border: 1px solid #cbd9e6;
  box-shadow: 0 14px 32px rgba(15, 43, 64, 0.18);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.cp-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  font-size: 13px;
  color: #16324a;
}

.cp-close {
  border: none;
  background: transparent;
  color: #64748b;
  font-size: 16px;
  cursor: pointer;
  padding: 0 4px;
}

.cp-desc {
  margin: 0;
  font-size: 11.5px;
  color: #516272;
  line-height: 1.45;
}

.cp-code-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 6px 10px;
  border-radius: 9px;
  background: #f1f7fb;
  font-size: 11.5px;
  color: #334155;
}

.cp-code-row code {
  font-weight: 700;
  color: #0e4f6d;
  letter-spacing: 0.5px;
}

.cp-btns {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 8px;
}

.cp-btn {
  border: 1px solid #cbd9e6;
  background: #f8fbfd;
  color: #1e3a52;
  border-radius: 9px;
  padding: 7px 8px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.cp-btn.primary {
  border-color: #1f7aa8;
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  color: #ffffff;
}

/* Anti-Missed-Call Banner */
.near-call-banner {
  position: absolute;
  /* Pushed below the compact AR turn-by-turn HUD (top: 56px) to avoid stack. */
  top: 116px;
  left: 12px;
  right: 12px;
  z-index: 30;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 11px;
  border-radius: 12px;
  background: rgba(254, 243, 199, 0.96);
  border: 1px solid #f59e0b;
  box-shadow: 0 8px 20px rgba(180, 83, 9, 0.16);
}

.nc-text {
  display: flex;
  flex-direction: column;
  gap: 1px;
  min-width: 0;
}

.nc-text strong {
  font-size: 12px;
  color: #92400e;
}

.nc-text small {
  font-size: 10.5px;
  color: #b45309;
}

.nc-text span {
  font-size: 11px;
  color: #92400e;
  font-weight: 600;
  line-height: 1.35;
}

.nc-btn {
  flex: 0 0 auto;
  border: none;
  background: #d97706;
  color: #ffffff;
  border-radius: 8px;
  padding: 6px 9px;
  font-size: 11px;
  font-weight: 700;
  cursor: pointer;
}

/* Clinical Rule Tags */
.ns-rule-tag,
.stop-clinical-tag {
  display: inline-flex;
  align-items: center;
  margin-left: 6px;
  padding: 1px 6px;
  border-radius: 999px;
  background: rgba(47, 155, 124, 0.14);
  color: #1f7a5f;
  font-size: 10px;
  font-weight: 700;
  vertical-align: middle;
}

.ns-rule-tag.exit,
.stop-clinical-tag.exit {
  background: rgba(31, 122, 168, 0.16);
  color: #0e4f6d;
}

/* Quick Amenity Detour Bar */
.amenity-bar {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 6px;
}

.am-chip {
  border: 1px solid #d5e4ee;
  background: #f5fafd;
  color: #1e3a52;
  border-radius: 9px;
  padding: 6px 4px;
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.15s ease;
}

.am-chip:hover {
  border-color: #1f7aa8;
  background: #eaf4fb;
}

.act-btn.subtle.active {
  background: #e1f1f9;
  color: #0e4f6d;
  border: 1px solid rgba(31, 122, 168, 0.45);
}
</style>
