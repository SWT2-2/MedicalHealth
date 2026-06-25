<script setup lang="ts">
import { computed, reactive, ref } from "vue";
import { useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { Calendar, Location, Lock, Monitor, Phone, UserFilled } from "@element-plus/icons-vue";
import { patientApi } from "../api/services";
import { roleOptions } from "../config/menu";
import { useAuthStore } from "../stores/auth";
import { useWorkflowStore } from "../stores/workflow";
import type { PatientDraft, RoleCode } from "../types";

const router = useRouter();
const auth = useAuthStore();
const workflow = useWorkflowStore();
const role = ref<RoleCode>("PATIENT");
const currentRole = computed(() => roleOptions.find((item) => item.code === role.value) || roleOptions[0]);
const username = ref("");
const password = ref("password");
const patientMode = ref<"register" | "login">("register");
const loading = ref(false);

const patientForm = reactive<PatientDraft>({
  ...workflow.patient
});

function chooseRole(code: RoleCode) {
  role.value = code;
  const option = roleOptions.find((item) => item.code === code) || roleOptions[0];
  if (code === "PATIENT") {
    patientMode.value = "register";
    username.value = patientForm.phone;
    password.value = option.password;
    return;
  }
  username.value = option.username;
  password.value = option.password;
}

function syncPatientDraft() {
  workflow.patient = {
    ...workflow.patient,
    ...patientForm,
    phone: username.value || patientForm.phone
  };
}

function validatePatientLogin() {
  if (!username.value.trim()) throw new Error("请输入患者手机号");
  if (!password.value.trim()) throw new Error("请输入密码");
}

function validatePatientRegister() {
  validatePatientLogin();
  if (!patientForm.realName.trim()) throw new Error("请输入患者姓名");
  if (!patientForm.birthDate) throw new Error("请选择出生日期");
  if (!patientForm.idDocumentNo.trim()) throw new Error("请输入身份证号");
}

async function enterPatientPortal() {
  validatePatientLogin();
  syncPatientDraft();
  const data = await auth.login("PATIENT", username.value || patientForm.phone, password.value);
  workflow.syncPatientSession(data.accessToken);
  await workflow.loadPatientProfile(data.accessToken).catch(() => {
    workflow.patientToken = data.accessToken;
  });
  await workflow.refreshPatientDashboard();
  ElMessage.success("已进入患者端");
  await router.push("/app/patient-portal");
}

async function registerPatientAndEnter() {
  validatePatientRegister();
  syncPatientDraft();
  await patientApi.register(workflow.patient, password.value);
  await enterPatientPortal();
}

async function submit() {
  loading.value = true;
  try {
    if (role.value === "PATIENT") {
      if (patientMode.value === "register") {
        await registerPatientAndEnter();
      } else {
        await enterPatientPortal();
      }
      return;
    }
    await auth.login(role.value, username.value, password.value);
    workflow.resetPatient();
    ElMessage.success(`已进入${auth.roleLabel}工作台`);
    await router.push("/app");
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || "登录失败，请检查账号和密码");
  } finally {
    loading.value = false;
  }
}

chooseRole("PATIENT");
</script>

<template>
  <main class="login-shell">
    <section class="login-visual">
      <div class="brand-row">
        <el-icon><Monitor /></el-icon>
        <span>东软云医院 HIS 系统</span>
      </div>
      <h1>门诊全流程工作台</h1>
      <p>
        患者端与工作人员端共用统一入口，覆盖 AI 预问诊、线上挂号、候诊、缴费、处方、发药和电子病历归档。
      </p>
      <div class="flow-strip">
        <span>患者建档</span>
        <span>AI 问诊</span>
        <span>推荐挂号</span>
        <span>候诊缴费</span>
        <span>取药病历</span>
      </div>
    </section>

    <section class="login-panel surface">
      <h2>登录入口</h2>
      <p class="muted">患者可快速注册进入手机端门户；工作人员选择角色后进入对应工作台。</p>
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

      <div v-if="role === 'PATIENT'" class="patient-login-box">
        <el-alert
          v-if="patientMode === 'register'"
          type="info"
          :closable="false"
          show-icon
          title="推荐使用快速注册进入患者端；注册成功后会自动登录。"
        />
        <el-segmented
          v-model="patientMode"
          class="full-width"
          :options="[
            { label: '快速注册', value: 'register' },
            { label: '已有账号登录', value: 'login' }
          ]"
        />
        <el-form class="login-form" label-position="top" @submit.prevent>
          <el-form-item label="手机号">
            <el-input v-model="username" :prefix-icon="Phone" placeholder="请输入患者手机号" @input="patientForm.phone = username" />
          </el-form-item>
          <el-form-item label="密码">
            <el-input v-model="password" type="password" :prefix-icon="Lock" show-password />
          </el-form-item>
          <template v-if="patientMode === 'register'">
            <el-form-item label="姓名">
              <el-input v-model="patientForm.realName" :prefix-icon="UserFilled" placeholder="请输入真实姓名" />
            </el-form-item>
            <div class="form-grid">
              <el-form-item label="性别">
                <el-radio-group v-model="patientForm.gender">
                  <el-radio-button value="MALE">男</el-radio-button>
                  <el-radio-button value="FEMALE">女</el-radio-button>
                </el-radio-group>
              </el-form-item>
              <el-form-item label="出生日期">
                <el-date-picker v-model="patientForm.birthDate" value-format="YYYY-MM-DD" type="date" :prefix-icon="Calendar" class="full-width" />
              </el-form-item>
            </div>
            <el-form-item label="身份证号">
              <el-input v-model="patientForm.idDocumentNo" />
            </el-form-item>
            <el-form-item label="联系地址">
              <el-input v-model="patientForm.address" :prefix-icon="Location" />
            </el-form-item>
          </template>
          <el-button class="full-width" type="primary" size="large" :loading="loading" @click="submit">
            {{ patientMode === 'register' ? '注册并进入患者端' : '进入患者端' }}
          </el-button>
        </el-form>
      </div>

      <el-form v-else class="login-form" label-position="top" @submit.prevent>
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
  grid-template-columns: minmax(0, 1.2fr) 460px;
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

.patient-login-box {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.login-form {
  margin-top: 16px;
}

.form-grid {
  display: grid;
  grid-template-columns: 118px minmax(0, 1fr);
  gap: 10px;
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

@media (max-width: 520px) {
  .role-grid,
  .form-grid {
    grid-template-columns: 1fr;
  }
}
</style>
