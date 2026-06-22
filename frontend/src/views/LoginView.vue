<script setup lang="ts">
import { useRouter } from 'vue-router'
import {
  CreditCard,
  DataAnalysis,
  FirstAidKit,
  OfficeBuilding,
  Operation,
  Service,
} from '@element-plus/icons-vue'
import { useAuthStore } from '../stores/auth'
import type { Role } from '../types'

const router = useRouter()
const auth = useAuthStore()

const roles: Array<{ role: Role; label: string; desc: string; icon: unknown; path: string }> = [
  { role: 'PATIENT', label: '患者', desc: '预问诊、挂号、支付、病历', icon: FirstAidKit, path: '/patient' },
  { role: 'DOCTOR', label: '门诊医生', desc: '叫号、诊断、医嘱、处方', icon: Service, path: '/doctor' },
  { role: 'MEDICAL_TECH', label: '检查检验', desc: '任务执行、AI报告、结果回流', icon: DataAnalysis, path: '/medical-tech' },
  { role: 'TREATMENT', label: '处置执行', desc: '治疗项目、执行记录、复核', icon: Operation, path: '/treatment' },
  { role: 'PHARMACY', label: '药房', desc: '配药、发药、退药', icon: FirstAidKit, path: '/pharmacy' },
  { role: 'CASHIER', label: '收费员', desc: '缴费、发票、退款、日结', icon: CreditCard, path: '/cashier' },
  { role: 'ADMIN', label: '管理员', desc: '基础数据、RAG、排班、运维', icon: OfficeBuilding, path: '/workspace' },
]

async function login(role: Role, path: string) {
  await auth.login(role)
  router.push(path)
}
</script>

<template>
  <main class="login-page">
    <section class="login-visual">
      <div class="scan-board">
        <div class="scan-header">
          <span>CloudClinic / AI Triage</span>
          <strong>98.7%</strong>
        </div>
        <div class="scan-lines">
          <i v-for="item in 18" :key="item" :style="{ width: `${42 + (item % 6) * 8}%` }" />
        </div>
        <div class="scan-report">
          <span>RAG HIT</span>
          <strong>上呼吸道感染分诊路径</strong>
          <small>医生复核前，AI 仅作为辅助建议。</small>
        </div>
      </div>
    </section>
    <section class="login-panel">
      <p class="eyebrow">Neusoft Smart Cloud Brain</p>
      <h1>智慧云脑诊疗平台</h1>
      <p class="login-copy">统一登录入口覆盖患者、医生、医技、药房、收费与管理端，完整演示 AI 融合门诊闭环。</p>
      <div class="role-grid">
        <button v-for="item in roles" :key="item.role" class="role-card" @click="login(item.role, item.path)">
          <el-icon><component :is="item.icon" /></el-icon>
          <strong>{{ item.label }}</strong>
          <span>{{ item.desc }}</span>
        </button>
      </div>
    </section>
  </main>
</template>
