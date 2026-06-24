<script setup lang="ts">
import { computed, ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { Lock, Monitor, UserFilled } from "@element-plus/icons-vue";
import { roleOptions } from "../config/menu";
import { useAuthStore } from "../stores/auth";
import { useWorkflowStore } from "../stores/workflow";
import type { RoleCode } from "../types";

const router = useRouter();
const auth = useAuthStore();
const workflow = useWorkflowStore();
const role = ref<RoleCode>("CASHIER");
const currentRole = computed(() => roleOptions.find((item) => item.code === role.value) || roleOptions[0]);
const username = ref(currentRole.value.username);
const password = ref("password");
const loading = ref(false);

function chooseRole(code: RoleCode) {
  role.value = code;
  const option = roleOptions.find((item) => item.code === code) || roleOptions[0];
  username.value = option.username;
  password.value = option.password;
}

async function submit() {
  loading.value = true;
  try {
    await auth.login(role.value, username.value, password.value);
    workflow.resetPatient();
    ElMessage.success(`已进入${auth.roleLabel}工作台`);
    await router.push("/app");
  } finally {
    loading.value = false;
  }
}
</script>

<template>
  <main class="login-shell">
    <section class="login-visual">
      <div class="brand-row">
        <el-icon><Monitor /></el-icon>
        <span>东软云医院 HIS 系统</span>
      </div>
      <h1>门诊全流程工作台</h1>
      <p>覆盖挂号收费、门诊诊疗、检查检验、处置、药房、AI 辅助和运维管理。</p>
      <div class="flow-strip">
        <span>挂号</span>
        <span>接诊</span>
        <span>医嘱</span>
        <span>缴费</span>
        <span>执行</span>
        <span>发药</span>
        <span>归档</span>
      </div>
    </section>

    <section class="login-panel surface">
      <h2>角色登录</h2>
      <p class="muted">选择原型角色后可直接使用演示账号进入对应菜单。</p>
      <div class="role-grid">
        <button
          v-for="item in roleOptions"
          :key="item.code"
          class="role-button"
          :class="{ active: item.code === role }"
          type="button"
          @click="chooseRole(item.code)"
        >
          {{ item.label }}
        </button>
      </div>
      <el-form label-position="top" @submit.prevent>
        <el-form-item label="账号">
          <el-input v-model="username" :prefix-icon="UserFilled" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input v-model="password" type="password" :prefix-icon="Lock" show-password />
        </el-form-item>
        <el-button class="full-width" type="primary" size="large" :loading="loading" @click="submit">
          进入系统
        </el-button>
      </el-form>
    </section>
  </main>
</template>

<style scoped>
.login-shell {
  min-height: 100vh;
  display: grid;
  grid-template-columns: minmax(0, 1.2fr) 420px;
  gap: 32px;
  align-items: center;
  padding: 44px;
  background: linear-gradient(135deg, #f4f9fb 0%, #e8f0f5 45%, #f7faf8 100%);
}

.login-visual {
  max-width: 760px;
}

.brand-row {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
  border-radius: 8px;
  background: #dceef5;
  color: var(--brand-deep);
  font-weight: 700;
}

.login-visual h1 {
  margin: 26px 0 14px;
  color: #173447;
  font-size: 44px;
  line-height: 1.12;
  letter-spacing: 0;
}

.login-visual p {
  max-width: 640px;
  margin: 0;
  color: #536476;
  font-size: 18px;
  line-height: 1.8;
}

.flow-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  margin-top: 34px;
}

.flow-strip span {
  padding: 9px 12px;
  border: 1px solid #cfe0ec;
  border-radius: 8px;
  background: #fff;
  color: #26536b;
  font-weight: 700;
}

.login-panel {
  padding: 24px;
}

.login-panel h2 {
  margin: 0 0 6px;
  font-size: 22px;
}

.role-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
  margin: 18px 0;
}

.role-button {
  min-height: 42px;
  border: 1px solid var(--line);
  border-radius: 8px;
  background: #f8fbfd;
  color: var(--ink);
  cursor: pointer;
}

.role-button.active {
  border-color: var(--brand);
  background: #e3f4fa;
  color: var(--brand-deep);
  font-weight: 700;
}

@media (max-width: 900px) {
  .login-shell {
    grid-template-columns: 1fr;
    padding: 22px;
  }

  .login-visual h1 {
    font-size: 34px;
  }
}
</style>
