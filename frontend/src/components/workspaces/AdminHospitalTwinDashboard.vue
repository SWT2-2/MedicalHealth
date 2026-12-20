<template>
  <section class="twin-dashboard">
    <div class="twin-head">
      <div>
        <div class="twin-title-row">
          <h2>院内 3D 数字孪生与 AI 全局调度指挥大屏</h2>
          <span class="med-pill cyan">实景透视 3D</span>
          <span class="med-pill emerald">{{ HOSPITAL_META.shortName }}</span>
        </div>
        <p class="twin-sub">
          {{ HOSPITAL_META.builtInfo }}
        </p>
      </div>
      <div class="twin-actions">
        <el-switch
          :model-value="hospitalSimStore.globalLoadBalance"
          active-text="AI 全局均衡"
          inactive-text="自由扎堆"
          @change="onBalanceToggle"
        />
        <button type="button" class="cmd-btn amber" @click="onPeakRush">
          模拟早高峰冲击
        </button>
        <button type="button" class="cmd-btn primary" @click="onRebalanceAll">
          一键 AI 削峰分流
        </button>
        <button
          type="button"
          class="cmd-btn"
          :class="hospitalSimStore.emergencyCorridorActive ? 'danger-active' : 'danger'"
          @click="onToggleEmergencyCorridor"
        >
          {{ hospitalSimStore.emergencyCorridorActive ? "解除急救绿道" : "急救绿色通道" }}
        </button>
        <button type="button" class="cmd-btn ghost" @click="hospitalSimStore.heatmapVisible = !hospitalSimStore.heatmapVisible">
          {{ hospitalSimStore.heatmapVisible ? "热力层: 开" : "热力层: 关" }}
        </button>
        <button type="button" class="cmd-btn ghost" @click="hospitalSimStore.running = !hospitalSimStore.running">
          {{ hospitalSimStore.running ? "暂停仿真" : "继续仿真" }}
        </button>
        <button type="button" class="cmd-btn ghost" @click="onResetSim">
          重置仿真
        </button>
        <button type="button" class="cmd-btn ghost" @click="sourceModalOpen = true">
          数据出处
        </button>
      </div>
    </div>

    <!-- Top KPI Strip -->
    <div class="twin-kpi-grid">
      <div class="tk-card">
        <span class="tk-label">院内实时导航患者</span>
        <strong>{{ patientCount }} <small>人</small></strong>
        <span class="tk-sub">BLE 5.0 信标追踪（点击人物可查路线）</span>
      </div>
      <div class="tk-card">
        <span class="tk-label">在岗医务人员</span>
        <strong>{{ staffCount }} <small>人</small></strong>
        <span class="tk-sub">门诊医生 / 医技检验 / 药房护师</span>
      </div>
      <div class="tk-card">
        <span class="tk-label">全院平均候诊时长</span>
        <strong>{{ avgWaitMinutes }} <small>分钟</small></strong>
        <span class="tk-sub">含在途患者到达负荷预测</span>
      </div>
      <div class="tk-card">
        <span class="tk-label">资源负载均衡度</span>
        <strong :class="balanceScore >= 75 ? 'good' : 'warn'">{{ balanceScore }}%</strong>
        <span class="tk-sub">越接近 100% 越无过载/空转</span>
      </div>
      <div class="tk-card">
        <span class="tk-label">过载 / 闲置诊室</span>
        <strong>
          <span class="bad">{{ overloadCount }}</span> / <span class="idle">{{ idleCount }}</span>
        </strong>
        <span class="tk-sub">饱和度 ≥95% 预警 / ≤30% 闲置</span>
      </div>
      <div class="tk-card">
        <span class="tk-label">AI 累计削峰分流</span>
        <strong class="good">{{ hospitalSimStore.peakShavedCount }} <small>人次</small></strong>
        <span class="tk-sub">动态平衡设备与医护工作负荷</span>
      </div>
    </div>

    <!-- Tidal Peak Simulator + AI Before/After Quantitative Comparison -->
    <div class="analytics-strip">
      <div class="tidal-box">
        <span class="an-label">潮汐高峰工况推演</span>
        <div class="tidal-btns">
          <button
            type="button"
            class="t-btn"
            :class="{ active: hospitalSimStore.timeOfDayPreset === 'MORNING_PEAK' }"
            @click="onTimePreset('MORNING_PEAK')"
          >
            08:30 早高峰
          </button>
          <button
            type="button"
            class="t-btn"
            :class="{ active: hospitalSimStore.timeOfDayPreset === 'MIDDAY_NORMAL' }"
            @click="onTimePreset('MIDDAY_NORMAL')"
          >
            10:15 诊疗平峰
          </button>
          <button
            type="button"
            class="t-btn"
            :class="{ active: hospitalSimStore.timeOfDayPreset === 'NOON_SHIFT' }"
            @click="onTimePreset('NOON_SHIFT')"
          >
            11:30 午间取药峰
          </button>
        </div>
      </div>

      <div class="ba-grid">
        <div class="ba-item">
          <span class="an-label">AI 均衡前后 · 平均候诊</span>
          <div class="ba-vals">
            <del>{{ lbCompare.avgWaitNoAI }}m</del>
            <span class="ba-arrow">→</span>
            <strong>{{ lbCompare.avgWaitWithAI }}m</strong>
            <em class="ba-badge">-{{ lbCompare.timeReductionPct }}%</em>
          </div>
        </div>
        <div class="ba-item">
          <span class="an-label">瓶颈科室排队削峰</span>
          <div class="ba-vals">
            <del>{{ lbCompare.peakQueueNoAI }}人</del>
            <span class="ba-arrow">→</span>
            <strong>{{ lbCompare.peakQueueWithAI }}人</strong>
            <em class="ba-badge">-{{ lbCompare.peakShavingPct }}%</em>
          </div>
        </div>
        <div class="ba-item">
          <span class="an-label">医护负荷离散度(σ)</span>
          <div class="ba-vals">
            <del>{{ lbCompare.stdDevNoAI }}</del>
            <span class="ba-arrow">→</span>
            <strong>{{ lbCompare.stdDevWithAI }}</strong>
            <em class="ba-badge">均衡 +{{ lbCompare.balanceGainPct }}%</em>
          </div>
        </div>
      </div>
    </div>

    <!-- Main Split: Architectural 3D Building + Operations Monitor -->
    <div class="twin-main-grid">
      <div class="twin-left">
        <AdminHospital3DXRay
          :entities="hospitalSimStore.entities"
          :queue-map="hospitalSimStore.queueMap"
          :congested-shaft="getEffectiveCongestedShaft()"
          :global-load-balance="hospitalSimStore.globalLoadBalance"
          :heatmap-visible="hospitalSimStore.heatmapVisible"
          :emergency-corridor-active="hospitalSimStore.emergencyCorridorActive"
          :selected-entity-id="selectedEntityId"
          :closed-room-ids="hospitalSimStore.closedRoomIds"
          :trail-version="hospitalSimStore.trailVersion"
          @select-entity="onSelectEntity"
        />

        <!-- Selected Entity Live Telemetry & Route Card -->
        <div v-if="selectedEntity" class="selected-card">
          <div class="sc-head">
            <div class="sc-title">
              <i
                class="sc-dot"
                :style="{ background: ROLE_STYLE_META[selectedEntity.roleType].color }"
              ></i>
              <strong>{{ selectedEntity.name }}</strong>
              <span class="med-pill slate">账号：{{ selectedEntity.account }}</span>
              <span class="med-pill slate">{{ selectedEntity.id }}</span>
              <span class="med-pill cyan">{{ ROLE_STYLE_META[selectedEntity.roleType].label }}</span>
            </div>
            <button type="button" class="close-link" @click="selectedEntityId = null">关闭</button>
          </div>

          <div class="sc-purpose">
            <span class="sc-purpose-lbl">当前任务 / 去向</span>
            <strong>{{ selectedEntity.taskPurpose }}</strong>
            <span v-if="selectedEntity.remainingTasks !== undefined" class="sc-extra-tag">
              剩余待办 {{ selectedEntity.remainingTasks }} 项
            </span>
            <span v-if="selectedEntity.workloadPct !== undefined" class="sc-extra-tag staff">
              当前工作负荷 {{ selectedEntity.workloadPct }}%
            </span>
          </div>

          <div v-if="selectedRouteSteps.length > 0" class="sc-route-box">
            <div class="sc-route-head">
              <span>规划行进路线（3D 场景已同步高亮）</span>
              <strong v-if="selectedRouteSteps.length > 1">
                行进进度 {{ Math.round(selectedEntity.routeProgress * 100) }}%
              </strong>
              <strong v-else-if="selectedEntity.roleType.startsWith('STAFF_')">当前固定值守点位</strong>
              <strong v-else>已抵达当前目标点位</strong>
            </div>
            <div class="sc-route-steps">
              <template v-for="(step, idx) in selectedRouteSteps" :key="step.id + '-' + idx">
                <span
                  class="route-node-chip"
                  :class="{
                    start: idx === 0,
                    end: idx === selectedRouteSteps.length - 1,
                    passed: idx <= selectedPassedIndex
                  }"
                >
                  {{ step.label }}
                </span>
                <span v-if="idx < selectedRouteSteps.length - 1" class="route-arrow">→</span>
              </template>
            </div>
          </div>

          <div class="sc-meta">
            <span>所在楼层：<strong>{{ floorLabel(Math.round(selectedEntity.floor)) }}</strong></span>
            <span>绑定信标：<code>{{ selectedEntity.beaconId }}</code></span>
            <span>米级坐标：({{ selectedEntity.x.toFixed(1) }}m, {{ selectedEntity.z.toFixed(1) }}m)</span>
            <span>实时状态：{{ selectedEntity.statusText }}</span>
          </div>
        </div>
        <div v-else class="selected-hint">
          提示：点击 3D 建筑内任意患者或医护人员，可查看其账号、当前就诊/值守事项，并在 3D 模型中实时高亮其完整行进路线。
        </div>
      </div>

      <div class="twin-right">
        <!-- Room Saturation & Staff Workload Balancing -->
        <div class="panel-card">
          <div class="panel-head">
            <strong>全院科室资源饱和度 &amp; 医护负荷</strong>
            <span class="panel-sub">实时防过载 / 防空转</span>
          </div>
          <div class="room-list">
            <div
              v-for="room in roomTelemetries"
              :key="room.nodeId"
              class="room-row"
              :class="{ closed: room.closed }"
            >
              <div class="room-top">
                <span class="room-name">
                  {{ floorLabel(room.floor) }} {{ room.shortName }}
                  <small>({{ room.roomNo }}室)</small>
                </span>
                <div class="room-tags">
                  <span v-if="room.closed" class="status-badge closed">停诊</span>
                  <span class="status-badge" :class="room.status.toLowerCase()">
                    {{ statusLabel(room.status) }} {{ room.saturationPct }}%
                  </span>
                  <button
                    v-if="room.status === 'OVERLOAD' || room.status === 'BUSY'"
                    type="button"
                    class="divert-link"
                    @click="rebalanceRoom(room.nodeId, room.shortName)"
                  >
                    AI分流
                  </button>
                  <button
                    type="button"
                    class="divert-link"
                    :class="{ closed: hospitalSimStore.closedRoomIds.includes(room.nodeId) }"
                    @click="onToggleRoomClosed(room.nodeId, room.shortName)"
                  >
                    {{ hospitalSimStore.closedRoomIds.includes(room.nodeId) ? "恢复开放" : "停诊演练" }}
                  </button>
                </div>
              </div>
              <div class="bar-track">
                <div
                  class="bar-fill"
                  :class="room.status.toLowerCase()"
                  :style="{ width: `${Math.min(100, room.saturationPct)}%` }"
                ></div>
              </div>
              <div class="room-meta">
                <span>排队 {{ room.queueCount }}人 + 在途 {{ room.enRouteCount }}人（约 {{ room.waitMinutes }}m）</span>
                <span>医护 {{ room.staffCount }}人 · 负荷 {{ room.staffWorkloadPct }}%</span>
              </div>
            </div>
          </div>
        </div>

        <!-- Live Dispatch Audit Feed -->
        <div class="panel-card">
          <div class="panel-head">
            <strong>AI 调度与传感器事件流</strong>
            <span class="panel-sub">实时同步</span>
          </div>
          <div class="event-list">
            <div v-for="(ev, i) in hospitalSimStore.events.slice(0, 12)" :key="i" class="ev-item" :class="ev.level">
              <div class="ev-top">
                <strong>{{ ev.tag }}</strong>
                <span>{{ ev.time }}</span>
              </div>
              <div class="ev-msg">{{ ev.message }}</div>
            </div>
          </div>
        </div>
      </div>
    </div>

    <DataSourceModal v-model="sourceModalOpen" />
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, ref } from "vue";
import { ElMessage } from "element-plus";
import AdminHospital3DXRay from "../navigation/AdminHospital3DXRay.vue";
import DataSourceModal from "../navigation/DataSourceModal.vue";
import { floorLabel, HOSPITAL_META, NAV_NODE_MAP } from "../navigation/pumchModel";
import {
  applyTimeOfDayPreset,
  getEffectiveCongestedShaft,
  getLoadBalanceComparison,
  getRoomTelemetries,
  hospitalSimStore,
  resetHospitalSimulation,
  ROLE_STYLE_META,
  runAiGlobalRebalance,
  setActiveBroadcastScope,
  setGlobalLoadBalance,
  startHospitalSimulation,
  stopHospitalSimulation,
  toggleEmergencyCorridor,
  toggleRoomClosed,
  triggerMorningPeakRush,
  type RoomTelemetry,
  type SimEntity,
  type TimeOfDayPreset
} from "../navigation/hospitalSimStore";

const props = withDefaults(
  defineProps<{
    /** Broadcast isolation: anonymous /nav-demo admin console uses "demo". */
    broadcastScope?: "live" | "demo";
  }>(),
  { broadcastScope: "live" }
);

const selectedEntityId = ref<string | null>(null);
const sourceModalOpen = ref(false);

const selectedEntity = computed<SimEntity | null>(() => {
  if (!selectedEntityId.value) return null;
  return hospitalSimStore.entities.find((e) => e.id === selectedEntityId.value) ?? null;
});

const selectedRouteSteps = computed(() => {
  const e = selectedEntity.value;
  if (!e || !e.routeIds?.length) return [];
  return e.routeIds
    .map((id) => {
      const node = NAV_NODE_MAP[id];
      if (!node) return null;
      const fl = floorLabel(node.floor);
      const label = node.shortName.startsWith(fl) ? node.shortName : `${fl} ${node.shortName}`;
      return { id, label };
    })
    .filter((item): item is { id: string; label: string } => Boolean(item));
});

const selectedPassedIndex = computed(() => {
  const e = selectedEntity.value;
  const len = selectedRouteSteps.value.length;
  if (!e || len <= 1) return 0;
  return Math.min(len - 1, Math.floor(e.routeProgress * (len - 1)));
});

function onSelectEntity(entity: SimEntity) {
  selectedEntityId.value = entity.id;
}

const roomTelemetries = computed(() => getRoomTelemetries());
const lbCompare = computed(() => getLoadBalanceComparison());

const patientCount = computed(() =>
  hospitalSimStore.entities.filter((e) => e.roleType.startsWith("PATIENT_")).length
);
const staffCount = computed(() =>
  hospitalSimStore.entities.filter((e) => e.roleType.startsWith("STAFF_")).length
);

const avgWaitMinutes = computed(() => {
  const list = roomTelemetries.value;
  if (!list.length) return 0;
  const total = list.reduce((s, r) => s + r.waitMinutes, 0);
  return (total / list.length).toFixed(1);
});

const overloadCount = computed(() =>
  roomTelemetries.value.filter((r) => r.status === "OVERLOAD").length
);
const idleCount = computed(() =>
  roomTelemetries.value.filter((r) => r.status === "IDLE").length
);

const balanceScore = computed(() => {
  const vals = roomTelemetries.value.map((r) => Math.min(120, r.saturationPct));
  if (!vals.length) return 100;
  const mean = vals.reduce((a, b) => a + b, 0) / vals.length;
  const variance = vals.reduce((a, v) => a + (v - mean) ** 2, 0) / vals.length;
  const std = Math.sqrt(variance);
  return Math.max(25, Math.min(99, Math.round(100 - std * 1.15)));
});

function statusLabel(s: RoomTelemetry["status"]) {
  if (s === "OVERLOAD") return "过载";
  if (s === "BUSY") return "繁忙";
  if (s === "IDLE") return "闲置";
  return "均衡";
}

function onBalanceToggle(val: boolean | string | number) {
  setGlobalLoadBalance(Boolean(val));
  ElMessage.info(
    Boolean(val)
      ? "已开启 AI 全局均衡调度，系统将自动削峰填谷避免扎堆"
      : "已关闭 AI 全局均衡，可观察热门检查室出现患者扎堆过载现象"
  );
}

function onToggleRoomClosed(nodeId: string, shortName: string) {
  const wasClosed = hospitalSimStore.closedRoomIds.includes(nodeId);
  toggleRoomClosed(nodeId);
  ElMessage.warning(
    wasClosed
      ? `${shortName} 已恢复开放，已同步通知在院患者端`
      : `${shortName} 已模拟临时停诊，患者端将自动重规划绕行`
  );
}

function onResetSim() {
  resetHospitalSimulation();
  selectedEntityId.value = null;
  ElMessage.success("已重置全院数字孪生仿真状态");
}

function onPeakRush() {
  triggerMorningPeakRush();
  ElMessage.warning("已注入早高峰客流冲击，请观察 3D 热力光晕与右侧饱和度告警");
}

function onRebalanceAll() {
  const n = runAiGlobalRebalance();
  ElMessage.success(`AI 全局调度已分流 ${n} 名在途患者，平衡全院设备与医护负荷`);
}

function rebalanceRoom(nodeId: string, shortName: string) {
  const n = runAiGlobalRebalance(nodeId);
  ElMessage.success(`已对「${shortName}」执行 AI 定向分流（调整 ${n} 名在途患者）`);
}

function onToggleEmergencyCorridor() {
  toggleEmergencyCorridor();
  if (hospitalSimStore.emergencyCorridorActive) {
    ElMessage.error("已激活胸痛/卒中急救绿色通道：西梯已清道，普通患者端已自动柔性分流至东侧电梯");
  } else {
    ElMessage.info("急救绿色通道已解除，恢复正常通行");
  }
}

function onTimePreset(preset: TimeOfDayPreset) {
  applyTimeOfDayPreset(preset);
}

onMounted(() => {
  setActiveBroadcastScope(props.broadcastScope);
  startHospitalSimulation();
});

onBeforeUnmount(() => {
  stopHospitalSimulation();
  if (props.broadcastScope === "demo") setActiveBroadcastScope("live");
});
</script>

<style scoped>
.twin-dashboard {
  display: flex;
  flex-direction: column;
  gap: 14px;
  color: var(--ink, #203243);
}

.twin-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding: 14px 18px;
  border-radius: 16px;
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(14px);
  border: 1px solid #d9e5ee;
  box-shadow: 0 8px 22px rgba(19, 43, 64, 0.06);
}

.twin-title-row {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.twin-title-row h2 {
  margin: 0;
  font-size: 18px;
  font-weight: 700;
  color: #203243;
}

.med-pill {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 9px;
  border-radius: 999px;
}

.med-pill.cyan {
  background: #e6f4fa;
  border: 1px solid #b8dceb;
  color: #1f7aa8;
}

.med-pill.emerald {
  background: #e7f6f1;
  border: 1px solid #bce4d7;
  color: #2f9b7c;
}

.med-pill.slate {
  background: #f1f5f9;
  border: 1px solid #d9e5ee;
  color: #475569;
}

.twin-sub {
  margin: 5px 0 0;
  font-size: 12px;
  color: #6e7f8d;
}

.twin-actions {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
}

.twin-actions :deep(.el-switch__label) {
  color: #516272;
  font-size: 12px;
}

.twin-actions :deep(.el-switch__label.is-active) {
  color: #1f7aa8;
}

.cmd-btn {
  border-radius: 9px;
  padding: 6px 12px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  border: 1px solid transparent;
  transition: all 0.16s ease;
}

.cmd-btn.primary {
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  color: #ffffff;
  box-shadow: 0 4px 12px rgba(31, 122, 168, 0.22);
}

.cmd-btn.primary:hover {
  filter: brightness(1.06);
}

.cmd-btn.amber {
  background: #fffbeb;
  border-color: #f3d28e;
  color: #b77716;
}

.cmd-btn.amber:hover {
  background: #fef3c7;
}

.cmd-btn.danger {
  background: #fef2f2;
  border-color: #f5bcbc;
  color: #b94045;
}

.cmd-btn.danger:hover {
  background: #fee2e2;
}

.cmd-btn.danger-active {
  background: linear-gradient(135deg, #dc2626, #ef4444);
  color: #ffffff;
  border-color: #dc2626;
  box-shadow: 0 4px 14px rgba(220, 38, 38, 0.3);
}

.cmd-btn.ghost {
  background: #f6fbfe;
  border-color: #d5e4ee;
  color: #203243;
}

.cmd-btn.ghost:hover {
  border-color: #1f7aa8;
  color: #1f7aa8;
  background: #edf7fa;
}

/* KPI Grid */
.twin-kpi-grid {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 10px;
}

@media (max-width: 1200px) {
  .twin-kpi-grid {
    grid-template-columns: repeat(3, minmax(0, 1fr));
  }
}

@media (max-width: 640px) {
  .twin-kpi-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

.tk-card {
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(12px);
  border: 1px solid #d9e5ee;
  border-radius: 14px;
  padding: 12px 14px;
  display: flex;
  flex-direction: column;
  gap: 3px;
  box-shadow: 0 6px 16px rgba(19, 43, 64, 0.05);
}

.tk-label {
  font-size: 11.5px;
  color: #6e7f8d;
  font-weight: 500;
}

.tk-card strong {
  font-size: 22px;
  color: #203243;
  font-variant-numeric: tabular-nums;
}

.tk-card strong small {
  font-size: 12px;
  font-weight: 500;
  color: #6e7f8d;
}

.tk-card strong.good {
  color: #2f9b7c;
}
.tk-card strong.warn {
  color: #b77716;
}
.tk-card .bad {
  color: #b94045;
}
.tk-card .idle {
  color: #1f7aa8;
}

.tk-sub {
  font-size: 11px;
  color: #8293a1;
}

.analytics-strip {
  display: grid;
  grid-template-columns: minmax(260px, 0.95fr) minmax(0, 1.85fr);
  gap: 12px;
  padding: 12px 15px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.92);
  border: 1px solid #d9e5ee;
  box-shadow: 0 6px 16px rgba(19, 43, 64, 0.05);
}

@media (max-width: 1080px) {
  .analytics-strip {
    grid-template-columns: 1fr;
  }
}

.an-label {
  display: block;
  font-size: 11px;
  color: #6e7f8d;
  font-weight: 600;
  margin-bottom: 6px;
}

.tidal-btns {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.t-btn {
  border: 1px solid #d5e4ee;
  background: #f6fbfe;
  color: #475569;
  font-size: 11.5px;
  font-weight: 600;
  padding: 5px 10px;
  border-radius: 8px;
  cursor: pointer;
  transition: all 0.16s ease;
}

.t-btn:hover {
  border-color: #1f7aa8;
  color: #1f7aa8;
}

.t-btn.active {
  background: linear-gradient(135deg, #1f7aa8, #0e4f6d);
  border-color: #1f7aa8;
  color: #ffffff;
}

.ba-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 10px;
}

.ba-item {
  padding: 8px 11px;
  border-radius: 10px;
  background: #f6fbfe;
  border: 1px solid #e1edf5;
}

.ba-vals {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 5px;
  font-variant-numeric: tabular-nums;
}

.ba-vals del {
  color: #94a3b8;
  font-size: 12px;
}

.ba-arrow {
  color: #1f7aa8;
  font-size: 12px;
}

.ba-vals strong {
  color: #203243;
  font-size: 16px;
}

.ba-badge {
  font-style: normal;
  font-size: 10.5px;
  font-weight: 700;
  padding: 1px 6px;
  border-radius: 999px;
  background: #e6f6f0;
  color: #2f9b7c;
}

.twin-main-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.65fr) minmax(330px, 1fr);
  gap: 14px;
}

@media (max-width: 1100px) {
  .twin-main-grid {
    grid-template-columns: 1fr;
  }
}

.selected-card {
  margin-top: 12px;
  padding: 14px 16px;
  border-radius: 14px;
  background: rgba(255, 255, 255, 0.96);
  border: 1.5px solid #1f7aa8;
  box-shadow: 0 10px 24px rgba(31, 122, 168, 0.12);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.selected-hint {
  margin-top: 10px;
  padding: 10px 14px;
  border-radius: 12px;
  background: rgba(255, 255, 255, 0.85);
  border: 1px dashed #c4dae8;
  color: #5a6f80;
  font-size: 12px;
}

.sc-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.sc-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 7px;
  color: #203243;
}

.sc-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  display: inline-block;
}

.close-link {
  border: none;
  background: #f1f5f9;
  color: #475569;
  font-size: 12px;
  font-weight: 600;
  padding: 4px 10px;
  border-radius: 8px;
  cursor: pointer;
}

.close-link:hover {
  background: #e2e8f0;
  color: #203243;
}

.sc-purpose {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 8px;
  padding: 9px 12px;
  border-radius: 10px;
  background: #f4fafd;
  border: 1px solid #d9ebf5;
  font-size: 12.5px;
  color: #203243;
}

.sc-purpose-lbl {
  font-size: 11px;
  font-weight: 700;
  color: #1f7aa8;
  background: #dff3f8;
  padding: 2px 7px;
  border-radius: 6px;
}

.sc-extra-tag {
  margin-left: auto;
  font-size: 11.5px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  background: #fef3c7;
  color: #92400e;
}

.sc-extra-tag.staff {
  background: #e6f6f0;
  color: #1c6b54;
}

.sc-route-box {
  padding: 10px 12px;
  border-radius: 10px;
  background: #f8fbfd;
  border: 1px solid #e2edf5;
}

.sc-route-head {
  display: flex;
  justify-content: space-between;
  align-items: center;
  font-size: 11.5px;
  color: #6e7f8d;
  margin-bottom: 7px;
}

.sc-route-head strong {
  color: #1f7aa8;
}

.sc-route-steps {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 5px;
}

.route-node-chip {
  font-size: 11.5px;
  font-weight: 600;
  padding: 3px 8px;
  border-radius: 7px;
  background: #eef4f8;
  color: #475569;
  border: 1px solid #d9e5ee;
}

.route-node-chip.passed {
  background: #e3f4fb;
  color: #0e4f6d;
  border-color: #a9d5e8;
}

.route-node-chip.start {
  background: #e6f6f0;
  color: #1c6b54;
  border-color: #a7dfc9;
}

.route-node-chip.end {
  background: #1f7aa8;
  color: #ffffff;
  border-color: #1f7aa8;
}

.route-arrow {
  color: #94a3b8;
  font-size: 11px;
  font-weight: 700;
}

.sc-meta {
  display: flex;
  flex-wrap: wrap;
  gap: 14px;
  font-size: 12px;
  color: #5a6f80;
}

.sc-meta strong {
  color: #203243;
}

.sc-meta code {
  background: #eef4f8;
  padding: 1px 5px;
  border-radius: 5px;
  color: #0e4f6d;
}

.twin-right {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.panel-card {
  background: rgba(255, 255, 255, 0.92);
  backdrop-filter: blur(12px);
  border: 1px solid #d9e5ee;
  border-radius: 14px;
  padding: 13px 15px;
  box-shadow: 0 6px 16px rgba(19, 43, 64, 0.05);
}

.panel-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.panel-head strong {
  font-size: 13.5px;
  color: #203243;
}

.panel-sub {
  font-size: 11.5px;
  color: #1f7aa8;
  font-weight: 600;
}

.room-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-height: 365px;
  overflow-y: auto;
  padding-right: 6px;
  scrollbar-width: thin;
  scrollbar-color: #b8d3e3 #edf4f8;
}
.room-list::-webkit-scrollbar,
.event-list::-webkit-scrollbar {
  width: 6px;
}
.room-list::-webkit-scrollbar-track,
.event-list::-webkit-scrollbar-track {
  background: #edf4f8;
  border-radius: 999px;
}
.room-list::-webkit-scrollbar-thumb,
.event-list::-webkit-scrollbar-thumb {
  background: #b8d3e3;
  border-radius: 999px;
}

.room-row {
  display: flex;
  flex-direction: column;
  gap: 5px;
  padding-bottom: 9px;
  border-bottom: 1px dashed #dde7ef;
}

.room-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.room-name {
  font-size: 12.5px;
  font-weight: 600;
  color: #203243;
}

.room-name small {
  color: #7c8e9c;
  font-weight: 400;
}

.room-tags {
  display: flex;
  align-items: center;
  gap: 6px;
}

.status-badge {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  font-variant-numeric: tabular-nums;
}

.status-badge.overload {
  background: #fef2f2;
  color: #b91c1c;
  border: 1px solid #fecaca;
}

.status-badge.busy {
  background: #fffbeb;
  color: #b45309;
  border: 1px solid #fde68a;
}

.status-badge.normal {
  background: #ecfdf5;
  color: #047857;
  border: 1px solid #a7f3d0;
}

.status-badge.idle {
  background: #eff8fc;
  color: #1f7aa8;
  border: 1px solid #bae0f0;
}

.status-badge.closed {
  background: #fef2f2;
  color: #b91c1c;
  border: 1px solid #fecaca;
}

.room-row.closed {
  opacity: 0.86;
  background: linear-gradient(180deg, rgba(254, 242, 242, 0.6), rgba(255, 255, 255, 0));
  border-radius: 8px;
}

.divert-link {
  border: none;
  background: transparent;
  color: #1f7aa8;
  font-size: 11.5px;
  font-weight: 600;
  cursor: pointer;
}

.divert-link.closed {
  color: #b94045;
}

.divert-link:hover {
  text-decoration: underline;
}

.bar-track {
  height: 6px;
  border-radius: 999px;
  background: #e6eff5;
  overflow: hidden;
}

.bar-fill {
  height: 100%;
  border-radius: 999px;
  transition: width 0.3s ease;
}

.bar-fill.overload {
  background: linear-gradient(90deg, #dc2626, #f43f5e);
}
.bar-fill.busy {
  background: linear-gradient(90deg, #d97706, #f59e0b);
}
.bar-fill.normal {
  background: linear-gradient(90deg, #2f9b7c, #10b981);
}
.bar-fill.idle {
  background: linear-gradient(90deg, #1f7aa8, #38bdf8);
}

.room-meta {
  display: flex;
  justify-content: space-between;
  font-size: 11px;
  color: #6e7f8d;
  font-variant-numeric: tabular-nums;
}

.event-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 215px;
  overflow-y: auto;
}

.ev-item {
  border-radius: 8px;
  padding: 7px 10px;
  font-size: 11.5px;
  background: #f6fbfe;
  border: 1px solid #e2edf5;
  border-left: 3px solid #1f7aa8;
}

.ev-item.warn {
  background: #fffbeb;
  border-color: #fde68a;
  border-left-color: #d97706;
}

.ev-item.error {
  background: #fef2f2;
  border-color: #fecaca;
  border-left-color: #dc2626;
}

.ev-top {
  display: flex;
  justify-content: space-between;
  color: #203243;
  margin-bottom: 2px;
}

.ev-top span {
  color: #7c8e9c;
  font-variant-numeric: tabular-nums;
}

.ev-msg {
  color: #4b5e6d;
  line-height: 1.45;
}
</style>
