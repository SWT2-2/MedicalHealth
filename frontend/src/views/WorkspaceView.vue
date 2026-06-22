<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref, watch } from 'vue'
import { Connection, Cpu, DataBoard, Odometer } from '@element-plus/icons-vue'
import * as echarts from 'echarts/core'
import { LineChart, BarChart } from 'echarts/charts'
import { GridComponent, LegendComponent, TooltipComponent } from 'echarts/components'
import { CanvasRenderer } from 'echarts/renderers'
import MetricTile from '../components/MetricTile.vue'
import FlowRail from '../components/FlowRail.vue'
import AiStreamPanel from '../components/AiStreamPanel.vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useClinicStore } from '../stores/clinic'
import { useNotificationStore } from '../stores/notifications'
import { useAiStore } from '../stores/ai'
import { useOpsStore } from '../stores/ops'

const clinic = useClinicStore()
const notifications = useNotificationStore()
const ai = useAiStore()
const ops = useOpsStore()
echarts.use([LineChart, BarChart, GridComponent, LegendComponent, TooltipComponent, CanvasRenderer])

const chartRef = ref<HTMLElement>()
let chart: echarts.ECharts | null = null

const archiveChecklist = computed(() => [
  { label: '挂号与候诊', value: clinic.registration.payment === 'PAID' ? '通过' : '待处理', type: clinic.registration.payment === 'PAID' ? 'success' : 'warning' },
  { label: '检查/检验结果', value: clinic.medicalTechTask.status || '待处理', type: clinic.medicalTechTask.status ? 'success' : 'warning' },
  { label: '处置执行', value: clinic.treatmentTask.status || '待处理', type: clinic.treatmentTask.status ? 'success' : 'warning' },
  { label: '处方与发药', value: clinic.pharmacy.status || '待处理', type: clinic.pharmacy.status === 'DISPENSED' ? 'success' : 'warning' },
  { label: '正式病历', value: clinic.archive.recordId || '待生成', type: clinic.archive.recordId ? 'success' : 'warning' },
])
const timelineRows = computed(() => notifications.items.slice(0, 6).map((item) => ({
  time: item.time || '-',
  event: item.title || item.type,
  owner: item.role || item.type,
  status: item.unread ? 'UNREAD' : 'READ',
})))
const chartValues = computed(() => [
  clinic.triage.recordId ? 100 : 0,
  clinic.registration.payment === 'PAID' ? 100 : 0,
  clinic.activeTicket ? 100 : 0,
  clinic.medicalTechTask.status ? 100 : 0,
  clinic.treatmentTask.status ? 100 : 0,
  clinic.pharmacy.status === 'DISPENSED' ? 100 : 0,
  clinic.archive.status === 'ARCHIVED' ? 100 : 0,
])

function renderChart() {
  if (!chartRef.value) return
  if (!chart) chart = echarts.init(chartRef.value)
  chart.setOption({
    backgroundColor: 'transparent',
    tooltip: {
      trigger: 'axis',
      borderWidth: 0,
      backgroundColor: 'rgba(255,255,255,0.96)',
      padding: [10, 14],
      textStyle: { color: '#1d2320', fontSize: 12 },
      extraCssText: 'border-radius:12px;box-shadow:0 12px 28px rgba(30,47,39,.12);',
    },
    legend: {
      top: 2,
      right: 0,
      itemWidth: 10,
      itemHeight: 10,
      textStyle: { color: '#717a75', fontSize: 12 },
    },
    grid: { left: 36, right: 28, top: 44, bottom: 26 },
    xAxis: {
      type: 'category',
      data: ['预问诊', '挂号', '接诊', '医技', '处置', '处方', '归档'],
      axisTick: { show: false },
      axisLine: { show: false },
      axisLabel: { color: '#717a75', fontSize: 11 },
    },
    yAxis: {
      type: 'value',
      min: 0,
      max: 100,
      splitLine: { lineStyle: { color: '#e7ede8', type: 'dashed' } },
      axisLabel: { color: '#9aa39d', fontSize: 11 },
    },
    series: [
      {
        name: '流程完成',
        type: 'line',
        smooth: true,
        symbolSize: 7,
        lineStyle: { width: 3, color: '#137454' },
        itemStyle: { color: '#137454' },
        areaStyle: {
          color: new echarts.graphic.LinearGradient(0, 0, 0, 1, [
            { offset: 0, color: 'rgba(19,116,84,.16)' },
            { offset: 1, color: 'rgba(19,116,84,0)' },
          ]),
        },
        data: chartValues.value,
      },
      {
        name: 'AI记录',
        type: 'bar',
        barWidth: 12,
        itemStyle: { color: '#2f6f9f', borderRadius: [6, 6, 0, 0] },
        data: chartValues.value.map((value, index) => ai.records[index] ? Math.max(value, 60) : 0),
      },
    ],
  })
}

function handleResize() {
  chart?.resize()
}

onMounted(async () => {
  await nextTick()
  renderChart()
  window.addEventListener('resize', handleResize)
})

onUnmounted(() => {
  window.removeEventListener('resize', handleResize)
  chart?.dispose()
  chart = null
})

watch(chartValues, () => {
  nextTick(renderChart)
})
</script>

<template>
  <div class="page-grid">
    <section class="span-12">
      <FlowRail :steps="clinic.flowSteps" />
    </section>

    <MetricTile label="闭环完成度" :value="`${clinic.completionScore}%`" trend="患者到病案归档" tone="green" :icon="Odometer" />
    <MetricTile label="AI场景记录" :value="ai.records.length" trend="AI服务审计记录" tone="blue" :icon="Cpu" />
    <MetricTile label="未读通知" :value="notifications.unreadCount" trend="实时通道与补拉" tone="amber" :icon="Connection" />
    <MetricTile label="运维异常" :value="ops.unhealthyCount" trend="Outbox / Inbox 聚合" tone="green" :icon="DataBoard" />

    <section class="work-card span-8 dashboard-card">
      <PanelHeader
        eyebrow="门诊闭环"
        title="一次门诊就诊资料归集"
        desc="资料来自挂号、坐诊、医技、处置、收费、药房与病历归档节点。"
      />
      <div class="journey-board">
        <article>
          <span>患者</span>
          <strong>{{ clinic.patient.name || '暂无患者' }} / {{ clinic.patient.age || '-' }}岁</strong>
          <p>{{ clinic.chiefComplaint || '暂无主诉' }}</p>
        </article>
        <article>
          <span>分诊</span>
          <strong>{{ clinic.triage.department || '待分诊' }}</strong>
          <p>{{ clinic.triage.reason || '暂无分诊结果' }}</p>
        </article>
        <article>
          <span>门诊</span>
          <strong>{{ clinic.diagnosis || '待诊断' }}</strong>
          <p>{{ clinic.initialConsultation || '暂无初诊记录' }}</p>
        </article>
        <article>
          <span>归档</span>
          <strong>{{ clinic.archive.status || '待归档' }} / {{ clinic.archive.recordId || '-' }}</strong>
          <p>{{ clinic.archive.warnings.join('；') || '暂无归档检查结果' }}</p>
        </article>
      </div>
    </section>

    <AiStreamPanel class="span-4" />

    <section class="work-card span-8 dashboard-card">
      <PanelHeader eyebrow="Quality Trend" title="门诊链路质量趋势" desc="展示当前业务节点完成度与 AI 记录覆盖情况。" />
      <div ref="chartRef" class="ops-chart" />
    </section>

    <section class="work-card span-4 dashboard-card">
      <PanelHeader eyebrow="Archive Gate" title="归档完整性检查" />
      <div class="dash-list">
        <div v-for="item in archiveChecklist" :key="item.label" class="dash-list-row">
          <div>
            <strong>{{ item.label }}</strong>
            <span>{{ item.value }}</span>
          </div>
          <el-tag :type="item.type as 'success' | 'warning'" effect="light">{{ item.type === 'success' ? 'READY' : 'PENDING' }}</el-tag>
        </div>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="Ops Targets" title="运维目标服务" />
      <div v-if="ops.targets.length" class="api-list">
        <code v-for="target in ops.targets" :key="target">{{ target }}</code>
      </div>
      <div v-else class="empty-panel compact">
        <strong>暂无目标服务</strong>
        <span>等待运维聚合服务返回目标清单。</span>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="Service Topology" title="微服务聚合状态" />
      <el-table :data="ops.serviceRows" size="small" class="clean-table">
        <el-table-column prop="serviceName" label="服务" />
        <el-table-column prop="message" label="消息" />
        <el-table-column prop="status" label="状态" width="110">
          <template #default="{ row }">
            <el-tag :type="row.status === 'OK' ? 'success' : row.status === 'DEGRADED' ? 'warning' : 'info'" round>{{ row.status }}</el-tag>
          </template>
        </el-table-column>
      </el-table>
      <div v-if="!ops.serviceRows.length" class="empty-panel compact mt">
        <strong>暂无聚合状态</strong>
        <span>目标服务返回后将在此处展示。</span>
      </div>
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="事件时间线" title="当前就诊事件时间线" />
      <div v-if="timelineRows.length" class="timeline-table">
        <article v-for="row in timelineRows" :key="row.time">
          <time>{{ row.time }}</time>
          <strong>{{ row.event }}</strong>
          <span>{{ row.owner }}</span>
          <el-tag effect="plain">{{ row.status }}</el-tag>
        </article>
      </div>
      <div v-else class="empty-panel compact">
        <strong>暂无业务事件</strong>
        <span>通知服务返回事件后会形成时间线。</span>
      </div>
    </section>
  </div>
</template>
