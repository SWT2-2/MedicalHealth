<script setup lang="ts">
import { Connection, Cpu, DataBoard, MagicStick } from '@element-plus/icons-vue'
import PanelHeader from '../components/PanelHeader.vue'
import { useAiStore } from '../stores/ai'

const ai = useAiStore()

const prompts = [
  { scene: 'TRIAGE', version: 'v4.2', status: 'PUBLISHED' },
  { scene: 'DIAGNOSIS_ORDER', version: 'v3.8', status: 'PUBLISHED' },
  { scene: 'PRESCRIPTION_REVIEW', version: 'v5.0', status: 'PUBLISHED' },
  { scene: 'MEDICAL_RECORD_DRAFT', version: 'v3.1', status: 'PUBLISHED' },
]

const doctors = [
  { name: '陈岚', department: '呼吸与感染门诊', load: '86%', suggestion: '上午增加 2 个号源' },
  { name: '王泽', department: '全科门诊', load: '64%', suggestion: '下午保留复诊窗口' },
  { name: '李若', department: '儿科门诊', load: '91%', suggestion: '新增周三晚间门诊' },
]
</script>

<template>
  <div class="page-grid">
    <section class="work-card span-6">
      <PanelHeader eyebrow="Prompt Engineering" title="Prompt模板与版本">
        <el-button :icon="MagicStick" type="primary">发布模板</el-button>
      </PanelHeader>
      <el-table :data="prompts" size="small" class="clean-table">
        <el-table-column prop="scene" label="场景" />
        <el-table-column prop="version" label="版本" width="100" />
        <el-table-column prop="status" label="状态" width="130">
          <template #default="{ row }"><el-tag type="success">{{ row.status }}</el-tag></template>
        </el-table-column>
      </el-table>
    </section>

    <section class="work-card span-6">
      <PanelHeader eyebrow="Knowledge Base" title="医学知识库与RAG">
        <el-button :icon="DataBoard">执行检索</el-button>
      </PanelHeader>
      <div class="rag-board">
        <article v-for="record in ai.records" :key="record.id">
          <span>{{ record.scene }}</span>
          <strong>{{ record.id }}</strong>
          <small>RAG hits {{ record.rag }} · {{ record.latency }}</small>
        </article>
      </div>
    </section>

    <section class="work-card span-7">
      <PanelHeader eyebrow="AI Schedule" title="AI医生排班建议">
        <el-button :icon="Cpu" type="primary">生成排班</el-button>
      </PanelHeader>
      <el-table :data="doctors" size="small" class="clean-table">
        <el-table-column prop="name" label="医生" />
        <el-table-column prop="department" label="科室" />
        <el-table-column prop="load" label="负载" width="100" />
        <el-table-column prop="suggestion" label="AI建议" />
      </el-table>
    </section>

    <section class="work-card span-5">
      <PanelHeader eyebrow="Ops" title="Outbox / Inbox 运维">
        <el-button :icon="Connection">重放失败事件</el-button>
      </PanelHeader>
      <div class="status-stack">
        <div><span>outbox_event</span><strong>0 dead-letter</strong></div>
        <div><span>inbox_event</span><strong>1 old-version skipped</strong></div>
        <div><span>ops-service</span><strong>聚合可用</strong></div>
      </div>
    </section>

    <section class="work-card span-12">
      <PanelHeader eyebrow="Master Data" title="基础资料维护" />
      <div class="master-grid">
        <article><span>科室</span><strong>12</strong><p>呼吸、全科、儿科、影像、检验</p></article>
        <article><span>药品</span><strong>86</strong><p>含规格、库存和启停状态</p></article>
        <article><span>检查检验项目</span><strong>42</strong><p>项目价格和执行科室快照</p></article>
        <article><span>权限点</span><strong>57</strong><p>角色切换与会话控制 WS</p></article>
      </div>
    </section>
  </div>
</template>
