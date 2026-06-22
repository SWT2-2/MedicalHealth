<script setup lang="ts">
import { computed, nextTick, onMounted, onUnmounted, ref } from 'vue'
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
import { apiPaths } from '../services/api'

const clinic = useClinicStore()
const notifications = useNotificationStore()
echarts.use([LineChart, BarChart, GridComponent, LegendComponent, TooltipComponent, CanvasRenderer])

const chartRef = ref<HTMLElement>()
let chart: echarts.ECharts | null = null

const services = [
  ['api-gateway', '8080', 'UP'],
  ['auth-service', '8101', 'UP'],
  ['catalog-service', '8102', 'UP'],
  ['patient-service', '8103', 'UP'],
  ['registration-service', '8104', 'UP'],
  ['outpatient-service', '8105', 'UP'],
  ['ai-service', '8112', 'UP'],
  ['notification-service', '8113', 'UP'],
]

const timelineRows = [
  { time: '09:12', event: '患者完成AI预问诊', owner: 'patient-service', status: 'TRIAGE_COMPLETED' },
  { time: '09:18', event: '挂号收费单支付成功', owner: 'billing-service', status: 'PAID' },
  { time: '09:31', event: '医生接诊并确认医嘱', owner: 'outpatient-service', status: 'ORDER_CONFIRMED' },
  { time: '09:42', event: '医技结果完成回流', owner: 'medical-tech-service', status: 'RESULT_READY' },
  { time: '09:55', event: '处方审核绑定并确认', owner: 'prescription-service', status: 'CONFIRMED' },
]

const archiveChecklist = computed(() => [
  { label: '挂号与候诊', value: clinic.registration.payment === 'PAID' ? '通过' : '待处理', type: 'success' },
  { label: '检查/检验结果', value: clinic.medicalTechTask.status, type: 'success' },
  { label: '处置执行', value: clinic.treatmentTask.status, type: 'success' },
  { label: '处方与发药', value: clinic.pharmacy.status, type: 'success' },
  { label: '正式病历', value: clinic.archive.recordId, type: 'warning' },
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
        data: [100, 100, 76, 92, 100, 88, 100],
      },
      {
        name: 'AI辅助覆盖',
        type: 'bar',
        barWidth: 12,
        itemStyle: { color: '#2f6f9f', borderRadius: [6, 6, 0, 0] },
        data: [96, 72, 82, 78, 48, 90, 86],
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
</script>

<template>
  <div class="page-grid">
    <section class="span-12">
      <FlowRail :steps="clinic.flowSteps" />
    </section>

    <MetricTile label="闭环完成度" :value="`${clinic.completionScore}%`" trend="患者到病案归档" tone="green" :icon="Odometer" />
    <MetricTile label="AI场景记录" value="4" trend="分诊/诊断/处方/病历" tone="blue" :icon="Cpu" />
    <MetricTile label="未读通知" :value="notifications.unreadCount" trend="WebSocket + REST补拉" tone="amber" :icon="Connection" />
    <MetricTile label="RAG知识命中" value="14" trend="Prompt 模板 v5" tone="green" :icon="DataBoard" />

    <section class="work-card span-8 dashboard-card">
      <PanelHeader
        eyebrow="Outpatient Journey"
        title="一次门诊就诊资料归集"
        desc="资料来自挂号、坐诊、医技、处置、收费、药房与病历归档节点。"
      />
      <div class="journey-board">
        <article>
          <span>患者</span>
          <strong>{{ clinic.patient.name }} / {{ clinic.patient.age }}岁</strong>
          <p>{{ clinic.chiefComplaint }}</p>
        </article>
        <article>
          <span>分诊</span>
          <strong>{{ clinic.triage.department }}</strong>
          <p>{{ clinic.triage.reason }}</p>
        </article>
        <article>
          <span>门诊</span>
          <strong>{{ clinic.diagnosis }}</strong>
          <p>{{ clinic.initialConsultation }}</p>
        </article>
        <article>
          <span>归档</span>
          <strong>{{ clinic.archive.status }} / {{ clinic.archive.recordId }}</strong>
          <p>{{ clinic.archive.warnings.join('；') }}</p>
        </article>
      </div>
    </section>

    <AiStreamPanel class="span-4" />

    <section class="work-card span-8 dashboard-card">
      <PanelHeader eyebrow="Quality Trend" title="门诊链路质量趋势" desc="展示业务节点完成度与 AI 辅助覆盖率。" />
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
          <el-tag :type="item.type as 'success' | 'warning'" effect="light">READY</el-tag>
        </div>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="Gateway Contract" title="网关运行路径" />
      <div class="api-list">
        <code v-for="path in Object.values(apiPaths).slice(0, 16)" :key="path">{{ path }}</code>
      </div>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="Service Topology" title="微服务健康矩阵" />
      <el-table :data="services" size="small" class="clean-table">
        <el-table-column prop="0" label="服务" />
        <el-table-column prop="1" label="端口" width="90" />
        <el-table-column prop="2" label="状态" width="90">
          <template #default="{ row }">
            <el-tag type="success" round>{{ row[2] }}</el-tag>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="Event Timeline" title="当前 VisitCase 事件时间线" />
      <div class="timeline-table">
        <article v-for="row in timelineRows" :key="row.time">
          <time>{{ row.time }}</time>
          <strong>{{ row.event }}</strong>
          <span>{{ row.owner }}</span>
          <el-tag effect="plain">{{ row.status }}</el-tag>
        </article>
      </div>
    </section>
  </div>
</template>
