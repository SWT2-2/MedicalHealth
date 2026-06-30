<script setup lang="ts">
import { computed, onMounted, reactive, ref } from "vue";
import { useRoute, useRouter } from "vue-router";
import { ElMessage } from "element-plus";
import { Calendar, Location, Lock, Monitor, Phone, Refresh, UserFilled } from "@element-plus/icons-vue";
import { authApi, patientApi } from "../api/services";
import { roleOptions } from "../config/menu";
import { useAuthStore } from "../stores/auth";
import { useWorkflowStore } from "../stores/workflow";
import type { CaptchaChallenge, PatientDraft, RoleCode } from "../types";
import { demoResidentIdCard, isValidResidentIdCard, normalizeResidentIdCard } from "../utils/idCard";

const router = useRouter();
const route = useRoute();
const auth = useAuthStore();
const workflow = useWorkflowStore();

const remembered = (() => {
  try {
    return JSON.parse(localStorage.getItem("cloudclinic.rememberedLogin") || "{}") as Partial<{
      account: string;
      loginScope: "PATIENT" | "STAFF";
      staffRole: RoleCode;
      tenantId: string;
    }>;
  } catch {
    return {};
  }
})();

const loginScope = ref<"PATIENT" | "STAFF">(remembered.loginScope || "PATIENT");
const staffRole = ref<RoleCode>(remembered.staffRole || "DOCTOR");
const patientMode = ref<"register" | "login">("register");
const loading = ref(false);
const captchaLoading = ref(false);
const captcha = reactive<CaptchaChallenge>({
  captchaId: "",
  imageDataUri: "",
  expiresInSeconds: 0
});
const loginForm = reactive({
  account: remembered.account || "",
  password: "",
  tenantId: remembered.tenantId || "default",
  remember: true,
  captcha: ""
});
const registerPassword = ref("");
const legacyDemoIdCard = "110101199001010007";
const initialRegisterIdCard = workflow.patient.idDocumentNo
  && workflow.patient.idDocumentNo !== legacyDemoIdCard
  && isValidResidentIdCard(workflow.patient.idDocumentNo)
  ? workflow.patient.idDocumentNo
  : demoResidentIdCard(workflow.patient.phone);
const registerForm = reactive<PatientDraft>({
  ...workflow.patient,
  idDocumentNo: initialRegisterIdCard,
  idDocumentType: workflow.patient.idDocumentType || "ID_CARD"
});

const staffRoleOptions = computed(() => roleOptions.filter((item) => item.code !== "PATIENT"));
const currentStaffRole = computed(() => staffRoleOptions.value.find((item) => item.code === staffRole.value) || staffRoleOptions.value[0]);
const MOBILE_PHONE_PATTERN = /^1[3-9]\d{9}$/;

async function refreshCaptcha() {
  captchaLoading.value = true;
  try {
    const result = await authApi.captcha();
    captcha.captchaId = result.captchaId;
    captcha.imageDataUri = result.imageDataUri;
    captcha.expiresInSeconds = result.expiresInSeconds;
    loginForm.captcha = "";
  } catch (error) {
    ElMessage.error(error instanceof Error ? error.message : "验证码加载失败");
  } finally {
    captchaLoading.value = false;
  }
}

function syncRegisterDraft() {
  workflow.patient = {
    ...workflow.patient,
    ...registerForm,
    phone: registerForm.phone || workflow.patient.phone,
    idDocumentType: registerForm.idDocumentType,
    idDocumentNo: registerForm.idDocumentNo
  };
}

function validateResidentIdCard() {
  if (registerForm.idDocumentType !== "ID_CARD") {
    throw new Error("当前阶段仅支持居民身份证注册");
  }
  if (!isValidResidentIdCard(registerForm.idDocumentNo)) {
    throw new Error("请输入有效的居民身份证号");
  }
  registerForm.idDocumentNo = normalizeResidentIdCard(registerForm.idDocumentNo);
}

function validatePatientPhone(phone: string) {
  if (!MOBILE_PHONE_PATTERN.test(phone.trim())) {
    throw new Error("请输入有效的患者手机号");
  }
}

function fillDemoResidentIdCard() {
  registerForm.idDocumentNo = demoResidentIdCard(`${registerForm.phone || ""}-${Date.now()}-${Math.random()}`);
}

function readCaptchaCode(imageDataUri: string) {
  const encoded = (imageDataUri || "").split(",")[1] || "";
  if (!encoded) return "";
  try {
    const svg = new TextDecoder().decode(Uint8Array.from(atob(encoded), (char) => char.charCodeAt(0)));
    return svg.match(/>([A-Z0-9]{4,6})<\/text>/i)?.[1] || "";
  } catch {
    return "";
  }
}

function persistRememberedLogin() {
  if (!loginForm.remember) {
    localStorage.removeItem("cloudclinic.rememberedLogin");
    return;
  }
  localStorage.setItem("cloudclinic.rememberedLogin", JSON.stringify({
    account: loginForm.account,
    loginScope: loginScope.value,
    staffRole: staffRole.value,
    tenantId: loginForm.tenantId
  }));
}

async function submitPatientLogin() {
  if (!loginForm.account.trim()) throw new Error("请输入患者手机号");
  validatePatientPhone(loginForm.account);
  if (!loginForm.password.trim()) throw new Error("请输入密码");
  if (!captcha.captchaId || !loginForm.captcha.trim()) throw new Error("请填写验证码");
  await auth.login("PATIENT", loginForm.account.trim(), loginForm.password, captcha.captchaId, loginForm.captcha);
}

async function submitPatientRegister() {
  if (!registerForm.realName.trim()) throw new Error("请输入患者姓名");
  if (!registerForm.phone.trim()) throw new Error("请输入患者手机号");
  validatePatientPhone(registerForm.phone);
  if (!registerPassword.value.trim()) throw new Error("请输入密码");
  if (!registerForm.birthDate) throw new Error("请选择出生日期");
  if (!captcha.captchaId || !loginForm.captcha.trim()) throw new Error("请填写验证码");
  validateResidentIdCard();
  syncRegisterDraft();
  await patientApi.register(workflow.patient, registerPassword.value, captcha.captchaId, loginForm.captcha.trim());
  loginForm.account = registerForm.phone.trim();
  loginForm.password = registerPassword.value;
  await refreshCaptcha();
  if (!captcha.captchaId) throw new Error("注册成功，但验证码刷新失败，请切换为已有账号登录");
  const autoLoginCode = readCaptchaCode(captcha.imageDataUri);
  if (!autoLoginCode) throw new Error("注册成功，但验证码识别失败，请切换为已有账号登录");
  loginForm.captcha = autoLoginCode;
  await submitPatientLogin();
  persistRememberedLogin();
  workflow.syncPatientSession(auth.token);
  await workflow.loadPatientProfile(auth.token).catch(() => {
    workflow.patientToken = auth.token;
  });
  await workflow.refreshPatientDashboard();
  ElMessage.success("注册成功，已进入患者端");
  await router.push("/app/patient-portal");
}

async function submitStaffLogin() {
  if (!loginForm.account.trim()) throw new Error("请输入账号");
  if (!loginForm.password.trim()) throw new Error("请输入密码");
  if (!captcha.captchaId || !loginForm.captcha.trim()) throw new Error("请填写验证码");
  await auth.login(staffRole.value, loginForm.account.trim(), loginForm.password, captcha.captchaId, loginForm.captcha);
}

async function submitLogin() {
  loading.value = true;
  try {
    if (loginScope.value === "PATIENT") {
      if (patientMode.value === "register") {
        await submitPatientRegister();
        return;
      } else {
        await submitPatientLogin();
      }
      persistRememberedLogin();
      workflow.syncPatientSession(auth.token);
      await workflow.loadPatientProfile(auth.token).catch(() => {
        workflow.patientToken = auth.token;
      });
      await workflow.refreshPatientDashboard();
      await router.push("/app/patient-portal");
      return;
    }

    await submitStaffLogin();
    persistRememberedLogin();
    workflow.resetPatient();
    const redirect = typeof route.query.redirect === "string" && auth.canAccessPath(route.query.redirect)
      ? route.query.redirect
      : auth.nextLanding();
    await router.push(redirect);
  } catch (error: any) {
    ElMessage.error(error?.response?.data?.message || error?.message || "登录失败，请检查账号、密码和验证码");
    await refreshCaptcha();
  } finally {
    loading.value = false;
  }
}

onMounted(() => {
  refreshCaptcha();
});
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
      <p class="muted">患者和工作人员通过同一入口登录；患者注册仅开放居民身份证。</p>
      <el-alert v-if="route.query.reason === 'expired'" type="warning" :closable="false" show-icon title="登录已失效，请重新登录" />

      <el-form class="login-form" label-position="top" @submit.prevent>
        <el-form-item label="入口类型">
          <el-segmented v-model="loginScope" class="full-width" :options="[{ label: '患者', value: 'PATIENT' }, { label: '工作人员', value: 'STAFF' }]" />
        </el-form-item>

        <el-form-item v-if="loginScope === 'STAFF'" label="工作角色">
          <el-select v-model="staffRole" class="full-width">
            <el-option v-for="item in staffRoleOptions" :key="item.code" :label="item.label" :value="item.code" />
          </el-select>
        </el-form-item>

        <el-form-item v-else label="患者模式">
          <el-segmented v-model="patientMode" class="full-width" :options="[{ label: '快速注册', value: 'register' }, { label: '已有账号登录', value: 'login' }]" />
        </el-form-item>

        <el-form-item :label="loginScope === 'PATIENT' ? '手机号' : '账号'">
          <el-input
            v-model="loginForm.account"
            :prefix-icon="loginScope === 'PATIENT' ? Phone : UserFilled"
            :placeholder="loginScope === 'PATIENT' ? '请输入患者手机号' : `请输入${currentStaffRole?.label || '账号'}`"
            autocomplete="username"
          />
        </el-form-item>

        <el-form-item label="密码">
          <el-input v-model="loginForm.password" :prefix-icon="Lock" type="password" show-password placeholder="请输入密码" autocomplete="current-password" />
        </el-form-item>

        <el-form-item label="验证码">
          <div class="captcha-row">
            <el-input v-model="loginForm.captcha" placeholder="请输入验证码" />
            <button type="button" class="captcha-box" :disabled="captchaLoading" aria-label="刷新验证码" @click="refreshCaptcha">
              <img v-if="captcha.imageDataUri" class="captcha-image" :src="captcha.imageDataUri" alt="验证码" />
              <span v-else>{{ captchaLoading ? "..." : "刷新" }}</span>
            </button>
          </div>
        </el-form-item>

        <div class="login-options">
          <el-checkbox v-model="loginForm.remember" label="记住登录" :value="true">记住登录</el-checkbox>
          <span><el-icon><Refresh /></el-icon> {{ loginScope === 'PATIENT' ? '患者端' : currentStaffRole?.label }}</span>
        </div>

        <template v-if="loginScope === 'PATIENT' && patientMode === 'register'">
          <section class="register-mini-panel">
            <div class="mini-form-grid">
              <el-form-item label="姓名">
                <el-input v-model="registerForm.realName" placeholder="患者真实姓名" />
              </el-form-item>
              <el-form-item label="手机号">
                <el-input v-model="registerForm.phone" placeholder="用于患者登录" />
              </el-form-item>
              <el-form-item label="密码">
                <el-input v-model="registerPassword" type="password" show-password placeholder="用于患者登录" />
              </el-form-item>
              <el-form-item label="性别">
                <el-select v-model="registerForm.gender" class="full-width">
                  <el-option label="女" value="FEMALE" />
                  <el-option label="男" value="MALE" />
                  <el-option label="未知" value="UNKNOWN" />
                </el-select>
              </el-form-item>
              <el-form-item label="出生日期">
                <el-date-picker v-model="registerForm.birthDate" type="date" value-format="YYYY-MM-DD" class="full-width" />
              </el-form-item>
              <el-form-item label="证件类型">
                <el-select v-model="registerForm.idDocumentType" class="full-width">
                  <el-option label="居民身份证" value="ID_CARD" />
                  <el-option label="护照（暂不开放）" value="PASSPORT" disabled />
                  <el-option label="其他证件（暂不开放）" value="OTHER" disabled />
                </el-select>
              </el-form-item>
            </div>
            <el-form-item label="居民身份证号">
              <div class="id-card-row">
                <el-input v-model="registerForm.idDocumentNo" placeholder="18位身份证号" />
                <el-button @click="fillDemoResidentIdCard">生成合法示例</el-button>
              </div>
            </el-form-item>
            <el-form-item label="地址">
              <el-input v-model="registerForm.address" placeholder="可选" :prefix-icon="Location" />
            </el-form-item>
          </section>
        </template>

        <el-button type="primary" size="large" class="login-submit" :loading="loading" :disabled="loading" @click="submitLogin">
          {{ loginScope === 'PATIENT' ? (patientMode === 'register' ? '注册并进入患者端' : '进入患者端') : '登录' }}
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
}

.login-panel {
  padding: 28px;
  border: 1px solid #d7e3ea;
  border-radius: 8px;
  background: #fff;
  box-shadow: 0 16px 32px rgba(24, 42, 60, 0.08);
}

.login-panel h2 {
  margin: 0 0 6px;
  color: #173447;
  font-size: 24px;
}

.muted {
  margin: 0 0 18px;
  color: #697a86;
}

.login-form {
  display: grid;
  gap: 14px;
}

.full-width,
.full-select {
  width: 100%;
}

.captcha-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 130px;
  gap: 10px;
  align-items: center;
}

.id-card-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 130px;
  gap: 10px;
}

.captcha-box {
  height: 44px;
  border: 1px solid #cfe0ec;
  border-radius: 8px;
  background: #f8fbfd;
  color: #3b556a;
  padding: 0;
  overflow: hidden;
}

.captcha-image {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.login-options {
  display: flex;
  justify-content: space-between;
  align-items: center;
  color: #60707c;
}

.login-submit {
  width: 100%;
  margin-top: 2px;
}

.register-mini-panel {
  display: grid;
  gap: 14px;
  padding: 16px;
  border: 1px solid #d9e5ec;
  border-radius: 8px;
  background: #f9fcfd;
}

.mini-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

@media (max-width: 1100px) {
  .login-shell {
    grid-template-columns: 1fr;
  }
}

@media (max-width: 720px) {
  .login-shell {
    padding: 18px;
  }

  .login-panel {
    padding: 20px;
  }

  .mini-form-grid,
  .captcha-row,
  .id-card-row {
    grid-template-columns: 1fr;
  }

  .login-options {
    flex-direction: column;
    align-items: flex-start;
    gap: 8px;
  }
}
</style>
