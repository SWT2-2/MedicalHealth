<script setup lang="ts">
import { ref } from 'vue'
import { useRouter } from 'vue-router'
import { ArrowRight, Lock, Monitor, OfficeBuilding, User } from '@element-plus/icons-vue'
import { roleOptions } from '@/api/roles'
import { useAuthStore } from '@/stores/auth'
import type { RoleCode } from '@/api/types'

const auth = useAuthStore()
const router = useRouter()
const role = ref<RoleCode>('DOCTOR')
const username = ref('doctor_demo')
const password = ref('demo123456')
const loading = ref(false)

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
        <div class="hospital-board">
          <div class="board-header">
            <span>今日门诊</span>
            <strong>128</strong>
          </div>
          <div class="board-grid">
            <span class="board-cell is-active"></span>
            <span class="board-cell"></span>
            <span class="board-cell is-warning"></span>
            <span class="board-cell"></span>
            <span class="board-cell is-active"></span>
            <span class="board-cell is-muted"></span>
            <span class="board-cell"></span>
            <span class="board-cell is-active"></span>
          </div>
        </div>
        <div class="flow-strip">
          <span>预问诊</span>
          <i></i>
          <span>挂号</span>
          <i></i>
          <span>接诊</span>
          <i></i>
          <span>结算</span>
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
