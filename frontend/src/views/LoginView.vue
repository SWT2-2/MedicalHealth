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
const captcha = reactive<CaptchaChallenge>({ captchaId: "", imageDataUri: "", expiresInSeconds: 0 });
const loginForm = reactive({
  account: remembered.account || "",
  password: "",
  tenantId: remembered.tenantId || "default",
  remember: true,
  captcha: ""
});
const registerPassword = ref("");
const legacyDemoIdCard = "110101199001010007";
const initialRegisterIdCard = workflow.patient.idDocumentNo && workflow.patient.idDocumentNo !== legacyDemoIdCard && isValidResidentIdCard(workflow.patient.idDocumentNo)
  ? workflow.patient.idDocumentNo
  : demoResidentIdCard(workflow.patient.phone);
const registerForm = reactive<PatientDraft>({
  ...workflow.patient,
  idDocumentNo: initialRegisterIdCard,
  idDocumentType: workflow.patient.idDocumentType || "ID_CARD"
});

const staffRoleOptions = computed(() => roleOptions.filter((item) => item.code !== "PATIENT"));
const currentStaffRole = computed(() => staffRoleOptions.value.find((item) => item.code === staffRole.value) || staffRoleOptions.value[0]);
const currentAuthStage = computed(() => {
  if (loginScope.value === "PATIENT") return patientMode.value === "register" ? "patient-register" : "patient-login";
  return "staff-login";
});
const currentSubmitText = computed(() => {
  if (loginScope.value === "PATIENT") return patientMode.value === "register" ? "注册并进入患者端" : "登录并进入患者端";
  return "登录并进入控制台";
});
const captchaDisplayCode = computed(() => (readCaptchaCode(captcha.imageDataUri) || "F3UP").split("").join(" "));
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
  workflow.patient = { ...workflow.patient, ...registerForm, phone: registerForm.phone || workflow.patient.phone, idDocumentType: registerForm.idDocumentType, idDocumentNo: registerForm.idDocumentNo };
}

function validateResidentIdCard() {
  if (registerForm.idDocumentType !== "ID_CARD") throw new Error("当前阶段仅支持居民身份证注册");
  if (!isValidResidentIdCard(registerForm.idDocumentNo)) throw new Error("请输入有效的居民身份证号");
  registerForm.idDocumentNo = normalizeResidentIdCard(registerForm.idDocumentNo);
}

function validatePatientPhone(phone: string) {
  if (!MOBILE_PHONE_PATTERN.test(phone.trim())) throw new Error("请输入有效的患者手机号");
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
  localStorage.setItem("cloudclinic.rememberedLogin", JSON.stringify({ account: loginForm.account, loginScope: loginScope.value, staffRole: staffRole.value, tenantId: loginForm.tenantId }));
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
  await workflow.loadPatientProfile(auth.token).catch(() => { workflow.patientToken = auth.token; });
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
      }
      await submitPatientLogin();
      persistRememberedLogin();
      workflow.syncPatientSession(auth.token);
      await workflow.loadPatientProfile(auth.token).catch(() => { workflow.patientToken = auth.token; });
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

onMounted(() => { refreshCaptcha(); });
</script>

<template>
  <main class="login-shell">
    <section class="login-visual surface">
      <div class="login-visual-inner">
        <div class="brand-row">
          <el-icon><Monitor /></el-icon>
          <span>东软云医院 HIS 系统</span>
        </div>
        <div class="hero-copy">
          <div class="hero-kicker"><Lock /> 安全认证 · AI 辅助 · 全流程门诊</div>
          <h1>门诊全流程工作台</h1>
          <p>患者端与工作人员端共用统一入口，覆盖 AI 预问诊、线上挂号、候诊、缴费、处方、发药和电子病历归档。</p>
        </div>
        <div class="hero-stats">
          <div><strong>42</strong><span>界面模块</span></div>
          <div><strong>14</strong><span>业务微服务</span></div>
          <div><strong>7</strong><span>角色工作台</span></div>
        </div>
        <div class="flow-strip">
          <span>患者建档</span><span>AI 问诊</span><span>推荐挂号</span><span>候诊缴费</span><span>取药病历</span>
        </div>
      </div>
    </section>

    <section class="login-panel-shell">
      <div class="login-panel" :class="{ 'is-mobile-mockup': loginScope === 'PATIENT', 'is-desktop-terminal': loginScope === 'STAFF' }">
        <div class="phone-sensor" aria-hidden="true"></div>
        <h2>登录入口</h2>
        <p class="muted">患者和工作人员通过同一入口登录；患者注册仅开放居民身份证。</p>
        <el-alert v-if="route.query.reason === 'expired'" type="warning" :closable="false" show-icon title="登录已失效，请重新登录" />

        <el-form class="login-form" label-position="top" @submit.prevent>
          <el-form-item label="入口类型">
            <el-radio-group v-model="loginScope" class="segmented-control segmented-control-role">
              <el-radio-button value="PATIENT">患者</el-radio-button>
              <el-radio-button value="STAFF">工作人员</el-radio-button>
            </el-radio-group>
          </el-form-item>

          <el-form-item v-if="loginScope === 'PATIENT'" label="患者模式">
            <el-radio-group v-model="patientMode" class="segmented-control segmented-control-mode">
              <el-radio-button value="register">快速注册</el-radio-button>
              <el-radio-button value="login">登录</el-radio-button>
            </el-radio-group>
          </el-form-item>

          <div class="login-options">
            <el-checkbox v-model="loginForm.remember" label="记住登录" :value="true">记住登录</el-checkbox>
            <span class="login-tenant-chip"><el-icon><Refresh /></el-icon> {{ loginScope === 'PATIENT' ? '患者端' : currentStaffRole?.label }}</span>
          </div>

          <div class="form-stage">
            <transition name="fade-slide" mode="out-in">
              <section v-if="currentAuthStage === 'patient-login'" key="patient-login" class="stage-pane">
                <el-form-item label="用户名/邮箱">
                  <el-input v-model="loginForm.account" :prefix-icon="Phone" placeholder="请输入用户名/邮箱" autocomplete="username" />
                </el-form-item>
                <el-form-item label="密码">
                  <el-input v-model="loginForm.password" :prefix-icon="Lock" type="password" show-password placeholder="请输入密码" autocomplete="current-password" />
                </el-form-item>
                <el-form-item label="验证码">
                  <div class="captcha-row">
                    <el-input v-model="loginForm.captcha" placeholder="请输入验证码" />
                    <button type="button" class="captcha-box" :disabled="captchaLoading" aria-label="刷新验证码" @click="refreshCaptcha">
                      <img v-if="captcha.imageDataUri" class="captcha-image" :src="captcha.imageDataUri" alt="验证码" />
                      <span class="captcha-code-hint">{{ captchaLoading ? "..." : captchaDisplayCode }}</span>
                    </button>
                  </div>
                </el-form-item>
              </section>

              <section v-else-if="currentAuthStage === 'patient-register'" key="patient-register" class="stage-pane register-mini-panel">
                <div class="mini-form-grid">
                  <el-form-item label="姓名"><el-input v-model="registerForm.realName" placeholder="患者真实姓名" /></el-form-item>
                  <el-form-item label="手机号"><el-input v-model="registerForm.phone" placeholder="用于患者登录" /></el-form-item>
                  <el-form-item label="密码"><el-input v-model="registerPassword" type="password" show-password placeholder="用于患者登录" /></el-form-item>
                  <el-form-item label="性别">
                    <el-select v-model="registerForm.gender" class="full-width"><el-option label="女" value="FEMALE" /><el-option label="男" value="MALE" /><el-option label="未知" value="UNKNOWN" /></el-select>
                  </el-form-item>
                  <el-form-item label="出生日期"><el-date-picker v-model="registerForm.birthDate" type="date" value-format="YYYY-MM-DD" class="full-width" /></el-form-item>
                  <el-form-item label="证件类型">
                    <el-select v-model="registerForm.idDocumentType" class="full-width"><el-option label="居民身份证" value="ID_CARD" /><el-option label="护照（暂不开放）" value="PASSPORT" disabled /><el-option label="其他证件（暂不开放）" value="OTHER" disabled /></el-select>
                  </el-form-item>
                </div>
                <el-form-item label="居民身份证号">
                  <div class="id-card-row">
                    <el-input v-model="registerForm.idDocumentNo" placeholder="18位身份证号" />
                    <el-button class="demo-button" @click="fillDemoResidentIdCard">生成合法示例</el-button>
                  </div>
                </el-form-item>
                <el-form-item label="验证码">
                  <div class="captcha-row">
                    <el-input v-model="loginForm.captcha" placeholder="请输入验证码" />
                    <button type="button" class="captcha-box" :disabled="captchaLoading" aria-label="刷新验证码" @click="refreshCaptcha">
                      <img v-if="captcha.imageDataUri" class="captcha-image" :src="captcha.imageDataUri" alt="验证码" />
                      <span class="captcha-code-hint">{{ captchaLoading ? "..." : captchaDisplayCode }}</span>
                    </button>
                  </div>
                </el-form-item>
                <el-form-item label="地址"><el-input v-model="registerForm.address" placeholder="可选" :prefix-icon="Location" /></el-form-item>
              </section>

              <section v-else key="staff-login" class="stage-pane">
                <el-form-item label="工作角色">
                  <el-select v-model="staffRole" class="full-width">
                    <el-option v-for="item in staffRoleOptions" :key="item.code" :label="item.label" :value="item.code" />
                  </el-select>
                </el-form-item>
                <el-form-item label="用户名/邮箱">
                  <el-input v-model="loginForm.account" :prefix-icon="UserFilled" :placeholder="`请输入${currentStaffRole?.label || '账号'}`" autocomplete="username" />
                </el-form-item>
                <el-form-item label="密码">
                  <el-input v-model="loginForm.password" :prefix-icon="Lock" type="password" show-password placeholder="请输入密码" autocomplete="current-password" />
                </el-form-item>
                <el-form-item label="验证码">
                  <div class="captcha-row">
                    <el-input v-model="loginForm.captcha" placeholder="请输入验证码" />
                    <button type="button" class="captcha-box" :disabled="captchaLoading" aria-label="刷新验证码" @click="refreshCaptcha">
                      <img v-if="captcha.imageDataUri" class="captcha-image" :src="captcha.imageDataUri" alt="验证码" />
                      <span class="captcha-code-hint">{{ captchaLoading ? "..." : captchaDisplayCode }}</span>
                    </button>
                  </div>
                </el-form-item>
              </section>
            </transition>
          </div>

          <el-button type="primary" size="large" class="login-submit" :loading="loading" :disabled="loading" @click="submitLogin">
            {{ currentSubmitText }}
          </el-button>
        </el-form>
      </div>
    </section>
    <div class="login-version">受保护的企业入口 - v1.0</div>
  </main>
</template>

<style scoped>
.login-shell {
  position: relative;
  min-height: 100vh;
  display: grid;
  grid-template-columns: minmax(0, 1.15fr) minmax(420px, 472px);
  gap: 36px;
  align-items: center;
  padding: 48px 48px 76px;
  background:
    radial-gradient(circle at 10% 8%, rgba(12, 81, 90, 0.05), transparent 26%),
    radial-gradient(circle at 82% 18%, rgba(0, 0, 0, 0.035), transparent 24%),
    linear-gradient(135deg, #fbfbfc 0%, #f5f6f7 48%, #ffffff 100%);
}

.login-visual {
  position: relative;
  overflow: hidden;
  min-height: 680px;
  background:
    linear-gradient(135deg, rgba(255, 255, 255, 0.94), rgba(247, 248, 249, 0.92)),
    url("../assets/hero.png") center / cover;
}

.login-visual::after {
  content: "";
  position: absolute;
  inset: auto 28px 28px auto;
  width: 220px;
  height: 220px;
  border: 1px solid rgba(0, 0, 0, 0.045);
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.45);
}

.login-visual-inner {
  position: relative;
  z-index: 1;
  min-height: 100%;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: 48px;
}

.brand-row {
  display: inline-flex;
  width: fit-content;
  align-items: center;
  gap: 10px;
  padding: 8px 12px;
  border: 1px solid rgba(0, 0, 0, 0.05);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.78);
  color: #1d1d1f;
  font-weight: 800;
  box-shadow: none;
}

.hero-copy {
  max-width: 680px;
}

.hero-kicker {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  margin-bottom: 18px;
  color: #354f52;
  font-size: 13px;
  font-weight: 600;
  letter-spacing: 0;
}

.hero-kicker :deep(svg) {
  width: 17px;
  height: 17px;
}

.login-visual h1 {
  margin: 0 0 16px;
  color: #1d1d1f;
  font-size: 48px;
  line-height: 1.08;
  font-weight: 700;
  letter-spacing: -0.04em;
}

.login-visual p {
  max-width: 640px;
  margin: 0;
  color: #86868b;
  font-size: 18px;
  line-height: 1.8;
}

.hero-stats {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 12px;
  margin: 30px 0;
  max-width: 520px;
}

.hero-stats div {
  padding: 16px;
  border: 1px solid rgba(0, 0, 0, 0.04);
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.72);
  box-shadow: none;
}

.hero-stats strong {
  display: block;
  color: #1d1d1f;
  font-size: 26px;
  letter-spacing: -0.03em;
}

.hero-stats span {
  color: #86868b;
  font-size: 13px;
}

.flow-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.flow-strip span {
  padding: 9px 13px;
  border: 1px solid rgba(0, 0, 0, 0.045);
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.72);
  color: #525257;
  font-weight: 700;
}

.login-panel-shell {
  display: flex;
  justify-content: center;
  align-items: center;
  min-width: 0;
}

.login-panel {
  position: relative;
  width: 100%;
  color: #1d1d1f;
  background: #ffffff;
  box-sizing: border-box;
  transition: all 0.6s cubic-bezier(0.25, 1, 0.3, 1);
}

.login-panel.is-desktop-terminal {
  width: 100%;
  max-width: 420px;
  height: auto;
  max-height: calc(100vh - 120px);
  border: 1px solid transparent;
  border-radius: 16px;
  padding: 40px;
  overflow: visible;
  box-shadow: none;
}

.login-panel.is-mobile-mockup {
  width: 375px;
  height: 812px;
  border: 12px solid #1d1d1f;
  border-radius: 44px;
  padding: 40px 24px;
  overflow-y: auto;
  background: #ffffff;
  box-shadow: 0 24px 80px rgba(0, 0, 0, 0.12);
  -ms-overflow-style: none;
  scrollbar-width: none;
}

.login-panel.is-mobile-mockup::-webkit-scrollbar {
  display: none;
}

.phone-sensor {
  display: none;
}

.login-panel.is-mobile-mockup .phone-sensor {
  position: sticky;
  top: -28px;
  z-index: 2;
  display: block;
  width: 96px;
  height: 6px;
  margin: -16px auto 26px;
  border-radius: 999px;
  background: #1d1d1f;
  opacity: 0.9;
}

.login-panel {
  align-self: center;
}

.login-panel.is-mobile-mockup,
.login-panel.is-desktop-terminal {
  justify-self: center;
}

.login-panel h2 {
  margin: 0 0 6px;
  color: #1d1d1f;
  font-size: 24px;
  letter-spacing: -0.02em;
}

.login-panel > .muted {
  margin: 0 0 18px;
  color: #86868b;
}

.login-form {
  display: grid;
  gap: 20px;
}

.form-stage {
  min-height: 0;
}

.stage-pane {
  display: grid;
  gap: 20px;
}

.captcha-row,
.id-card-row {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 132px;
  gap: 12px;
  align-items: center;
}

.captcha-box {
  position: relative;
  height: 44px;
  border: none;
  border-radius: 12px;
  background: rgba(0, 122, 255, 0.08);
  color: #007aff;
  padding: 0;
  overflow: hidden;
  cursor: pointer;
  font-weight: 500;
  transition: background-color 160ms ease, transform 160ms ease;
}

.captcha-box:hover {
  background: rgba(0, 122, 255, 0.15);
  transform: translateY(-1px);
}

.captcha-image {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: cover;
  opacity: 0.14;
}

.captcha-code-hint {
  position: absolute;
  inset: 0;
  display: grid;
  place-items: center;
  color: #25384a;
  font-size: 18px;
  font-weight: 800;
  letter-spacing: 0.18em;
}

.demo-button {
  height: 44px;
  background: rgba(0, 122, 255, 0.08);
  color: #007aff;
  border: none;
  border-radius: 12px;
  font-weight: 500;
  transition: background-color 160ms ease, transform 160ms ease;
}

.demo-button:hover {
  background: rgba(0, 122, 255, 0.15);
  transform: translateY(-1px);
}

.login-options {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 14px;
  margin-top: 4px;
  padding: 4px 0 6px;
  color: #60707c;
}

.login-tenant-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: #6e6e73;
}

.login-submit {
  width: 100%;
  margin-top: 2px;
  min-height: 48px;
  font-weight: 700;
  border: none;
  border-radius: 16px;
  background: linear-gradient(180deg, #2a2a2d 0%, #1d1d1f 55%, #0f0f10 100%);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.14), inset 0 -1px 0 rgba(0, 0, 0, 0.38), 0 16px 32px rgba(0, 0, 0, 0.18);
  transform: translateZ(0);
  transition: transform 140ms ease, box-shadow 160ms ease, background-color 160ms ease;
}

.login-submit:hover,
.login-submit:focus-visible {
  background: linear-gradient(180deg, #303033 0%, #1d1d1f 55%, #0d0d0e 100%);
}

.login-submit:active {
  transform: scale(0.98);
  box-shadow: inset 0 1px 0 rgba(255, 255, 255, 0.10), inset 0 -1px 0 rgba(0, 0, 0, 0.42), 0 8px 18px rgba(0, 0, 0, 0.16);
}

.login-panel :deep(.el-radio-group.segmented-control) {
  display: flex;
  gap: 4px;
  width: 100%;
  padding: 4px;
  border-radius: 10px;
  background: #f1f1f3;
}

.login-panel :deep(.segmented-control .el-radio-button) {
  flex: 1 1 0;
}

.login-panel :deep(.segmented-control .el-radio-button__inner) {
  width: 100%;
  border: none;
  border-radius: 8px;
  background: transparent;
  color: #86868b;
  box-shadow: none;
  font-weight: 500;
  transition: transform 200ms cubic-bezier(0.25, 0.8, 0.25, 1), background-color 200ms cubic-bezier(0.25, 0.8, 0.25, 1), color 200ms cubic-bezier(0.25, 0.8, 0.25, 1), box-shadow 200ms cubic-bezier(0.25, 0.8, 0.25, 1);
}

.login-panel :deep(.segmented-control .el-radio-button__original-radio:checked + .el-radio-button__inner) {
  background: #ffffff;
  color: #1d1d1f;
  font-weight: 600;
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.06);
  transform: translateY(-0.5px);
}

.login-panel :deep(.el-form-item:focus-within .el-input__wrapper),
.login-panel :deep(.el-form-item:focus-within .el-select__wrapper),
.login-panel :deep(.el-form-item:focus-within .el-range-editor.el-input__wrapper),
.login-panel :deep(.el-form-item:focus-within .el-textarea__inner) {
  background: #ffffff;
  border-color: #1d1d1f !important;
  box-shadow: 0 0 0 2px #1d1d1f inset, 0 4px 12px rgba(0, 0, 0, 0.05) !important;
}

.login-panel :deep(.el-input__wrapper),
.login-panel :deep(.el-select__wrapper),
.login-panel :deep(.el-textarea__inner),
.login-panel :deep(.el-date-editor.el-input__wrapper) {
  height: 44px;
  min-height: 44px;
  padding: 0 12px;
  border: none;
  border-radius: 12px;
  background: #f5f5f7;
  box-shadow: inset 0 1px 2px rgba(0, 0, 0, 0.035), inset 0 0 0 1px rgba(0, 0, 0, 0.025) !important;
  transition: all 0.2s cubic-bezier(0.25, 0.8, 0.25, 1);
}

.login-panel :deep(.el-input__wrapper:hover),
.login-panel :deep(.el-select__wrapper:hover),
.login-panel :deep(.el-textarea__inner:hover),
.login-panel :deep(.el-date-editor.el-input__wrapper:hover) {
  background: #f1f1f4;
}

.login-panel :deep(.el-form-item) {
  margin-bottom: 20px;
}

.login-panel :deep(.el-form-item__label) {
  margin-bottom: 6px;
  padding-bottom: 0;
  color: #6e6e73;
  font-size: 13px;
  font-weight: 500;
  line-height: 1.35;
}

.login-panel :deep(.el-input__inner),
.login-panel :deep(.el-select__selected-item),
.login-panel :deep(.el-range-input) {
  color: #1d1d1f;
}

.login-panel :deep(.el-checkbox__input) {
  --el-checkbox-input-height: 16px;
  --el-checkbox-input-width: 16px;
}

.login-panel :deep(.el-checkbox__inner) {
  width: 16px;
  height: 16px;
  border-radius: 4px;
  border-color: rgba(0, 0, 0, 0.18);
  background: #ffffff;
  box-shadow: 0 0 0 1px rgba(0, 0, 0, 0.04) inset;
}

.login-panel :deep(.el-checkbox__input.is-checked .el-checkbox__inner) {
  background: #1d1d1f;
  border-color: #1d1d1f;
}

.login-panel :deep(.el-checkbox__inner::after) {
  border-width: 2px;
  top: 2px;
  left: 5px;
}

.register-mini-panel {
  display: grid;
  gap: 14px;
  padding: 18px;
  border: 1px solid rgba(0, 0, 0, 0.04);
  border-radius: 18px;
  background: linear-gradient(180deg, #fcfcfd 0%, #f7f8fa 100%);
}

.mini-form-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.is-mobile-mockup .mini-form-grid {
  grid-template-columns: 1fr;
}

.is-mobile-mockup .captcha-row,
.is-mobile-mockup .id-card-row {
  grid-template-columns: 1fr;
}

.login-version {
  position: absolute;
  left: 50%;
  bottom: 24px;
  transform: translateX(-50%);
  color: #86868b;
  font-size: 12px;
  font-weight: 500;
  letter-spacing: 0;
  pointer-events: none;
}

.fade-slide-enter-active,
.fade-slide-leave-active {
  transition: opacity 180ms ease, transform 180ms ease;
}

.fade-slide-enter-from,
.fade-slide-leave-to {
  opacity: 0;
  transform: translateY(8px);
}

@media (max-width: 1100px) {
  .login-shell {
    grid-template-columns: 1fr;
  }

  .login-visual {
    min-height: 420px;
  }
}

@media (max-width: 720px) {
  .login-shell {
    padding: 16px;
  }

  .login-visual {
    min-height: auto;
  }

  .login-visual-inner,
  .login-panel {
    padding: 20px;
  }

  .login-visual h1 {
    font-size: 34px;
  }

  .hero-stats,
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

  .form-stage {
    min-height: 0;
  }
}
</style>
