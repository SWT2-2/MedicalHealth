<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { Refresh, Search, VideoPlay, Warning } from "@element-plus/icons-vue";
import { ElMessage, ElMessageBox } from "element-plus";
import { opsApi } from "../../api/services";
import { useAuthStore } from "../../stores/auth";
import type { OpsAggregate, OpsEventRow } from "../../types";

const authStore = useAuthStore();
const loading = ref(false);
const actionLoading = ref("");
const error = ref("");
const targets = ref<string[]>([]);
const activeStream = ref<"outbox" | "inbox" | "dead-letters">("outbox");
const aggregates = reactive<Record<string, OpsAggregate | null>>({
  outbox: null,
  inbox: null,
  "dead-letters": null
});
const detail = ref<OpsEventRow | null>(null);
const drawer = ref(false);

const rows = computed(() => flattenAggregate(aggregates[activeStream.value]));
const operatorName = computed(() => authStore.username || authStore.displayName || "ADMIN");
const streamLabel = computed(() => {
  const map = { outbox: "Outbox", inbox: "Inbox", "dead-letters": "死信" };
  return map[activeStream.value];
});
const opsMetrics = computed(() => {
  const allRows = Object.values(aggregates).flatMap((aggregate) => flattenAggregate(aggregate));
  const failed = allRows.filter((row) => ["FAILED", "DEAD_LETTERED", "DEGRADED", "PARTIAL_FAILED"].includes(String(row.status || row.deliveryStatus || "").toUpperCase())).length;
  return [
    { label: "目标服务", value: targets.value.length, note: "可治理服务" },
    { label: "当前流", value: streamLabel.value, note: "正在查看" },
    { label: "当前事件", value: rows.value.length, note: "列表记录" },
    { label: "异常事件", value: failed, note: "需关注" }
  ];
});

function flattenAggregate(aggregate: OpsAggregate | null) {
  if (!aggregate?.services) return [];
  return aggregate.services.flatMap((service) => {
    const payload = service.data as any;
    const events = Array.isArray(payload) ? payload : Array.isArray(payload?.items) ? payload.items : Array.isArray(payload?.events) ? payload.events : [];
    if (!events.length) return [];
    return events.map((event: any) => ({
      ...event,
      serviceName: service.serviceName,
      stream: service.stream || activeStream.value
    }));
  });
}

async function load() {
  loading.value = true;
  error.value = "";
  try {
    const [targetList, outbox, inbox, deadLetters] = await Promise.all([
      opsApi.targets(),
      opsApi.outbox(),
      opsApi.inbox(),
      opsApi.deadLetters()
    ]);
    targets.value = targetList;
    aggregates.outbox = outbox;
    aggregates.inbox = inbox;
    aggregates["dead-letters"] = deadLetters;
  } catch (err: any) {
    error.value = err?.response?.data?.message || err?.message || "加载运维事件失败";
  } finally {
    loading.value = false;
  }
}

onMounted(load);

function openDetail(row: OpsEventRow) {
  detail.value = row;
  drawer.value = true;
}

function rowId(row: OpsEventRow) {
  return Number(row.id || row.eventId || 0);
}

function commandStream(row: OpsEventRow) {
  const stream = String(row.stream || activeStream.value).toLowerCase();
  if (stream === "dead_letter" || stream === "dead-letter" || stream === "dead-letters") return "dead-letters";
  if (stream === "outbox") return "outbox";
  if (stream === "inbox") return "inbox";
  return activeStream.value;
}

function canCommand(row: OpsEventRow) {
  return rowId(row) > 0 && row.eventType !== "NO_EVENTS" && Boolean(row.serviceName);
}

async function command(action: "replay" | "skip", row: OpsEventRow) {
  if (!canCommand(row)) return;
  if (actionLoading.value || loading.value) {
    ElMessage.warning("运维操作正在处理中，请勿重复提交");
    return;
  }
  const title = action === "replay" ? "重放事件" : "人工跳过";
  actionLoading.value = `${action}-${rowId(row)}`;
  try {
    const { value } = await ElMessageBox.prompt("请输入操作原因", title, {
      inputPattern: /\S{4,}/,
      inputErrorMessage: "请填写至少 4 个字符的操作原因",
      inputValue: action === "replay" ? "管理员确认重放失败事件" : "管理员确认该事件可人工跳过",
      confirmButtonText: "继续确认",
      cancelButtonText: "取消"
    });
    await ElMessageBox.confirm("该操作会调用 ops-service 并影响事件治理状态，确认继续？", title, {
      type: "warning",
      confirmButtonText: "确认提交",
      cancelButtonText: "取消"
    });
    const payload = {
      serviceName: row.serviceName,
      reason: value,
      operator: operatorName.value,
      subscriberService: row.subscriberService,
      handlerName: row.handlerName,
      archiveImpact: action === "skip" ? "NON_BLOCKING" : undefined,
      skipReason: action === "skip" ? value : undefined
    };
    if (action === "replay") {
      await opsApi.replay(commandStream(row), rowId(row), payload);
    } else {
      await opsApi.skip(commandStream(row), rowId(row), payload);
    }
    await load();
    ElMessage.success(action === "replay" ? "重放命令已提交并刷新" : "跳过命令已提交并刷新");
  } catch (err) {
    if (err !== "cancel") {
      const message = (err as any)?.response?.data?.message || (err as any)?.response?.data?.error
        || (err instanceof Error && err.message ? err.message : "运维操作失败");
      ElMessage.error(message);
    }
  } finally {
    actionLoading.value = "";
  }
}

function statusType(status?: string) {
  const s = String(status || "").toUpperCase();
  if (["OK", "PUBLISHED", "PROCESSED", "SUCCESS", "SENT"].includes(s)) return "success";
  if (["FAILED", "DEAD_LETTERED", "DEGRADED"].includes(s)) return "danger";
  if (["NEW", "PUBLISHING", "RETRYING", "PARTIAL_FAILED", "PENDING"].includes(s)) return "warning";
  return "info";
}

function statusLabel(status?: string) {
  const map: Record<string, string> = {
    NEW: "待投递",
    PENDING: "处理中",
    PUBLISHING: "投递中",
    PUBLISHED: "已投递",
    SENT: "已发送",
    PROCESSED: "已处理",
    SUCCESS: "成功",
    OK: "正常",
    RETRYING: "重试中",
    PARTIAL_FAILED: "部分失败",
    FAILED: "失败",
    DEAD_LETTERED: "已进死信",
    SKIPPED: "已跳过",
    DEGRADED: "降级"
  };
  const key = String(status || "").toUpperCase();
  return map[key] || status || "已记录";
}
</script>

<template>
  <div class="page ops-page" v-loading="loading">
    <el-alert v-if="error" :title="error" type="error" show-icon class="mb-12" />

    <section class="ops-command surface">
      <div>
        <span class="ops-kicker">事件治理</span>
        <h2>运维事件工作台</h2>
        <p>查看 Outbox、Inbox 和死信事件，支持重放、跳过和详情追溯，帮助管理员处理跨服务事件异常。</p>
      </div>
      <div class="ops-metrics" aria-label="运维统计">
        <article v-for="metric in opsMetrics" :key="metric.label" class="ops-metric">
          <span>{{ metric.label }}</span>
          <strong>{{ metric.value }}</strong>
          <small>{{ metric.note }}</small>
        </article>
      </div>
    </section>

    <section class="surface section ops-panel">
      <div class="ops-section-head">
        <div>
          <span class="ops-kicker">事件列表</span>
          <h2 class="section-title">运维事件</h2>
        </div>
        <el-button :icon="Refresh" type="primary" @click="load">刷新</el-button>
      </div>
      <el-tabs v-model="activeStream">
        <el-tab-pane label="Outbox" name="outbox" />
        <el-tab-pane label="Inbox" name="inbox" />
        <el-tab-pane label="死信" name="dead-letters" />
      </el-tabs>
      <el-alert
        v-if="aggregates[activeStream]?.degraded"
        title="部分服务运维端点降级，列表只展示可读取结果"
        type="warning"
        show-icon
        class="mb-12"
      />
      <el-table :data="rows" empty-text="暂无事件">
        <el-table-column prop="serviceName" label="服务" width="150" show-overflow-tooltip />
        <el-table-column prop="eventType" label="事件类型" min-width="210" show-overflow-tooltip />
        <el-table-column label="业务对象" min-width="180" show-overflow-tooltip>
          <template #default="{ row }">{{ row.aggregateType || row.sourceService || '-' }} / {{ row.aggregateId || row.eventId || '-' }}</template>
        </el-table-column>
        <el-table-column label="状态" width="130">
          <template #default="{ row }">
            <el-tag :type="statusType(row.status || row.deliveryStatus)">{{ statusLabel(row.status || row.deliveryStatus) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="重试" width="80">
          <template #default="{ row }">{{ row.retryCount ?? row.attemptCount ?? 0 }}</template>
        </el-table-column>
        <el-table-column prop="lastError" label="最后错误" min-width="220" show-overflow-tooltip />
        <el-table-column label="更新时间" width="180">
          <template #default="{ row }">{{ row.updatedAt || row.createdAt || '-' }}</template>
        </el-table-column>
        <el-table-column label="操作" width="230" fixed="right">
          <template #default="{ row }">
            <div class="ops-actions">
              <el-button :icon="Search" link type="primary" @click="openDetail(row)">详情</el-button>
              <el-button :icon="VideoPlay" link type="warning" :disabled="Boolean(actionLoading) || !canCommand(row)" :loading="actionLoading === `replay-${rowId(row)}`" @click="command('replay', row)">重放</el-button>
              <el-button :icon="Warning" link type="danger" :disabled="Boolean(actionLoading) || !canCommand(row)" :loading="actionLoading === `skip-${rowId(row)}`" @click="command('skip', row)">跳过</el-button>
            </div>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section class="surface section ops-panel">
      <div class="ops-section-head">
        <div>
          <span class="ops-kicker">服务范围</span>
          <h2 class="section-title">目标服务</h2>
        </div>
      </div>
      <el-space wrap>
        <el-tag v-for="target in targets" :key="target">{{ target }}</el-tag>
      </el-space>
    </section>

    <el-dialog v-model="drawer" title="事件详情" width="min(760px, 94vw)" class="ops-detail-dialog">
      <el-descriptions v-if="detail" :column="2" border>
        <el-descriptions-item label="服务">{{ detail.serviceName }}</el-descriptions-item>
        <el-descriptions-item label="流">{{ detail.stream }}</el-descriptions-item>
        <el-descriptions-item label="事件">{{ detail.eventType }}</el-descriptions-item>
        <el-descriptions-item label="状态">{{ detail.status || detail.deliveryStatus }}</el-descriptions-item>
        <el-descriptions-item label="业务对象">{{ detail.aggregateType }} / {{ detail.aggregateId }}</el-descriptions-item>
        <el-descriptions-item label="重试">{{ detail.retryCount ?? detail.attemptCount ?? 0 }}</el-descriptions-item>
        <el-descriptions-item label="订阅方">{{ detail.subscriberService || '-' }}</el-descriptions-item>
        <el-descriptions-item label="Handler">{{ detail.handlerName || '-' }}</el-descriptions-item>
      </el-descriptions>
      <el-divider />
      <h3>Payload / Raw</h3>
      <pre class="json-box">{{ JSON.stringify(detail, null, 2) }}</pre>
    </el-dialog>
  </div>
</template>

<style scoped>
.ops-page {
  gap: 16px;
  color: #203243;
}

.ops-command {
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(520px, 0.95fr);
  gap: 18px;
  align-items: center;
  padding: 22px;
  border-radius: 8px;
  background:
    linear-gradient(135deg, rgba(255, 255, 255, 0.98), rgba(244, 249, 252, 0.98) 55%, rgba(252, 249, 243, 0.96));
  box-shadow: 0 18px 40px rgba(22, 45, 68, 0.07);
}

.ops-kicker {
  color: #27756e;
  font-size: 12px;
  font-weight: 800;
  letter-spacing: 0;
}

.ops-command h2 {
  margin: 8px 0 10px;
  color: #1f2d3d;
  font-size: 24px;
  line-height: 1.2;
}

.ops-command p {
  max-width: 760px;
  margin: 0;
  color: #667587;
  line-height: 1.7;
}

.ops-metrics {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 10px;
}

.ops-metric {
  min-width: 0;
  padding: 14px;
  border: 1px solid rgba(214, 228, 238, 0.9);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.8);
}

.ops-metric span,
.ops-metric small {
  display: block;
  color: #6e7b8d;
}

.ops-metric strong {
  display: block;
  overflow: hidden;
  margin: 7px 0 4px;
  color: #1f2d3d;
  font-size: 22px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.ops-panel {
  overflow: hidden;
}

.ops-section-head {
  display: flex;
  justify-content: space-between;
  gap: 14px;
  align-items: center;
  margin-bottom: 16px;
}

.ops-section-head .section-title {
  margin: 4px 0 0;
}

.ops-actions {
  display: inline-flex;
  gap: 4px;
  align-items: center;
  white-space: nowrap;
}

.ops-actions :deep(.el-button + .el-button) {
  margin-left: 0;
}

.ops-page :deep(.el-table) {
  overflow: hidden;
  border: 1px solid rgba(207, 224, 236, 0.86);
  border-radius: 8px;
  --el-table-header-bg-color: #f3f8fb;
  --el-table-row-hover-bg-color: #f5fafc;
  --el-table-border-color: rgba(217, 229, 238, 0.74);
}

.ops-page :deep(.el-table__inner-wrapper::before) {
  display: none;
}

.ops-page :deep(th.el-table__cell) {
  height: 46px;
  color: #667788;
  font-size: 13px;
  font-weight: 800;
}

.ops-page :deep(td.el-table__cell) {
  height: 54px;
}

.ops-page :deep(.el-button) {
  border-radius: 999px;
  font-weight: 700;
}

.ops-page :deep(.el-tabs__nav-wrap::after) {
  height: 1px;
  background: rgba(217, 229, 238, 0.8);
}

.mb-12 { margin-bottom: 12px; }
.json-box {
  max-height: 520px;
  overflow: auto;
  padding: 12px;
  border-radius: 8px;
  background: #17212b;
  color: #eef6f8;
}

@media (max-width: 1180px) {
  .ops-command {
    grid-template-columns: 1fr;
  }

  .ops-metrics {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 760px) {
  .ops-metrics {
    grid-template-columns: 1fr;
  }

  .ops-section-head {
    flex-direction: column;
    align-items: stretch;
  }
}
</style>
