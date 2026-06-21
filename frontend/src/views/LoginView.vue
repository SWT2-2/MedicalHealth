<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowRight, Check, Connection, Lock, Monitor, OfficeBuilding, User } from '@element-plus/icons-vue'
import { roleOptions } from '@/api/roles'
import { useAuthStore } from '@/stores/auth'
import type { RoleCode } from '@/api/types'

const auth = useAuthStore()
const router = useRouter()
const role = ref<RoleCode>('DOCTOR')
const username = ref('doctor_demo')
const password = ref('demo123456')
const loading = ref(false)
const platformSignals = [
  { label: '门诊协同', value: '7 角色', detail: '患者、医生、医技、处置、药房、收费、管理' },
  { label: '核心链路', value: '12 服务', detail: 'Gateway、业务域与通知链路统一接入' },
  { label: '运行状态', value: 'SLA 99.9%', detail: '幂等补偿、审计追踪、异常闭环' },
]
const complianceItems = ['RBAC 权限边界', '全链路 TraceId', 'AI 结果留痕', '收费退费可追溯']

function applyRole(value: RoleCode) {
  role.value = value
  username.value = roleOptions.find((item) => item.code === value)?.account ?? 'demo'
}

async function submit() {
  loading.value = true
  try {
    await auth.login(role.value, username.value, password.value)
    await router.push('/workspace')
  } finally {
    loading.value = false
  }
}
</script>

<template>
  <main class="login-shell">
    <section class="login-stage">
      <div class="login-visual" aria-hidden="true">
        <div class="brand-lockup">
          <span class="brand-symbol">
            <el-icon><OfficeBuilding /></el-icon>
          </span>
          <div>
            <strong>Cloud Clinic</strong>
            <span>Outpatient Command Center</span>
          </div>
        </div>
        <div class="login-command-card">
          <div class="command-card-head">
            <span>实时运营总览</span>
            <strong>今日门诊 128</strong>
          </div>
          <div class="command-stat-grid">
            <div v-for="signal in platformSignals" :key="signal.label" class="command-stat">
              <span>{{ signal.label }}</span>
              <strong>{{ signal.value }}</strong>
              <small>{{ signal.detail }}</small>
            </div>
          </div>
          <div class="command-timeline">
            <div><span></span><strong>预问诊</strong><small>AI 分诊建议已生成</small></div>
            <div><span></span><strong>诊疗协同</strong><small>医嘱、处方、检查检验联动</small></div>
            <div><span></span><strong>财务闭环</strong><small>支付、退款、发票、日结入账</small></div>
          </div>
        </div>
        <div class="login-compliance">
          <span v-for="item in complianceItems" :key="item">
            <el-icon><Check /></el-icon>
            {{ item }}
          </span>
        </div>
      </div>

      <section class="login-panel">
        <div class="brand-block">
          <el-icon><Monitor /></el-icon>
          <div>
            <h1>东软智慧云脑诊疗平台</h1>
            <p>多角色诊疗协同入口</p>
          </div>
        </div>
        <div class="login-status-strip">
          <span><el-icon><Connection /></el-icon> Gateway 在线</span>
          <span>演示租户 CC-DEMO</span>
          <span>UTC+08 门诊班次</span>
        </div>
        <div class="role-grid" role="listbox" aria-label="选择角色">
          <button
            v-for="item in roleOptions"
            :key="item.code"
            class="role-tile"
            :class="{ selected: role === item.code }"
            type="button"
            @click="applyRole(item.code)"
          >
            <span>{{ item.label }}</span>
            <small>{{ item.account }}</small>
          </button>
        </div>
        <el-form label-position="top" class="login-form" @submit.prevent="submit">
          <el-form-item label="账号">
            <el-input v-model="username" :prefix-icon="User" autocomplete="username" />
          </el-form-item>
          <el-form-item label="密码">
            <el-input v-model="password" :prefix-icon="Lock" type="password" autocomplete="current-password" show-password />
          </el-form-item>
          <el-button :icon="ArrowRight" type="primary" native-type="submit" :loading="loading">进入工作台</el-button>
          <el-button text type="primary" @click="router.push('/register')">患者首次使用，先注册</el-button>
        </el-form>
      </section>
    </section>
  </main>
</template>
