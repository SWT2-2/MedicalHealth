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
          <span>同步码 <strong>{{ simStore.companionSnapshot.code }}</strong></span>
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
          <span>{{ nearCallAlert.label }} 前方仅剩 {{ nearCallAlert.queueCount }} 人</span>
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
        :congested-shaft="simStore.congestedShaft"
        :active-node-id="nextTarget?.nodeId || null"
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

      <!-- Next Stop Summary -->
      <div v-if="nextTarget" class="next-stop-box">
        <div class="ns-main">
          <div class="ns-title-row">
            <span class="ns-floor">{{ floorLabel(nextTarget.node.floor) }}</span>
            <strong>{{ nextTargetLabel }}</strong>
            <span v-if="activeDetourNodeId === nextTarget.nodeId" class="ns-rule-tag detour">顺路绕行</span>
            <span v-else-if="nextTarget.clinicalTag" class="ns-rule-tag">{{ nextTarget.clinicalTag }}</span>
          </div>
          <div class="ns-meta">
            <span>第 {{ currentStepNumber }}/{{ totalTaskCount }} 站</span>
            <span class="ns-dot">·</span>
            <span>步行约 {{ Math.max(1, Math.round(nextTarget.travelMinutesFromPrev)) }} 分钟（{{ nextTarget.travelDistanceFromPrev }}m）</span>
            <span class="ns-dot">·</span>
            <span v-if="activeDetourNodeId === nextTarget.nodeId">完成后自动接回原流程</span>
            <span v-else :class="{ 'wait-high': nextTarget.congestion === 'HIGH' }">
              排队约 {{ nextTarget.waitMinutes }} 分钟
            </span>
          </div>
        </div>
        <button
          v-if="activeDetourNodeId === nextTarget.nodeId"
          type="button"
          class="ns-portal-link"
          @click="activeDetourNodeId = null"
        >
          取消绕行
        </button>
        <button
          v-else-if="nextSeed?.portalTab && closable"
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
          <div class="ns-meta">请沿 1F 东门出口或乘电梯前往地下车库离院</div>
        </div>
        <button type="button" class="ns-portal-link" @click="resetJourneyProgress">
          重新演示
        </button>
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
          v-if="nextTarget"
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
          v-for="item in journey.completedTasks"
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
                <span v-if="task.clinicalTag" class="stop-clinical-tag">{{ task.clinicalTag }}</span>
              </strong>
              <span class="stop-wait" :class="`w-${task.congestion.toLowerCase()}`">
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
import { buildSchedulePlan, findNearestAmenity, findPath, type NavMode, type SchedulePlan } from "./pathfinding";
import {
  broadcastCompanionProgress,
  hospitalSimStore,
  startHospitalSimulation,
  stopHospitalSimulation
} from "./hospitalSimStore";
import { buildPatientJourney, type JourneyTaskSeed } from "./patientJourney";
import { useHospitalNavigation } from "./useHospitalNavigation";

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
const currentStartNodeId = computed({
  get: () => navState.currentNodeId,
  set: (v: string) => setCurrentNode(v)
});
const localCompletedSet = computed(() => new Set(navState.completedNodeIds));
const replanToast = ref("");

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

const journey = computed(() =>
  buildPatientJourney(
    {
      triageDepartment:
        props.recommendedDeptName ||
        workflow.triage?.recommendedDepartmentName ||
        workflow.triage?.departmentName ||
        workflow.triage?.department,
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
      )
    },
    localCompletedSet.value,
    props.demoFallback
  )
);

const closedSet = computed(() => new Set(simStore.closedRoomIds));

/**
 * Full-process clinical scheduling:
 * - Respects strict clinical prerequisites: Register -> Consult -> Multi-Exam AI Optimization -> Pharmacy
 * - Within the Multi-Exam phase, uses AI dual-mode ("我很忙" vs "我很累") + global load balancing
 */
const plan = computed<SchedulePlan>(() => {
  const focusId = props.focusNodeId && NAV_NODE_MAP[props.focusNodeId] ? props.focusNodeId : null;
  const detourId = activeDetourNodeId.value && NAV_NODE_MAP[activeDetourNodeId.value] ? activeDetourNodeId.value : null;
  const urgentId = urgentCallNodeId.value && NAV_NODE_MAP[urgentCallNodeId.value] ? urgentCallNodeId.value : null;
  const pending = journey.value.pendingTasks.filter((t) => !closedSet.value.has(t.nodeId));
  if (!focusId && !detourId && !urgentId && pending.length === 0) {
    // All done -> guide back to 1F East Exit
    const exitPath = findPath(
      currentStartNodeId.value,
      "f1_entrance",
      mode.value,
      elderlyMode.value,
      simStore.queueMap,
      simStore.congestedShaft
    );
    return {
      mode: mode.value,
      elderlyAccessible: elderlyMode.value,
      startNodeId: currentStartNodeId.value,
      tasks: [],
      combinedNodeIds: exitPath.nodeIds,
      totalDistance: exitPath.totalDistance,
      totalWalkMinutes: exitPath.walkMinutes,
      totalQueueWaitMinutes: 0,
      totalServiceMinutes: 0,
      totalMinutes: exitPath.totalMinutes,
      floorChanges: exitPath.floorChanges,
      baselineMinutes: exitPath.totalMinutes,
      baselineDistance: exitPath.totalDistance,
      savedMinutes: 0,
      savedDistance: 0,
      aiSummary: "全部就诊步骤已完成，为您指引离院出口。",
      steps: exitPath.steps
    };
  }

  // Group pending tasks by clinical stage order so Register -> Consult happen before AI exam scheduling, and Pharmacy after exams
  const preExamIds = pending
    .filter((t) => t.stage === "REGISTER" || t.stage === "CONSULT")
    .map((t) => t.nodeId);
  const examIds = pending.filter((t) => t.stage === "EXAMS").map((t) => t.nodeId);
  const postExamIds = pending.filter((t) => t.stage === "PHARMACY").map((t) => t.nodeId);

  // Priority order: temporary amenity detour -> anti-missed-call return -> targeted focus -> clinical stages
  const orderedIds: string[] = [];
  const clinicalTagMap = new Map<string, string>();
  if (detourId) orderedIds.push(detourId);
  if (urgentId && !orderedIds.includes(urgentId)) {
    orderedIds.push(urgentId);
    clinicalTagMap.set(urgentId, "防过号优先");
  }
  if (focusId && !orderedIds.includes(focusId)) {
    orderedIds.push(focusId);
  }
  for (const id of preExamIds) {
    if (!orderedIds.includes(id)) orderedIds.push(id);
  }

  if (examIds.length > 0) {
    const remainingExams = examIds.filter((id) => !orderedIds.includes(id));
    if (remainingExams.length > 0) {
      const examStart = orderedIds.length > 0 ? orderedIds[orderedIds.length - 1] : currentStartNodeId.value;
      const examPlan = buildSchedulePlan(
        examStart,
        remainingExams,
        mode.value,
        elderlyMode.value,
        simStore.queueMap,
        new Set(),
        simStore.congestedShaft,
        simStore.globalLoadBalance
      );
      for (const t of examPlan.tasks) {
        if (!orderedIds.includes(t.nodeId)) {
          orderedIds.push(t.nodeId);
          if (t.clinicalTag) clinicalTagMap.set(t.nodeId, t.clinicalTag);
        }
      }
    }
  }

  for (const id of postExamIds) {
    if (!orderedIds.includes(id)) orderedIds.push(id);
  }

  // Build combined path & task breakdown along orderedIds
  let cursor = currentStartNodeId.value;
  let totalDist = 0;
  let totalWalk = 0;
  let totalWait = 0;
  let totalSvc = 0;
  let totalFloors = 0;
  const combinedNodeIds: string[] = [];
  const tasks: SchedulePlan["tasks"] = [];
  const steps: string[] = [];

  for (let i = 0; i < orderedIds.length; i++) {
    const targetId = orderedIds[i];
    const node = NAV_NODE_MAP[targetId];
    if (!node) continue;
    const seg = findPath(
      cursor,
      targetId,
      mode.value,
      elderlyMode.value,
      simStore.queueMap,
      simStore.congestedShaft
    );
    if (combinedNodeIds.length === 0) {
      combinedNodeIds.push(...seg.nodeIds);
    } else {
      combinedNodeIds.push(...seg.nodeIds.slice(1));
    }
    const q = simStore.queueMap[targetId];
    const wait = q?.waitMinutes ?? 4;
    const svc = node.serviceMinutes ?? 3;
    totalDist += seg.totalDistance;
    totalWalk += seg.totalMinutes;
    totalWait += wait;
    totalSvc += svc;
    totalFloors += seg.floorChanges;
    steps.push(...seg.steps);

    tasks.push({
      nodeId: targetId,
      node,
      orderIndex: i + 1,
      queueCount: q?.queueCount ?? 4,
      waitMinutes: wait,
      travelDistanceFromPrev: seg.totalDistance,
      travelMinutesFromPrev: seg.totalMinutes,
      serviceMinutes: svc,
      cumulativeMinutes: Math.round(totalWalk + totalWait + totalSvc),
      congestion: q?.congestion ?? "LOW",
      checkedIn: false,
      reason: mode.value === "SHORTEST_TIME" ? "少排队优先" : "少走路优先",
      clinicalTag: clinicalTagMap.get(targetId) || node.clinicalRuleLabel
    });
    cursor = targetId;
  }

  const totalMinutes = Math.round((totalWalk + totalWait + totalSvc) * 10) / 10;
  return {
    mode: mode.value,
    elderlyAccessible: elderlyMode.value,
    startNodeId: currentStartNodeId.value,
    tasks,
    combinedNodeIds: combinedNodeIds.length ? combinedNodeIds : [currentStartNodeId.value],
    totalDistance: totalDist,
    totalWalkMinutes: Math.round(totalWalk * 10) / 10,
    totalQueueWaitMinutes: totalWait,
    totalServiceMinutes: totalSvc,
    totalMinutes,
    floorChanges: totalFloors,
    baselineMinutes: totalMinutes,
    baselineDistance: totalDist,
    savedMinutes: 0,
    savedDistance: 0,
    aiSummary: journey.value.stageHeadline,
    steps
  };
});

const nextTarget = computed(() => plan.value.tasks[0] || null);
const totalTaskCount = computed(() => journey.value.completedTasks.length + plan.value.tasks.length);
const currentStepNumber = computed(() =>
  Math.min(totalTaskCount.value, journey.value.completedTasks.length + 1)
);

// Active leg path from current position specifically to the next stop (clean 3D arrows + accurate leg-by-leg auto-walk)
const activeLegPath = computed(() => {
  const targetId = nextTarget.value?.nodeId || "f1_entrance";
  return findPath(
    currentStartNodeId.value,
    targetId,
    mode.value,
    elderlyMode.value,
    simStore.queueMap,
    simStore.congestedShaft
  );
});

const activeLegNodeIds = computed(() =>
  activeLegPath.value.nodeIds.length >= 2
    ? activeLegPath.value.nodeIds
    : plan.value.combinedNodeIds
);

function resetJourneyProgress() {
  resetNavProgress();
  activeDetourNodeId.value = null;
  urgentCallNodeId.value = null;
  anchorNodeId.value = "f1_entrance";
  anchorSnapSeq.value += 1;
  simProgress.value = 0.02;
  simRunning.value = false;
  showReplanToast("已重置全流程就诊导航，回到 1F 东门主入口");
}

const seedById = computed(() => {
  const m = new Map<string, JourneyTaskSeed>();
  for (const s of journey.value.allOrderedSeeds) {
    m.set(s.nodeId, s);
  }
  return m;
});

const nextSeed = computed(() => (nextTarget.value ? seedById.value.get(nextTarget.value.nodeId) || null : null));

function seedLabelFor(nodeId: string): string {
  return seedById.value.get(nodeId)?.customLabel || "";
}

const nextTargetLabel = computed(() => {
  if (!nextTarget.value) return "";
  const raw =
    props.focusNodeId && nextTarget.value.nodeId === props.focusNodeId && props.focusLabel
      ? props.focusLabel
      : seedLabelFor(nextTarget.value.nodeId) || nextTarget.value.node.shortName;
  const fl = floorLabel(nextTarget.value.node.floor);
  return raw.startsWith(`${fl} `) ? raw.slice(fl.length + 1) : raw;
});

function toggleWalk() {
  if (!simRunning.value && simProgress.value >= 0.98) {
    simProgress.value = 0.02;
  }
  simRunning.value = !simRunning.value;
}

// Detect upcoming clinic/exam about to call (<= 2 ahead) while patient is already past registration
const nearCallAlert = computed(() => {
  if (journey.value.currentStage === "REGISTER") return null;
  if (plan.value.tasks.length < 2 || urgentCallNodeId.value) return null;
  for (const t of plan.value.tasks.slice(1)) {
    if (t.node.category === "CLINIC" || t.node.category === "EXAM") {
      if (t.queueCount <= 2) {
        return {
          nodeId: t.nodeId,
          label: seedLabelFor(t.nodeId) || t.node.shortName,
          queueCount: Math.max(1, t.queueCount)
        };
      }
    }
  }
  return null;
});

function prioritizeNearCall() {
  if (!nearCallAlert.value) return;
  urgentCallNodeId.value = nearCallAlert.value.nodeId;
  showReplanToast(`已切回「${nearCallAlert.value.label}」候诊，原检查顺位已为您自动保留`);
}

function triggerAmenityDetour(kind: AmenityKind, label: string) {
  const res = findNearestAmenity(
    currentStartNodeId.value,
    kind,
    elderlyMode.value,
    simStore.queueMap,
    simStore.congestedShaft
  );
  amenityDrawerOpen.value = false;
  if (!res) return;
  activeDetourNodeId.value = res.node.id;
  showReplanToast(`已插入最近${label}（${floorLabel(res.node.floor)} · 约${res.path.totalDistance}m），到达后自动回原路线`);
}

function copyCompanionLink() {
  const url = `${window.location.origin}/nav-demo?companion=1`;
  navigator.clipboard?.writeText(url).catch(() => {});
  showReplanToast("已复制家属陪诊实时同步链接");
}

function openCompanionPreview() {
  window.open("/nav-demo?companion=1", "_blank");
}

function completeCurrentStop() {
  if (!nextTarget.value) return;
  const doneId = nextTarget.value.nodeId;
  const doneName = nextTarget.value.node.shortName;
  // Zero-error QR Check-in Anchor Snap!
  anchorNodeId.value = doneId;
  anchorSnapSeq.value += 1;

  if (activeDetourNodeId.value === doneId) {
    activeDetourNodeId.value = null;
    currentStartNodeId.value = doneId;
    simProgress.value = 0.02;
    simRunning.value = false;
    showReplanToast("已到达便民点并完成定位校准（漂移 0.0m），自动接回原就诊路线");
    return;
  }
  if (urgentCallNodeId.value === doneId) {
    urgentCallNodeId.value = null;
  }
  if (props.focusNodeId && doneId === props.focusNodeId) {
    emit("clear-focus");
  }
  markNodeCompleted(doneId);
  simProgress.value = 0.02;
  simRunning.value = false;
  showReplanToast(`已通过「${doneName}」报到码完成零误差位置校准（漂移 0.0m）`);
}

// Reset active leg walk progress cleanly whenever destination switches (detour / focus / mode / closure)
watch(
  () => nextTarget.value?.nodeId,
  (newId, oldId) => {
    if (oldId && newId !== oldId) {
      simProgress.value = 0.02;
      simRunning.value = false;
    }
  }
);

// Stream live patient progress to any open Family Companion view
watch(
  () => [journey.value.stageBadge, nextTarget.value?.nodeId, plan.value.totalMinutes, mode.value, currentStartNodeId.value],
  () => {
    const curNode = NAV_NODE_MAP[currentStartNodeId.value];
    let nextStopText = "1F 东门出口 · 就诊已完成";
    if (nextTarget.value) {
      const fl = floorLabel(nextTarget.value.node.floor);
      const rawLabel = nextTargetLabel.value.trim();
      nextStopText = rawLabel.startsWith(fl) ? rawLabel : `${fl} ${rawLabel}`;
    }
    broadcastCompanionProgress({
      stageBadge: journey.value.stageBadge,
      currentFloor: curNode?.floor ?? 1,
      nextStopLabel: nextStopText,
      etaMinutes: Math.max(1, Math.round(plan.value.totalMinutes)),
      modeLabel: mode.value === "SHORTEST_TIME" ? "我很忙 · 少排队" : "我很累 · 少走路"
    });
  },
  { immediate: true }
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

// React silently to Admin-triggered congestion / room closures / AI global rebalancing
watch(
  () => simStore.lastAdminNotice.seq,
  (seq) => {
    if (seq > 0 && simStore.lastAdminNotice.message) {
      showReplanToast(simStore.lastAdminNotice.message);
    }
  }
);

watch(mode, (m) => {
  showReplanToast(
    m === "SHORTEST_TIME"
      ? "已切换「我很忙」模式：为您优先避开排队长的科室"
      : "已切换「我很累」模式：为您减少步行距离与跨楼层次数"
  );
});

onMounted(() => {
  startHospitalSimulation();
  lastWalkTs = performance.now();
  const stepAutoWalk = (now: number) => {
    const dt = Math.min(0.05, Math.max(0, (now - lastWalkTs) / 1000));
    lastWalkTs = now;
    if (simRunning.value && nextTarget.value) {
      // Realistic calm hospital walking pace (~1.55 m/s normal, ~1.15 m/s accessible) along active leg
      const legDist = Math.max(12, activeLegPath.value.totalDistance || 24);
      const speedMps = elderlyMode.value ? 1.15 : 1.55;
      const nextP = simProgress.value + (speedMps * dt) / legDist;
      if (nextP >= 0.99) {
        simProgress.value = 0.99;
        simRunning.value = false;
        showReplanToast(`已自动步行至「${nextTargetLabel.value}」门口，可点击「扫码报到」`);
      } else {
        simProgress.value = nextP;
      }
    }
    walkRafId = requestAnimationFrame(stepAutoWalk);
  };
  walkRafId = requestAnimationFrame(stepAutoWalk);
});

onBeforeUnmount(() => {
  stopHospitalSimulation();
  if (walkRafId) cancelAnimationFrame(walkRafId);
  if (toastTimer) clearTimeout(toastTimer);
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
  top: 52px;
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
